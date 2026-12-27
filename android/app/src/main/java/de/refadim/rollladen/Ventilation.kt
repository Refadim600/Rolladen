package de.refadim.rollladen

import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlin.math.roundToInt

// ---------- Lüftung (eigene Boards „Lüftersteuerung“, je Paar Gerät A und B) ----------

/** Programme der Lüftersteuerung; key wie in der Schnittstelle, code wie im Zeitplan */
@Serializable
enum class VentProgram(val label: String, val key: String, val code: Int) {
    WRG("Winter (WRG)", "wrg", 1), SUMMER("Sommer", "sommer", 2), BOOST("Stoßlüften", "stoss", 3), AUTO("Automatik", "auto", 4)
}

/** Ausnahme eines Paares innerhalb der Automatik */
enum class VentException(val label: String, val key: String) {
    NONE("Nach Fühlern", "keine"), WINTER("Immer Winter", "winter"), SUMMER("Immer Sommer", "sommer")
}

@Serializable
enum class VentPower(val label: String, val code: Int) { ON("Ein", 1), OFF("Aus", 0), KEEP("Unverändert", 2) }

@Serializable
data class VentPair(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** IP-Adressen von Gerät A und B */
    val hostA: String = "",
    val hostB: String = "",
    /** Passwort der Weboberfläche (Benutzer „admin“), für beide Geräte gleich */
    val password: String = "",
) {
    val hosts: List<String> get() = listOf(hostA, hostB).map { it.trim() }.filter { it.isNotEmpty() }
}

@Serializable
data class VentRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Neue Lüftungsregel",
    val enabled: Boolean = true,
    val time: TimePoint = TimePoint(TriggerKind.TIME, 22, 0),
    val weekdays: Set<Int> = Days.ALL,
    val power: VentPower = VentPower.ON,
    /** 0 = unverändert */
    val level: Int = 1,
    /** null = unverändert */
    val program: VentProgram? = null,
    val pairIds: Set<String> = emptySet(),
)

val VentRule.actionText: String
    get() = if (power == VentPower.OFF) "Aus" else listOfNotNull(
        "Ein".takeIf { power == VentPower.ON },
        "Stufe $level".takeIf { level > 0 },
        program?.label,
    ).joinToString(" · ").ifEmpty { "Keine Änderung gewählt" }

/** Druckwächter-Kontakt an einem Shelly-Eingang: geschlossen = Freigabe */
@Serializable
data class PressureGuard(
    val enabled: Boolean = false,
    val host: String = "",
    /** 0 = Eingang 1 */
    val input: Int = 0,
    /** Wartezeit bis zum Wiedereinschalten */
    val minutes: Int = 10,
)

@Serializable
data class VentSettings(
    val pairs: List<VentPair> = (1..4).map { VentPair(name = "Paar $it") },
    val rules: List<VentRule> = emptyList(),
    val guard: PressureGuard = PressureGuard(),
    val needsSync: Boolean = false,
)

/** Zustand eines Geräts aus /rpc/Fan.GetStatus */
data class FanStatus(
    val pairNo: Int, val role: String, val on: Boolean, val program: VentProgram?, val level: Int,
    val exception: VentException, val swapSummer: Boolean, val boostRest: Int,
    val running: Boolean, val supply: Boolean, val runLevel: Int, val summerMode: Boolean,
    val partner: Boolean, val solo: Boolean, val fault: String, val version: String,
    val sensorsValid: Boolean, val indoor: Double, val outdoor: Double, val humIndoor: Int, val humOutdoor: Int,
    val sensorHint: String,
    val guardActive: Boolean, val guardAnswer: Boolean, val guardOpen: Boolean, val guardRest: Int,
) {
    companion object {
        fun parse(j: JSONObject): FanStatus {
            val l = j.optJSONObject("luefter") ?: JSONObject()
            val a = j.optJSONObject("automatik") ?: JSONObject()
            val w = j.optJSONObject("waechter") ?: JSONObject()
            return FanStatus(
                pairNo = j.optInt("paar"), role = j.optString("rolle"), on = j.optBoolean("ein"),
                program = VentProgram.entries.find { it.key == j.optString("programm") }, level = j.optInt("stufe"),
                exception = VentException.entries.find { it.key == j.optString("ausnahme") } ?: VentException.NONE,
                swapSummer = j.optBoolean("sommerTausch"), boostRest = j.optInt("stossRest"),
                running = l.optBoolean("laeuft"), supply = l.optString("richtung") == "zuluft", runLevel = l.optInt("stufe"),
                summerMode = j.optString("betrieb") == "sommer", partner = j.optBoolean("partner"), solo = j.optBoolean("solo"),
                fault = j.optString("stoerung"), version = j.optString("version"),
                sensorsValid = a.optBoolean("gueltig"), indoor = a.optDouble("innen", 0.0), outdoor = a.optDouble("aussen", 0.0),
                humIndoor = a.optInt("feuchteInnen"), humOutdoor = a.optInt("feuchteAussen"), sensorHint = a.optString("hinweis"),
                guardActive = w.optBoolean("aktiv"), guardAnswer = w.optBoolean("antwort"),
                guardOpen = w.optBoolean("offen"), guardRest = w.optInt("rest"),
            )
        }
    }

    val directionText: String get() = if (!running) "steht" else (if (supply) "Zuluft" else "Abluft") + " · Stufe $runLevel"

    val faultText: String?
        get() = when (fault) {
            "" -> null
            "partner" -> "Partnergerät fehlt oder ist gestört"
            "wlan" -> "Kein WLAN"
            "luefter" -> "Lüfter blockiert oder ohne Strom"
            "doppelt" -> "Paarnummer und Rolle doppelt vergeben"
            "unterdruck" -> "Unterdruck-Abschaltung"
            else -> "Störung: $fault"
        }
}

/** HTTP-Schnittstelle eines Lüfter-Boards (Anmeldung: HTTP Basic, Benutzer „admin“) */
class FanClient(private val host: String, private val password: String) {
    /** Gerät antwortet nicht – im Unterschied zu einer abgelehnten Anfrage */
    class Unreachable(message: String) : Exception(message)

    suspend fun status() = FanStatus.parse(request("/rpc/Fan.GetStatus"))
    suspend fun set(vararg p: Pair<String, String>) = FanStatus.parse(request("/rpc/Fan.Set", p.toMap()))
    suspend fun config() = request("/rpc/Sys.GetConfig")
    suspend fun setConfig(p: Map<String, String>) = request("/rpc/Sys.SetConfig", p)
    suspend fun setPlan(plan: String, lat: Double, lon: Double) = request(
        "/rpc/Plan.Set",
        mapOf("plan" to plan, "lat" to (lat * 10000).roundToInt().toString(), "lon" to (lon * 10000).roundToInt().toString()),
    )

    private suspend fun request(path: String, form: Map<String, String>? = null): JSONObject = withContext(Dispatchers.IO) {
        val conn = try {
            URL("http://$host$path").openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw ShellyException("Ungültige Adresse: $host")
        }
        val (code, text) = try {
            conn.connectTimeout = 3000
            conn.readTimeout = 5000
            if (password.isNotEmpty()) {
                conn.setRequestProperty("Authorization", "Basic " + Base64.encodeToString("admin:$password".toByteArray(), Base64.NO_WRAP))
            }
            if (form != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                val body = form.entries.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val c = conn.responseCode
            c to ((if (c >= 400) conn.errorStream else conn.inputStream)?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: IOException) {
            throw Unreachable("Nicht erreichbar ($host)")
        } finally {
            conn.disconnect()
        }
        if (code == 401) throw ShellyException(if (password.isEmpty()) "Bitte Passwort eintragen ($host)" else "Passwort falsch ($host)")
        val json = try { JSONObject(text) } catch (e: JSONException) { throw ShellyException("Unter $host antwortet keine Lüftersteuerung") }
        if (code !in 200..299) throw ShellyException(json.optString("fehler").ifEmpty { "HTTP-Fehler $code" })
        json
    }
}

/** Zeitplan im Format der Boards: „art,minute,tage,ein,stufe,programm|…“ */
object VentPlan {
    const val MAX = 20

    fun rulesFor(p: VentPair, rules: List<VentRule>) =
        rules.filter { it.enabled && it.weekdays.isNotEmpty() && p.id in it.pairIds }

    fun encode(rules: List<VentRule>): String = rules.joinToString("|") { r ->
        val kind = when (r.time.trigger) { TriggerKind.TIME -> 0; TriggerKind.SUNRISE -> 1; TriggerKind.SUNSET -> 2 }
        val min = if (kind == 0) r.time.hour * 60 + r.time.minute else r.time.offsetMinutes
        val days = r.weekdays.fold(0) { m, d -> m or (1 shl (d - 1)) }
        val off = r.power == VentPower.OFF
        listOf(kind, min, days, r.power.code, if (off) 0 else r.level, if (off) 0 else r.program?.code ?: 0).joinToString(",")
    }
}

/** Zustand eines Paares: Antwort je Gerät (null = keine Adresse oder noch nicht abgefragt) */
data class PairStatus(val a: Result<FanStatus>? = null, val b: Result<FanStatus>? = null) {
    val best: FanStatus? get() = a?.getOrNull() ?: b?.getOrNull()
    val all: List<FanStatus> get() = listOfNotNull(a?.getOrNull(), b?.getOrNull())
}

/** Verwaltung der Lüftung: Einstellungen, Abfrage, Bedienung und Übertragung auf die Boards */
class Ventilation(
    private val scope: CoroutineScope,
    initial: VentSettings,
    private val onSave: (VentSettings) -> Unit,
) {
    var settings by mutableStateOf(initial); private set
    val status = mutableStateMapOf<String, PairStatus>()
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false); private set
    var syncing by mutableStateOf(false); private set
    var syncResults by mutableStateOf<List<SyncResult>?>(null)

    private fun change(sync: Boolean = true, f: (VentSettings) -> VentSettings) {
        settings = f(settings).let { if (sync) it.copy(needsSync = true) else it }
        onSave(settings)
    }

    fun pair(id: String) = settings.pairs.find { it.id == id }
    fun rule(id: String) = settings.rules.find { it.id == id }
    fun updatePair(p: VentPair) = change { s -> s.copy(pairs = s.pairs.map { if (it.id == p.id) p else it }) }
    fun updateGuard(g: PressureGuard) = change { it.copy(guard = g) }
    fun updateRule(r: VentRule) = change { s -> s.copy(rules = s.rules.map { if (it.id == r.id) r else it }) }
    fun deleteRule(id: String) = change { s -> s.copy(rules = s.rules.filterNot { it.id == id }) }
    fun addRule(): VentRule = VentRule(pairIds = settings.pairs.map { it.id }.toSet()).also { r -> change { it.copy(rules = it.rules + r) } }

    // runCatching würde auch den Abbruch einer Coroutine verschlucken
    private suspend fun <T> attempt(f: suspend () -> T): Result<T> = try {
        Result.success(f())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun refresh() = coroutineScope {
        settings.pairs.map { p -> async { refresh(p) } }.awaitAll()
        Unit
    }

    private suspend fun refresh(p: VentPair) = coroutineScope {
        fun ask(h: String) = h.trim().takeIf { it.isNotEmpty() }?.let { async { attempt { FanClient(it, p.password).status() } } }
        val a = ask(p.hostA)
        val b = ask(p.hostB)
        status[p.id] = PairStatus(a?.await(), b?.await())
    }

    /**
     * Ein/Aus geht an beide Geräte, damit „Aus“ auch bei gestörter Verbindung im Paar wirkt.
     * Alles andere geht an ein Gerät, das den Partner selbst abgleicht; antwortet A nicht, an B.
     */
    private suspend fun send(p: VentPair, args: Array<out Pair<String, String>>): String? = coroutineScope {
        val clients = p.hosts.map { FanClient(it, p.password) }
        if (clients.isEmpty()) return@coroutineScope "${p.name}: keine IP-Adresse eingetragen"
        val both = args.all { it.first == "ein" }
        val error = if (both) {
            clients.map { c -> async { attempt { c.set(*args) }.exceptionOrNull() } }.awaitAll().filterNotNull().firstOrNull()
        } else {
            var last: Throwable? = null
            for (c in clients) {
                last = attempt { c.set(*args) }.exceptionOrNull()
                if (last !is FanClient.Unreachable) break
            }
            last
        }
        error?.let { "${p.name}: ${it.message}" }
    }

    fun set(pairs: List<VentPair>, vararg args: Pair<String, String>) {
        scope.launch {
            val targets = pairs.filter { it.hosts.isNotEmpty() }
            if (targets.isEmpty()) {
                message = "Noch keine IP-Adressen eingetragen. Auf ein Paar tippen."
                return@launch
            }
            busy = true
            val errors = targets.map { p -> async { send(p, args) } }.awaitAll().filterNotNull()
            busy = false
            message = errors.joinToString("\n").ifEmpty { null }
            delay(400)
            targets.forEach { p -> launch { refresh(p) } }
        }
    }

    /**
     * Zeitplan auf jedes Board, Hausdaten (Fühler, Druckwächter) an ein Board, das sie verteilt.
     * Danach wird auf jedem Board nachgelesen, ob die Unterdruck-Abschaltung wirklich eingestellt ist.
     */
    fun sync(app: AppSettings, sensors: SensorSettings, actors: List<SwitchActor>) {
        if (syncing) return
        scope.launch {
            syncing = true
            val results = try { runSync(app, sensors, actors) } finally { syncing = false }
            if (results.all { it.error == null }) change(sync = false) { it.copy(needsSync = false) }
            syncResults = results
        }
    }

    internal suspend fun runSync(app: AppSettings, sensors: SensorSettings, actors: List<SwitchActor>): List<SyncResult> = coroutineScope {
        val s = settings
        class Dev(val name: String, val client: FanClient, val rules: List<VentRule>)
        val devices = s.pairs.flatMap { p ->
            listOf("A" to p.hostA, "B" to p.hostB).filter { it.second.isNotBlank() }
                .map { (role, h) -> Dev("${p.name} $role", FanClient(h.trim(), p.password), VentPlan.rulesFor(p, s.rules)) }
        }
        if (devices.isEmpty()) return@coroutineScope listOf(SyncResult("Lüftung", 0, "Noch keine IP-Adressen eingetragen"))
        val missing = s.pairs.filter { it.hosts.isEmpty() && VentPlan.rulesFor(it, s.rules).isNotEmpty() }
            .map { SyncResult(it.name, 0, "Keine IP-Adresse eingetragen") }

        val plans = devices.map { d ->
            async {
                val needSun = d.rules.any { it.time.trigger != TriggerKind.TIME }
                val error = when {
                    d.rules.size > VentPlan.MAX -> "Zu viele Regeln (max. ${VentPlan.MAX} pro Paar)"
                    needSun && !app.hasLocation -> "Für Sonnenauf-/-untergang fehlt der Standort (Einstellungen)"
                    else -> attempt { d.client.setPlan(VentPlan.encode(d.rules), app.latitude, app.longitude) }.exceptionOrNull()?.message
                }
                SyncResult(d.name, d.rules.size, error)
            }
        }.awaitAll()

        val config = houseConfig(s.guard, sensors, actors)
        var houseError: String? = "Kein Gerät erreichbar"
        for (d in devices) {
            val e = attempt { d.client.setConfig(config) }.exceptionOrNull()
            houseError = e?.message
            if (e !is FanClient.Unreachable) break
        }
        if (houseError == null) {
            delay(CHECK_DELAY)  // die Boards gleichen sich im Sekundentakt ab
            val wrong = devices.map { d ->
                async { d.name.takeIf { _ -> attempt { d.client.config() }.getOrNull()?.let { matches(it, s.guard) } != true } }
            }.awaitAll().filterNotNull()
            if (wrong.isNotEmpty()) houseError = "Noch nicht bestätigt von: ${wrong.joinToString()}. Bitte erneut übertragen."
        }
        val note = "Unterdruck-Abschaltung " + (if (s.guard.enabled) "auf allen Geräten aktiv" else "aus") +
            (if ("gateway" in config) ", Fühler übernommen" else ", Fühler unverändert")
        missing + plans + SyncResult("Hauseinstellungen", 0, houseError, note = note)
    }

    companion object {
        var CHECK_DELAY = 3_000L

        fun houseConfig(g: PressureGuard, sensors: SensorSettings, actors: List<SwitchActor>): Map<String, String> = buildMap {
            put("waechterIp", g.host.trim())
            put("waechterEingang", g.input.toString())
            put("waechterMin", g.minutes.toString())
            put("waechter", if (g.enabled) "1" else "0")
            // Fühler nur, wenn beide am selben Gateway hängen: die Boards fragen genau ein Gerät ab
            val gw = actors.find { it.id == sensors.indoor.gatewayActorId }?.host?.trim().orEmpty()
            if (gw.isNotEmpty() && sensors.indoor.gatewayActorId == sensors.outdoor.gatewayActorId &&
                sensors.indoor.addr.isNotBlank() && sensors.outdoor.addr.isNotBlank()
            ) {
                put("gateway", gw)
                put("fuehlerInnen", sensors.indoor.addr.trim().lowercase())
                put("fuehlerAussen", sensors.outdoor.addr.trim().lowercase())
            }
        }

        fun matches(c: JSONObject, g: PressureGuard): Boolean =
            c.optInt("waechter", -1) == (if (g.enabled) 1 else 0) &&
                (!g.enabled || (c.optString("waechterIp") == g.host.trim() && c.optInt("waechterEingang", -1) == g.input &&
                    c.optInt("waechterMin", -1) == g.minutes))
    }
}
