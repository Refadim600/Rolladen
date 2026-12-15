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

    /** Alle BLU-Fühler mit Temperatur am Gateway, nach Bluetooth-Adresse zusammengefasst */
    suspend fun discover(gateway: SwitchActor): List<Device> {
        val client = gateway.client()
        val cfg = client.call("Shelly.GetConfig") as? JSONObject ?: JSONObject()
        val st = client.fullStatus()

        val names = mutableMapOf<String, String>()
        val bySensor = mutableMapOf<String, MutableMap<String, Int>>() // addr → (Art → ID)
        for (key in cfg.keys().asSequence().toList()) {
            val o = cfg.optJSONObject(key) ?: continue
            val addr = o.optString("addr").lowercase()
            if (addr.isEmpty()) continue
            when {
                key.startsWith("bthomedevice:") ->
                    o.optString("name").takeIf { it.isNotBlank() && it != "null" }?.let { names[addr] = it }
                key.startsWith("bthomesensor:") -> {
                    val id = key.substringAfter(':').toIntOrNull() ?: continue
                    val kind = when (o.optInt("obj_id", -1)) {
                        in TEMP_IDS -> "t"
                        in HUM_IDS -> "h"
                        BATT_ID -> "b"
                        else -> null
                    } ?: continue
                    bySensor.getOrPut(addr) { mutableMapOf() }.putIfAbsent(kind, id)
                }
            }
        }
        return bySensor.filter { it.value.containsKey("t") }.map { (addr, ids) ->
            Device(
                addr = addr,
                name = names[addr] ?: "BLU-Fühler",
                tempId = ids["t"], humId = ids["h"], battId = ids["b"],
                temp = value(st, ids["t"]), hum = value(st, ids["h"]), batt = value(st, ids["b"])?.toInt(),
            )
        }.sortedBy { it.name }
    }

    /** Aktuelle Messwerte eines zugeordneten Fühlers */
    suspend fun read(gateway: SwitchActor, s: BluSensor): SensorReading {
        val st = gateway.client().fullStatus()
        val ts = s.tempId?.let { st.optJSONObject("bthomesensor:$it") }?.optLong("last_updated_ts", 0L) ?: 0L
        return SensorReading(
            temp = value(st, s.tempId),
            hum = value(st, s.humId),
            batt = value(st, s.battId)?.toInt(),
            updatedEpoch = ts.takeIf { it > 0 },
        )
    }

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
