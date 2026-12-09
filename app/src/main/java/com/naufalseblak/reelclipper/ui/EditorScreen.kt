package com.naufalseblak.reelclipper.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.naufalseblak.reelclipper.model.AppColor
import com.naufalseblak.reelclipper.model.AppFont
import com.naufalseblak.reelclipper.model.OutputRatio
import com.naufalseblak.reelclipper.model.SubtitlePosition
import com.naufalseblak.reelclipper.model.SubtitleSize
import com.naufalseblak.reelclipper.model.WatermarkMode
import com.naufalseblak.reelclipper.model.WatermarkPosition

/**
 * Layar editor: preview video, trim manual dengan slider,
 * pilihan durasi klip, export, dan bagi jadi beberapa klip.
 * v2: pilihan rasio output, watermark (tulisan/logo), dan subtitle Gemini.
 */
@Composable
fun EditorScreen(viewModel: AppViewModel, onBack: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val videoUri by viewModel.videoUri.collectAsState()
    val videoIsHls by viewModel.videoIsHls.collectAsState()
    val durationMs by viewModel.videoDurationMs.collectAsState()
    val exportProgress by viewModel.exportProgress.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val pendingTrim by viewModel.pendingTrim.collectAsState()
    val options by viewModel.exportOptions.collectAsState()
    val subtitleEntries by viewModel.subtitleEntries.collectAsState()
    val subtitleStatus by viewModel.subtitleStatus.collectAsState()
    val hasGeminiKey by viewModel.hasGeminiKey.collectAsState()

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

    val pickLogo = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { logoUri: Uri? ->
        if (logoUri != null) {
            viewModel.updateWatermark(options.watermark.copy(logoUri = logoUri))
        }
    }

    // Preview player: sumber bisa URL stream YouTube (v2) atau file galeri.
    val player = remember {
        ExoPlayer.Builder(context).build()
    }
    DisposableEffect(videoUri, videoIsHls, range) {
        val uri = videoUri
        if (uri != null) {
            val itemBuilder = MediaItem.Builder().setUri(uri)
            if (videoIsHls) itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            val item = itemBuilder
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

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Edit Klip", style = MaterialTheme.typography.headlineSmall)
        }

        item {
            if (videoUri != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            this.player = player
                            useController = true
                            // Isi kotak preview sampai penuh (crop tengah) supaya
                            // preview sama dengan hasil export yang di-crop.
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        }
                    },
                    modifier = Modifier.fillMaxWidth().aspectRatio(options.ratio.ratio)
                )
            } else {
                Text("Belum ada video. Kembali dan pilih video dulu.")
            }
        }

        item {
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
            ) { Text("Export Klip Ini") }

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
        }

        // v2 — pilihan rasio output.
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Rasio Output", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutputRatio.entries.forEach { ratio ->
                            FilterChip(
                                selected = options.ratio == ratio,
                                onClick = { viewModel.updateRatio(ratio) },
                                label = { Text(ratio.label) }
                            )
                        }
                    }
                    Text(
                        if (options.ratio == OutputRatio.RATIO_9_16) {
                            "9:16 — vertikal, pas untuk Reels / FB Pro."
                        } else {
                            "16:9 — lebar, pas untuk video landscape."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // v2 — watermark (tulisan / logo).
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Watermark", style = MaterialTheme.typography.titleMedium)
                    val watermark = options.watermark
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WatermarkMode.entries.forEach { mode ->
                            FilterChip(
                                selected = watermark.mode == mode,
                                onClick = { viewModel.updateWatermark(watermark.copy(mode = mode)) },
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    if (watermark.mode == WatermarkMode.TEXT || watermark.mode == WatermarkMode.BOTH) {
                        OutlinedTextField(
                            value = watermark.text,
                            onValueChange = {
                                viewModel.updateWatermark(watermark.copy(text = it))
                            },
                            label = { Text("Teks watermark") },
                            placeholder = { Text("contoh: @akunmu") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Font tulisan:", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppFont.all().forEach { font ->
                                FilterChip(
                                    selected = watermark.font == font,
                                    onClick = { viewModel.updateWatermark(watermark.copy(font = font)) },
                                    label = { Text(font.label) }
                                )
                            }
                        }
                        Text("Warna tulisan:", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppColor.all().forEach { color ->
                                FilterChip(
                                    selected = watermark.color == color,
                                    onClick = { viewModel.updateWatermark(watermark.copy(color = color)) },
                                    label = { Text(color.label) }
                                )
                            }
                        }
                    }

                    if (watermark.mode == WatermarkMode.LOGO || watermark.mode == WatermarkMode.BOTH) {
                        Button(onClick = { pickLogo.launch("image/*") }) {
                            Text(
                                if (watermark.logoUri != null) "Ganti Logo" else "Pilih Logo dari Galeri"
                            )
                        }
                        if (watermark.logoUri != null) {
                            Text("Logo sudah dipilih.", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    if (watermark.mode != WatermarkMode.OFF) {
                        Text("Posisi:", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WatermarkPosition.entries.forEach { pos ->
                                FilterChip(
                                    selected = watermark.position == pos,
                                    onClick = { viewModel.updateWatermark(watermark.copy(position = pos)) },
                                    label = { Text(pos.label) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // v2 — subtitle via Gemini (butuh API key).
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Subtitle (Gemini)", style = MaterialTheme.typography.titleMedium)
                    val style = options.subtitleStyle
                    if (!hasGeminiKey) {
                        Text(
                            "Isi API key Gemini (Google AI Studio, gratis) dulu di Pengaturan " +
                                "agar tombol subtitle aktif. Tanpa key, aplikasi tetap jalan normal.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        OutlinedButton(onClick = onOpenSettings) { Text("Buka Pengaturan") }
                    } else {
                        Button(
                            onClick = {
                                viewModel.generateSubtitles(
                                    context,
                                    (range.start * 1000).toLong(),
                                    (range.endInclusive * 1000).toLong()
                                )
                            }
                        ) { Text("Buat Subtitle (Gemini)") }
                        if (subtitleStatus.isNotBlank()) Text(subtitleStatus)
                        if (subtitleEntries.isNotEmpty()) {
                            Text(
                                "Subtitle siap: ${subtitleEntries.size} baris. " +
                                    "Subtitle dibakar saat export.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            OutlinedButton(onClick = { viewModel.clearSubtitles() }) {
                                Text("Hapus Subtitle")
                            }
                        }
                    }

                    Text("Gaya subtitle:", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SubtitleSize.entries.forEach { size ->
                            FilterChip(
                                selected = style.size == size,
                                onClick = { viewModel.updateSubtitleStyle(style.copy(size = size)) },
                                label = { Text(size.label) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SubtitlePosition.entries.forEach { pos ->
                            FilterChip(
                                selected = style.position == pos,
                                onClick = { viewModel.updateSubtitleStyle(style.copy(position = pos)) },
                                label = { Text(pos.label) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppFont.all().forEach { font ->
                            FilterChip(
                                selected = style.font == font,
                                onClick = { viewModel.updateSubtitleStyle(style.copy(font = font)) },
                                label = { Text(font.label) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppColor.all().forEach { color ->
                            FilterChip(
                                selected = style.color == color,
                                onClick = { viewModel.updateSubtitleStyle(style.copy(color = color)) },
                                label = { Text(color.label) }
                            )
                        }
                    }
                }
            }
        }

        item {
            exportProgress?.let { p ->
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                Text("Mengekspor... ${(p * 100).toInt()}%")
            }
            if (statusMessage.isNotBlank()) Text(statusMessage)

            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Kembali") }
            Spacer(Modifier.height(16.dp))
        }
    }
}
