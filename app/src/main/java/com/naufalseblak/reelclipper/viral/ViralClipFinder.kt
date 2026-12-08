package com.naufalseblak.reelclipper.viral

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.naufalseblak.reelclipper.model.ClipCategory
import com.naufalseblak.reelclipper.model.ViralCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Pencari klip viral otomatis — 100% gratis, on-device, tanpa API key.
 *
 * User WAJIB memilih kategori dulu, karena sinyal "viral" beda per kategori:
 *
 * - HUMOR: tawa adalah punchline, bukan awal. Cari dulu puncak tawa /
 *   lonjakan volume, lalu mundur 8-15 detik dan analisis percakapan
 *   sebelumnya untuk menemukan setup / awal ceritanya. Klip mulai dari
 *   setup, berakhir 2-3 detik setelah tawa. Jangan mulai dari tawanya saja,
 *   kalau tidak penonton tidak mengerti lucunya di mana.
 * - SERIUS / EDUKASI: user memasukkan kata kunci (3-5 kata, dipisah koma).
 *   Dicari segmen "daging" di mana kata kunci paling padat dan diikuti
 *   penjelasan (kepadatan bicara tinggi). Volume ramai saja tidak cukup.
 * - OTOMATIS / UMUM: skor lama — 40% volume / 30% kepadatan bicara /
 *   20% gerakan / 10% hook.
 *
 * Kalau transkrip tidak tersedia, semua kategori tetap jalan dengan
 * fallback audio + visual (transkrip bukan syarat wajib).
 */
class ViralClipFinder {

    companion object {
        private val WINDOW_LENGTHS_MS = listOf(15_000L, 30_000L)
        private const val STEP_MS = 5_000L
        private const val TOP_COUNT = 5
        private const val MAX_TRANSCRIPT_DURATION_MS = 300_000L // 5 menit
        /** Humor: klip berakhir 2-3 detik setelah puncak tawa. */
        private const val HUMOR_END_AFTER_LAUGH_MS = 2_500L
        /** Humor: mundur minimal 8 detik, maksimal 15 detik dari tawa untuk setup (klip 15 detik). */
        private const val HUMOR_BACKTRACK_MIN_MS = 8_000L
        private const val HUMOR_BACKTRACK_MAX_MS = 15_000L
        private const val MAX_LAUGH_PEAKS = 8
    }

    /**
     * Kompatibilitas lama: tanpa kategori = OTOMATIS.
     */
    suspend fun findCandidates(
        context: Context,
        uri: Uri,
        onProgress: (String) -> Unit
    ): List<ViralCandidate> = findCandidates(
        context, uri, ClipCategory.OTOMATIS, emptyList(), onProgress
    )

    /**
     * Analisis video dan kembalikan top 5 kandidat klip viral untuk
     * [category] dan [keywords] (hanya dipakai untuk SERIUS).
     * [onProgress] dipanggil dengan pesan bahasa Indonesia.
     * Tidak pernah melempar exception — kalau semua analisis gagal,
     * kembalikan daftar kosong.
     */
    suspend fun findCandidates(
        context: Context,
        uri: Uri,
        category: ClipCategory,
        keywords: List<String>,
        onProgress: (String) -> Unit
    ): List<ViralCandidate> = withContext(Dispatchers.Default) {
        try {
            val durationMs = getDurationMs(context, uri)
            if (durationMs < 15_000L) return@withContext emptyList()

            onProgress(
                when (category) {
                    ClipCategory.HUMOR -> "Mencari bagian paling lucu..."
                    ClipCategory.SERIUS -> "Mencari bagian daging dari kata kunci kamu..."
                    ClipCategory.OTOMATIS -> "Menganalisis suara video..."
                }
            )
            val audio = AudioAnalyzer.analyze(context, uri, durationMs)

            onProgress("Menganalisis gerakan video...")
            val visual = VisualAnalyzer.analyze(context, uri, durationMs)

            // Transkrip: opsional, best-effort, hanya untuk video <= 5 menit.
            // Penting untuk SERIUS (kata kunci) dan HUMOR (percakapan setup),
            // tapi bukan syarat wajib — kalau gagal, fallback ke audio + visual.
            var transcript: List<Transcriber.TranscriptPiece>? = null
            if (durationMs <= MAX_TRANSCRIPT_DURATION_MS && Transcriber.isAvailable(context)) {
                onProgress("Mencoba membuat transkrip (opsional)...")
                transcript = Transcriber.transcribeRange(context, uri, 0L, durationMs)
            }

            onProgress("Menghitung skor tiap bagian...")
            val candidates = when (category) {
                ClipCategory.HUMOR -> findHumorCandidates(audio, visual, transcript, durationMs)
                ClipCategory.SERIUS, ClipCategory.OTOMATIS ->
                    scoreWindows(audio, visual, transcript, durationMs, category, keywords)
            }
            pickTop(candidates)
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Analisis KHUSUS audio (alur YouTube v2): sumbernya file audio saja
     * (bukan video utuh), jadi tidak ada analisis gerakan. Skor gerakan
     * dihitung 0 dan bobotnya otomatis tidak berpengaruh. Transkrip tetap
     * dicoba seperti biasa (MediaPlayer bisa memutar file audio).
     * Dipakai setelah [YouTubeRepository] mengunduh trek audio saja.
     */
    suspend fun findCandidatesAudioOnly(
        context: Context,
        audioUri: Uri,
        category: ClipCategory,
        keywords: List<String>,
        durationMs: Long,
        onProgress: (String) -> Unit
    ): List<ViralCandidate> = withContext(Dispatchers.Default) {
        try {
            if (durationMs < 15_000L) return@withContext emptyList()

            onProgress(
                when (category) {
                    ClipCategory.HUMOR -> "Mencari bagian paling lucu..."
                    ClipCategory.SERIUS -> "Mencari bagian daging dari kata kunci kamu..."
                    ClipCategory.OTOMATIS -> "Menganalisis suara video..."
                }
            )
            val audio = AudioAnalyzer.analyze(context, audioUri, durationMs)

            // Tanpa video utuh: tidak ada gerakan. VisualAnalysis kosong
            // membuat motionScore selalu 0 (aman, tidak crash).
            val visual = VisualAnalysis(emptyList())

            var transcript: List<Transcriber.TranscriptPiece>? = null
            if (durationMs <= MAX_TRANSCRIPT_DURATION_MS && Transcriber.isAvailable(context)) {
                onProgress("Mencoba membuat transkrip (opsional)...")
                transcript = Transcriber.transcribeRange(context, audioUri, 0L, durationMs)
            }

            onProgress("Menghitung skor tiap bagian...")
            val candidates = when (category) {
                ClipCategory.HUMOR -> findHumorCandidates(audio, visual, transcript, durationMs)
                ClipCategory.SERIUS, ClipCategory.OTOMATIS ->
                    scoreWindows(audio, visual, transcript, durationMs, category, keywords)
            }
            pickTop(candidates)
        } catch (e: Exception) {
            emptyList()
        }
    }

    // ------------------------------------------------------------------
    // HUMOR: tawa dulu, lalu mundur cari setup
    // ------------------------------------------------------------------

    /**
     * 1. Cari puncak tawa: bin RMS yang jadi puncak lokal dan di atas ambang.
     * 2. Untuk tiap puncak, buat klip 15 dan 30 detik yang BERAKHIR 2-3 detik
     *    setelah tawa, jadi awalnya otomatis mundur 8-15 detik (klip 15 detik)
     *    atau sampai 27 detik (klip 30 detik) — di situlah setup-nya.
     * 3. Skor klip dari: seberapa kencang tawanya, seberapa padat percakapan
     *    setup sebelum tawa, gerakan, dan hook di awal setup.
     */
    private fun findHumorCandidates(
        audio: AudioAnalysis,
        visual: VisualAnalysis,
        transcript: List<Transcriber.TranscriptPiece>?,
        durationMs: Long
    ): List<ViralCandidate> {
        val peaks = findLaughPeaks(audio)
        val audioP90 = audio.p90().coerceAtLeast(0.001f)
        val motionP90 = visual.p90().coerceAtLeast(0.001f)
        val useHook = !transcript.isNullOrEmpty()
        val scored = mutableListOf<ViralCandidate>()

        for (peakMs in peaks) {
            for (length in WINDOW_LENGTHS_MS) {
                val end = (peakMs + HUMOR_END_AFTER_LAUGH_MS).coerceAtMost(durationMs)
                val start = end - length
                if (start < 0L) continue
                // Setup harus cukup panjang: minimal 8 detik percakapan sebelum tawa.
                if (peakMs - start < HUMOR_BACKTRACK_MIN_MS) continue
                // Untuk klip 15 detik, jangan mundur lebih dari 15 detik dari tawa.
                if (length == 15_000L && peakMs - start > HUMOR_BACKTRACK_MAX_MS) continue

                val laughScore = (audio.peakVolume(peakMs - 2_500L, peakMs + 2_500L) / audioP90)
                    .coerceIn(0f, 1f)
                val setupEnd = (peakMs - 1_000L).coerceAtLeast(start)
                val setupDensity = audio.speechDensity(start, setupEnd)
                val motionScore = (visual.motionInRange(start, end) / motionP90).coerceIn(0f, 1f)

                var hookScore = 0f
                var hookWords: List<String> = emptyList()
                if (useHook) {
                    val openingText = transcriptText(transcript, start, start + 3_000L)
                    val hook = HookScorer.score(openingText)
                    hookScore = hook.score
                    hookWords = hook.matchedWords
                }

                val total = if (useHook) {
                    0.45f * laughScore + 0.30f * setupDensity + 0.15f * motionScore + 0.10f * hookScore
                } else {
                    0.50f * laughScore + 0.33f * setupDensity + 0.17f * motionScore
                }
                val (snapStart, snapEnd) = snapToSilencePreservingSetup(audio, start, end, peakMs)
                scored.add(
                    ViralCandidate(
                        startMs = snapStart,
                        endMs = snapEnd,
                        score = (total * 100).roundToInt().coerceIn(0, 100),
                        reasons = buildHumorReasons(laughScore, setupDensity, motionScore, hookWords),
                        volumeScore = laughScore,
                        densityScore = setupDensity,
                        motionScore = motionScore,
                        hookScore = hookScore,
                        hookWords = hookWords,
                        category = ClipCategory.HUMOR,
                        laughPeakMs = peakMs
                    )
                )
            }
        }

        // Kalau tidak ada puncak tawa yang jelas, jangan pulang dengan tangan
        // kosong: fallback ke skor jendela biasa dengan bobot humor.
        if (scored.isEmpty()) {
            return scoreWindows(audio, visual, transcript, durationMs, ClipCategory.HUMOR, emptyList())
        }
        return scored
    }

    /** Puncak tawa: bin RMS yang jadi puncak lokal dan cukup ramai. */
    private fun findLaughPeaks(audio: AudioAnalysis): List<Long> {
        val rms = audio.rmsPerHalfSecond
        if (rms.isEmpty()) return emptyList()
        val peak = rms.maxOrNull() ?: return emptyList()
        val threshold = maxOf(audio.p90() * 0.8f, peak * 0.6f)
        val peaks = mutableListOf<Pair<Long, Float>>()
        for (i in rms.indices) {
            val value = rms[i]
            if (value < threshold) continue
            val prev = if (i > 0) rms[i - 1] else 0f
            val next = if (i < rms.lastIndex) rms[i + 1] else 0f
            if (value >= prev && value >= next) peaks.add(i * 500L to value)
        }
        // Ambil puncak terkuat, lalu urutkan berdasarkan waktu.
        return peaks.sortedByDescending { it.second }.take(MAX_LAUGH_PEAKS)
            .map { it.first }.sorted()
    }

    /**
     * Snap ke jeda sunyi, tapi jangan sampai memotong setup humor: awal klip
     * tidak boleh maju lebih dari 5 detik sebelum puncak tawa.
     */
    private fun snapToSilencePreservingSetup(
        audio: AudioAnalysis,
        startMs: Long,
        endMs: Long,
        peakMs: Long
    ): Pair<Long, Long> {
        val (snapStart, snapEnd) = snapToSilence(audio, startMs, endMs)
        val safeStart = if (peakMs - snapStart < 5_000L) startMs else snapStart
        return if (snapEnd - safeStart >= 10_000L) safeStart to snapEnd else startMs to endMs
    }

    private fun buildHumorReasons(
        laughScore: Float,
        setupDensity: Float,
        motionScore: Float,
        hookWords: List<String>
    ): List<String> {
        val reasons = mutableListOf<String>()
        if (laughScore >= 0.7f) reasons.add("Tawa paling kencang di sini")
        else if (laughScore >= 0.5f) reasons.add("Ada momen tawa / suara naik")
        if (setupDensity >= 0.7f) reasons.add("Awal ceritanya ketemu, mundur dari tawa")
        else if (setupDensity >= 0.5f) reasons.add("Ada percakapan sebelum tawanya")
        if (motionScore >= 0.7f) reasons.add("Banyak gerakan, tidak diam")
        if (hookWords.isNotEmpty()) reasons.add("Hook kuat di awal (\"${hookWords.first()}\")")
        if (reasons.isEmpty()) reasons.add("Bagian paling ramai di video ini")
        return reasons.take(2)
    }

    // ------------------------------------------------------------------
    // SERIUS & OTOMATIS: skor jendela geser
    // ------------------------------------------------------------------

    private fun scoreWindows(
        audio: AudioAnalysis,
        visual: VisualAnalysis,
        transcript: List<Transcriber.TranscriptPiece>?,
        durationMs: Long,
        category: ClipCategory,
        keywords: List<String>
    ): List<ViralCandidate> {
        val useHook = !transcript.isNullOrEmpty()
        val useKeywords = category == ClipCategory.SERIUS && keywords.isNotEmpty() && useHook

        // Bobot per kategori. Serius: kata kunci + kepadatan bicara yang
        // utama, volume ramai saja tidak cukup. Otomatis: bobot lama.
        val (wVolume, wDensity, wMotion, wHook, wKeyword) = when {
            category == ClipCategory.SERIUS && useKeywords ->
                Quint(0.10f, 0.30f, 0.10f, 0.05f, 0.45f)
            category == ClipCategory.SERIUS ->
                Quint(0.30f, 0.45f, 0.20f, 0.05f, 0f)
            useHook -> Quint(0.40f, 0.30f, 0.20f, 0.10f, 0f)
            else -> Quint(0.45f, 0.33f, 0.22f, 0f, 0f)
        }

        val audioP90 = audio.p90().coerceAtLeast(0.001f)
        val motionP90 = visual.p90().coerceAtLeast(0.001f)
        val scored = mutableListOf<ViralCandidate>()

        for (length in WINDOW_LENGTHS_MS) {
            var start = 0L
            while (start + length <= durationMs) {
                val end = start + length
                val volumeScore = (audio.peakVolume(start, end) / audioP90).coerceIn(0f, 1f)
                val densityScore = audio.speechDensity(start, end)
                val motionScore = (visual.motionInRange(start, end) / motionP90).coerceIn(0f, 1f)

                var hookScore = 0f
                var hookWords: List<String> = emptyList()
                if (useHook) {
                    val openingText = transcriptText(transcript, start, start + 3_000L)
                    val hook = HookScorer.score(openingText)
                    hookScore = hook.score
                    hookWords = hook.matchedWords
                }

                var keywordScore = 0f
                var matchedKeywords: List<String> = emptyList()
                if (useKeywords) {
                    val segmentText = transcriptText(transcript, start, end)
                    val result = KeywordScorer.score(segmentText, keywords)
                    keywordScore = result.score
                    matchedKeywords = result.matchedKeywords
                }

                val total = wVolume * volumeScore +
                    wDensity * densityScore +
                    wMotion * motionScore +
                    wHook * hookScore +
                    wKeyword * keywordScore
                val reasons = buildReasons(category, volumeScore, densityScore, motionScore, hookWords, keywordScore, matchedKeywords, useKeywords)
                val (snapStart, snapEnd) = snapToSilence(audio, start, end)
                scored.add(
                    ViralCandidate(
                        startMs = snapStart,
                        endMs = snapEnd,
                        score = (total * 100).roundToInt().coerceIn(0, 100),
                        reasons = reasons,
                        volumeScore = volumeScore,
                        densityScore = densityScore,
                        motionScore = motionScore,
                        hookScore = hookScore,
                        hookWords = hookWords,
                        category = category,
                        keywordScore = keywordScore,
                        matchedKeywords = matchedKeywords
                    )
                )
                start += STEP_MS
            }
        }
        return scored
    }

    private data class Quint(
        val volume: Float,
        val density: Float,
        val motion: Float,
        val hook: Float,
        val keyword: Float
    )

    /** Gabungkan teks transkrip dalam rentang [startMs, endMs). */
    private fun transcriptText(
        transcript: List<Transcriber.TranscriptPiece>?,
        startMs: Long,
        endMs: Long
    ): String = transcript
        ?.filter { it.approxTimeMs in startMs..endMs }
        ?.joinToString(" ") { it.text }
        .orEmpty()

    /** Ambil top 5 yang tidak saling tumpang tindih (non-max suppression). */
    private fun pickTop(scored: List<ViralCandidate>): List<ViralCandidate> {
        val chosen = mutableListOf<ViralCandidate>()
        for (item in scored.sortedByDescending { it.score }) {
            val overlaps = chosen.any { c ->
                val overlapStart = maxOf(c.startMs, item.startMs)
                val overlapEnd = minOf(c.endMs, item.endMs)
                (overlapEnd - overlapStart) > 3000L
            }
            if (!overlaps) chosen.add(item)
            if (chosen.size >= TOP_COUNT) break
        }
        return chosen
    }

    /** Geser awal/akhir ke jeda sunyi terdekat (maksimal 2 detik) supaya tidak memotong kata. */
    private fun snapToSilence(audio: AudioAnalysis, startMs: Long, endMs: Long): Pair<Long, Long> {
        if (audio.rmsPerHalfSecond.isEmpty()) return startMs to endMs
        fun nearestSilence(targetMs: Long): Long {
            val center = (targetMs / 500).toInt()
            for (d in 0..4) {
                for (cand in listOf(center + d, center - d)) {
                    if (audio.isSilent(cand)) return (cand * 500L).coerceAtLeast(0L)
                }
            }
            return targetMs
        }
        val newStart = nearestSilence(startMs)
        val newEnd = nearestSilence(endMs)
        return if (newEnd - newStart >= 10_000L) newStart to newEnd else startMs to endMs
    }

    /** Alasan skor dalam bahasa Indonesia, beda per kategori, maksimal 2 alasan. */
    private fun buildReasons(
        category: ClipCategory,
        volumeScore: Float,
        densityScore: Float,
        motionScore: Float,
        hookWords: List<String>,
        keywordScore: Float,
        matchedKeywords: List<String>,
        useKeywords: Boolean
    ): List<String> {
        val reasons = mutableListOf<String>()
        if (category == ClipCategory.SERIUS) {
            if (matchedKeywords.isNotEmpty()) {
                reasons.add("Kata kunci \"${matchedKeywords.first()}\" paling banyak di sini")
            }
            if (keywordScore >= 0.7f) reasons.add("Bagian daging, penjelasan padat")
            if (densityScore >= 0.7f) reasons.add("Terus ngomong, hampir tanpa jeda")
            if (!useKeywords && densityScore >= 0.7f) {
                reasons.add("Transkrip tidak tersedia, dipakai kepadatan bicara")
            }
            if (volumeScore >= 0.7f) reasons.add("Suara paling ramai di sini")
            if (motionScore >= 0.7f) reasons.add("Banyak gerakan, tidak diam")
            if (hookWords.isNotEmpty()) reasons.add("Hook kuat di awal (\"${hookWords.first()}\")")
            if (reasons.isEmpty()) reasons.add("Bagian paling padat di video ini")
            return reasons.take(2)
        }
        // HUMOR (fallback jendela) dan OTOMATIS: alasan lama.
        if (volumeScore >= 0.7f) reasons.add("Suara paling ramai di sini")
        if (densityScore >= 0.7f) reasons.add("Terus ngomong, hampir tanpa jeda")
        if (motionScore >= 0.7f) reasons.add("Banyak gerakan, tidak diam")
        if (hookWords.isNotEmpty()) reasons.add("Hook kuat di awal (\"${hookWords.first()}\")")
        if (reasons.isEmpty()) {
            if (volumeScore >= 0.5f) reasons.add("Ada momen suara naik (ketawa/teriak)")
            else reasons.add("Bagian paling padat di video ini")
        }
        return reasons.take(2)
    }

    private fun getDurationMs(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            try { retriever.release() } catch (_: Exception) { }
        }
    }
}
