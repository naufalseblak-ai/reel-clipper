package com.naufalseblak.reelclipper.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.naufalseblak.reelclipper.BuildConfig
import com.naufalseblak.reelclipper.model.ClipItem
import com.naufalseblak.reelclipper.youtube.YouTubeFetchState
import com.naufalseblak.reelclipper.youtube.YouTubeQuality

@Composable
fun HomeScreen(
    viewModel: AppViewModel,
    onOpenEditor: () -> Unit,
    onOpenViral: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val videoUri by viewModel.videoUri.collectAsState()
    val videoName by viewModel.videoName.collectAsState()
    val videoDurationMs by viewModel.videoDurationMs.collectAsState()
    val clips by viewModel.clips.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()

    val pickVideo = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "video"
            viewModel.setVideo(context, uri, name)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("ReelClipper", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Potong video YouTube jadi klip Reels 9:16 — cari momen viralnya, " +
                    "tambah subtitle, export siap upload.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("1. Tempel link YouTube, ambil info video", style = MaterialTheme.typography.bodyMedium)
                    Text("2. Cari klip viral pakai Gemini", style = MaterialTheme.typography.bodyMedium)
                    Text("3. Edit 9:16, tambah subtitle, export", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { pickVideo.launch("video/*") },
                    modifier = Modifier.weight(1f)
                ) { Text("Pilih Video dari Galeri") }
                OutlinedButton(onClick = onOpenSettings) { Text("Pengaturan") }
            }
        }

        // v2 — ambil video dari YouTube tanpa download utuh.
        item { YouTubeSection(viewModel = viewModel) }

        if (videoUri != null) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(videoName, style = MaterialTheme.typography.titleMedium)
                        Text("Durasi: ${formatDuration(videoDurationMs)}")
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onOpenEditor) { Text("Edit Manual") }
                            OutlinedButton(onClick = onOpenViral) { Text("Cari Klip Viral") }
                        }
                    }
                }
            }
        }

        if (statusMessage.isNotBlank()) {
            item { Text(statusMessage, style = MaterialTheme.typography.bodyMedium) }
        }

        item {
            Text("Klip Hasil Export", style = MaterialTheme.typography.titleMedium)
            if (clips.isEmpty()) {
                Text("Belum ada klip. Hasil export muncul di sini dan tersimpan di Movies/ReelClipper.")
            }
        }
        items(clips) { clip -> ClipRow(clip = clip, onShare = { viewModel.shareClip(context, clip) }) }
        item {
            Text(
                "ReelClipper v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Bagian YouTube v2: tempel link -> ambil info -> pilih kualitas ->
 * download audio saja -> video siap dianalisis.
 * Video utuh TIDAK PERNAH diunduh; saat export, Transformer hanya
 * mengambil byte rentang klip dari stream yang dipilih.
 */
@Composable
private fun YouTubeSection(viewModel: AppViewModel) {
    val context = LocalContext.current
    val ytState by viewModel.youtubeState.collectAsState()
    var linkText by remember { mutableStateOf("") }
    var selectedQuality by remember { mutableStateOf<YouTubeQuality?>(null) }

    val info = (ytState as? YouTubeFetchState.Ready)?.info
    // Setiap info baru datang, pilih kualitas tertinggi sebagai default.
    LaunchedEffect(info) { selectedQuality = info?.qualities?.firstOrNull() }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Dari YouTube", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tempel link video YouTube. Info video diambil dulu tanpa download, " +
                    "lalu kamu pilih kualitasnya.",
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedTextField(
                value = linkText,
                onValueChange = { linkText = it },
                label = { Text("Link YouTube") },
                placeholder = { Text("https://www.youtube.com/watch?v=...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { viewModel.fetchYouTubeInfo(linkText) },
                enabled = linkText.isNotBlank() && ytState !is YouTubeFetchState.Loading,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Ambil Info Video") }

            when (val state = ytState) {
                is YouTubeFetchState.Loading -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("Mengambil info video...")
                }
                is YouTubeFetchState.Failed -> {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                }
                is YouTubeFetchState.Downloading -> {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Mengunduh audio... ${(state.progress * 100).toInt()}%")
                }
                is YouTubeFetchState.Ready -> {
                    val video = state.info
                    Text(video.title, style = MaterialTheme.typography.titleSmall)
                    if (video.uploader.isNotBlank()) Text("oleh ${video.uploader}")
                    Text("Durasi: ${formatDuration(video.durationMs)}")
                    Text("Pilih kualitas:")
                    if (video.qualities.size == 1 && video.qualities[0].isHls) {
                        Text(
                            "Video ini tidak punya stream gabungan — dipakai HLS, " +
                                "kualitas menyesuaikan koneksi.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        video.qualities.forEach { quality ->
                            FilterChip(
                                selected = selectedQuality == quality,
                                onClick = { selectedQuality = quality },
                                label = { Text(quality.label) }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            selectedQuality?.let { viewModel.prepareYouTubeVideo(context, it) }
                        },
                        enabled = selectedQuality != null,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Siapkan Video") }
                    Text(
                        "Video utuh tidak diunduh — klip yang dipilih nanti " +
                            "diambil langsung dari stream saat export. Audio hanya " +
                            "diunduh kalau kamu pakai cari di HP atau subtitle.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                is YouTubeFetchState.Idle -> Unit
            }
        }
    }
}

@Composable
private fun ClipRow(clip: ClipItem, onShare: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(clip.name, style = MaterialTheme.typography.bodyMedium)
                Text(formatDuration(clip.durationMs), style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = onShare) { Text("Bagikan") }
        }
    }
}

fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return if (minutes > 0) "%d:%02d".format(minutes, seconds) else "${seconds} detik"
}
