package com.naufalseblak.reelclipper.export

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Deteksi wajah untuk crop yang mengikuti pembicara.
 *
 * Crop tengah buta memotong wajah jadi dua kalau pembicaranya tidak di
 * tengah frame. Di sini posisi wajah utama dicari dulu (ML Kit Face
 * Detection, on-device, gratis, tanpa API key), lalu jendela crop
 * digeser supaya wajah itu tetap utuh di dalam klip.
 *
 * - Disampling 3 frame di sepanjang rentang klip (25%, 50%, 75%).
 * - Per frame diambil wajah TERBESAR (paling dekat kamera — biasanya pembicara).
 * - Hasilnya median posisi wajah dari semua frame yang berhasil.
 * - Kalau tidak ada wajah / frame tidak bisa dibaca, kembalikan null —
 *   pemanggil jatuh kembali ke crop tengah.
 *
 * Semua kerja berat (baca frame + deteksi) harus di thread IO.
 */
object FaceCropDetector {

    private const val SAMPLE_COUNT = 3
    private const val MAX_BITMAP_WIDTH = 480

    /** Pusat wajah utama (x, y) ternormalisasi 0..1, atau null kalau tidak ketemu. */
    suspend fun detectMainFaceCenter(
        context: Context,
        frameSource: Uri,
        startMs: Long,
        endMs: Long
    ): Pair<Float, Float>? {
        return try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, frameSource)
                val centers = mutableListOf<Pair<Float, Float>>()
                for (i in 0 until SAMPLE_COUNT) {
                    val fraction = (i + 1f) / (SAMPLE_COUNT + 1f)
                    val timeMs = startMs + ((endMs - startMs) * fraction).toLong()
                    val frame = try {
                        retriever.getFrameAtTime(
                            timeMs * 1000,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                        )
                    } catch (e: Exception) {
                        null
                    } ?: continue
                    try {
                        detectLargestFaceCenter(frame)?.let { centers.add(it) }
                    } finally {
                        try { frame.recycle() } catch (_: Exception) { }
                    }
                }
                if (centers.isEmpty()) return null
                val xs = centers.map { it.first }.sorted()
                val ys = centers.map { it.second }.sorted()
                xs[xs.size / 2] to ys[ys.size / 2]
            } finally {
                try { retriever.release() } catch (_: Exception) { }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Wajah terbesar di satu frame; kembalikan pusatnya (x, y) 0..1 atau null. */
    private suspend fun detectLargestFaceCenter(frame: Bitmap): Pair<Float, Float>? {
        val bitmap = scaleDown(frame)
        return try {
            val options = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                .build()
            val detector = FaceDetection.getClient(options)
            try {
                val faces = suspendCancellableCoroutine { cont ->
                    detector.process(InputImage.fromBitmap(bitmap, 0))
                        .addOnSuccessListener { result ->
                            if (cont.isActive) cont.resume(result)
                        }
                        .addOnFailureListener {
                            if (cont.isActive) cont.resume(emptyList())
                        }
                }
                val largest = faces.maxByOrNull { face ->
                    face.boundingBox.width() * face.boundingBox.height()
                } ?: return null
                val box = largest.boundingBox
                (box.centerX().toFloat() / bitmap.width.toFloat()) to
                    (box.centerY().toFloat() / bitmap.height.toFloat())
            } finally {
                detector.close()
            }
        } catch (e: Exception) {
            null
        } finally {
            if (bitmap !== frame) {
                try { bitmap.recycle() } catch (_: Exception) { }
            }
        }
    }

    /** Perkecil bitmap supaya deteksi cepat; kembalikan bitmap asli kalau sudah kecil. */
    private fun scaleDown(frame: Bitmap): Bitmap {
        if (frame.width <= MAX_BITMAP_WIDTH) return frame
        val ratio = MAX_BITMAP_WIDTH.toFloat() / frame.width
        return Bitmap.createScaledBitmap(
            frame,
            MAX_BITMAP_WIDTH,
            (frame.height * ratio).roundToInt().coerceAtLeast(1),
            true
        )
    }
}
