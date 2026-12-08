package com.naufalseblak.reelclipper.model

import android.net.Uri

/** Satu klip hasil export yang tersimpan di HP. */
data class ClipItem(
    val name: String,
    val uri: Uri,
    val durationMs: Long,
    val createdAtMs: Long
)

/**
 * Satu kandidat klip viral dari [com.naufalseblak.reelclipper.viral.ViralClipFinder].
 * Skor 0-100, makin tinggi makin berpotensi ramai menurut sinyal on-device.
 */
data class ViralCandidate(
    val startMs: Long,
    val endMs: Long,
    val score: Int,
    val reasons: List<String>,
    val volumeScore: Float,
    val densityScore: Float,
    val motionScore: Float,
    val hookScore: Float,
    val hookWords: List<String>,
    /** Kategori yang dipakai saat kandidat ini ditemukan. */
    val category: ClipCategory = ClipCategory.OTOMATIS,
    /** Skor kata kunci 0..1, hanya bermakna untuk kategori SERIUS. */
    val keywordScore: Float = 0f,
    val matchedKeywords: List<String> = emptyList(),
    /** Waktu puncak tawa (ms) untuk kategori HUMOR, null untuk kategori lain. */
    val laughPeakMs: Long? = null
) {
    val durationMs: Long get() = endMs - startMs
}

/** Status berjalan saat analisis viral, ditampilkan ke user. */
sealed interface ViralProgress {
    data class Analyzing(val message: String) : ViralProgress
    data class Done(val candidates: List<ViralCandidate>) : ViralProgress
    data class Failed(val message: String) : ViralProgress
}
