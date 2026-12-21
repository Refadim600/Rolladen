@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.refadim.rollladen

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TimePicker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val timeoutChoices = listOf(0 to "Nie", 60 to "1 min", 120 to "2 min", 300 to "5 min", 600 to "10 min")

@Composable
fun DisplaySettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val d = vm.display

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            vm.updateDisplay(vm.display.copy(folderUri = uri.toString(), images = emptyList()))
        }
    }

    // Alle Bilder des gewählten Ordners (URI-Strings, nach Dateiname sortiert)
    val folderImages by produceState(initialValue = emptyList<String>(), d.folderUri) {
        value = if (d.folderUri.isEmpty()) emptyList() else withContext(Dispatchers.IO) {
            runCatching {
                DocumentFile.fromTreeUri(context, Uri.parse(d.folderUri))?.listFiles()
                    ?.filter { it.isFile && it.type?.startsWith("image/") == true }
                    ?.sortedBy { it.name?.lowercase() ?: "" }
                    ?.map { it.uri.toString() }
            }.getOrNull() ?: emptyList()
        }
    }
    val selected = d.images.toSet()

    fun setSelection(newSet: Set<String>) {
        vm.updateDisplay(vm.display.copy(images = folderImages.filter { it in newSet }))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ruhebildschirm & Wetter") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
            )
        },
    ) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 120.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(pad).fillMaxSize(),
        ) {
            fullWidth {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Ruhebildschirm verwenden", Modifier.weight(1f))
                        Switch(d.screensaverEnabled, { vm.updateDisplay(d.copy(screensaverEnabled = it)) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Bildschirm tagsüber immer eingeschaltet lassen", Modifier.weight(1f))
                        Switch(d.keepScreenOn, { vm.updateDisplay(d.copy(keepScreenOn = it)) })
                    }
                    Text("Zurück zum Ruhebildschirm nach", style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        timeoutChoices.forEach { (sec, label) ->
                            FilterChip(
                                selected = d.idleTimeoutSeconds == sec,
                                onClick = { vm.updateDisplay(d.copy(idleTimeoutSeconds = sec)) },
                                label = { Text(label) },
                            )
                        }
                    }
                    Text(
                        "Tipp: Unter Android-Einstellungen → Apps → Standard-Apps → Startbildschirm „Rollläden“ wählen. " +
                            "Dann startet das Display nach dem Einschalten direkt mit dem Ruhebildschirm.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    HorizontalDivider()
                    SectionTitle("Notizen")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Notizseite im Ruhebildschirm anzeigen", Modifier.weight(1f))
                        Switch(d.notesEnabled, { vm.updateDisplay(vm.display.copy(notesEnabled = it)) })
                    }
                    Text("Notizen automatisch löschen nach", style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Nie", 1 to "1 Tag", 3 to "3 Tagen", 7 to "7 Tagen", 14 to "14 Tagen").forEach { (days, label) ->
                            FilterChip(
                                selected = d.notesKeepDays == days,
                                onClick = { vm.updateDisplay(vm.display.copy(notesKeepDays = days)) },
                                label = { Text(label) },
                            )
                        }
                    }

                    HorizontalDivider()
                    SectionTitle("Display-Zeitplan")
                    DisplayScheduleBlock(vm)

                    HorizontalDivider()
                    SectionTitle("Bewegungsmelder (Shelly BLU Motion)")
                    MotionBlock(vm)

                    HorizontalDivider()
                    SectionTitle("Temperaturen (Shelly BLU H&T)")
                    SensorSettingsBlock(vm)

                    HorizontalDivider()
                    SectionTitle("Wetterkarte")
                    WeatherSettingsBlock(vm)

                    HorizontalDivider()
                    SectionTitle("Diashow")
                    Text("Bildwechsel alle ${d.intervalSeconds} s", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = d.intervalSeconds.toFloat(),
                        onValueChange = { vm.updateDisplay(vm.display.copy(intervalSeconds = it.toInt())) },
                        valueRange = 5f..120f, steps = 22,
                    )
                    OutlinedButton(onClick = { folderPicker.launch(null) }) {
                        Icon(Icons.Filled.Folder, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (d.folderUri.isEmpty()) "Bilderordner wählen" else "Anderen Ordner wählen")
                    }
                    if (d.folderUri.isNotEmpty()) {
                        Text(
                            "${folderImages.size} Bilder im Ordner, ${d.images.size} ausgewählt. Antippen zum Aus-/Abwählen.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row {
                            TextButton(onClick = { setSelection(folderImages.toSet()) }) { Text("Alle auswählen") }
                            TextButton(onClick = { setSelection(emptySet()) }) { Text("Keine") }
                        }
                    }
                }
            }
            items(folderImages, key = { it }) { uri ->
                val on = uri in selected
                Box(
                    Modifier.aspectRatio(1f)
                        .border(if (on) 3.dp else 0.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .clickable { setSelection(if (on) selected - uri else selected + uri) }
                ) {
                    AsyncImage(
                        model = Uri.parse(uri), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (on) {
                        Icon(
                            Icons.Filled.CheckCircle, "Ausgewählt", tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun LazyGridScope.fullWidth(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
private fun SensorSettingsBlock(vm: AppViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BluSensorRow("Innen", vm.sensors.indoor, vm.indoor, vm) { vm.updateSensors(vm.sensors.copy(indoor = it)) }
        BluSensorRow("Außen", vm.sensors.outdoor, vm.outdoor, vm) { vm.updateSensors(vm.sensors.copy(outdoor = it)) }
        Text(
            "Die Fühler werden in der Shelly-App bzw. im Webinterface an einem 1PM Mini Gen3 angelernt (Fühler im " +
                "Bluetooth-Modus). Hier wählst du diesen 1PM Mini als Gateway und tippst auf „Fühler suchen“. Der Name " +
                "aus dem Shelly-Webinterface erscheint in der Liste. Bei Batterie ≤ ${BluSensors.LOW_BATTERY} % zeigt " +
                "die Wetterseite eine Warnung.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BluSensorRow(label: String, s: BluSensor, r: SensorReading, vm: AppViewModel, onChange: (BluSensor) -> Unit) {
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<BluSensors.Device>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val gateways = vm.actors.filter { it.hasHost }
    val gw = s.gatewayActorId?.let { vm.actor(it) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Fühler $label", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Gateway: " + (gw?.name ?: "wählen"), maxLines = 1)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (gateways.isEmpty()) DropdownMenuItem(
                        text = { Text("Zuerst unter Schalter einen 1PM Mini mit IP eintragen") }, onClick = { menu = false },
                    )
                    gateways.forEach { a ->
                        DropdownMenuItem(text = { Text("${a.name} (${a.host})") }, onClick = {
                            menu = false
                            found = null
                            onChange(BluSensor(gatewayActorId = a.id))
                        })
                    }
                }
            }
            OutlinedButton(onClick = {
                val id = s.gatewayActorId ?: return@OutlinedButton
                status = "Suche …"
                found = null
                scope.launch {
                    try {
                        val res = vm.discoverBlu(id)
                        found = res.devices
                        status = res.info + if (res.devices.isEmpty())
                            " In der Shelly-App muss der Fühler am Gateway als Gerät hinzugefügt sein " +
                                "(Webinterface des 1PM Mini → Komponenten/Bluetooth-Geräte)." else ""
                    } catch (e: Exception) {
                        status = "✗ ${e.message}"
                    }
                }
            }, enabled = s.gatewayActorId != null) { Text("Fühler suchen") }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        found?.forEach { d ->
            val chosen = d.addr == s.addr
            OutlinedButton(onClick = {
                onChange(s.copy(addr = d.addr, name = d.name, tempId = d.tempId, humId = d.humId, battId = d.battId))
                found = null
            }, modifier = Modifier.fillMaxWidth()) {
                Text(
                    (if (chosen) "✓ " else "") + d.name + " · " +
                        (d.temp?.let { "%.1f °C".format(it) } ?: "–") +
                        (d.hum?.let { " · %.0f %%".format(it) } ?: "") +
                        (d.batt?.let { " · Batt. $it %" } ?: ""),
                    maxLines = 1,
                )
            }
        }
        if (s.configured) {
            Text(
                "Zugeordnet: ${s.name.ifEmpty { "BLU-Fühler" }} · " + when {
                    r.error != null -> "✗ ${r.error}"
                    else -> (r.temp?.let { "%.1f °C".format(it) } ?: "–") +
                        (r.hum?.let { " · %.0f %%".format(it) } ?: "") +
                        (r.batt?.let { " · Batterie $it %" + if (r.lowBattery) " (schwach)" else "" } ?: "")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (r.error != null || r.lowBattery) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
    }
}


@Composable
private fun WeatherSettingsBlock(vm: AppViewModel) {
    val d = vm.display
    var picker by remember { mutableStateOf<String?>(null) }   // WMS-Adresse, deren Ebenen gezeigt werden

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Grundkarte", style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BaseMap.entries.forEach { b ->
                FilterChip(selected = d.baseMap == b, onClick = { vm.updateDisplay(vm.display.copy(baseMap = b)) },
                    label = { Text(b.label) })
            }
        }

        Text("Kartenausschnitt (Zoomstufe ${d.mapZoom}; auf der Karte auch mit +/− oder zwei Fingern)", style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(6 to "Deutschland", 7 to "Region", 8 to "Umgebung", 9 to "Nah", 10 to "Sehr nah").forEach { (z, label) ->
                FilterChip(selected = d.mapZoom == z, onClick = { vm.updateDisplay(vm.display.copy(mapZoom = z)) },
                    label = { Text(label) })
            }
        }

        Text("Regenradar", style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RadarSource.entries.forEach { r ->
                FilterChip(selected = d.radarSource == r, onClick = { vm.updateDisplay(vm.display.copy(radarSource = r)) },
                    label = { Text(r.label) })
            }
        }
        when (d.radarSource) {
            RadarSource.DWD -> {
                LayerField("DWD-Kartenebene", d.radarLayer, { vm.updateDisplay(vm.display.copy(radarLayer = it)) }) {
                    picker = WeatherSources.DWD_WMS
                }
                Hint("Radar des Deutschen Wetterdienstes, nur Deutschland. Mit „Ebenen laden“ siehst du alle Ebenen des DWD " +
                    "und kannst z. B. eine andere Radar- oder Warnungsebene wählen.")
            }
            RadarSource.RAINVIEWER -> Hint(
                "RainViewer: kostenlos für private Nutzung, europaweit. Liefert höchstens Zoomstufe 7 – " +
                    "„Umgebung“ und näher werden deshalb als „Region“ angezeigt."
            )
            RadarSource.OFF -> {}
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bewölkung (Satellit) einblenden", Modifier.weight(1f))
            Switch(d.showClouds, { vm.updateDisplay(vm.display.copy(showClouds = it)) })
        }
        if (d.showClouds) {
            LayerField("EUMETSAT-Ebene", d.cloudLayer, { vm.updateDisplay(vm.display.copy(cloudLayer = it)) }) {
                picker = WeatherSources.EUMETSAT_WMS
            }
            Hint("Meteosat-Infrarotbild: Wolken erscheinen hell, auch nachts. Wird halbtransparent unter dem Regen gezeigt. " +
                "Oben links auf der Karte siehst du, ob die Daten geladen wurden.")
        }
    }

    picker?.let { base ->
        LayerPickerDialog(base, onDismiss = { picker = null }) { name ->
            if (base == WeatherSources.DWD_WMS) vm.updateDisplay(vm.display.copy(radarLayer = name))
            else vm.updateDisplay(vm.display.copy(cloudLayer = name))
            picker = null
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LayerField(label: String, value: String, onChange: (String) -> Unit, onPick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value, { onChange(it.trim()) }, label = { Text(label) }, singleLine = true,
            modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onPick) { Text("Ebenen laden") }
    }
}

@Composable
private fun LayerPickerDialog(base: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var layers by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }
    LaunchedEffect(base) {
        try {
            layers = WeatherSources.capabilities(base)
        } catch (e: Exception) {
            error = e.message ?: "Fehler"
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Schließen") } },
        title = { Text("Ebene wählen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(filter, { filter = it }, label = { Text("Suchen, z. B. radar, ir, wolke") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                val list = layers
                when {
                    error != null -> Text("✗ $error", color = MaterialTheme.colorScheme.error)
                    list == null -> CircularProgressIndicator()
                    else -> {
                        val shown = list.filter {
                            filter.isBlank() || it.first.contains(filter, true) || it.second.contains(filter, true)
                        }
                        Text("${shown.size} von ${list.size} Ebenen", style = MaterialTheme.typography.bodySmall)
                        LazyColumn(Modifier.heightIn(max = 420.dp)) {
                            listItems(shown) { (name, title) ->
                                Column(Modifier.fillMaxWidth().clickable { onPick(name) }.padding(vertical = 6.dp)) {
                                    Text(title.ifEmpty { name }, style = MaterialTheme.typography.bodyMedium)
                                    Text(name, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}

private fun hm(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)

@Composable
private fun TimeButton(label: String, minutes: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }) { Text("$label ${hm(minutes)} Uhr") }
    if (open) {
        val state = rememberTimePickerState(initialHour = minutes / 60, initialMinute = minutes % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    onChange(state.hour * 60 + state.minute)
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Abbrechen") } },
            text = { TimePicker(state = state) },
        )
    }
}

@Composable
private fun DisplayScheduleBlock(vm: AppViewModel) {
    val d = vm.display
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Display nachts ausschalten", Modifier.weight(1f))
            Switch(d.nightEnabled, { vm.updateDisplay(vm.display.copy(nightEnabled = it)) })
        }
        if (d.nightEnabled) {
            Text(if (d.weekendSeparate) "Montag bis Freitag" else "Jeden Tag", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TimeButton("Aus", d.offWeekday) { vm.updateDisplay(vm.display.copy(offWeekday = it)) }
                TimeButton("An", d.onWeekday) { vm.updateDisplay(vm.display.copy(onWeekday = it)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Am Wochenende andere Zeiten", Modifier.weight(1f))
                Switch(d.weekendSeparate, { vm.updateDisplay(vm.display.copy(weekendSeparate = it)) })
            }
            if (d.weekendSeparate) {
                Text("Samstag und Sonntag", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TimeButton("Aus", d.offWeekend) { vm.updateDisplay(vm.display.copy(offWeekend = it)) }
                    TimeButton("An", d.onWeekend) { vm.updateDisplay(vm.display.copy(onWeekend = it)) }
                }
            }
            Text(
                if (vm.displayOff) "Jetzt: Nachtzeit – das Display geht nach der Android-Zeitsperre aus."
                else "Jetzt: Tag – das Display bleibt an.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            )
            AdminRow()
            if (!d.keepScreenOn) {
                Text(
                    "Hinweis: „Bildschirm tagsüber immer eingeschaltet lassen“ ist aus – dann geht das Display auch " +
                        "tagsüber nach der Android-Zeitsperre aus. Für ein Wanddisplay einschalten; der Zeitplan hat nachts Vorrang.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
            WakePermissions()
            OutlinedButton(onClick = { vm.testWake() }) { Text("Test: Display in 10 s einschalten") }
            Text(
                "Nachts gibt die App den Bildschirm frei; er geht dann nach der Bildschirm-Zeitsperre von Android aus " +
                    "(Einstellungen → Anzeige → Bildschirm-Timeout, z. B. 30 Sekunden). Zur An-Zeit weckt ein Wecker " +
                    "das Display. Displaysperre auf „Keine“ oder „Streichen“ stellen. Zum Testen „Test“ drücken, dann " +
                    "das Display mit der Ein/Aus-Taste ausschalten.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MotionBlock(vm: AppViewModel) {
    val d = vm.display
    val scope = rememberCoroutineScope()
    var idText by remember { mutableStateOf(d.motionSensorId.toString()) }
    var found by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Display bei Bewegung einschalten", Modifier.weight(1f))
            Switch(d.motionEnabled, { vm.updateDisplay(vm.display.copy(motionEnabled = it)) })
        }
        if (d.motionEnabled) {
            OutlinedTextField(
                d.motionHost, { vm.updateDisplay(vm.display.copy(motionHost = it.trim())) },
                label = { Text("IP des Shellys, an dem der BLU Motion angelernt ist") },
                placeholder = { Text("192.168.178.80") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    idText, { t ->
                        idText = t
                        t.toIntOrNull()?.let { vm.updateDisplay(vm.display.copy(motionSensorId = it)) }
                    },
                    label = { Text("Sensor-ID (bthomesensor)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = {
                    found = "Suche …"
                    scope.launch {
                        found = try {
                            val list = vm.discoverMotionSensors()
                            if (list.isEmpty()) "Keine BLU-Sensoren gefunden. BLU Motion zuerst am Shelly anlernen."
                            else list.joinToString("\n") { (id, name) -> "ID $id: $name" }
                        } catch (e: Exception) {
                            "✗ ${e.message}"
                        }
                    }
                }, enabled = d.motionHost.isNotBlank()) { Text("Sensoren suchen") }
            }
            found?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (!d.nightEnabled) WakePermissions()
            Text("Nach der letzten Bewegung an für", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30 to "30 s", 60 to "1 min", 120 to "2 min", 300 to "5 min").forEach { (sec, label) ->
                    FilterChip(selected = d.motionOnSeconds == sec,
                        onClick = { vm.updateDisplay(vm.display.copy(motionOnSeconds = sec)) }, label = { Text(label) })
                }
            }
            Text(
                "Letzte Bewegung: " + (vm.lastMotion?.let { "%02d:%02d:%02d Uhr".format(it.hour, it.minute, it.second) } ?: "–"),
                style = MaterialTheme.typography.bodyMedium,
            )
            MotionValuesView(d.motionHost, d.motionSensorId)
            Text(
                "Der BLU Motion funkt per Bluetooth. Er wird in der Shelly-App bzw. im Webinterface an einem Gen3-Shelly " +
                    "in der Nähe des Eingangs angelernt (bewährt: ein Shelly 2PM Gen3; mit dem 1PM Mini meldet der BLU Motion „Parse failed“). Dieser " +
                    "Shelly darf kein Passwort haben. Bei Bewegung schaltet die App das Display ein – nachts und auch dann, " +
                    "wenn es tagsüber von Hand ausgeschaltet wurde. Der Metall-Verteiler schirmt Bluetooth ab, dort " +
                    "verbaute Shellys eignen sich als Gateway nicht.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Freigabe zum Einschalten des Displays („Über anderen Apps einblenden“) und Protokoll */
@Composable
private fun WakePermissions() {
    val context = LocalContext.current
    var overlay by remember { mutableStateOf(ScreenWaker.overlayAllowed(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            overlay = ScreenWaker.overlayAllowed(context)
            kotlinx.coroutines.delay(1_500)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (overlay) "✓ " else "✗ ") + "Display einschalten (Über anderen Apps einblenden)", Modifier.weight(1f),
                color = if (overlay) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            if (!overlay && android.os.Build.VERSION.SDK_INT >= 23) OutlinedButton(onClick = {
                runCatching {
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }) { Text("Erlauben") }
        }
        if (ScreenWaker.log.isNotEmpty()) {
            Text("Protokoll der Weckversuche:", style = MaterialTheme.typography.bodyMedium)
            ScreenWaker.log.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Freigabe „Geräteadministrator“ (nur Bildschirm sperren): Display zur Aus-Zeit sofort aus */
@Composable
private fun AdminRow() {
    val context = LocalContext.current
    var active by remember { mutableStateOf(DisplayAdmin.isActive(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            active = DisplayAdmin.isActive(context)
            kotlinx.coroutines.delay(1_500)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (active) "✓ " else "✗ ") + "Display zur Aus-Zeit sofort ausschalten", Modifier.weight(1f),
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            if (!active) OutlinedButton(onClick = {
                runCatching { context.startActivity(DisplayAdmin.requestIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text("Erlauben") }
        }
        Text(
            if (active) "Zur Aus-Zeit und nach Ablauf der Bewegungs-Nachlaufzeit schaltet die App das Display sofort aus."
            else "Ohne diese Freigabe geht das Display erst nach der Android-Zeitsperre aus " +
                "(Einstellungen → Anzeige → Bildschirm-Timeout). Die Freigabe erlaubt der App nur das Sperren des " +
                "Bildschirms. Zum Deinstallieren der App muss sie vorher unter Sicherheit → Geräteadministratoren " +
                "wieder entzogen werden.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Aktuelle Messwerte des BLU Motion (alle 5 s neu, solange die Einstellungsseite offen ist) */
@Composable
private fun MotionValuesView(host: String, sensorId: Int) {
    var values by remember { mutableStateOf<BluSensors.MotionValues?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(host, sensorId) {
        values = null
        error = null
        if (host.isBlank()) return@LaunchedEffect
        while (true) {
            try {
                values = BluSensors.readMotion(host, sensorId)
                error = if (values == null) "Sensor-ID $sensorId am Gateway nicht gefunden" else null
            } catch (e: Exception) {
                error = e.message ?: "nicht erreichbar"
            }
            kotlinx.coroutines.delay(5_000)
        }
    }
    val v = values
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Messwerte des Bewegungsmelders", style = MaterialTheme.typography.titleSmall)
        when {
            error != null -> Text("✗ $error", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            v == null -> Text("Lade …", style = MaterialTheme.typography.bodyMedium)
            else -> {
                Text("Bewegung: " + when (v.motion) { true -> "ja"; false -> "nein"; null -> "–" },
                    style = MaterialTheme.typography.bodyMedium)
                Text("Helligkeit: " + (v.lux?.let { "%.0f lx".format(it) } ?: "–"), style = MaterialTheme.typography.bodyMedium)
                val low = v.batt != null && v.batt <= BluSensors.LOW_BATTERY
                Text(
                    "Batterie: " + (v.batt?.let { "$it %" + if (low) " – bitte wechseln" else "" } ?: "–"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                if (v.raw.isNotEmpty()) Text("Rohwerte am Gateway: ${v.raw}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                v.updatedEpoch?.let {
                    val t = java.time.Instant.ofEpochSecond(it).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                    Text("Letzte Meldung des Sensors: %02d:%02d:%02d Uhr".format(t.hour, t.minute, t.second),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
