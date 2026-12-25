package de.refadim.rollladen

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.mutableStateListOf
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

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

    /** Stellt einen Wecker (exakt, wenn erlaubt); true = exakt */
    private fun setAlarm(am: AlarmManager, at: Long, pi: PendingIntent): Boolean {
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        return exact
    }

    /** Test-Wecker in delayMs */
    fun scheduleTest(context: Context, delayMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context, 4712, Intent(context, DisplayAlarmReceiver::class.java).putExtra(EXTRA_TEST, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exact = setAlarm(am, System.currentTimeMillis() + delayMs, pi)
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
        setAlarm(am, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi)
    }

    /** Liest die Display-Einstellungen direkt aus der gespeicherten Datei (für den Wecker ohne laufende App) */
    fun storedSettings(context: Context): DisplaySettings? = runCatching {
        AppJson.decodeFromString(Snapshot.serializer(), File(context.filesDir, "rollladen.json").readText()).display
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
