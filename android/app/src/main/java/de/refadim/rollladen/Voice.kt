package de.refadim.rollladen

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.RandomAccessFile
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max

const val VOICE_RATE = 16000
const val VOICE_MAX_MS = 120_000L

/** Nimmt 16 kHz Mono als WAV-Datei auf */
class VoiceRecorder(private val file: File, private val gain: () -> Float = { 1f }) {
    @Volatile private var running = false
    private var worker: Thread? = null
    var level by mutableStateOf(0f)
    var startedAt = 0L; private set
    var bytes = 0L; private set

    val durationMs get() = bytes * 1000L / (VOICE_RATE * 2)

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val min = AudioRecord.getMinBufferSize(VOICE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, VOICE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(min, VOICE_RATE))
        } catch (e: Exception) { return false }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return false }
        running = true
        bytes = 0
        startedAt = System.currentTimeMillis()
        worker = thread(name = "voice-rec") {
            val out = RandomAccessFile(file, "rw")
            try {
                out.setLength(0)
                out.write(ByteArray(44))
                val buf = ShortArray(VOICE_RATE / 10)
                val raw = ByteArray(buf.size * 2)
                rec.startRecording()
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    var peak = 0
                    val g = gain()
                    for (i in 0 until n) {
                        val v = (buf[i] * g).toInt().coerceIn(-32768, 32767)
                        raw[2 * i] = (v and 0xff).toByte()
                        raw[2 * i + 1] = ((v shr 8) and 0xff).toByte()
                        peak = max(peak, abs(v))
                    }
                    out.write(raw, 0, n * 2)
                    bytes += n * 2
                    level = peak / 32768f
                }
            } catch (_: Exception) {
            } finally {
                runCatching { rec.stop() }
                rec.release()
                runCatching { writeWavHeader(out, bytes) }
                out.close()
                level = 0f
            }
        }
        return true
    }

    fun stop() {
        running = false
        worker?.join(3000)
        worker = null
    }

    private fun writeWavHeader(f: RandomAccessFile, dataLen: Long) {
        fun le32(v: Long) = byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte(), ((v shr 16) and 0xff).toByte(), ((v shr 24) and 0xff).toByte())
        fun le16(v: Int) = byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte())
        val h = java.io.ByteArrayOutputStream()
        h.write("RIFF".toByteArray()); h.write(le32(36 + dataLen)); h.write("WAVE".toByteArray())
        h.write("fmt ".toByteArray()); h.write(le32(16)); h.write(le16(1)); h.write(le16(1))
        h.write(le32(VOICE_RATE.toLong())); h.write(le32(VOICE_RATE * 2L)); h.write(le16(2)); h.write(le16(16))
        h.write("data".toByteArray()); h.write(le32(dataLen))
        f.seek(0)
        f.write(h.toByteArray())
    }
}

/** Ein gemeinsamer Abspieler für Sprachnachrichten */
object VoicePlayer {
    var playingId by mutableStateOf<String?>(null); private set
    private var player: MediaPlayer? = null

    fun toggle(id: String, file: File, onStarted: () -> Unit = {}) {
        if (playingId == id) { stop(); return }
        stop()
        val p = MediaPlayer()
        try {
            p.setDataSource(file.absolutePath)
            p.setOnCompletionListener { stop() }
            p.prepare()
            p.start()
            player = p
            playingId = id
            onStarted()
        } catch (e: Exception) {
            p.release()
        }
    }

    fun stop() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        playingId = null
    }
}

/**
 * Spracherkennung einer aufgenommenen WAV-Datei über die Android-Spracherkennung
 * (ab Android 13: Audio aus Datei; zuerst auf dem Gerät, sonst über den Erkennungsdienst).
 */
object VoiceTranscriber {
    private val main = Handler(Looper.getMainLooper())

    fun transcribe(ctx: Context, wav: File, onDone: (text: String, error: String?) -> Unit) {
        main.post {
            if (Build.VERSION.SDK_INT < 33) { onDone("", "Spracherkennung erst ab Android 13"); return@post }
            val onDevice = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) }.getOrDefault(false)
            val service = SpeechRecognizer.isRecognitionAvailable(ctx)
            when {
                onDevice -> attempt(ctx, wav, true, service, onDone)
                service -> attempt(ctx, wav, false, false, onDone)
                else -> onDone("", "Keine Spracherkennung auf dem Gerät")
            }
        }
    }

    @SuppressLint("NewApi")
    private fun attempt(ctx: Context, wav: File, onDevice: Boolean, fallback: Boolean, onDone: (String, String?) -> Unit) {
        val sr = try {
            if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
        } catch (e: Exception) {
            if (fallback) attempt(ctx, wav, false, false, onDone) else onDone("", "Spracherkennung nicht verfügbar")
            return
        }
        val pipe = ParcelFileDescriptor.createPipe()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, onDevice)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VOICE_RATE)
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
        }
        val parts = mutableListOf<String>()
        var finished = false

        fun finish(error: String?) {
            if (finished) return
            finished = true
            main.removeCallbacksAndMessages(sr)
            runCatching { sr.destroy() }
            runCatching { pipe[0].close() }
            val text = parts.joinToString(" ").trim()
            if (text.isEmpty() && error != null && fallback) {
                if (onDevice && error.startsWith("Sprache")) runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx).apply { triggerModelDownload(intent); destroy() } }
                attempt(ctx, wav, false, false, onDone)
            } else onDone(text, if (text.isEmpty()) (error ?: "Kein Text erkannt") else null)
        }

        fun take(b: Bundle?) {
            b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { parts += it }
        }

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onSegmentResults(segmentResults: Bundle) { take(segmentResults) }
            override fun onEndOfSegmentedSession() { finish(null) }
            override fun onResults(results: Bundle?) { take(results); finish(null) }
            override fun onError(error: Int) { finish(errorText(error)) }
        })
        // Zeitlimit, falls der Dienst nicht antwortet
        main.postAtTime({ finish("Zeitüberschreitung der Spracherkennung") }, sr, android.os.SystemClock.uptimeMillis() + 180_000)
        try {
            sr.startListening(intent)
        } catch (e: Exception) {
            finish("Spracherkennung nicht verfügbar"); return
        }
        // Tondaten (ohne WAV-Kopf) etwas schneller als Echtzeit in die Leitung schreiben
        thread(name = "voice-feed") {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { out ->
                    wav.inputStream().use { inp ->
                        inp.skip(44)
                        val buf = ByteArray(VOICE_RATE * 2 / 10)
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            Thread.sleep(20)
                        }
                        // etwas Stille am Ende, damit das letzte Wort abgeschlossen wird
                        val silence = ByteArray(VOICE_RATE * 2 / 10)
                        repeat(10) { out.write(silence); Thread.sleep(20) }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun errorText(code: Int) = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Kein Text erkannt"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Netzwerkfehler der Spracherkennung"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mikrofon-Erlaubnis fehlt"
        12, 13 -> "Sprache Deutsch nicht verfügbar (Sprachpaket fehlt)"
        else -> "Spracherkennung fehlgeschlagen (Fehler $code)"
    }
}
