@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.refadim.rollladen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale

private val nextFormat = DateTimeFormatter.ofPattern("EE dd.MM., HH:mm 'Uhr'", Locale.GERMAN)
private val warnColor = Color(0xFFEF6C00)

@Composable
private fun Hint(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)

/** Tab „Lüftung“: alle Paare gemeinsam oder einzeln bedienen, Zeitplan verwalten */
@Composable
fun VentilationScreen(vm: AppViewModel, onEditPair: (String) -> Unit, onEditRule: (String) -> Unit, onOpenGuard: () -> Unit) {
    val vent = vm.vent
    val s = vent.settings
    LaunchedEffect(Unit) {
        while (true) {
            vent.refresh()
            delay(5_000)
        }
    }
    val states = s.pairs.mapNotNull { vent.status[it.id]?.best }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Lüftung") },
                actions = {
                    if (vent.busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    SyncButton(vm)
                    IconButton(onClick = onOpenGuard) { Icon(Icons.Filled.Security, "Unterdruck-Abschaltung") }
                },
            )
        },
    ) { pad ->
        val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(290.dp),
            modifier = Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = full) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GuardBanner(vm)
                    vent.message?.let { text ->
                        Card(
                            onClick = { vent.message = null },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium) }
                    }
                    AllCard(vent, states)
                }
            }
            items(s.pairs, key = { it.id }) { p -> PairCard(vent, p) { onEditPair(p.id) } }
            item(span = full) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Zeitplan")
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onEditRule(vent.addRule().id) }) {
                        Icon(Icons.Filled.Add, null)
                        Spacer(Modifier.width(4.dp))
                        Text("Regel")
                    }
                }
            }
            if (s.needsSync) item(span = full) { Hint("Änderungen sind noch nicht übertragen (Knopf oben)", warnColor) }
            if (s.rules.isEmpty()) item(span = full) { Hint("Noch keine Regeln, z. B. „Nachtruhe: 22:00 Uhr Stufe 1“ und „Tag: 07:00 Uhr Stufe 3“.") }
            items(s.rules, key = { it.id }) { r -> VentRuleCard(vm, r) { onEditRule(r.id) } }
            item(span = full) {
                Hint("„Übertragen“ schickt Zeitplan, Temperaturfühler und Unterdruck-Abschaltung an die Lüfter. Danach laufen sie dort, auch wenn das Display aus ist.")
            }
        }
    }
    vent.syncResults?.let { r -> SyncResultsDialog(r) { vent.syncResults = null } }
}

/** Fest in der Kopfzeile, damit der Knopf ohne Scrollen erreichbar ist; ausgefüllt, solange Änderungen ausstehen */
@Composable
private fun SyncButton(vm: AppViewModel) {
    val vent = vm.vent
    val start = { vent.sync(vm.settings, vm.sensors, vm.actors) }
    val content: @Composable RowScope.() -> Unit = {
        if (vent.syncing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else Icon(Icons.Filled.CloudUpload, null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (LocalConfiguration.current.screenWidthDp >= 600) "Auf Lüfter übertragen" else "Übertragen", maxLines = 1)
    }
    if (vent.settings.needsSync) Button(onClick = start, enabled = !vent.syncing, content = content)
    else OutlinedButton(onClick = start, enabled = !vent.syncing, content = content)
}

@Composable
private fun GuardBanner(vm: AppViewModel) {
    val hit = vm.vent.settings.pairs.flatMap { vm.vent.status[it.id]?.all.orEmpty() }.filter { it.fault == "unterdruck" }
    if (hit.isEmpty()) return
    val reason = when {
        hit.any { it.guardOpen } -> "Der Druckwächter hat ausgelöst. Die Lüfter stehen."
        hit.any { !it.guardAnswer } -> "Der Shelly am Druckwächter antwortet nicht. Betroffene Lüfter stehen."
        else -> "Der Druck ist wieder in Ordnung. Freigabe in ${(hit.maxOf { it.guardRest } + 59) / 60} min."
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Unterdruck-Abschaltung", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                Text(reason, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

/** Stufe und Programm; value = null, wenn die Paare verschieden stehen */
@Composable
private fun LevelRow(level: Int?, enabled: Boolean, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        (1..5).forEach { l ->
            SegmentedButton(
                selected = level == l, onClick = { onSelect(l) }, enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(l - 1, 5), icon = {},
            ) { Text("$l", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun ProgramRow(program: VentProgram?, enabled: Boolean, onSelect: (VentProgram) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        VentProgram.entries.forEach { p ->
            FilterChip(selected = program == p, enabled = enabled, onClick = { onSelect(p) }, label = { Text(p.label) })
        }
    }
}

@Composable
private fun AllCard(vent: Ventilation, states: List<FanStatus>) {
    val pairs = vent.settings.pairs
    fun <T> same(f: (FanStatus) -> T): T? = states.map(f).distinct().singleOrNull()
    val title: @Composable () -> Unit = {
        Column {
            Text("Alle Paare", style = MaterialTheme.typography.titleLarge)
            states.firstOrNull { it.sensorsValid }?.let {
                Text("Innen %.1f °C, %d %% · Außen %.1f °C, %d %%".format(Locale.GERMAN, it.indoor, it.humIndoor, it.outdoor, it.humOutdoor),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    val programs: @Composable () -> Unit = { ProgramRow(same { it.program }, true) { vent.set(pairs, "programm" to it.key) } }
    val levels: @Composable () -> Unit = { LevelRow(same { it.level }, true) { vent.set(pairs, "stufe" to "$it") } }
    val power: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { vent.set(pairs, "ein" to "1") }, modifier = Modifier.weight(1f).height(48.dp)) { Text("Alle ein", maxLines = 1) }
            OutlinedButton(onClick = { vent.set(pairs, "ein" to "0") }, modifier = Modifier.weight(1f).height(48.dp)) { Text("Alle aus", maxLines = 1) }
        }
    }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (LocalConfiguration.current.screenWidthDp >= 900) {
                // Querformat am Tablet: zwei Zeilen statt vier
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { title() }
                    programs()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(2f)) { power() }
                    Box(Modifier.weight(3f)) { levels() }
                }
            } else {
                title()
                power()
                levels()
                programs()
            }
        }
    }
}

@Composable
private fun PairCard(vent: Ventilation, p: VentPair, onEdit: () -> Unit) {
    val st = vent.status[p.id]
    val f = st?.best
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Air, null, modifier = Modifier.size(30.dp),
                    tint = if (st?.all?.any { it.running } == true) MaterialTheme.colorScheme.primary else Color.Gray)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                    Hint(when {
                        p.hosts.isEmpty() -> "Keine IP-Adressen eingetragen"
                        st == null -> "…"
                        f == null -> "Nicht erreichbar"
                        !f.on -> "Aus"
                        f.boostRest > 0 -> "Stoßlüften noch ${(f.boostRest + 59) / 60} min"
                        f.summerMode -> "Ohne Richtungswechsel"
                        else -> "Mit Richtungswechsel"
                    })
                }
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Settings, "${p.name} einstellen") }
                if (f != null) Switch(checked = f.on, onCheckedChange = { vent.set(listOf(p), "ein" to if (it) "1" else "0") })
            }
            if (p.hosts.isEmpty()) return@Column
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                DeviceState("A", p.hostA, st?.a, Modifier.weight(1f))
                DeviceState("B", p.hostB, st?.b, Modifier.weight(1f))
            }
            setupProblem(st)?.let { Hint(it, MaterialTheme.colorScheme.error) }
            if (f != null) {
                LevelRow(f.level, f.on) { vent.set(listOf(p), "stufe" to "$it") }
                ProgramRow(f.program, f.on) { vent.set(listOf(p), "programm" to it.key) }
                if (f.program == VentProgram.AUTO && f.exception != VentException.NONE) Hint("Ausnahme: ${f.exception.label}")
                if (f.program == VentProgram.AUTO && !f.sensorsValid)
                    Hint("Keine gültigen Fühlerwerte, läuft im Winterbetrieb" + if (f.sensorHint.isNotEmpty()) " (${f.sensorHint})" else "", warnColor)
            }
        }
    }
}

@Composable
private fun DeviceState(role: String, host: String, r: Result<FanStatus>?, modifier: Modifier) {
    val s = r?.getOrNull()
    val error = r?.exceptionOrNull()
    Column(modifier) {
        Text("Gerät $role", style = MaterialTheme.typography.labelMedium)
        Text(when {
            host.isBlank() -> "keine Adresse"
            r == null -> "…"
            s != null -> s.directionText
            else -> error?.message ?: "Fehler"
        }, style = MaterialTheme.typography.bodyMedium,
            color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        s?.faultText?.let { Hint(it, MaterialTheme.colorScheme.error) }
    }
}

/** Vertauschte oder falsch eingetragene Adressen erkennen */
fun setupProblem(st: PairStatus?): String? {
    val a = st?.a?.getOrNull()
    val b = st?.b?.getOrNull()
    return when {
        a != null && a.role != "A" || b != null && b.role != "B" -> "Adressen von A und B sind vertauscht oder falsch eingetragen"
        a != null && b != null && a.pairNo != b.pairNo -> "Die Geräte gehören zu verschiedenen Paaren (${a.pairNo} und ${b.pairNo})"
        else -> null
    }
}

@Composable
private fun VentRuleCard(vm: AppViewModel, r: VentRule, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Schedule, null, tint = if (r.enabled) Color(0xFFF57C00) else Color.Gray, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(r.name, style = MaterialTheme.typography.titleMedium)
                Text("${r.time.text}: ${r.actionText}", style = MaterialTheme.typography.bodyMedium)
                Hint("${Days.text(r.weekdays)} · " + if (r.pairIds.size == 1) "1 Paar" else "${r.pairIds.size} Paare")
                if (r.enabled) SunCalculator.nextRun(r.time, r.weekdays, vm.settings)?.let {
                    Hint("Nächste Ausführung: ${it.format(nextFormat)}", MaterialTheme.colorScheme.primary)
                }
            }
            Switch(checked = r.enabled, onCheckedChange = { vm.vent.updateRule(r.copy(enabled = it)) })
        }
    }
}

/** Rahmen der Unterseiten: Titel, Zurück, optional Löschen, scrollbarer Inhalt */
@Composable
private fun VentDetail(title: String, onBack: () -> Unit, onDelete: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                actions = { onDelete?.let { IconButton(onClick = it) { Icon(Icons.Filled.Delete, "Löschen") } } },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
            Box(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun HostField(value: String, label: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, { onChange(it.trim()) }, label = { Text(label) }, placeholder = { Text("192.168.178.90") },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())

@Composable
fun VentPairEditScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val vent = vm.vent
    val p = vent.pair(id)
    if (p == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val scope = rememberCoroutineScope()
    var test by remember { mutableStateOf<String?>(null) }
    val f = vent.status[id]?.best
    VentDetail(p.name, onBack) {
        OutlinedTextField(p.name, { vent.updatePair(p.copy(name = it)) }, label = { Text("Name, z. B. Wohnzimmer") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        HostField(p.hostA, "IP-Adresse Gerät A") { vent.updatePair(p.copy(hostA = it)) }
        HostField(p.hostB, "IP-Adresse Gerät B") { vent.updatePair(p.copy(hostB = it)) }
        OutlinedTextField(p.password, { vent.updatePair(p.copy(password = it)) }, label = { Text("Passwort (falls gesetzt)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        Hint("Beide Geräte brauchen dasselbe Passwort. Paarnummer und Rolle A/B stellst du auf der Webseite des Geräts ein. Tipp: Im Router feste IP-Adressen vergeben.")
        Button(enabled = p.hosts.isNotEmpty(), onClick = {
            test = "Verbinde …"
            scope.launch {
                test = p.hosts.map { h ->
                    try {
                        FanClient(h, p.password).status().let { "✓ $h: Paar ${it.pairNo}${it.role}, Version ${it.version}" }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        "✗ ${e.message}"
                    }
                }.joinToString("\n")
                vent.refresh()
            }
        }) { Text("Verbindung testen") }
        test?.let { Text(it) }
        setupProblem(vent.status[id])?.let { Hint(it, MaterialTheme.colorScheme.error) }

        SectionTitle("In der Automatik")
        if (f == null) Hint("Einstellbar, sobald ein Gerät antwortet.")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            VentException.entries.forEachIndexed { i, e ->
                SegmentedButton(
                    selected = f?.exception == e, enabled = f != null, onClick = { vent.set(listOf(p), "ausnahme" to e.key) },
                    shape = SegmentedButtonDefaults.itemShape(i, VentException.entries.size),
                ) { Text(e.label, maxLines = 1) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Richtung im Sommer tauschen")
                Hint("Normal: Gerät A bläst hinaus, B hinein.")
            }
            Switch(checked = f?.swapSummer == true, enabled = f != null,
                onCheckedChange = { vent.set(listOf(p), "sommerTausch" to if (it) "1" else "0") })
        }
        vent.message?.let { Hint(it, MaterialTheme.colorScheme.error) }
    }
}

@Composable
fun VentRuleEditScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val vent = vm.vent
    val r = vent.rule(id)
    if (r == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val update: (VentRule) -> Unit = { vent.updateRule(it) }
    VentDetail(r.name, onBack, onDelete = { vent.deleteRule(id); onBack() }) {
        OutlinedTextField(r.name, { update(r.copy(name = it)) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Aktiv", Modifier.weight(1f))
            Switch(checked = r.enabled, onCheckedChange = { update(r.copy(enabled = it)) })
        }
        SectionTitle("Zeitpunkt")
        TimePointEditor(r.time, vm.settings) { update(r.copy(time = it)) }

        SectionTitle("Lüfter")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            VentPower.entries.forEachIndexed { i, k ->
                SegmentedButton(selected = r.power == k, onClick = { update(r.copy(power = k)) },
                    shape = SegmentedButtonDefaults.itemShape(i, VentPower.entries.size)) { Text(k.label, maxLines = 1) }
            }
        }
        if (r.power != VentPower.OFF) {
            SectionTitle("Stufe")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0..5).forEach { l ->
                    FilterChip(selected = r.level == l, onClick = { update(r.copy(level = l)) },
                        label = { Text(if (l == 0) "Unverändert" else "$l") })
                }
            }
            SectionTitle("Programm")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = r.program == null, onClick = { update(r.copy(program = null)) }, label = { Text("Unverändert") })
                VentProgram.entries.forEach { k ->
                    FilterChip(selected = r.program == k, onClick = { update(r.copy(program = k)) }, label = { Text(k.label) })
                }
            }
        }
        SectionTitle("Wochentage")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..7).forEach { d ->
                val on = d in r.weekdays
                FilterChip(selected = on, onClick = { update(r.copy(weekdays = if (on) r.weekdays - d else r.weekdays + d)) },
                    label = { Text(Days.SHORT[d - 1]) })
            }
        }
        SectionTitle("Paare")
        Column {
            vent.settings.pairs.forEach { p ->
                val on = p.id in r.pairIds
                Row(
                    Modifier.fillMaxWidth().clickable { update(r.copy(pairIds = if (on) r.pairIds - p.id else r.pairIds + p.id)) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = on, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text(p.name)
                }
            }
        }
        Hint("Danach auf der Seite „Lüftung“ übertragen. Die Boards rechnen mit deutscher Zeit einschließlich Sommerzeit.")
    }
}

/** Unterdruck-Abschaltung: Kontakt eines Differenzdruckwächters an einem Shelly-Eingang */
@Composable
fun VentGuardScreen(vm: AppViewModel, onBack: () -> Unit) {
    val g = vm.vent.settings.guard
    val scope = rememberCoroutineScope()
    var test by remember { mutableStateOf<String?>(null) }
    val update: (PressureGuard) -> Unit = { vm.vent.updateGuard(it) }
    VentDetail("Unterdruck-Abschaltung", onBack) {
        Text("Vorbereitet für eine spätere Feuerstätte am Schornsteinanschluss. Ohne Ofen bleibt die Überwachung aus.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Druckwächter überwachen", Modifier.weight(1f))
            Switch(checked = g.enabled, enabled = g.enabled || g.host.isNotBlank(), onCheckedChange = { update(g.copy(enabled = it)) })
        }
        HostField(g.host, "IP-Adresse des Shellys mit dem Kontakt") { update(g.copy(host = it, enabled = g.enabled && it.isNotBlank())) }
        Text("Eingang")
        SingleChoiceSegmentedButtonRow {
            (0..3).forEach { i ->
                SegmentedButton(selected = g.input == i, onClick = { update(g.copy(input = i)) },
                    shape = SegmentedButtonDefaults.itemShape(i, 4)) { Text("${i + 1}") }
            }
        }
        Text("Wiedereinschalten nach ${g.minutes} min")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 10, 20, 30, 60).forEach { m ->
                FilterChip(selected = g.minutes == m, onClick = { update(g.copy(minutes = m)) }, label = { Text("$m min") })
            }
        }
        Button(enabled = g.host.isNotBlank(), onClick = {
            test = "Verbinde …"
            scope.launch {
                test = try {
                    val r = ShellyClient(g.host.trim(), "").call("Input.GetStatus", org.json.JSONObject().put("id", g.input)) as? org.json.JSONObject
                    when (r?.opt("state")) {
                        true -> "✓ Kontakt geschlossen: Freigabe"
                        false -> "✓ Kontakt offen: Lüfter würden stehen"
                        else -> "✗ Eingang ${g.input + 1} liefert keinen Zustand. Am Shelly als Schalter (Switch) einstellen, nicht als Taster."
                    }
                } catch (e: ShellyException) {
                    "✗ ${e.message}"
                }
            }
        }) { Text("Kontakt prüfen") }
        test?.let { Text(it) }
        Hint("Kontakt geschlossen = Freigabe. Ist er offen, der Shelly nicht erreichbar oder das WLAN gestört, stehen die Lüfter nach spätestens etwa 25 Sekunden. " +
            "Der Shelly darf kein Passwort haben.")
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
            Text(
                "Diese Abschaltung über WLAN ist nur eine Zusatzfunktion. Mit einer raumluftabhängigen Feuerstätte muss ein zugelassener " +
                    "Differenzdruckwächter die 230 V aller Lüfter direkt abschalten. Vor dem Einbau mit dem Schornsteinfeger abstimmen.",
                Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
        Hint("Änderungen wirken erst nach „Auf Lüfter übertragen“.", if (vm.vent.settings.needsSync) warnColor else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
