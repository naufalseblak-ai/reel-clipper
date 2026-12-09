package com.naufalseblak.reelclipper.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.naufalseblak.reelclipper.model.ClipCategory
import com.naufalseblak.reelclipper.model.ViralCandidate
import com.naufalseblak.reelclipper.model.ViralProgress
import com.naufalseblak.reelclipper.model.ViralSearchRequest

/**
 * Layar "Cari Klip Viral": dua cara mencari — pakai Gemini (kirim link
 * YouTube langsung, tanpa download audio, butuh API key) atau analisis
 * on-device gratis (tanpa API key, audio diunduh dulu kalau dari YouTube).
 * Tampilkan top 5 kandidat dengan skor 0-100, alasan, Preview & Export.
 *
 * User WAJIB pilih kategori dulu — sinyal viral beda per kategori:
 * - HUMOR: cari tawanya, lalu mundur ke awal ceritanya (setup).
 * - SERIUS / EDUKASI: masukkan kata kunci, dicari bagian "daging"-nya.
 * - OTOMATIS / UMUM: skor lama, tanpa perlu mikir kategori.
 */
@Composable
fun ViralScreen(
    viewModel: AppViewModel,
    onPreviewCandidate: (ViralCandidate) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val videoUri by viewModel.videoUri.collectAsState()
    val hasGeminiKey by viewModel.hasGeminiKey.collectAsState()
    val isYouTube = viewModel.isYouTubeSource
    val viralProgress by viewModel.viralProgress.collectAsState()
    val exportProgress by viewModel.exportProgress.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()

    var selectedCategory by remember { mutableStateOf<ClipCategory?>(null) }
    var keywordsText by remember { mutableStateOf("") }
    val keywords = ViralSearchRequest.parseKeywords(keywordsText)
    val category = selectedCategory
    val canSearch = videoUri != null && category != null &&
        (category != ClipCategory.SERIUS || keywords.isNotEmpty())

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Cari Klip Viral", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Pilih dulu kategorinya, baru aplikasi mencari. " +
                    "Dua cara: pakai Gemini (kirim link YouTube langsung, tanpa download audio — butuh API key) " +
                    "atau cari di HP (gratis, tanpa key, tapi audio diunduh dulu). " +
                    "Hasilnya top 5 kandidat klip 15-30 detik.",
                style = MaterialTheme.typography.bodyMedium
            )
        }

        item {
            Text("1. Pilih kategori (wajib):", style = MaterialTheme.typography.titleMedium)
        }
        items(ClipCategory.all()) { itemCategory ->
            val isSelected = selectedCategory == itemCategory
            Card(
                modifier = Modifier.fillMaxWidth().clickable { selectedCategory = itemCategory }
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(itemCategory.label, style = MaterialTheme.typography.titleMedium)
                        Text(if (isSelected) "Dipilih" else "Pilih", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(itemCategory.description, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        if (category == ClipCategory.HUMOR) {
            item {
                Text(
                    "Akan dicari tawanya, lalu mundur ke awal ceritanya. " +
                        "Klip mulai dari setup, bukan dari tawanya saja.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (category == ClipCategory.SERIUS) {
            item {
                Text("2. Kata kunci (dipisah koma, 3-5 kata):", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = keywordsText,
                    onValueChange = { keywordsText = it },
                    label = { Text("Kata kunci") },
                    placeholder = { Text("contoh: cara, tips, rahasia") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Dicari bagian daging di mana kata kunci ini paling padat dan diikuti penjelasan.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (keywords.isEmpty()) Text("Masukkan minimal 1 kata kunci dulu.")
            }
        }

        item {
            if (isYouTube) {
                Button(
                    onClick = {
                        if (category != null) viewModel.findViralClipsWithGemini(context, category, keywords)
                    },
                    enabled = canSearch,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Cari Klip Viral pakai Gemini") }
                if (!hasGeminiKey) {
                    Text("Butuh API key Gemini — isi dulu di Pengaturan.")
                }
            }
            Button(
                onClick = {
                    if (category != null) viewModel.findViralClips(context, category, keywords)
                },
                enabled = canSearch,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Cari di HP (tanpa API key)") }
            if (videoUri == null) Text("Pilih video dulu di layar utama.")
            else if (category == null) Text("Pilih dulu kategorinya di atas.")
            else if (category == ClipCategory.SERIUS && keywords.isEmpty()) {
                Text("Masukkan kata kunci dulu untuk kategori Serius.")
            }
        }

        when (val progress = viralProgress) {
            is ViralProgress.Analyzing -> item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text(progress.message)
                }
            }
            is ViralProgress.Failed -> item { Text(progress.message) }
            else -> Unit
        }

        val doneCandidates = (viralProgress as? ViralProgress.Done)?.candidates.orEmpty()
        if (doneCandidates.isNotEmpty()) {
            item {
                Text(
                    "Kandidat terbaik — ${doneCandidates.firstOrNull()?.category?.label ?: ""}:",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(
                items = doneCandidates,
                key = { candidate: ViralCandidate -> "${candidate.startMs}-${candidate.endMs}" }
            ) { candidate: ViralCandidate ->
                CandidateCard(
                    candidate = candidate,
                    onPreview = { onPreviewCandidate(candidate) },
                    onExport = {
                        viewModel.exportRange(context, candidate.startMs, candidate.endMs)
                    }
                )
            }
        }

        val exportP = exportProgress
        if (exportP != null) {
            item { Text("Mengekspor... ${(exportP * 100).toInt()}%") }
        }
        if (statusMessage.isNotBlank()) {
            item { Text(statusMessage) }
        }
        item {
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Kembali") }
        }
    }
}

@Composable
private fun CandidateCard(
    candidate: ViralCandidate,
    onPreview: () -> Unit,
    onExport: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Skor ${candidate.score}/100", style = MaterialTheme.typography.titleLarge)
                Text(formatDuration(candidate.durationMs), style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                "${formatDuration(candidate.startMs)} - ${formatDuration(candidate.endMs)}",
                style = MaterialTheme.typography.bodySmall
            )
            if (candidate.category == ClipCategory.SERIUS && candidate.matchedKeywords.isNotEmpty()) {
                Text(
                    "Kata kunci: ${candidate.matchedKeywords.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (candidate.category == ClipCategory.HUMOR && candidate.laughPeakMs != null) {
                Text(
                    "Tawa di ${formatDuration(candidate.laughPeakMs)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            candidate.reasons.forEach { reason ->
                Text("- $reason", style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPreview) { Text("Preview") }
                Button(onClick = onExport) { Text("Export") }
            }
        }
    }
}
