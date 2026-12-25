@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.refadim.rollladen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Ein Shelly für den Sicherheits-Check (mehrere Einträge mit gleicher IP werden zusammengefasst) */
data class SecTarget(val name: String, val host: String, val password: String, val bleGateway: Boolean) {
    fun client() = ShellyClient(host, password)
}

data class SecState(
    val target: SecTarget,
    val error: String? = null,
    val model: String = "",
    val firmware: String = "",
    val auth: Boolean = false,
    val ap: Boolean? = null,
    val bleEnabled: Boolean? = null,
    val bleRpc: Boolean? = null,
    val cloud: Boolean? = null,
    val update: String? = null,
    val restartNeeded: Boolean = false,
) {
    /** Bluetooth gilt als offen, wenn die Fernsteuerung über Bluetooth aktiv ist (bzw. BT an, ohne Gateway zu sein) */
    val bleOpen: Boolean get() = bleEnabled == true && (bleRpc == true || !target.bleGateway)
}

object SecurityCheck {
    fun targets(vm: AppViewModel): List<SecTarget> {
        val gatewayHosts = buildSet {
            listOf(vm.sensors.indoor, vm.sensors.outdoor).forEach { s ->
                s.gatewayActorId?.let { vm.actor(it) }?.takeIf { it.hasHost }?.let { add(it.host.trim().lowercase()) }
            }
            vm.display.motionHost.trim().takeIf { it.isNotEmpty() }?.let { add(it.lowercase()) }
        }
        val raw = buildList {
            vm.shutters.filter { it.hasHost }.forEach { add(Triple(it.name, it.host.trim(), it.password)) }
            vm.inputModules.filter { it.hasHost }.forEach { add(Triple(it.name, it.host.trim(), it.password)) }
            vm.actors.filter { it.hasHost }.forEach { add(Triple(it.name, it.host.trim(), it.password)) }
            vm.display.motionHost.trim().takeIf { it.isNotEmpty() }?.let { add(Triple("Bewegungsmelder-Gateway", it, "")) }
        }
        return raw.groupBy { it.second.lowercase() }.map { (host, list) ->
            SecTarget(
                name = list.map { it.first }.distinct().joinToString(" / "),
                host = list.first().second,
                password = list.firstOrNull { it.third.isNotEmpty() }?.third ?: "",
                bleGateway = host in gatewayHosts,
            )
        }.sortedBy { it.name }
    }

    suspend fun check(t: SecTarget): SecState {
        val c = t.client()
        return try {
            withTimeoutOrNull(15_000) {
                val info = c.deviceInfo()
                val wifi = c.call("WiFi.GetConfig") as? JSONObject
                val ble = runCatching { c.call("BLE.GetConfig") as? JSONObject }.getOrNull()
                val cloud = runCatching { c.call("Cloud.GetConfig") as? JSONObject }.getOrNull()
                val sys = runCatching { c.call("Sys.GetStatus") as? JSONObject }.getOrNull()
                SecState(
                    target = t,
                    model = info.optString("model", info.optString("app", "Shelly")),
                    firmware = info.optString("ver", "?"),
                    auth = info.optBoolean("auth_en", false),
                    ap = wifi?.optJSONObject("ap")?.optBoolean("enable"),
                    bleEnabled = ble?.optBoolean("enable"),
                    bleRpc = ble?.optJSONObject("rpc")?.optBoolean("enable"),
                    cloud = cloud?.optBoolean("enable"),
                    update = sys?.optJSONObject("available_updates")?.optJSONObject("stable")?.optString("version")
                        ?.takeIf { it.isNotBlank() },
                )
            } ?: SecState(t, error = "keine Antwort")
        } catch (e: Exception) {
            SecState(t, error = e.message ?: "nicht erreichbar")
        }
    }

    private suspend fun set(c: ShellyClient, method: String, config: JSONObject): Boolean {
        val res = c.call(method, JSONObject().put("config", config)) as? JSONObject
        return res?.optBoolean("restart_required", false) == true
    }

    suspend fun apOff(s: SecState) = set(s.target.client(), "WiFi.SetConfig", JSONObject().put("ap", JSONObject().put("enable", false)))

    /** Gateways: nur die Fernsteuerung über Bluetooth aus (Empfang der BLU-Geräte bleibt); sonst Bluetooth ganz aus */
    suspend fun bleSecure(s: SecState) = set(
        s.target.client(), "BLE.SetConfig",
        if (s.target.bleGateway) JSONObject().put("rpc", JSONObject().put("enable", false))
        else JSONObject().put("enable", false).put("rpc", JSONObject().put("enable", false)),
    )

    suspend fun apSet(s: SecState, on: Boolean) =
        set(s.target.client(), "WiFi.SetConfig", JSONObject().put("ap", JSONObject().put("enable", on)))

    /** Einschalten: Bluetooth und Fernsteuerung an; Ausschalten wie bleSecure */
    suspend fun bleSet(s: SecState, on: Boolean) = if (on) set(
        s.target.client(), "BLE.SetConfig", JSONObject().put("enable", true).put("rpc", JSONObject().put("enable", true)),
    ) else bleSecure(s)

    suspend fun cloudSet(s: SecState, on: Boolean) =
        set(s.target.client(), "Cloud.SetConfig", JSONObject().put("enable", on))

    suspend fun cloudOff(s: SecState) = set(s.target.client(), "Cloud.SetConfig", JSONObject().put("enable", false))

    suspend fun update(s: SecState) { s.target.client().call("Shelly.Update", JSONObject().put("stage", "stable")) }

    suspend fun reboot(s: SecState) { s.target.client().call("Shelly.Reboot") }
}

@Composable
fun SecurityScreen(vm: AppViewModel, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var states by remember { mutableStateOf(listOf<SecState>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmUpdate by remember { mutableStateOf(false) }
    var toggle by remember { mutableStateOf<Pair<SecState, String>?>(null) }   // Gerät + "ap" | "ble" | "cloud"
    var restoreAll by remember { mutableStateOf(false) }

    fun runCheck() {
        scope.launch {
            busy = true
            message = null
            val targets = SecurityCheck.targets(vm)
            states = targets.map { SecState(it) }
            states = coroutineScope { targets.map { async { SecurityCheck.check(it) } }.awaitAll() }
            busy = false
        }
    }

    /** Wendet eine Änderung auf alle betroffenen Geräte an und prüft danach neu */
    fun apply(label: String, affected: List<SecState>, action: suspend (SecState) -> Boolean) {
        scope.launch {
            busy = true
            val results = coroutineScope {
                affected.map { s -> async { s.target.host to runCatching { action(s) } } }.awaitAll()
            }.toMap()
            val failed = results.filterValues { it.isFailure }.size
            val restart = results.filterValues { it.getOrNull() == true }.keys
            val fresh = coroutineScope { states.map { s -> async { SecurityCheck.check(s.target) } }.awaitAll() }
            states = fresh.map { it.copy(restartNeeded = it.target.host in restart || states.any { o -> o.target.host == it.target.host && o.restartNeeded }) }
            message = "$label: ${affected.size - failed} von ${affected.size} Geräten geändert" +
                (if (failed > 0) ", $failed fehlgeschlagen" else "") +
                (if (restart.isNotEmpty()) ". ${restart.size} Gerät(e) brauchen einen Neustart." else ".")
            busy = false
        }
    }

    LaunchedEffect(Unit) { runCheck() }

    val ok = states.filter { it.error == null && it.model.isNotEmpty() }
    val apOn = ok.filter { it.ap == true }
    val bleOpen = ok.filter { it.bleOpen }
    val cloudOn = ok.filter { it.cloud == true }
    val updates = ok.filter { it.update != null }
    val restart = ok.filter { it.restartNeeded }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sicherheits-Check") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        "Prüft alle in der App eingetragenen Shellys. Einzelne Einstellungen lassen sich durch Antippen " +
                            "auf der Karte des Geräts umschalten. Empfohlen: eigener Access Point aus, " +
                            "Bluetooth-Fernsteuerung aus (die Gateways für Temperaturfühler und Bewegungsmelder empfangen " +
                            "weiter), Shelly Cloud aus, sofern Sie sie nicht nutzen. Eingerichtet bleiben die Shellys über " +
                            "ihre IP-Adresse im Browser.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { runCheck() }, enabled = !busy) { Text("Erneut prüfen") }
                        Button(onClick = { apply("Access Point aus", apOn) { SecurityCheck.apOff(it) } }, enabled = !busy && apOn.isNotEmpty()) {
                            Text("Access Point ausschalten (${apOn.size})")
                        }
                        Button(onClick = { apply("Bluetooth abgesichert", bleOpen) { SecurityCheck.bleSecure(it) } }, enabled = !busy && bleOpen.isNotEmpty()) {
                            Text("Bluetooth absichern (${bleOpen.size})")
                        }
                        Button(onClick = { apply("Cloud aus", cloudOn) { SecurityCheck.cloudOff(it) } }, enabled = !busy && cloudOn.isNotEmpty()) {
                            Text("Cloud ausschalten (${cloudOn.size})")
                        }
                        OutlinedButton(onClick = { restoreAll = true }, enabled = !busy && ok.isNotEmpty()) {
                            Text("Wieder einschalten …")
                        }
                        OutlinedButton(onClick = { confirmUpdate = true }, enabled = !busy && updates.isNotEmpty()) {
                            Text("Firmware aktualisieren (${updates.size})")
                        }
                        if (restart.isNotEmpty()) Button(onClick = {
                            scope.launch {
                                busy = true
                                restart.forEach { runCatching { SecurityCheck.reboot(it) } }
                                message = "${restart.size} Gerät(e) starten neu – Prüfung folgt in 20 s …"
                                states = states.map { it.copy(restartNeeded = false) }
                                delay(20_000)
                                busy = false
                                runCheck()
                            }
                        }, enabled = !busy) { Text("Jetzt neu starten (${restart.size})") }
                    }
                    if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("  bitte warten …")
                    }
                    message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
                    if (states.isNotEmpty() && !busy) Text(
                        "${states.size} Geräte · ${states.count { it.error != null }} nicht erreichbar · " +
                            "${ok.count { !it.auth }} ohne Passwort",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            items(states, key = { it.target.host }) { s -> SecCard(s) { what -> if (!busy) toggle = s to what } }
            item {
                Text(
                    "Ohne Passwort bleiben müssen die 2PM der Rollläden und Schalter, die von Tastern geschaltet werden – " +
                        "die Taster-Skripte können sich nicht anmelden. Alle anderen Shellys können in ihrer Weboberfläche " +
                        "ein Passwort bekommen; das Passwort dann auch in der App beim Gerät eintragen.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
        }
    }

    toggle?.let { (st, what) ->
        val label = when (what) { "ap" -> "Access Point"; "ble" -> "Bluetooth-Fernsteuerung"; else -> "Shelly Cloud" }
        val isOn = when (what) { "ap" -> st.ap == true; "ble" -> st.bleOpen; else -> st.cloud == true }
        AlertDialog(
            onDismissRequest = { toggle = null },
            title = { Text("$label ${if (isOn) "ausschalten" else "einschalten"}?") },
            text = { Text("Gerät: ${st.target.name} (${st.target.host})") },
            confirmButton = {
                TextButton(onClick = {
                    toggle = null
                    val on = !isOn
                    apply("$label ${if (on) "an" else "aus"}", listOf(st)) {
                        when (what) {
                            "ap" -> SecurityCheck.apSet(it, on)
                            "ble" -> SecurityCheck.bleSet(it, on)
                            else -> SecurityCheck.cloudSet(it, on)
                        }
                    }
                }) { Text(if (isOn) "Ausschalten" else "Einschalten") }
            },
            dismissButton = { TextButton(onClick = { toggle = null }) { Text("Abbrechen") } },
        )
    }

    if (restoreAll) AlertDialog(
        onDismissRequest = { restoreAll = false },
        title = { Text("Bei allen Shellys wieder einschalten") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Was soll bei allen erreichbaren Geräten wieder eingeschaltet werden?")
                val apOff = ok.filter { it.ap == false }
                val bleOff = ok.filter { !it.bleOpen }
                val cloudOff = ok.filter { it.cloud == false }
                OutlinedButton(onClick = { restoreAll = false; apply("Access Point an", apOff) { SecurityCheck.apSet(it, true) } },
                    enabled = apOff.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Access Point (${apOff.size})") }
                OutlinedButton(onClick = { restoreAll = false; apply("Bluetooth an", bleOff) { SecurityCheck.bleSet(it, true) } },
                    enabled = bleOff.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Bluetooth mit Fernsteuerung (${bleOff.size})") }
                OutlinedButton(onClick = { restoreAll = false; apply("Cloud an", cloudOff) { SecurityCheck.cloudSet(it, true) } },
                    enabled = cloudOff.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Shelly Cloud (${cloudOff.size})") }
            }
        },
        confirmButton = { TextButton(onClick = { restoreAll = false }) { Text("Schließen") } },
    )

    if (confirmUpdate) AlertDialog(
        onDismissRequest = { confirmUpdate = false },
        title = { Text("Firmware aktualisieren?") },
        text = {
            Text(
                "${updates.size} Gerät(e) laden die neue Firmware und starten danach selbst neu (ca. 1–2 Minuten). " +
                    "Rollläden, die gerade fahren, bleiben dabei stehen. Skripte und Zeitpläne bleiben erhalten."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                confirmUpdate = false
                scope.launch {
                    busy = true
                    val res = coroutineScope { updates.map { s -> async { runCatching { SecurityCheck.update(s) } } }.awaitAll() }
                    message = "Update gestartet bei ${res.count { it.isSuccess }} von ${updates.size} Geräten. " +
                        "In 2 Minuten erneut prüfen."
                    busy = false
                }
            }) { Text("Aktualisieren") }
        },
        dismissButton = { TextButton(onClick = { confirmUpdate = false }) { Text("Abbrechen") } },
    )
}

@Composable
private fun SecCard(s: SecState, onToggle: (String) -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(s.target.name, style = MaterialTheme.typography.titleMedium)
            Text(
                s.target.host + if (s.model.isNotEmpty()) " · ${s.model} · Firmware ${s.firmware}" else "",
                style = MaterialTheme.typography.bodySmall,
            )
            when {
                s.error != null -> Text("✗ nicht erreichbar (${s.error})", color = Color(0xFFC62828))
                s.model.isEmpty() -> Text("wird geprüft …", style = MaterialTheme.typography.bodySmall)
                else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Flag("Access Point", s.ap?.let { if (it) "an" else "aus" } ?: "?", bad = s.ap == true) { onToggle("ap") }
                    Flag(
                        "Bluetooth",
                        when {
                            s.bleEnabled == false -> "aus"
                            s.bleRpc == true -> "Fernsteuerung an"
                            s.target.bleGateway -> "nur Empfang (Gateway)"
                            s.bleEnabled == true -> "an"
                            else -> "?"
                        },
                        bad = s.bleOpen,
                    ) { onToggle("ble") }
                    Flag("Cloud", s.cloud?.let { if (it) "an" else "aus" } ?: "?", bad = s.cloud == true) { onToggle("cloud") }
                    Flag("Passwort", if (s.auth) "ja" else "nein", bad = false, info = !s.auth)
                    if (s.update != null) Flag("Update", s.update, bad = true)
                    if (s.restartNeeded) Flag("Neustart", "nötig", bad = true)
                }
            }
        }
    }
}

@Composable
private fun Flag(label: String, value: String, bad: Boolean, info: Boolean = false, onClick: () -> Unit = {}) {
    val color = when {
        bad -> Color(0xFFC62828)
        info -> Color(0xFFEF6C00)
        else -> Color(0xFF2E7D32)
    }
    AssistChip(
        onClick = onClick,
        label = { Text("$label: $value") },
        colors = AssistChipDefaults.assistChipColors(labelColor = color),
    )
}
