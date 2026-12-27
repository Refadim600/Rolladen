package de.refadim.rollladen

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.ZoneId
import java.util.UUID

/** Gemeinsames JSON-Format für alle gespeicherten Daten */
val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Ein Shelly mit IP-Adresse und optionalem Passwort (Benutzer ist immer „admin“) */
interface ShellyDevice {
    val host: String
    val password: String
}

val ShellyDevice.hasHost: Boolean get() = host.isNotBlank()

fun ShellyDevice.client() = ShellyClient(host.trim(), password)

/** Ein Rollladen = ein Shelly 2PM Gen3 (oder Gen4) im Cover-Modus. */
@Serializable
data class Shutter(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** IP-Adresse oder Hostname, z. B. 192.168.178.41 */
    override val host: String = "",
    override val password: String = "",
    /** Cover-Instanz; beim 2PM im Cover-Modus immer 0 */
    val coverId: Int = 0,
) : ShellyDevice

@Serializable
enum class TriggerKind(val label: String) {
    TIME("Uhrzeit"), SUNRISE("Sonnenaufgang"), SUNSET("Sonnenuntergang")
}

@Serializable
enum class ShutterAction(val label: String) {
    OPEN("Öffnen"), CLOSE("Schließen"), POSITION("Position")
}

/** Wochentage: 1 = Montag … 7 = Sonntag (wie java.time.DayOfWeek.value) */
object Days {
    val SHORT = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
    val SHELLY = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
    val ALL = (1..7).toSet()
    val WORK = (1..5).toSet()
    val WEEKEND = setOf(6, 7)

    fun text(days: Set<Int>): String = when (days) {
        ALL -> "Täglich"
        WORK -> "Mo–Fr"
        WEEKEND -> "Sa, So"
        emptySet<Int>() -> "Kein Tag gewählt"
        else -> days.sorted().joinToString(", ") { SHORT[it - 1] }
    }
}

/** Ein Zeitpunkt: feste Uhrzeit oder Sonnenauf-/-untergang mit Versatz. */
@Serializable
data class TimePoint(
    val trigger: TriggerKind = TriggerKind.TIME,
    val hour: Int = 7,
    val minute: Int = 0,
    /** Versatz zu Sonnenauf-/-untergang in Minuten, negativ = vorher */
    val offsetMinutes: Int = 0,
) {
    val text: String
        get() = when (trigger) {
            TriggerKind.TIME -> "%02d:%02d Uhr".format(hour, minute)
            else -> if (offsetMinutes == 0) trigger.label
            else "${trigger.label} ${if (offsetMinutes > 0) "+" else "−"}${durationText(kotlin.math.abs(offsetMinutes))}"
        }
}

@Serializable
data class ScheduleRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Neue Regel",
    val enabled: Boolean = true,
    val action: ShutterAction = ShutterAction.CLOSE,
    /** Zielposition in % (0 = geschlossen, 100 = offen) */
    val position: Int = 50,
    val trigger: TriggerKind = TriggerKind.TIME,
    val hour: Int = 20,
    val minute: Int = 0,
    /** Versatz zu Sonnenauf-/-untergang in Minuten, negativ = vorher */
    val offsetMinutes: Int = 0,
    val weekdays: Set<Int> = Days.ALL,
    val shutterIds: Set<String> = emptySet(),
)

val ScheduleRule.timePoint: TimePoint get() = TimePoint(trigger, hour, minute, offsetMinutes)

fun durationText(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h $m min"
    }
}

val ScheduleRule.weekdaysText: String get() = Days.text(weekdays)

val ScheduleRule.triggerText: String get() = timePoint.text

val ScheduleRule.actionText: String
    get() = if (action == ShutterAction.POSITION) "Auf $position % fahren" else action.label

// ---------- Taster-Module (Shelly Plus i4 DC) ----------

@Serializable
enum class ButtonDir(val label: String) { UP("Auf"), DOWN("Ab") }

/**
 * Belegung eines Eingangs: entweder Rollladen + Richtung (shutterId) oder
 * Schalter mit Zeitbegrenzung (actorId + seconds, z. B. Badlüfter). Beides null → nicht belegt.
 */
@Serializable
data class InputBinding(
    val shutterId: String? = null,
    val dir: ButtonDir = ButtonDir.UP,
    val actorId: String? = null,
    val seconds: Int = 30,
) {
    val assigned: Boolean get() = shutterId != null || actorId != null
}

@Serializable
data class InputModule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    override val host: String = "",
    override val password: String = "",
    val inputs: List<InputBinding> = List(4) { InputBinding() },
) : ShellyDevice

/** 30 → „30 s“, 120 → „2 min“, 150 → „2 min 30 s“ */
fun durationLabel(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return when {
        m == 0 -> "$s s"
        s == 0 -> "$m min"
        else -> "$m min $s s"
    }
}

// ---------- Schalter (Shelly 1PM Mini Gen3 oder 2PM Gen3 im Schaltermodus) ----------

@Serializable
data class SwitchActor(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    override val host: String = "",
    override val password: String = "",
    /** Switch-Instanz: 0 = 1PM Mini bzw. Kanal 1 des 2PM, 1 = Kanal 2 des 2PM */
    val switchId: Int = 0,
) : ShellyDevice

/** Schaltregel: einschalten zum Start, optional ausschalten zum Ende, an gewählten Wochentagen. */
@Serializable
data class SwitchRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Neue Schaltregel",
    val enabled: Boolean = true,
    val start: TimePoint = TimePoint(TriggerKind.SUNSET),
    val hasEnd: Boolean = true,
    val end: TimePoint = TimePoint(TriggerKind.TIME, 23, 0),
    val weekdays: Set<Int> = Days.ALL,
    val actorIds: Set<String> = emptySet(),
)

// ---------- Einstellungen ----------

@Serializable
data class AppSettings(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val timeZone: String = ZoneId.systemDefault().id,
    /** Standort & Zeitzone beim Übertragen auf die Shellys schreiben */
    val pushLocation: Boolean = true,
) {
    val hasLocation: Boolean get() = latitude != 0.0 || longitude != 0.0
    val zone: ZoneId get() = runCatching { ZoneId.of(timeZone) }.getOrDefault(ZoneId.systemDefault())
}

/** Ein Shelly BLU H&T: Gateway (einer der Schalter) und Bluetooth-Adresse; IDs nur als Rückfall */
@Serializable
data class BluSensor(
    val gatewayActorId: String? = null,
    val addr: String = "",
    val name: String = "",
    val tempId: Int? = null,
    val humId: Int? = null,
    val battId: Int? = null,
) {
    val configured: Boolean get() = gatewayActorId != null && tempId != null
}

/** Innen- und Außenfühler (Shelly BLU H&T) */
@Serializable
data class SensorSettings(
    val indoor: BluSensor = BluSensor(),
    val outdoor: BluSensor = BluSensor(),
) {
    val any: Boolean get() = indoor.configured || outdoor.configured
}

@Serializable
data class DisplaySettings(
    val screensaverEnabled: Boolean = true,
    /** Per Ordnerauswahl freigegebener Ordner (content://-URI) */
    val folderUri: String = "",
    /** Ausgewählte Bilder (content://-URIs) in Anzeigereihenfolge */
    val images: List<String> = emptyList(),
    val intervalSeconds: Int = 20,
    /** Nach so vielen Sekunden ohne Bedienung zurück zum Ruhebildschirm; 0 = nie */
    val idleTimeoutSeconds: Int = 120,
    val keepScreenOn: Boolean = true,
    /** Dunkle Darstellung aller Seiten (die Wetterkarte selbst bleibt hell) */
    val darkMode: Boolean = false,
    val mapZoom: Int = 8,
    /** Ebene des DWD-WMS (maps.dwd.de) */
    val radarLayer: String = "dwd:Niederschlagsradar",
    val radarSource: RadarSource = RadarSource.DWD,
    /** Bewölkung (Meteosat-Infrarot von EUMETSAT) einblenden */
    val showClouds: Boolean = false,
    val cloudLayer: String = "msg_fes:ir108",
    val baseMap: BaseMap = BaseMap.DARK,
    /** Notizseite im Ruhebildschirm */
    val notesEnabled: Boolean = true,
    /** Notizen nach so vielen Tagen löschen; 0 = nie */
    val notesKeepDays: Int = 7,
    /** Verstärkung der Sprachaufnahme in Prozent (50…400) */
    val micGainPercent: Int = 100,
    // Display-Zeitplan (Minuten seit Mitternacht)
    val nightEnabled: Boolean = false,
    val offWeekday: Int = 23 * 60,
    val onWeekday: Int = 6 * 60,
    val weekendSeparate: Boolean = false,
    val offWeekend: Int = 23 * 60 + 30,
    val onWeekend: Int = 8 * 60,
    // Bewegungsmelder (Shelly BLU Motion über einen Shelly als BLU-Gateway)
    val motionEnabled: Boolean = false,
    val motionHost: String = "",
    val motionSensorId: Int = 200,
    /** So lange bleibt das Display nach der letzten Bewegung an */
    val motionOnSeconds: Int = 60,
)

// ---------- Notizen ----------

@Serializable
enum class NoteType { INK, TEXT, VOICE }

@Serializable
data class Note(
    val id: String = UUID.randomUUID().toString(),
    val createdAt: Long = System.currentTimeMillis(),
    val type: NoteType,
    /** Textnotiz: Inhalt und Farbe (ARGB); Handschrift: Bild liegt als <id>.png im Notizordner */
    val text: String = "",
    val color: Int = 0xFF111111.toInt(),
    /** Sprachnachricht: Ton liegt als <id>.wav im Notizordner, text = erkannter Text */
    val durationMs: Long = 0,
    val heard: Boolean = true,
    val transcribing: Boolean = false,
    val info: String = "",
)

@Serializable
data class NoteStore(val notes: List<Note> = emptyList())

// ---------- Kameras (Reolink CX820, RTSP) ----------

/** Reolink-RTSP-Streams: sub = niedrig, ext = mittel, main = 4K */
@Serializable
enum class StreamQuality(val label: String, val path: String) {
    SUB("Niedrig", "Preview_01_sub"),
    EXT("Mittel", "Preview_01_ext"),
    MAIN("Hoch (4K)", "Preview_01_main"),
}

@Serializable
data class CameraConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String = "",
    val user: String = "admin",
    val password: String = "",
    val quality: StreamQuality = StreamQuality.EXT,
    /** Eigener RTSP-Pfad statt des Reolink-Standards, z. B. h264Preview_01_main */
    val customPath: String = "",
    /** Im Ruhebildschirm als eigene Seite zeigen */
    val enabled: Boolean = true,
) {
    val hasHost: Boolean get() = host.isNotBlank()

    fun rtspUrl(): String {
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        val path = customPath.trim().trimStart('/').ifEmpty { quality.path }
        val auth = if (user.isBlank()) "" else enc(user) + (if (password.isEmpty()) "" else ":" + enc(password)) + "@"
        val h = host.trim()
        val hostPort = if (h.contains(":")) h else "$h:554"
        return "rtsp://$auth$hostPort/$path"
    }
}

@Serializable
data class Snapshot(
    val shutters: List<Shutter>,
    val rules: List<ScheduleRule>,
    val settings: AppSettings,
    val needsSync: Boolean,
    val inputModules: List<InputModule> = emptyList(),
    val actors: List<SwitchActor> = emptyList(),
    val switchRules: List<SwitchRule> = emptyList(),
    val sensors: SensorSettings = SensorSettings(),
    val display: DisplaySettings = DisplaySettings(),
    val needsSwitchSync: Boolean = false,
    val cameras: List<CameraConfig> = emptyList(),
    val ventilation: VentSettings = VentSettings(),
    /** Datenstand: 1 = nur Rollläden, 2 = mit Tastern/Schaltern/Display, 3 = mit Kameras */
    val version: Int = 1,
)
