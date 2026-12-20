package de.refadim.rollladen

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.app.Notification
import android.app.Service
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.mutableStateListOf
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import android.os.PowerManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Nachtabschaltung: Zeiten in Minuten seit Mitternacht, getrennt nach Mo–Fr und Sa/So. */
object DisplaySchedule {
    private fun weekend(d: LocalDate) = d.dayOfWeek.value >= 6

    private fun offMin(s: DisplaySettings, d: LocalDate) =
        if (s.weekendSeparate && weekend(d)) s.offWeekend else s.offWeekday

    private fun onMin(s: DisplaySettings, d: LocalDate) =
        if (s.weekendSeparate && weekend(d)) s.onWeekend else s.onWeekday

    private fun at(d: LocalDate, minutes: Int): LocalDateTime = d.atStartOfDay().plusMinutes(minutes.toLong())

    /** Aus-Zeitraum der Nacht, die am Tag d beginnt */
    private fun night(s: DisplaySettings, d: LocalDate): Pair<LocalDateTime, LocalDateTime> {
        val off = at(d, offMin(s, d))
        var on = at(d, onMin(s, d))
        if (!on.isAfter(off)) on = at(d.plusDays(1), onMin(s, d.plusDays(1)))
        return off to on
    }

    fun isOff(s: DisplaySettings, now: LocalDateTime = LocalDateTime.now()): Boolean {
        if (!s.nightEnabled) return false
        val today = now.toLocalDate()
        return listOf(today.minusDays(1), today).any { d ->
            val (off, on) = night(s, d)
            !now.isBefore(off) && now.isBefore(on)
        }
    }

    /** Nächster Einschaltzeitpunkt (für den Wecker) */
    fun nextOn(s: DisplaySettings, now: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
        if (!s.nightEnabled) return null
        val today = now.toLocalDate()
        return (-1..8).map { night(s, today.plusDays(it.toLong())).second }
            .filter { it.isAfter(now) }
            .minOrNull()
    }
}

/**
 * Schaltet den Bildschirm ein und hält ihn holdMs lang an.
 * Hauptweg: WakeActivity direkt starten (braucht „Über anderen Apps einblenden“), sie schaltet den
 * Bildschirm über setTurnScreenOn ein. Zusätzlich der WakeLock-Weg.
 */
object ScreenWaker {
    const val EXTRA_HOLD = "hold"

    private var wakeLock: PowerManager.WakeLock? = null
    private var holdLock: PowerManager.WakeLock? = null

    /** Protokoll der letzten Weckversuche (neueste zuerst), wird in den Einstellungen angezeigt */
    val log = mutableStateListOf<String>()
    private val timeFmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")
    private val main = Handler(Looper.getMainLooper())

    private fun addLog(text: String) {
        main.post {
            log.add(0, java.time.LocalTime.now().format(timeFmt) + "  " + text)
            while (log.size > 12) log.removeAt(log.size - 1)
        }
    }

    @Suppress("DEPRECATION")
    fun wake(context: Context, holdMs: Long) {
        val app = context.applicationContext
        if (isScreenOn(app)) {
            hold(app, holdMs)
            return
        }
        val overlay = overlayAllowed(app)
        addLog("Wecken: Overlay ${if (overlay) "ja" else "nein"}")

        // Weg 1: alter WakeLock (wirkt nur, wenn er neu erworben wird)
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wl = wakeLock ?: pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
            "rollladen:wake",
        ).also {
            it.setReferenceCounted(false)
            wakeLock = it
        }
        if (wl.isHeld) wl.release()
        wl.acquire(holdMs)
        heldUntil = maxOf(heldUntil, android.os.SystemClock.elapsedRealtime() + holdMs)

        // Weg 2: WakeActivity direkt starten (erlaubt, wenn „Über anderen Apps einblenden“ freigegeben ist)
        if (overlay) {
            try {
                app.startActivity(
                    Intent(app, WakeActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
                        .putExtra(EXTRA_HOLD, holdMs)
                )
            } catch (e: Exception) {
                addLog("Direktstart fehlgeschlagen: ${e.javaClass.simpleName}")
            }
        }

        main.postDelayed({
            addLog(if (isScreenOn(app)) "→ Display ist an ✓" else "→ Display blieb aus ✗")
        }, 3_000)
    }

    /** Hält einen bereits eingeschalteten Bildschirm holdMs lang an */
    @Suppress("DEPRECATION")
    fun hold(context: Context, holdMs: Long) {
        heldUntil = maxOf(heldUntil, android.os.SystemClock.elapsedRealtime() + holdMs)
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wl = holdLock ?: pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE, "rollladen:hold",
        ).also {
            it.setReferenceCounted(false)
            holdLock = it
        }
        wl.acquire(holdMs)
    }

    fun activityStarted() = addLog("Weck-Seite gestartet")

    fun note(text: String) = addLog(text)

    /** Bis hierhin (elapsedRealtime) hält ein Wecken das Display bewusst an */
    @Volatile
    var heldUntil: Long = 0L

    /** Zeitpunkt der letzten Bedienung (elapsedRealtime), gesetzt von der App */
    @Volatile
    var lastUserActivity: Long = 0L

    fun isScreenOn(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    fun overlayAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)
}

/** Kurz sichtbare, durchsichtige Activity: schaltet den Bildschirm ein und holt die App nach vorne. */
class WakeActivity : Activity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        ScreenWaker.hold(this, intent.getLongExtra(ScreenWaker.EXTRA_HOLD, 30_000))
        ScreenWaker.activityStarted()
        window.decorView.postDelayed({
            try {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
            } catch (e: Exception) { }
            finish()
        }, 1_000)
    }
}

/** Wecker für das morgendliche Einschalten */
object DisplayAlarm {
    private fun pending(context: Context) = PendingIntent.getBroadcast(
        context, 4711, Intent(context, DisplayAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    const val EXTRA_TEST = "test"

    /** Test-Wecker in delayMs */
    fun scheduleTest(context: Context, delayMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context, 4712, Intent(context, DisplayAlarmReceiver::class.java).putExtra(EXTRA_TEST, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = System.currentTimeMillis() + delayMs
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        ScreenWaker.note("Test geplant (${if (exact) "exakter" else "ungefährer"} Wecker) – jetzt Display ausschalten")
    }

    fun schedule(context: Context, s: DisplaySettings) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(context)
        val next = DisplaySchedule.nextOn(s)
        if (next == null) {
            am.cancel(pi)
            return
        }
        val millis = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
    }

    /** Liest die Display-Einstellungen direkt aus der gespeicherten Datei (für den Wecker ohne laufende App) */
    fun storedSettings(context: Context): DisplaySettings? = runCatching {
        Json { ignoreUnknownKeys = true }
            .decodeFromString(Snapshot.serializer(), File(context.filesDir, "rollladen.json").readText()).display
    }.getOrNull()
}

class DisplayAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getBooleanExtra(DisplayAlarm.EXTRA_TEST, false)) {
            ScreenWaker.wake(context, 15_000)
            return
        }
        ScreenWaker.wake(context, 30_000)
        DisplayAlarm.storedSettings(context)?.let { DisplayAlarm.schedule(context, it) }
    }
}

/**
 * Vordergrund-Dienst für den Bewegungsmelder: hält die Verbindung zum BLU-Gateway auch bei dunklem
 * Display aufrecht (sonst hält Android die App an) und schaltet bei Bewegung das Display ein.
 */
class MotionService : Service() {
    companion object {
        private const val CHANNEL = "motion_service"
        private const val NOTIFICATION_ID = 78

        /** Letzte gemeldete Bewegung (für die Anzeige in der App) */
        var lastMotion by mutableStateOf<java.time.LocalTime?>(null)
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
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null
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
            wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager)
                .createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "rollladen:motion").apply {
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
                    val st = client.call("BTHomeSensor.GetStatus", org.json.JSONObject().put("id", sensorId)) as? org.json.JSONObject
                    if (reachable == false) ScreenWaker.note("Bewegungsmelder wieder erreichbar")
                    reachable = true
                    if (st != null && st.optBoolean("value", false)) onMotion()
                } catch (e: kotlinx.coroutines.CancellationException) {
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
        lastMotion = java.time.LocalTime.now()
        if (!ScreenWaker.isScreenOn(this)) ScreenWaker.note("Bewegung erkannt")
        ScreenWaker.wake(this, holdMs)
        // Nachts nach Ablauf der Nachlaufzeit wieder ausschalten, sofern niemand das Display bedient
        val token = ++motionToken
        handler.postDelayed({
            if (token != motionToken) return@postDelayed
            val s = DisplayAlarm.storedSettings(this) ?: return@postDelayed
            val idleFor = android.os.SystemClock.elapsedRealtime() - ScreenWaker.lastUserActivity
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
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()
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
            val ws = http.newWebSocket(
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

/** Geräteadministrator nur mit „Bildschirm sperren“: Display zur Aus-Zeit sofort ausschalten */
class AdminReceiver : DeviceAdminReceiver()

object DisplayAdmin {
    fun component(context: Context) = ComponentName(context, AdminReceiver::class.java)

    fun isActive(context: Context): Boolean =
        (context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager).isAdminActive(component(context))

    fun requestIntent(context: Context): Intent =
        Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component(context))
            .putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Damit kann die App das Display zur eingestellten Aus-Zeit und nach einer Bewegung sofort ausschalten.",
            )

    /** Schaltet das Display sofort aus; false, wenn die Freigabe fehlt */
    fun screenOff(context: Context): Boolean {
        if (!isActive(context)) {
            ScreenWaker.note("Ausschalten nicht möglich: Geräteadministrator nicht freigegeben")
            return false
        }
        return try {
            (context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager).lockNow()
            ScreenWaker.note("Display ausgeschaltet")
            true
        } catch (e: Exception) {
            ScreenWaker.note("Ausschalten fehlgeschlagen: ${e.javaClass.simpleName} ${e.message ?: ""}")
            false
        }
    }
}
