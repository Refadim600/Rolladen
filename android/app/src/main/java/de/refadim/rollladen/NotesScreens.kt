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
            }
            Spacer(Modifier.height(16.dp))
            if (vm.notes.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Keine Notizen.\n„Neue Notiz“ zum Schreiben mit Finger oder Eingabestift,\n„Text“ für die Bildschirmtastatur.",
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
    shown?.let { n ->
        NoteViewer(vm, n, onClose = { shown = null }) {
            vm.deleteNote(n.id)
            shown = null
        }
    }
}

@Composable
private fun NoteContent(vm: AppViewModel, n: Note, big: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.background(Color(0xFFFFFDE7)), contentAlignment = Alignment.Center) {
        if (n.type == NoteType.INK) {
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
