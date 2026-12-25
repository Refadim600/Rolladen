package de.refadim.rollladen

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.time.LocalTime

/**
 * Vordergrund-Dienst für den Bewegungsmelder: hält die Verbindung zum BLU-Gateway auch bei dunklem
 * Display aufrecht (sonst hält Android die App an) und schaltet bei Bewegung das Display ein.
 */
class MotionService : Service() {
    companion object {
        private const val CHANNEL = "motion_service"
        private const val NOTIFICATION_ID = 78

        /** Letzte gemeldete Bewegung (für die Anzeige in der App) */
        var lastMotion by mutableStateOf<LocalTime?>(null)
            private set

        /** Startet bzw. beendet den Dienst passend zu den Einstellungen */
        fun apply(context: Context, s: DisplaySettings) {
            val intent = Intent(context, MotionService::class.java)
            if (s.motionEnabled && s.motionHost.isNotBlank()) {
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (e: Exception) {
                    // Start aus dem Hintergrund nicht erlaubt – beim nächsten App-Start erneut
                }
            } else {
                context.stopService(intent)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var listener: MotionListener? = null
    private var holdMs = 60_000L
    private var pollJob: Job? = null
    private var cpuLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var reachable: Boolean? = null

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Bei dunklem Display darf weder die CPU schlafen noch das WLAN in den Stromsparmodus gehen,
     * sonst kommen Bewegungsmeldungen verspätet oder gar nicht an. Das Tablet hängt am Netzteil.
     */
    @Suppress("DEPRECATION")
    private fun holdLocks() {
        if (cpuLock == null) {
            cpuLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rollladen:motion").apply {
                    setReferenceCounted(false)
                    acquire()
                }
        }
        if (wifiLock == null) {
            wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "rollladen:motion").apply {
                    setReferenceCounted(false)
                    acquire()
                }
        }
    }

    /**
     * Zusätzlich zur Live-Verbindung alle 2 s den Bewegungswert abfragen. Das fängt verlorene
     * Meldungen ab und hält das Display an, solange der Sensor „Bewegung“ meldet – auch wenn er
     * durchgehend „ja“ meldet und deshalb keine neue Änderung schickt.
     */
    private fun startPolling(host: String, sensorId: Int) {
        pollJob?.cancel()
        pollJob = scope.launch {
            val client = ShellyClient(host.trim(), "")
            while (isActive) {
                try {
                    val st = client.call("BTHomeSensor.GetStatus", JSONObject().put("id", sensorId)) as? JSONObject
                    if (reachable == false) ScreenWaker.note("Bewegungsmelder wieder erreichbar")
                    reachable = true
                    if (st != null && st.optBoolean("value", false)) onMotion()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (reachable != false) ScreenWaker.note("Bewegungsmelder-Gateway nicht erreichbar: ${e.message ?: ""}")
                    reachable = false
                }
                delay(2_000)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, notification())
        val s = DisplayAlarm.storedSettings(this)
        if (s == null || !s.motionEnabled || s.motionHost.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        holdMs = s.motionOnSeconds * 1000L
        holdLocks()
        val l = listener ?: MotionListener(scope) { onMotion() }.also { listener = it }
        l.update(s.motionHost, s.motionSensorId, true)
        startPolling(s.motionHost, s.motionSensorId)
        return START_STICKY
    }

    private fun onMotion() {
        lastMotion = LocalTime.now()
        if (!ScreenWaker.isScreenOn(this)) ScreenWaker.note("Bewegung erkannt")
        ScreenWaker.wake(this, holdMs)
        // Nachts nach Ablauf der Nachlaufzeit wieder ausschalten, sofern niemand das Display bedient
        val token = ++motionToken
        handler.postDelayed({
            if (token != motionToken) return@postDelayed
            val s = DisplayAlarm.storedSettings(this) ?: return@postDelayed
            val idleFor = SystemClock.elapsedRealtime() - ScreenWaker.lastUserActivity
            if (DisplaySchedule.isOff(s) && idleFor >= holdMs) DisplayAdmin.screenOff(this)
        }, holdMs + 1_000)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var motionToken = 0

    private fun notification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Bewegungsmelder", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Hält die Verbindung zum Bewegungsmelder"
                    setShowBadge(false)
                }
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Bewegungsmelder aktiv")
            .setContentText("Das Display schaltet sich bei Bewegung ein.")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    override fun onDestroy() {
        listener?.stop()
        pollJob?.cancel()
        scope.cancel()
        runCatching { cpuLock?.release() }
        runCatching { wifiLock?.release() }
        super.onDestroy()
    }
}

/**
 * Hört per WebSocket auf den Shelly, an dem der BLU Motion als BTHome-Gerät angelernt ist,
 * und meldet Bewegung (bthomesensor:<id> = true).
 */
class MotionListener(private val scope: CoroutineScope, private val onMotion: () -> Unit) {
    private var job: Job? = null
    private val src = "rl-motion-" + (1000..9999).random()

    fun update(host: String, sensorId: Int, enabled: Boolean) {
        job?.cancel()
        job = null
        if (!enabled || host.isBlank()) return
        job = scope.launch { loop(host.trim(), "bthomesensor:$sensorId") }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun loop(host: String, key: String) {
        while (currentCoroutineContext().isActive) {
            val closed = CompletableDeferred<Unit>()
            // Während der Eingabe kann die Adresse unvollständig sein (z. B. „192.168.178.“ oder „…:“):
            // dann nicht verbinden statt abzustürzen
            val request = try {
                Request.Builder().url("ws://$host/rpc").build()
            } catch (e: IllegalArgumentException) {
                return
            }
            val ws = Net.ws.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send(JSONObject().put("id", 1).put("src", src).put("method", "Shelly.GetDeviceInfo").toString())
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (isMotion(text, key)) scope.launch { onMotion() }
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        closed.complete(Unit)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        closed.complete(Unit)
                    }
                },
            )
            try {
                closed.await()
            } finally {
                ws.cancel()
            }
            delay(10_000)
        }
    }

    private fun isMotion(text: String, key: String): Boolean = try {
        val j = JSONObject(text)
        val params = j.optJSONObject("params")
        val st = params?.optJSONObject(key)
        j.optString("method") == "NotifyStatus" && st != null && st.has("value") && st.optBoolean("value", false)
    } catch (e: Exception) {
        false
    }
}
