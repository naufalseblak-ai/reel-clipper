package com.naufalseblak.reelclipper.viral

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlin.math.abs

/**
 * Analisis visual on-device, gratis, tanpa API key.
 *
 * Mengambil 1 frame per detik dengan [MediaMetadataRetriever], diperkecil ke
 * 32x18 piksel, lalu menghitung perbedaan rata-rata tingkat keabuan dengan
 * frame sebelumnya. Hasilnya: skor gerakan 0..1 per detik.
 * Bagian yang banyak gerakan / pergantian scene mendapat skor tinggi,
 * frame yang diam (misalnya kamera statis tanpa orang bergerak) rendah.
 */
data class VisualAnalysis(
    /** Skor gerakan 0..1 tiap detik, dinormalisasi terhadap gerakan terkuat. */
    val motionPerSecond: List<Float>
) {
    /** Gerakan rata-rata di rentang [startMs, endMs), 0..1. */
    fun motionInRange(startMs: Long, endMs: Long): Float {
        val from = (startMs / 1000).toInt().coerceIn(0, motionPerSecond.size)
        val to = (endMs / 1000).toInt().coerceIn(from, motionPerSecond.size)
        if (to <= from) return 0f
        return motionPerSecond.subList(from, to).average().toFloat()
    }

    fun p90(): Float {
        if (motionPerSecond.isEmpty()) return 0f
        val sorted = motionPerSecond.sorted()
        return sorted[(sorted.size * 0.9).toInt().coerceIn(0, sorted.size - 1)]
    }
}

object VisualAnalyzer {

    /** Analisis gerakan video. Tidak pernah melempar exception. */
    fun analyze(context: Context, uri: Uri, durationMs: Long): VisualAnalysis {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val raw = mutableListOf<Float>()
            var prevGray: IntArray? = null
            var prevW = 0
            var prevH = 0
            var t = 0L
            while (t < durationMs) {
                val frame = retriever.getFrameAtTime(
                    t * 1000,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                )
                if (frame != null) {
                    val small = Bitmap.createScaledBitmap(frame, 32, 18, true)
                    if (frame != small) frame.recycle()
                    val gray = toGrayscale(small)
                    val prev = prevGray
                    if (prev != null && prev.size == gray.size) {
                        var diff = 0.0
                        for (i in gray.indices) diff += abs(gray[i] - prev[i])
                        raw.add((diff / gray.size / 255.0).toFloat())
                    } else {
                        raw.add(0f)
                    }
                    prevGray = gray
                    prevW = small.width
                    prevH = small.height
                    small.recycle()
                } else {
                    raw.add(0f)
                }
                t += 1000
            }
            val peak = raw.maxOrNull() ?: 0f
            val normalized = if (peak > 0f) raw.map { (it / peak).coerceIn(0f, 1f) } else raw
            VisualAnalysis(normalized)
        } catch (e: Exception) {
            VisualAnalysis(emptyList())
        } finally {
            try { retriever.release() } catch (_: Exception) { }
        }
    }

    private fun toGrayscale(bitmap: Bitmap): IntArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return IntArray(pixels.size) { i ->
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            (0.299 * r + 0.587 * g + 0.114 * b).toInt()
        }
    }
}
