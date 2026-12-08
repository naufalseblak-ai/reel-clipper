package com.naufalseblak.reelclipper.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem.ClippingConfiguration
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * Layar editor: preview video, trim manual dengan slider,
 * pilihan durasi klip, export, dan bagi jadi beberapa klip.
 */
@Composable
fun EditorScreen(viewModel: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val videoUri by viewModel.videoUri.collectAsState()
    val durationMs by viewModel.videoDurationMs.collectAsState()
    val exportProgress by viewModel.exportProgress.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val pendingTrim by viewModel.pendingTrim.collectAsState()

    val durationSec = (durationMs / 1000f).coerceAtLeast(1f)
    var range by remember { mutableStateOf(0f..durationSec) }
    var chunkChoice by remember { mutableStateOf(30_000L) } // 15 detik / 30 detik / bebas

    // Kalau datang dari layar viral (Preview kandidat), pakai rentang itu.
    LaunchedEffect(pendingTrim) {
        val trim = viewModel.consumePendingTrim()
        if (trim != null) {
            range = (trim.first / 1000f).coerceIn(0f, durationSec)..(trim.second / 1000f).coerceIn(0f, durationSec)
        }
    }

    val player = remember {
        ExoPlayer.Builder(context).build()
    }
    DisposableEffect(videoUri, range) {
        val uri = videoUri
        if (uri != null) {
            val item = MediaItem.Builder()
                .setUri(uri)
                .setClippingConfiguration(
                    ClippingConfiguration.Builder()
                        .setStartPositionMs((range.start * 1000).toLong())
                        .setEndPositionMs((range.endInclusive * 1000).toLong())
                        .build()
                )
                .build()
            player.setMediaItem(item)
            player.prepare()
            player.play()
        }
        onDispose { player.stop() }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Edit Klip", style = MaterialTheme.typography.headlineSmall)

        if (videoUri != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                    }
                },
                modifier = Modifier.fillMaxWidth().aspectRatio(9f / 16f)
            )
        } else {
            Text("Belum ada video. Kembali dan pilih video dulu.")
        }

        Text("Awal: ${range.start.toInt()} dtk — Akhir: ${range.endInclusive.toInt()} dtk")
        RangeSlider(
            value = range,
            onValueChange = { range = it },
            valueRange = 0f..durationSec,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Durasi tiap klip saat dibagi:")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = chunkChoice == 15_000L,
                onClick = { chunkChoice = 15_000L },
                label = { Text("15 detik") }
            )
            FilterChip(
                selected = chunkChoice == 30_000L,
                onClick = { chunkChoice = 30_000L },
                label = { Text("30 detik") }
            )
            FilterChip(
                selected = chunkChoice == 0L,
                onClick = { chunkChoice = 0L },
                label = { Text("Bebas (sesuai slider)") }
            )
        }

        Button(
            onClick = {
                viewModel.exportRange(
                    context,
                    (range.start * 1000).toLong(),
                    (range.endInclusive * 1000).toLong()
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Export Klip Ini (9:16)") }

        OutlinedButton(
            onClick = {
                val chunk = if (chunkChoice == 0L) {
                    ((range.endInclusive - range.start) * 1000).toLong()
                } else chunkChoice
                viewModel.splitRange(
                    context,
                    (range.start * 1000).toLong(),
                    (range.endInclusive * 1000).toLong(),
                    chunk
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Bagi Jadi Beberapa Klip") }

        exportProgress?.let { p ->
            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
            Text("Mengekspor... ${(p * 100).toInt()}%")
        }
        if (statusMessage.isNotBlank()) Text(statusMessage)

        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Kembali") }
    }
}
