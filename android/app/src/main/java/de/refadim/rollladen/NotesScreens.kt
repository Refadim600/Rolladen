package de.refadim.rollladen

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import android.media.AudioManager
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val noteTime = DateTimeFormatter.ofPattern("EE dd.MM., HH:mm 'Uhr'", Locale.GERMAN)
private fun noteTimeText(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(noteTime)

/** Stiftfarben */
private val penColors = listOf(
    Color(0xFF111111) to "Schwarz",
    Color(0xFF1565C0) to "Blau",
    Color(0xFFC62828) to "Rot",
    Color(0xFF2E7D32) to "Grün",
)

/** Ein Strich der Handschrift (Koordinaten in Pixeln der Schreibfläche) */
private data class InkStroke(val points: List<Offset>, val color: Color, val width: Float)

/** Seite „Notizen“ im Ruhebildschirm: Pinnwand mit allen Notizen und Knopf für eine neue Notiz */
@Composable
fun NotesPage(vm: AppViewModel) {
    var editor by remember { mutableStateOf<NoteType?>(null) }
    var shown by remember { mutableStateOf<Note?>(null) }
    var recording by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) recording = true
    }
    fun startVoice() {
        VoicePlayer.stop()
        if (ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) recording = true
        else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF2B2B2B))) {
        Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Notizen", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Button(onClick = { editor = NoteType.INK }, modifier = Modifier.height(52.dp)) {
                    Icon(Icons.Filled.Draw, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Neue Notiz", fontSize = 18.sp)
                }
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = { editor = NoteType.TEXT }, modifier = Modifier.height(52.dp)) {
                    Icon(Icons.Filled.Keyboard, null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("Text", fontSize = 18.sp, color = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = { startVoice() }, modifier = Modifier.height(52.dp)) {
                    Icon(Icons.Filled.Mic, null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("Sprachnachricht", fontSize = 18.sp, color = Color.White)
                }
            }
            Spacer(Modifier.height(10.dp))
            AudioControls(vm)
            Spacer(Modifier.height(10.dp))
            if (vm.notes.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Keine Notizen.\n„Neue Notiz“ zum Schreiben mit Finger oder Eingabestift,\n„Text“ für die Bildschirmtastatur,\n„Sprachnachricht“ zum Aufsprechen.",
                        color = Color.White.copy(alpha = 0.7f), fontSize = 18.sp, textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 260.dp),
                    contentPadding = PaddingValues(bottom = 110.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(vm.notes, key = { it.id }) { n -> NoteCard(vm, n) { shown = n } }
                }
            }
        }
    }

    editor?.let { type ->
        // Dialoge sind eigene Fenster: Bedienung dort selbst melden, damit das Display nachts nicht ausgeht
        if (type == NoteType.INK) InkEditor(onActivity = { vm.touch() }, onCancel = { editor = null }) { bmp ->
            vm.addInkNote(bmp)
            editor = null
        } else TextEditor(onActivity = { vm.touch() }, onCancel = { editor = null }) { text, color ->
            vm.addTextNote(text, color)
            editor = null
        }
    }
    if (recording) VoiceEditor(vm, onClose = { recording = false })
    // immer die aktuelle Fassung zeigen (Texterkennung läuft evtl. noch)
    shown?.let { s0 -> vm.notes.find { it.id == s0.id } }?.let { n ->
        NoteViewer(vm, n, onClose = { shown = null }) {
            vm.deleteNote(n.id)
            shown = null
        }
    }
}

@Composable
private fun NoteContent(vm: AppViewModel, n: Note, big: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.background(Color(0xFFFFFDE7)), contentAlignment = Alignment.Center) {
        if (n.type == NoteType.VOICE) {
            VoiceContent(vm, n, big)
        } else if (n.type == NoteType.INK) {
            AsyncImage(
                model = vm.noteFile(n), contentDescription = "Notiz", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                n.text, color = Color(n.color), fontSize = if (big) 40.sp else 22.sp, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(if (big) 32.dp else 14.dp),
            )
        }
    }
}

@Composable
private fun NoteCard(vm: AppViewModel, n: Note, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick) {
        Column {
            NoteContent(vm, n, big = false, modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f))
            Text(
                noteTimeText(n.createdAt), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun NoteViewer(vm: AppViewModel, n: Note, onClose: () -> Unit, onDelete: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(24.dp), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(noteTimeText(n.createdAt), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Löschen")
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Schließen") }
                }
                Spacer(Modifier.height(12.dp))
                NoteContent(vm, n, big = true, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)))
            }
        }
    }
}

/** Schreibfläche für Handschrift (Finger oder kapazitiver Eingabestift) */
@Composable
private fun InkEditor(onActivity: () -> Unit, onCancel: () -> Unit, onSave: (Bitmap) -> Unit) {
    var strokes by remember { mutableStateOf(listOf<InkStroke>()) }
    var current by remember { mutableStateOf(listOf<Offset>()) }
    var color by remember { mutableStateOf(penColors.first().first) }
    var thick by remember { mutableStateOf(false) }
    var eraser by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val paper = Color.White
    val penWidth = when {
        eraser -> 48f
        thick -> 14f
        else -> 6f
    }
    val penColor = if (eraser) paper else color

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF2B2B2B)) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                // Werkzeugleiste
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    penColors.forEach { (c, name) ->
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(c)
                                .border(if (!eraser && color == c) 4.dp else 1.dp, Color.White, CircleShape)
                                .clickable { color = c; eraser = false }
                        ) { Text("", Modifier.align(Alignment.Center)) }
                    }
                    Spacer(Modifier.width(8.dp))
                    FilterChip(selected = !thick && !eraser, onClick = { thick = false; eraser = false }, label = { Text("Fein") })
                    FilterChip(selected = thick && !eraser, onClick = { thick = true; eraser = false }, label = { Text("Dick") })
                    FilterChip(selected = eraser, onClick = { eraser = !eraser }, label = { Text("Radierer") },
                        leadingIcon = { Icon(Icons.Filled.AutoFixNormal, null) })
                    IconButton(onClick = { if (strokes.isNotEmpty()) strokes = strokes.dropLast(1) }) {
                        Icon(Icons.AutoMirrored.Filled.Undo, "Rückgängig", tint = Color.White)
                    }
                    TextButton(onClick = { strokes = emptyList() }) { Text("Alles löschen", color = Color.White) }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = onCancel) { Text("Abbrechen", color = Color.White) }
                    Button(
                        onClick = { if (size.width > 0 && strokes.isNotEmpty()) onSave(render(strokes, size, paper)) },
                        enabled = strokes.isNotEmpty(),
                    ) { Text("Speichern") }
                }
                Spacer(Modifier.height(10.dp))
                // Schreibfläche
                Canvas(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(paper)
                        .onSizeChanged { size = it }
                        .pointerInput(penColor, penWidth) {
                            detectTapGestures { p ->
                                onActivity()
                                strokes = strokes + InkStroke(listOf(p), penColor, penWidth)
                            }
                        }
                        .pointerInput(penColor, penWidth) {
                            detectDragGestures(
                                onDragStart = { p -> current = listOf(p) },
                                onDragEnd = {
                                    if (current.isNotEmpty()) strokes = strokes + InkStroke(current, penColor, penWidth)
                                    current = emptyList()
                                },
                                onDragCancel = { current = emptyList() },
                            ) { change, _ ->
                                change.consume()
                                onActivity()
                                current = current + change.position
                            }
                        }
                ) {
                    (strokes + listOfNotNull(current.takeIf { it.isNotEmpty() }?.let { InkStroke(it, penColor, penWidth) }))
                        .forEach { s ->
                            if (s.points.size == 1) {
                                drawCircle(s.color, radius = s.width / 2f, center = s.points[0])
                            } else {
                                val path = Path().apply {
                                    moveTo(s.points[0].x, s.points[0].y)
                                    for (i in 1 until s.points.size) lineTo(s.points[i].x, s.points[i].y)
                                }
                                drawPath(path, s.color, style = Stroke(width = s.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                }
            }
        }
    }
}

/** Zeichnet die Striche in ein Bild (für das Speichern als PNG) */
private fun render(strokes: List<InkStroke>, size: IntSize, paper: Color): Bitmap {
    val bmp = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    c.drawColor(paper.toArgb())
    val paint = android.graphics.Paint().apply {
        isAntiAlias = true
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    for (s in strokes) {
        paint.color = s.color.toArgb()
        paint.strokeWidth = s.width
        if (s.points.size == 1) {
            paint.style = android.graphics.Paint.Style.FILL
            c.drawCircle(s.points[0].x, s.points[0].y, s.width / 2f, paint)
            paint.style = android.graphics.Paint.Style.STROKE
        } else {
            val p = android.graphics.Path()
            p.moveTo(s.points[0].x, s.points[0].y)
            for (i in 1 until s.points.size) p.lineTo(s.points[i].x, s.points[i].y)
            c.drawPath(p, paint)
        }
    }
    return bmp
}

/** Textnotiz über die Bildschirmtastatur */
@Composable
private fun TextEditor(onActivity: () -> Unit, onCancel: () -> Unit, onSave: (String, Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(penColors.first().first) }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF2B2B2B)) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    penColors.forEach { (c, _) ->
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(c)
                                .border(if (color == c) 4.dp else 1.dp, Color.White, CircleShape)
                                .clickable { color = c }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = onCancel) { Text("Abbrechen", color = Color.White) }
                    Button(onClick = { onSave(text.trim(), color.toArgb()) }, enabled = text.isNotBlank()) { Text("Speichern") }
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it; onActivity() },
                    placeholder = { Text("Mitteilung eingeben …") },
                    textStyle = MaterialTheme.typography.headlineMedium.copy(color = color),
                    modifier = Modifier.fillMaxWidth().height(260.dp).background(Color(0xFFFFFDE7), RoundedCornerShape(8.dp)),
                )
            }
        }
    }
}

private fun durationText(ms: Long): String {
    val s = (ms + 500) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** Inhalt einer Sprachnachricht: Abspielknopf, Länge, erkannter Text */
@Composable
private fun VoiceContent(vm: AppViewModel, n: Note, big: Boolean) {
    val playing = VoicePlayer.playingId == n.id
    val dark = Color(0xFF3E2723)
    Column(
        Modifier.fillMaxSize().padding(if (big) 28.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(if (big) 88.dp else 56.dp).clip(CircleShape)
                    .background(if (playing) Color(0xFFC62828) else Color(0xFF1565C0))
                    .clickable { VoicePlayer.toggle(n.id, vm.voiceFile(n.id)) { vm.markHeard(n.id) } },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, if (playing) "Stopp" else "Abspielen",
                    tint = Color.White, modifier = Modifier.size(if (big) 56.dp else 36.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Filled.Mic, null, tint = dark)
            Text(durationText(n.durationMs), color = dark, fontSize = if (big) 28.sp else 20.sp, fontWeight = FontWeight.Bold)
            if (!n.heard) {
                Spacer(Modifier.width(10.dp))
                Text(
                    "NEU", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFC62828)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(if (big) 20.dp else 8.dp))
        when {
            n.transcribing -> Text("Text wird erkannt …", color = dark.copy(alpha = 0.6f), fontStyle = FontStyle.Italic, fontSize = if (big) 24.sp else 16.sp)
            n.text.isNotBlank() -> Text(
                n.text, color = Color(0xFF111111), fontSize = if (big) 32.sp else 18.sp, textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis, maxLines = if (big) 12 else 4,
            )
            else -> Text(n.info.ifBlank { "Kein Text erkannt" }, color = dark.copy(alpha = 0.6f), fontStyle = FontStyle.Italic, fontSize = if (big) 20.sp else 14.sp, textAlign = TextAlign.Center)
        }
        if (big && !n.transcribing) {
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { vm.transcribe(n.id) }) {
                Icon(Icons.Filled.Refresh, null)
                Spacer(Modifier.width(6.dp))
                Text("Text erneut erkennen")
            }
        }
    }
}

/** Aufnahme: antippen startet, nochmal antippen beendet (höchstens 2 Minuten) */
@Composable
private fun VoiceEditor(vm: AppViewModel, onClose: () -> Unit) {
    val id = remember { java.util.UUID.randomUUID().toString() }
    val file = remember { vm.voiceFile(id) }
    val rec = remember { VoiceRecorder(file) { vm.display.micGainPercent / 100f } }
    var state by remember { mutableStateOf(0) } // 0 bereit, 1 läuft, 2 fertig
    var elapsed by remember { mutableStateOf(0L) }
    var failed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    fun stopRec() { if (state == 1) { rec.stop(); state = 2 } }

    LaunchedEffect(state) {
        while (state == 1) {
            elapsed = System.currentTimeMillis() - rec.startedAt
            vm.touch()
            if (elapsed >= VOICE_MAX_MS) stopRec()
            delay(200)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            rec.stop()
            if (VoicePlayer.playingId == id) VoicePlayer.stop()
            if (!saved) file.delete()
        }
    }

    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF2B2B2B)) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    when (state) { 0 -> "Zum Aufnehmen antippen"; 1 -> "Aufnahme läuft – zum Beenden antippen"; else -> "Aufnahme fertig" },
                    color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(28.dp))
                Box(
                    Modifier.size(160.dp).clip(CircleShape)
                        .background(if (state == 1) Color(0xFFC62828) else Color(0xFF555555))
                        .border(4.dp, Color.White, CircleShape)
                        .clickable {
                            when (state) {
                                0 -> { failed = !rec.start(); if (!failed) state = 1 }
                                1 -> stopRec()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (state == 1) Icons.Filled.Stop else Icons.Filled.Mic, null, tint = Color.White, modifier = Modifier.size(80.dp))
                }
                Spacer(Modifier.height(24.dp))
                val shownMs = if (state == 2) rec.durationMs else elapsed
                Text("${durationText(shownMs)} / ${durationText(VOICE_MAX_MS)}", color = Color.White, fontSize = 24.sp)
                if (state == 1) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { (rec.level * 3f).coerceIn(0f, 1f) }, modifier = Modifier.width(320.dp).height(10.dp))
                }
                if (failed) {
                    Spacer(Modifier.height(12.dp))
                    Text("Mikrofon konnte nicht gestartet werden.", color = Color(0xFFFF8A80), fontSize = 18.sp)
                }
                Spacer(Modifier.height(28.dp))
                AudioControls(vm, Modifier.width(900.dp))
                Spacer(Modifier.height(28.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    OutlinedButton(onClick = { stopRec(); onClose() }, modifier = Modifier.height(56.dp)) {
                        Text("Verwerfen", color = Color.White, fontSize = 18.sp)
                    }
                    if (state == 2) {
                        OutlinedButton(onClick = { VoicePlayer.toggle(id, file) }, modifier = Modifier.height(56.dp)) {
                            val p = VoicePlayer.playingId == id
                            Icon(if (p) Icons.Filled.Stop else Icons.Filled.PlayArrow, null, tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text(if (p) "Stopp" else "Anhören", color = Color.White, fontSize = 18.sp)
                        }
                        OutlinedButton(onClick = { VoicePlayer.stop(); elapsed = 0; state = 0 }, modifier = Modifier.height(56.dp)) {
                            Text("Neu aufnehmen", color = Color.White, fontSize = 18.sp)
                        }
                        Button(
                            onClick = {
                                VoicePlayer.stop()
                                saved = true
                                vm.addVoiceNote(id, rec.durationMs)
                                onClose()
                            },
                            enabled = rec.durationMs > 500,
                            modifier = Modifier.height(56.dp),
                        ) { Text("Speichern", fontSize = 18.sp) }
                    }
                }
            }
        }
    }
}

/** Regler für Lautsprecher-Lautstärke (Medien) und Mikrofon-Verstärkung, je mit −/+ */
@Composable
fun AudioControls(vm: AppViewModel, modifier: Modifier = Modifier.fillMaxWidth()) {
    val ctx = LocalContext.current
    val am = remember { ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var vol by remember { mutableStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    // Änderungen über die Lautstärketasten des Tablets übernehmen
    LaunchedEffect(Unit) {
        while (true) { delay(1500); vol = am.getStreamVolume(AudioManager.STREAM_MUSIC) }
    }
    fun setVol(v: Int) {
        val c = v.coerceIn(0, maxVol)
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, c, 0) }
        vol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
    }
    val gain = vm.display.micGainPercent
    fun setGain(g: Int) = vm.updateDisplay(vm.display.copy(micGainPercent = g.coerceIn(50, 400)))

    Row(modifier, horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
        LevelControl(
            Modifier.weight(1f), Icons.AutoMirrored.Filled.VolumeUp, "Lautstärke",
            "${vol * 100 / maxVol} %", vol.toFloat(), 0f..maxVol.toFloat(), maxVol - 1,
            onMinus = { setVol(vol - 1) }, onPlus = { setVol(vol + 1) },
        ) { setVol(Math.round(it)) }
        LevelControl(
            Modifier.weight(1f), Icons.Filled.Mic, "Mikrofon",
            "$gain %", gain.toFloat(), 50f..400f, 13,
            onMinus = { setGain(gain - 25) }, onPlus = { setGain(gain + 25) },
        ) { setGain((Math.round(it / 25f) * 25)) }
    }
}

@Composable
private fun LevelControl(
    modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onChange: (Float) -> Unit,
) {
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF3A3A3A)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, label, tint = Color.White)
        Spacer(Modifier.width(6.dp))
        Text(valueText, color = Color.White, fontSize = 16.sp, modifier = Modifier.width(56.dp))
        IconButton(onClick = onMinus) { Icon(Icons.Filled.Remove, "$label leiser", tint = Color.White) }
        Slider(
            value = value, onValueChange = onChange, valueRange = range, steps = steps.coerceAtLeast(0),
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color(0xFF64B5F6)),
        )
        IconButton(onClick = onPlus) { Icon(Icons.Filled.Add, "$label lauter", tint = Color.White) }
    }
}
