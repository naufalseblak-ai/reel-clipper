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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.naufalseblak.reelclipper.model.ClipItem

@Composable
fun HomeScreen(
    viewModel: AppViewModel,
    onOpenEditor: () -> Unit,
    onOpenViral: () -> Unit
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
                "Potong video jadi klip Reels 15-30 detik. 100% gratis, tanpa API key, semua diproses di HP.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { pickVideo.launch("video/*") },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Pilih Video dari Galeri") }
        }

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
