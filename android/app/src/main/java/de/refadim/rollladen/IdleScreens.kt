package de.refadim.rollladen

import androidx.compose.material3.IconButton

import androidx.compose.material.icons.filled.Remove

import androidx.compose.material.icons.filled.Add

import androidx.compose.foundation.gestures.calculateZoom

import androidx.compose.foundation.gestures.awaitFirstDown

import androidx.compose.foundation.gestures.awaitEachGesture

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.TilesOverlay
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)
private val dateFormat = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN)

/** Hinweis „Automatik gesperrt“ mit dem Freigabe-Button (Rollläden-Seite und Ruhebildschirm) */
@Composable
fun LockBanner(vm: AppViewModel, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFE0B2), contentColor = Color(0xFF4E2600)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, null, Modifier.size(32.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Automatik gesperrt", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Ein Taster wurde betätigt. Die Zeitpläne der Rollläden sind ausgesetzt, die Taster funktionieren weiter.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.width(12.dp))
            Button(onClick = { vm.unlockAll() }, enabled = !vm.unlocking) {
                Text(if (vm.unlocking) "Gebe frei …" else "Automatik freigeben")
            }
        }
    }
}

/** Aktuelle Uhrzeit, aufgefrischt zu jedem Minutenwechsel (angezeigt wird nur HH:mm) */
@Composable
private fun rememberNow(): State<LocalDateTime> = produceState(LocalDateTime.now()) {
    while (true) {
        value = LocalDateTime.now()
        val ms = 60_000L - (value.second * 1000L + value.nano / 1_000_000L)
        delay(ms.coerceIn(200L, 60_000L))
    }
}

private val shadowStyle = TextStyle(shadow = Shadow(Color.Black, Offset(2f, 2f), 8f))

private fun tempText(t: Double?) = t?.let { "%.1f °C".format(Locale.GERMAN, it) } ?: "– °C"

private fun humText(h: Double?) = h?.let { "%.0f %%".format(Locale.GERMAN, it) } ?: "– %"

/** Kurzfassung für die Diashow: „21,3 °C · 45 %“ (+ Batteriehinweis) */
private fun shortReading(r: SensorReading): String =
    tempText(r.temp) + (r.hum?.let { " · " + humText(it) } ?: "") + (if (r.lowBattery) " · Batterie!" else "")

private val ControlGrey = Color(0xFF5F6368)

private sealed interface IdlePage {
    data object Slides : IdlePage
    data object Weather : IdlePage
    data object Notes : IdlePage
    data class Camera(val cam: CameraConfig) : IdlePage
}

/**
 * Ruhebildschirm: Diashow, Wetter und Kameras – im Kreis in beide Richtungen wischbar.
 * Antippen öffnet die Steuerung.
 */
@Composable
fun IdleScreen(vm: AppViewModel) {
    val pages: List<IdlePage> = listOf(IdlePage.Slides, IdlePage.Weather) +
        (if (vm.display.notesEnabled) listOf(IdlePage.Notes) else emptyList()) +
        vm.cameras.filter { it.enabled && it.hasHost }.map { IdlePage.Camera(it) }
    val notesOffset = pages.indexOf(IdlePage.Notes)
    val n = pages.size
    // Sehr viele virtuelle Seiten, Start in der Mitte: so geht es links- und rechtsherum „endlos“ weiter
    val rounds = 10_000
    key(n) {
        val pager = rememberPagerState(initialPage = n * (rounds / 2)) { n * rounds }
        val scope = rememberCoroutineScope()
        // Auf der Diashow wechselt Wischen die Bilder, nicht die Seite
        val onSlides = pages[pager.settledPage.mod(n)] == IdlePage.Slides
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pager, userScrollEnabled = !onSlides, modifier = Modifier.fillMaxSize()) { page ->
                when (val p = pages[page.mod(n)]) {
                    // Antippen: Diashow → Wetter (Seite rechts daneben), Wetter → Diashow (Seite links daneben)
                    IdlePage.Slides -> SlideshowPage(
                        vm,
                        onOpenNotes = if (notesOffset > 0) ({ scope.launch { pager.animateScrollToPage(page + notesOffset) } }) else null,
                    ) { scope.launch { pager.animateScrollToPage(page + 1) } }
                    IdlePage.Notes -> NotesPage(vm)
                    IdlePage.Weather -> WeatherPage(
                        vm,
                        onOpenNotes = if (notesOffset > 0) ({ scope.launch { pager.animateScrollToPage(page + notesOffset - 1) } }) else null,
                    ) { scope.launch { pager.animateScrollToPage(page - 1) } }
                    is IdlePage.Camera -> CameraPage(vm, p.cam, active = pager.settledPage == page)
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) {
                repeat(n) { i ->
                    Box(
                        Modifier.padding(4.dp).size(9.dp).clip(CircleShape)
                            .background(if (pager.currentPage.mod(n) == i) Color.White else Color.White.copy(alpha = 0.4f))
                    )
                }
            }
            // Nur dieser Knopf öffnet die Steuerung
            Button3D(
                "Steuerung", Icons.Filled.Home, ControlGrey,
                Modifier.align(Alignment.BottomEnd).padding(20.dp).height(64.dp).width(210.dp),
                horizontal = true, fontSize = 22.sp, iconSize = 30.dp,
            ) { vm.wake() }
            if (vm.autoLocked) LockBanner(vm, Modifier.align(Alignment.TopCenter).padding(16.dp))
        }
    }
}

@Composable
private fun SlideshowPage(vm: AppViewModel, onOpenNotes: (() -> Unit)? = null, onTap: () -> Unit) {
    val images = vm.display.images
    var index by remember { mutableIntStateOf(0) }
    // Wird bei jedem Wischen erhöht: startet den Timer für den nächsten Bildwechsel neu
    var timerReset by remember { mutableIntStateOf(0) }
    LaunchedEffect(images) { index = 0 }
    LaunchedEffect(images, timerReset) {
        while (images.size > 1) {
            delay(vm.display.intervalSeconds.coerceAtLeast(3) * 1000L)
            index = (index + 1) % images.size
        }
    }
    val swipeThreshold = with(LocalDensity.current) { 60.dp.toPx() }
    val now by rememberNow()

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { onTap() } }
            .pointerInput(images) {
                // Wischen nach links: nächstes Bild, nach rechts: vorheriges Bild
                var dx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onDragEnd = {
                        if (images.size > 1 && kotlin.math.abs(dx) > swipeThreshold) {
                            index = if (dx < 0) (index + 1) % images.size else (index - 1 + images.size) % images.size
                            timerReset++
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    dx += amount
                }
            }
    ) {
        if (images.isEmpty()) {
            Text(
                "Keine Bilder ausgewählt.\nEinstellungen → Ruhebildschirm & Wetter → Ordner wählen",
                color = Color.White, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        } else {
            Crossfade(
                targetState = images[index.coerceIn(0, images.lastIndex)],
                animationSpec = tween(1_200),
                label = "Diashow",
            ) { uri -> SlideImage(uri) }
        }
        // Hinweis auf Notizen: antippen öffnet die Notizseite
        if (onOpenNotes != null) NotesHint(vm, onOpenNotes, Modifier.align(Alignment.TopStart).padding(20.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(28.dp)) {
            Text(now.format(clockFormat), color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Light, style = shadowStyle)
            Text(now.format(dateFormat), color = Color.White, fontSize = 22.sp, style = shadowStyle)
            if (vm.sensors.any) {
                Text(
                    "Innen ${shortReading(vm.indoor)}   Außen ${shortReading(vm.outdoor)}",
                    color = Color.White, fontSize = 20.sp, style = shadowStyle,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/**
 * Ein Bild der Diashow. Querformat füllt den Bildschirm. Hochformat (bzw. Bilder, die schmaler sind als
 * der Bildschirm) wird unverzerrt in voller Höhe gezeigt; die Ränder füllt eine abgedunkelte,
 * unscharfe Vergrößerung desselben Bildes.
 */
@Composable
private fun SlideImage(uri: String) {
    var aspect by remember(uri) { mutableStateOf<Float?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 1f
        val a = aspect
        // Deutlich schmaler als der Bildschirm (z. B. Hochformat auf waagerechtem Tablet): ganz zeigen
        val fit = a != null && a < screenAspect * 0.85f
        if (fit) {
            AsyncImage(
                model = Uri.parse(uri), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(40.dp),
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        AsyncImage(
            model = Uri.parse(uri),
            contentDescription = null,
            contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
            onSuccess = { st ->
                val size = st.painter.intrinsicSize
                if (size.width > 0f && size.height > 0f) aspect = size.width / size.height
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun WeatherPage(vm: AppViewModel, onOpenNotes: (() -> Unit)? = null, onTap: () -> Unit) {
    val now by rememberNow()
    BoxWithConstraints(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
            .pointerInput(Unit) { detectTapGestures { onTap() } }
    ) {
        val landscape = maxWidth > maxHeight
        val info: @Composable (Modifier) -> Unit = { mod ->
            Column(mod.background(MaterialTheme.colorScheme.surface).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(now.format(clockFormat), fontSize = 56.sp, fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(now.format(dateFormat), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface)
                TempTile("Innen", vm.indoor, vm.sensors.indoor.configured, Modifier.fillMaxWidth())
                TempTile("Außen", vm.outdoor, vm.sensors.outdoor.configured, Modifier.fillMaxWidth())
                if (!vm.sensors.any) Text(
                    "Temperaturfühler unter Einstellungen → Ruhebildschirm & Wetter zuordnen.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val map: @Composable (Modifier) -> Unit = { mod ->
            // clipToBounds: die Karte zeichnet bei kleinen Zoomstufen sonst über ihren Bereich hinaus
            Box(mod.clipToBounds()) {
                WeatherMap(vm.settings, vm.display, Modifier.fillMaxSize())
                // Fängt Berührungen ab: die Karte bleibt fest, Wischen wechselt die Seite, Tippen zeigt die Diashow
                // Zwei Finger zusammen-/auseinanderziehen zoomt; ein Finger wischt wie bisher
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures { onTap() } }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var acc = 1f
                                do {
                                    val ev = awaitPointerEvent()
                                    if (ev.changes.count { it.pressed } >= 2) {
                                        acc *= ev.calculateZoom()
                                        ev.changes.forEach { it.consume() }
                                        if (acc > 1.35f) { vm.zoomMap(+1); acc = 1f }
                                        if (acc < 0.74f) { vm.zoomMap(-1); acc = 1f }
                                    }
                                } while (ev.changes.any { it.pressed })
                            }
                        }
                )
                MapZoomButtons(vm, Modifier.align(Alignment.TopEnd).padding(12.dp))
                if (onOpenNotes != null) NotesHint(vm, onOpenNotes, Modifier.align(Alignment.TopStart).padding(16.dp))
            }
        }
        // Fester Bereich für Uhr und Temperaturen, die Karte füllt den Rest – unabhängig vom Zoom
        if (landscape) {
            Row(Modifier.fillMaxSize()) {
                map(Modifier.weight(1f).fillMaxHeight())
                info(Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState()))
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                map(Modifier.weight(1f).fillMaxWidth())
                info(Modifier.fillMaxWidth().height(430.dp).verticalScroll(rememberScrollState()))
            }
        }
    }
}

@Composable
private fun TempTile(label: String, r: SensorReading, configured: Boolean, modifier: Modifier = Modifier) {
    // Symbole in einer linken Spalte, Temperatur und Luftfeuchte bündig untereinander
    val iconColumn = 48.dp
    ElevatedCard(modifier) {
        Column(Modifier.padding(18.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(iconColumn), contentAlignment = Alignment.CenterStart) {
                    Icon(Icons.Filled.Thermostat, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text(tempText(r.temp), fontSize = 44.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
            if (r.hum != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(iconColumn), contentAlignment = Alignment.CenterStart) {
                        Icon(Icons.Filled.WaterDrop, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(humText(r.hum) + " Luftfeuchte", fontSize = 26.sp, maxLines = 1, softWrap = false)
                }
            }
                when {
                    !configured -> {}
                    r.error != null -> Text("Fühler: ${r.error}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                    r.lowBattery -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.BatteryAlert, null, Modifier.size(18.dp), tint = Color(0xFFE65100))
                        Spacer(Modifier.width(4.dp))
                        Text("Batterie schwach (${r.batt} %) – bitte wechseln", style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFE65100), fontWeight = FontWeight.Bold)
                    }
                    r.stale -> Text("Keine aktuelle Messung seit über 30 Minuten", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
        }
    }
}

private val statusTime = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)

/** Karte mit Grundkarte, optional Wolken (EUMETSAT) und Regenradar (DWD oder RainViewer) plus Statuszeile */
@Composable
private fun WeatherMap(settings: AppSettings, display: DisplaySettings, modifier: Modifier) {
    val context = LocalContext.current
    val mapView = remember {
        Configuration.getInstance().apply {
            setUserAgentValue(context.packageName)
            setOsmdroidBasePath(File(context.cacheDir, "osmdroid"))
            setOsmdroidTileCache(File(context.cacheDir, "osmdroid/tiles"))
        }
        MapView(context).apply {
            setMultiTouchControls(false)
            isHorizontalMapRepetitionEnabled = false
            isVerticalMapRepetitionEnabled = false
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setTilesScaledToDpi(true)
        }
    }
    val marker = remember { Marker(mapView).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) } }
    var status by remember { mutableStateOf("Lade Wetterdaten …") }

    // Ohne Standort: Mitte Deutschlands
    val lat = if (settings.hasLocation) settings.latitude else 51.16
    val lon = if (settings.hasLocation) settings.longitude else 10.45
    val zoom = if (display.radarSource == RadarSource.RAINVIEWER)
        display.mapZoom.coerceAtMost(WeatherSources.RAINVIEWER_MAX_ZOOM) else display.mapZoom

    LaunchedEffect(display.baseMap) {
        mapView.setTileSource(TileSourceFactory.MAPNIK)
        mapView.overlayManager.tilesOverlay.setColorFilter(WeatherSources.baseFilter(display.baseMap))
        mapView.invalidate()
    }

    LaunchedEffect(lat, lon, zoom) {
        mapView.controller.setZoom(zoom.toDouble())
        mapView.controller.setCenter(GeoPoint(lat, lon))
        mapView.overlays.remove(marker)
        if (settings.hasLocation) {
            marker.position = GeoPoint(lat, lon)
            mapView.overlays.add(marker)
        }
        mapView.invalidate()
    }

    // Wetterebenen alle 5 Minuten neu laden (neuer Kachel-Cache je Zeitfenster)
    LaunchedEffect(display.radarSource, display.radarLayer, display.showClouds, display.cloudLayer, zoom, lat, lon) {
        var current = listOf<TilesOverlay>()
        var failures = 0
        while (true) {
            val stamp = System.currentTimeMillis() / 300_000
            val probeIndex = WeatherSources.tileIndexAt(lat, lon, zoom)
            val next = mutableListOf<TilesOverlay>()
            val parts = mutableListOf<String>()
            val nowText = LocalDateTime.now().format(statusTime)

            if (display.showClouds) {
                val src = WmsTileSource("EUM-$stamp-${display.cloudLayer}", WeatherSources.EUMETSAT_WMS, display.cloudLayer, stamp)
                val err = WeatherSources.probe(src.getTileURLString(probeIndex))
                parts += if (err == null) "Wolken: $nowText ✓" else "Wolken: Fehler ($err)"
                next += tilesOverlay(context, mapView, src, alpha = 0.6f)
            }
            when (display.radarSource) {
                RadarSource.OFF -> {}
                RadarSource.DWD -> {
                    val src = WmsTileSource("DWD-$stamp-${display.radarLayer}", WeatherSources.DWD_WMS, display.radarLayer, stamp)
                    val err = WeatherSources.probe(src.getTileURLString(probeIndex))
                    parts += if (err == null) "Regen (DWD): $nowText ✓" else "Regen (DWD): Fehler ($err)"
                    next += tilesOverlay(context, mapView, src, alpha = 1f)
                }
                RadarSource.RAINVIEWER -> {
                    try {
                        val frame = WeatherSources.rainViewerFrame()
                        val src = RainViewerTileSource("RV-${frame.time}", frame)
                        val err = WeatherSources.probe(src.getTileURLString(probeIndex))
                        val t = java.time.Instant.ofEpochSecond(frame.time).atZone(settings.zone).format(statusTime)
                        parts += if (err == null) "Regen (RainViewer): Stand $t ✓" else "Regen (RainViewer): Fehler ($err)"
                        next += tilesOverlay(context, mapView, src, alpha = 0.85f)
                    } catch (e: Exception) {
                        parts += "Regen (RainViewer): Fehler (${WeatherSources.errorText(e)})"
                    }
                }
            }
            current.forEach {
                mapView.overlays.remove(it)
                it.onDetach(mapView)
            }
            // Wolken unten, Regen darüber, Markierung zuoberst
            next.forEachIndexed { i, o -> mapView.overlays.add(i, o) }
            current = next
            mapView.invalidate()
            // Bei Fehlern bald erneut versuchen (20 s, 40 s … höchstens 2 min), sonst alle 5 min auffrischen
            val failed = parts.any { it.contains("Fehler") }
            failures = if (failed) failures + 1 else 0
            val wait = if (failed) (20_000L * failures).coerceAtMost(120_000L) else 300_000L
            status = if (parts.isEmpty()) "Keine Wetterebene gewählt"
            else parts.joinToString("  ·  ") + if (failed) "  –  neuer Versuch in ${wait / 1000} s" else ""
            delay(wait)
        }
    }

    DisposableEffect(Unit) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }

    val credits = buildList {
        if (display.radarSource == RadarSource.DWD) add("Radar: Deutscher Wetterdienst")
        if (display.radarSource == RadarSource.RAINVIEWER) add("Weather data by RainViewer")
        if (display.showClouds) add("Satellit: EUMETSAT")
        add(WeatherSources.baseAttribution(display.baseMap))
    }.joinToString(" · ")

    Box(modifier) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        Text(
            status, fontSize = 13.sp, color = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 44.dp)
                .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Text(
            credits, fontSize = 11.sp, color = Color.Black,
            modifier = Modifier.align(Alignment.BottomStart)
                .background(Color.White.copy(alpha = 0.75f)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

private fun tilesOverlay(context: Context, mapView: MapView, src: OnlineTileSourceBase, alpha: Float): TilesOverlay {
    val provider = MapTileProviderBasic(context.applicationContext, src)
    provider.setTileRequestCompleteHandler(mapView.tileRequestCompleteHandler)
    return TilesOverlay(provider, context.applicationContext).apply {
        setLoadingBackgroundColor(android.graphics.Color.TRANSPARENT)
        setLoadingLineColor(android.graphics.Color.TRANSPARENT)
        if (alpha < 1f) setColorFilter(ColorMatrixColorFilter(ColorMatrix().apply { setScale(1f, 1f, 1f, alpha) }))
    }
}

/** Gelbes Schild „n Notizen · m neue Sprachnachrichten“; antippen öffnet die Notizseite */
@Composable
private fun NotesHint(vm: AppViewModel, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    if (vm.notes.isEmpty()) return
    Row(
        modifier.clip(RoundedCornerShape(24.dp))
            .background(Color(0xFFFFF59D)).clickable { onOpen() }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.StickyNote2, null, tint = Color(0xFF3E2723))
        Spacer(Modifier.width(8.dp))
        Text(
            (if (vm.notes.size == 1) "1 Notiz" else "${vm.notes.size} Notizen") +
                vm.notes.count { it.type == NoteType.VOICE && !it.heard }.let {
                    when (it) { 0 -> ""; 1 -> " · 1 neue Sprachnachricht"; else -> " · $it neue Sprachnachrichten" }
                },
            color = Color(0xFF3E2723), fontSize = 20.sp, fontWeight = FontWeight.Bold,
        )
    }
}

/** Tasten +/− zum Zoomen der Wetterkarte; Regen und Wolken zoomen mit */
@Composable
private fun MapZoomButtons(vm: AppViewModel, modifier: Modifier = Modifier) {
    val z = vm.display.mapZoom
    val max = vm.maxMapZoom()
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconButton(onClick = { vm.zoomMap(+1) }, enabled = z < max, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.Add, "Vergrößern", tint = if (z < max) Color.White else Color.Gray, modifier = Modifier.size(32.dp))
        }
        Box(Modifier.width(40.dp).height(1.dp).background(Color.White.copy(alpha = 0.4f)))
        IconButton(onClick = { vm.zoomMap(-1) }, enabled = z > MAP_MIN_ZOOM, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.Remove, "Verkleinern", tint = if (z > MAP_MIN_ZOOM) Color.White else Color.Gray, modifier = Modifier.size(32.dp))
        }
    }
}
