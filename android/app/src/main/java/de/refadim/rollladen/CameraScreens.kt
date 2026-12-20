@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.refadim.rollladen

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/**
 * RTSP-Livebild (ohne Ton). Verbindet über TCP (stabiler im WLAN) und versucht es
 * bei Fehlern alle 5 Sekunden erneut. onStatus: null = Bild läuft, sonst Statustext.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun RtspPlayer(url: String, modifier: Modifier = Modifier, onStatus: (String?) -> Unit) {
    val context = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        val handler = Handler(Looper.getMainLooper())
        val retry = Runnable { player.prepare() }
        val source = RtspMediaSource.Factory()
            .setForceUseRtpTcp(true)
            .setTimeoutMs(8_000)
            .createMediaSource(MediaItem.fromUri(url))
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> onStatus("Verbinde …")
                    Player.STATE_READY -> onStatus(null)
                    else -> {}
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                onStatus("Keine Verbindung (${error.errorCodeName}) – neuer Versuch in 5 s")
                handler.removeCallbacks(retry)
                handler.postDelayed(retry, 5_000)
            }
        }
        player.addListener(listener)
        player.setMediaSource(source)
        player.prepare()
        onStatus("Verbinde …")
        onDispose {
            handler.removeCallbacks(retry)
            player.removeListener(listener)
            player.release()
        }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                this.player = player
            }
        },
        update = { it.player = player },
        modifier = modifier,
    )
}

/** Kameraseite im Ruhebildschirm. Das Bild läuft nur, solange die Seite angezeigt wird. */
@Composable
fun CameraPage(vm: AppViewModel, cam: CameraConfig, active: Boolean) {
    var status by remember(cam.id) { mutableStateOf<String?>("Verbinde …") }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (active) RtspPlayer(cam.rtspUrl(), Modifier.fillMaxSize()) { status = it }
        // Fängt Berührungen ab (Wischen wechselt die Seite); die Steuerung öffnet nur der Knopf
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
        Text(
            cam.name, color = Color.White, fontSize = 20.sp,
            modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
                .background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
        status?.let {
            Text(
                it, color = Color.White, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }
    }
}

/** Einstellungen → Kameras */
@Composable
fun CamerasScreen(vm: AppViewModel, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kameras (Live-Ansicht)") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                actions = { IconButton(onClick = { vm.addCamera() }) { Icon(Icons.Filled.Add, "Kamera hinzufügen") } },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text(
                    "Jede Kamera erscheint im Ruhebildschirm als eigene Seite – Diashow, Wetter und Kameras " +
                        "lassen sich im Kreis in beide Richtungen durchwischen. Das Bild wird nur geladen, " +
                        "solange die Seite sichtbar ist. In der Kamera muss RTSP eingeschaltet sein " +
                        "(Reolink: Einstellungen → Netzwerk → Erweitert → Server-Einstellungen).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(vm.cameras, key = { it.id }) { cam -> CameraCard(vm, cam) }
        }
    }
}

@Composable
private fun CameraCard(vm: AppViewModel, cam: CameraConfig) {
    var preview by remember { mutableStateOf(false) }
    var previewStatus by remember { mutableStateOf<String?>(null) }
    val update: (CameraConfig) -> Unit = { vm.updateCamera(it) }

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(cam.name, { update(cam.copy(name = it)) }, label = { Text("Name") },
                    singleLine = true, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.deleteCamera(cam.id) }) { Icon(Icons.Filled.Delete, "Löschen") }
            }
            OutlinedTextField(cam.host, { update(cam.copy(host = it.trim())) },
                label = { Text("IP-Adresse") }, placeholder = { Text("192.168.178.90") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(cam.user, { update(cam.copy(user = it.trim())) }, label = { Text("Benutzer") },
                    singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(cam.password, { update(cam.copy(password = it)) }, label = { Text("Passwort") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.weight(1f))
            }
            Text("Bildqualität", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StreamQuality.entries.forEach { q ->
                    FilterChip(selected = cam.quality == q && cam.customPath.isBlank(),
                        onClick = { update(cam.copy(quality = q, customPath = "")) }, label = { Text(q.label) })
                }
            }
            Text(
                "Mittel ist für das 11″-Display meist ideal. „Hoch (4K)“ braucht viel WLAN-Bandbreite.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(cam.customPath, { update(cam.copy(customPath = it.trim())) },
                label = { Text("Eigener RTSP-Pfad (optional)") }, placeholder = { Text("z. B. h265Preview_01_main") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Im Ruhebildschirm anzeigen", Modifier.weight(1f))
                Switch(cam.enabled, { update(cam.copy(enabled = it)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { preview = !preview }, enabled = cam.hasHost) {
                    Text(if (preview) "Vorschau beenden" else "Vorschau")
                }
                TextButton(onClick = {}, enabled = false) {
                    Text(if (cam.hasHost) cam.rtspUrl().replace(Regex(":[^:@/]*@"), ":•••@") else "",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (preview && cam.hasHost) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                    RtspPlayer(cam.rtspUrl(), Modifier.fillMaxSize()) { previewStatus = it }
                    previewStatus?.let {
                        Text(it, color = Color.White, textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.Center).padding(12.dp))
                    }
                }
            }
        }
    }
}
