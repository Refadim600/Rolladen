@file:OptIn(ExperimentalMaterial3Api::class)

package de.refadim.rollladen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val OpenGreen = Color(0xFF2E7D32)

@Composable
fun ShuttersScreen(vm: AppViewModel, onEdit: (String) -> Unit) {
    LaunchedEffect(Unit) { vm.refreshAll() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rollläden") },
                actions = {
                    IconButton(onClick = { vm.refreshAll() }) { Icon(Icons.Filled.Refresh, "Aktualisieren") }
                    IconButton(onClick = { vm.addShutter() }) { Icon(Icons.Filled.Add, "Rollladen hinzufügen") }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OpenAllButton(busy = vm.groupBusy) { vm.runOnAll("Alle öffnen") { c, id -> c.open(id) } }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button3D(
                    "Alle stoppen", Icons.Filled.Stop, StopRed,
                    Modifier.weight(1f).height(50.dp), horizontal = true, fontSize = 19.sp, iconSize = 26.dp,
                    enabled = !vm.groupBusy,
                ) { vm.runOnAll("Alle stoppen") { c, id -> c.stop(id) } }
                Button3D(
                    "Alle schließen", Icons.Filled.VerticalAlignBottom, DownBlue,
                    Modifier.weight(1f).height(50.dp), horizontal = true, fontSize = 19.sp, iconSize = 26.dp,
                    enabled = !vm.groupBusy,
                ) { vm.runOnAll("Alle schließen") { c, id -> c.close(id) } }
            }

            vm.banner?.let { text ->
                Card(
                    onClick = { vm.banner = null },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                ) { Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
            }

            if (vm.autoLocked) LockBanner(vm, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

            // Querformat: 4 Spalten × 3 Reihen = 12 Rollläden auf einen Blick, weitere durch Wischen
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val landscape = maxWidth > maxHeight
                LazyVerticalGrid(
                    columns = if (landscape) GridCells.Fixed(4) else GridCells.Adaptive(minSize = 300.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(vm.shutters, key = { it.id }) { s ->
                        ShutterCard(s, vm.status[s.id], onClick = { onEdit(s.id) }, onCommand = { op -> vm.command(s, op) })
                    }
                }
            }
        }
    }
}

/** Die hervorgehobene Schaltfläche: öffnet sofort alle Rollläden. */
@Composable
fun OpenAllButton(busy: Boolean, onClick: () -> Unit) {
    Button3D(
        "ALLE ÖFFNEN", Icons.Filled.VerticalAlignTop, OpenGreen,
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp).height(60.dp),
        horizontal = true, fontSize = 24.sp, iconSize = 30.dp, enabled = !busy, busy = busy, radius = 18.dp,
        onClick = onClick,
    )
}

private val UpGreen = Color(0xFF2E7D32)
private val StopRed = Color(0xFFC62828)
private val DownBlue = Color(0xFF1565C0)
private val FieldHeight = 76.dp

/**
 * Ein Rollladen: Beschriftung (Name, Status) über dem Tastenfeld.
 * Mit IP füllen Auf/Stop/Ab das ganze Tastenfeld; ohne IP führt das Feld zur Konfiguration.
 * Die Beschriftung öffnet immer die Konfiguration.
 */
@Composable
private fun ShutterCard(
    s: Shutter,
    status: Result<CoverStatus>?,
    onClick: () -> Unit,
    onCommand: (suspend (ShellyClient, Int) -> Unit) -> Unit,
) {
    // Kurzer Status in der Zeile der Beschriftung: „0 % offen“ … „100 % offen“
    val statusText = when {
        !s.hasHost -> "nicht eingerichtet"
        status == null -> "…"
        status.isFailure -> "Fehler"
        else -> status.getOrNull()!!.let { st -> st.position?.let { "$it % offen" } ?: st.stateText }
    }
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            // Beschriftung und Status in einer Zeile über dem Tastenfeld
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    s.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    statusText, maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                    color = if (status?.isFailure == true) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Filled.Settings, "Einstellungen", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(6.dp))

            // Tastenfeld
            if (s.hasHost) {
                Row(Modifier.fillMaxWidth().height(FieldHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button3D("Auf", Icons.Filled.KeyboardArrowUp, UpGreen, Modifier.weight(1f).fillMaxHeight(),
                        fontSize = 15.sp, iconSize = 28.dp) {
                        onCommand { c, id -> c.open(id) }
                    }
                    Button3D("Stop", Icons.Filled.Stop, StopRed, Modifier.weight(1f).fillMaxHeight(),
                        fontSize = 15.sp, iconSize = 28.dp) {
                        onCommand { c, id -> c.stop(id) }
                    }
                    Button3D("Ab", Icons.Filled.KeyboardArrowDown, DownBlue, Modifier.weight(1f).fillMaxHeight(),
                        fontSize = 15.sp, iconSize = 28.dp) {
                        onCommand { c, id -> c.close(id) }
                    }
                }
            } else {
                Box(
                    Modifier.fillMaxWidth().height(FieldHeight).clip(RoundedCornerShape(14.dp))
                        .border(2.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .clickable(onClick = onClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Keine IP-Adresse – tippen zum Einrichten",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
        }
    }
}

/** Taste mit 3D-Effekt: Verlauf hell → dunkel, Lichtkante, Schatten; beim Drücken sinkt sie ein. */
@Composable
internal fun Button3D(
    label: String,
    icon: ImageVector,
    base: Color,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
    fontSize: TextUnit = 18.sp,
    iconSize: Dp = 40.dp,
    enabled: Boolean = true,
    busy: Boolean = false,
    radius: Dp = 14.dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(radius)
    val light = lerp(base, Color.White, 0.30f)
    val dark = lerp(base, Color.Black, 0.35f)
    Box(
        modifier
            .graphicsLayer {
                translationY = if (pressed) 3.dp.toPx() else 0f
                alpha = if (enabled || busy) 1f else 0.5f
            }
            .shadow(if (pressed) 1.dp else 8.dp, shape)
            .clip(shape)
            .background(Brush.verticalGradient(if (pressed) listOf(dark, base) else listOf(light, base, dark)))
            .border(
                1.5.dp,
                Brush.verticalGradient(
                    if (pressed) listOf(Color.Black.copy(alpha = 0.35f), Color.White.copy(alpha = 0.25f))
                    else listOf(Color.White.copy(alpha = 0.65f), Color.Black.copy(alpha = 0.35f))
                ),
                shape,
            )
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val iconContent: @Composable () -> Unit = {
            if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(iconSize - 4.dp))
            else Icon(icon, null, tint = Color.White, modifier = Modifier.size(iconSize))
        }
        if (horizontal) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                iconContent()
                Spacer(Modifier.width(12.dp))
                Text(label, color = Color.White, fontSize = fontSize, fontWeight = FontWeight.Black)
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                iconContent()
                Text(label, color = Color.White, fontSize = fontSize, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun ShutterEditScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val s = vm.shutter(id)
    if (s == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val scope = rememberCoroutineScope()
    var testResult by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableFloatStateOf(50f) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(s.name) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                actions = {
                    IconButton(onClick = { vm.deleteShutter(id); onBack() }) { Icon(Icons.Filled.Delete, "Löschen") }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(s.name, { vm.updateShutter(s.copy(name = it)) },
                label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(s.host, { vm.updateShutter(s.copy(host = it.trim())) },
                label = { Text("IP-Adresse oder Hostname") }, placeholder = { Text("192.168.178.41") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(s.password, { vm.updateShutter(s.copy(password = it)) },
                label = { Text("Passwort (falls am Shelly gesetzt)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Cover-ID: ${s.coverId}", Modifier.weight(1f))
                OutlinedButton(onClick = { vm.updateShutter(s.copy(coverId = (s.coverId - 1).coerceAtLeast(0))) }) { Text("−") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { vm.updateShutter(s.copy(coverId = (s.coverId + 1).coerceAtMost(1))) }) { Text("+") }
            }
            Text(
                "Tipp: Im Router für jeden Shelly eine feste IP vergeben. Der Shelly muss im Cover-Modus " +
                    "betrieben und kalibriert sein. Cover-ID ist beim 2PM Gen3/Gen4 normalerweise 0.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(onClick = {
                testResult = "Verbinde …"
                scope.launch {
                    testResult = try {
                        val info = s.client().deviceInfo()
                        val st = s.client().status(s.coverId)
                        "✓ ${info.optString("model", "Shelly")} · Firmware ${info.optString("ver", "?")} · ${st.stateText}"
                    } catch (e: Exception) {
                        "✗ ${e.message}"
                    }
                }
            }, enabled = s.hasHost) { Text("Verbindung testen") }
            testResult?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

            Text("Position anfahren: ${target.toInt()} % offen", style = MaterialTheme.typography.titleSmall)
            Slider(value = target, onValueChange = { target = it }, valueRange = 0f..100f, steps = 19)
            OutlinedButton(onClick = { vm.command(s) { c, cid -> c.goTo(target.toInt(), cid) } }, enabled = s.hasHost) {
                Text("Auf ${target.toInt()} % fahren")
            }
        }
    }
}
