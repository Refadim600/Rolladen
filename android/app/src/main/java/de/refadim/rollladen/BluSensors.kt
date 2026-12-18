package de.refadim.rollladen

import org.json.JSONObject

/**
 * Shelly BLU H&T (auch „ZB“ im Bluetooth-Modus), angelernt an einem Shelly 1PM Mini Gen3 als BLU-Gateway.
 * Der Gateway-Shelly legt je Fühler ein bthomedevice und je Messgröße ein bthomesensor an
 * (Temperatur, Luftfeuchte, Batterie). Die App liest die Werte per Shelly.GetStatus.
 */
object BluSensors {
    // BTHome-Objekt-IDs
    private val TEMP_IDS = setOf(0x02, 0x45)
    private val HUM_IDS = setOf(0x03, 0x2E)
    private const val BATT_ID = 0x01

    /** Batteriestand, ab dem gewarnt wird (%) */
    const val LOW_BATTERY = 20

    /** Ein am Gateway angelernter BLU-Fühler */
    data class Device(
        val addr: String,
        val name: String,
        val tempId: Int?,
        val humId: Int?,
        val battId: Int?,
        val temp: Double?,
        val hum: Double?,
        val batt: Int?,
    )

    /** Ergebnis der Suche plus kurzer Befund für die Anzeige */
    data class Found(val devices: List<Device>, val info: String)

    /** Alle BLU-Fühler mit Temperatur am Gateway, nach Bluetooth-Adresse zusammengefasst */
    suspend fun discover(gateway: SwitchActor): Found {
        val comps = gateway.client().bthomeComponents()
        val names = mutableMapOf<String, String>()
        val bySensor = mutableMapOf<String, MutableMap<String, Int>>() // addr → (Art → ID)
        val values = mutableMapOf<Int, Double?>()
        var devCount = 0
        var sensorCount = 0
        for ((key, pair) in comps) {
            val (cfg, st) = pair
            val addr = cfg.optString("addr").lowercase()
            when {
                key.startsWith("bthomedevice:") -> {
                    devCount++
                    if (addr.isNotEmpty()) cfg.optString("name").takeIf { it.isNotBlank() && it != "null" }?.let { names[addr] = it }
                }
                key.startsWith("bthomesensor:") -> {
                    sensorCount++
                    val id = key.substringAfter(':').toIntOrNull() ?: continue
                    values[id] = if (st.has("value") && !st.isNull("value")) st.optDouble("value").takeIf { !it.isNaN() } else null
                    if (addr.isEmpty()) continue
                    val kind = when (cfg.optInt("obj_id", -1)) {
                        in TEMP_IDS -> "t"
                        in HUM_IDS -> "h"
                        BATT_ID -> "b"
                        else -> null
                    } ?: continue
                    bySensor.getOrPut(addr) { mutableMapOf() }.putIfAbsent(kind, id)
                }
            }
        }
        val devices = bySensor.filter { it.value.containsKey("t") }.map { (addr, ids) ->
            Device(
                addr = addr,
                name = names[addr] ?: "BLU-Fühler",
                tempId = ids["t"], humId = ids["h"], battId = ids["b"],
                temp = ids["t"]?.let { values[it] }, hum = ids["h"]?.let { values[it] },
                batt = ids["b"]?.let { values[it] }?.toInt(),
            )
        }.sortedBy { it.name }
        return Found(devices, "Gateway meldet $devCount BLU-Geräte und $sensorCount Messwerte, davon ${devices.size} mit Temperatur.")
    }

    /**
     * Aktuelle Messwerte eines zugeordneten Fühlers. Die Messwerte werden über die Bluetooth-Adresse
     * gesucht, nicht über die IDs: Diese verschieben sich, wenn am Gateway Geräte hinzukommen oder
     * in anderer Reihenfolge angelernt werden.
     */
    suspend fun read(gateway: SwitchActor, s: BluSensor): SensorReading {
        val comps = gateway.client().bthomeComponents()
        var t: JSONObject? = null
        var h: JSONObject? = null
        var b: JSONObject? = null
        val addr = s.addr.lowercase()
        if (addr.isNotEmpty()) {
            for ((key, pair) in comps) {
                if (!key.startsWith("bthomesensor:")) continue
                val (cfg, st) = pair
                if (cfg.optString("addr").lowercase() != addr) continue
                when (cfg.optInt("obj_id", -1)) {
                    in TEMP_IDS -> if (t == null) t = st
                    in HUM_IDS -> if (h == null) h = st
                    BATT_ID -> if (b == null) b = st
                }
            }
        } else {
            t = s.tempId?.let { comps["bthomesensor:$it"]?.second }
            h = s.humId?.let { comps["bthomesensor:$it"]?.second }
            b = s.battId?.let { comps["bthomesensor:$it"]?.second }
        }
        if (t == null) return SensorReading(error = "Fühler am Gateway nicht gefunden – bitte „Fühler suchen“")
        return SensorReading(
            temp = num(t),
            hum = num(h),
            batt = num(b)?.toInt(),
            updatedEpoch = t.optLong("last_updated_ts", 0L).takeIf { it > 0 },
        )
    }

    /** Messwerte des Bewegungsmelders (BLU Motion) */
    data class MotionValues(
        val motion: Boolean?,
        val lux: Double?,
        val batt: Int?,
        val updatedEpoch: Long?,
        /** Alle Werte dieses Sensors am Gateway (ID, Objekt-ID, Wert) – zur Kontrolle */
        val raw: String = "",
    )

    /**
     * Liest alle Werte des BLU Motion, zu dem der Bewegungs-Messwert sensorId gehört
     * (gleiche Bluetooth-Adresse): Bewegung 0x21, Helligkeit 0x05, Batterie 0x01.
     */
    suspend fun readMotion(host: String, sensorId: Int): MotionValues? {
        val comps = ShellyClient(host.trim(), "").bthomeComponents()
        val own = comps["bthomesensor:$sensorId"] ?: return null
        val addr = own.first.optString("addr").lowercase()
        var lux: JSONObject? = null
        var batt: JSONObject? = null
        var other: JSONObject? = null
        val raw = mutableListOf<String>()
        if (addr.isNotEmpty()) {
            for ((key, pair) in comps) {
                if (!key.startsWith("bthomesensor:") || pair.first.optString("addr").lowercase() != addr) continue
                val obj = pair.first.optInt("obj_id", -1)
                raw += "${key.substringAfter(':')}: 0x%02X=%s".format(obj, pair.second.opt("value")?.toString() ?: "–")
                when (obj) {
                    0x05, 0x4B -> if (lux == null) lux = pair.second
                    BATT_ID -> if (batt == null) batt = pair.second
                    0x21, 0x3A, 0x00 -> {}
                    else -> if (other == null) other = pair.second
                }
            }
        }
        // Falls die Helligkeit mit anderer Objekt-ID gemeldet wird: den verbleibenden Wert nehmen
        if (lux == null) lux = other
        val st = own.second
        val motion = if (st.has("value") && !st.isNull("value")) st.optBoolean("value", false) else null
        return MotionValues(
            motion, num(lux), num(batt)?.toInt(), st.optLong("last_updated_ts", 0L).takeIf { it > 0 }, raw.joinToString("  ·  "),
        )
    }

    private fun num(o: JSONObject?): Double? =
        if (o != null && o.has("value") && !o.isNull("value")) o.optDouble("value").takeIf { !it.isNaN() } else null

    private fun value(st: JSONObject, id: Int?): Double? {
        val o = id?.let { st.optJSONObject("bthomesensor:$it") } ?: return null
        return if (o.has("value") && !o.isNull("value")) o.optDouble("value").takeIf { !it.isNaN() } else null
    }
}

/** Messwerte eines Fühlers; error = Gateway nicht erreichbar o. Ä. */
data class SensorReading(
    val temp: Double? = null,
    val hum: Double? = null,
    val batt: Int? = null,
    /** Zeitpunkt der letzten Messung (Unixzeit, s) */
    val updatedEpoch: Long? = null,
    val error: String? = null,
) {
    val lowBattery: Boolean get() = batt != null && batt <= BluSensors.LOW_BATTERY

    /** Keine neue Messung seit über 30 Minuten */
    val stale: Boolean
        get() = updatedEpoch != null && System.currentTimeMillis() / 1000 - updatedEpoch > 30 * 60
}
