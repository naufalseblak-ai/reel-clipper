@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.naufalseblak.reelclipper.export

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem.ClippingConfiguration
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Crop
import androidx.media3.effect.OverlayEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import com.naufalseblak.reelclipper.model.ExportOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * Export klip dengan Media3 Transformer — gratis, tanpa FFmpeg binary.
 *
 * - Trim ke rentang [startMs, endMs)
 * - Crop ke rasio pilihan ([ExportOptions.ratio], default 9:16 untuk Reels)
 * - Watermark (tulisan/logo) dan subtitle dibakar ke video (Media3 OverlayEffect)
 * - Simpan ke galeri: Movies/ReelClipper
 *
 * Sumber video boleh file lokal (galeri) ATAU URL stream jarak jauh
 * (YouTube, v2): Transformer membaca stream progresif lewat HTTP dan —
 * berkat ClippingConfiguration — hanya mengambil byte yang mencakup
 * rentang klip. Video YouTube TIDAK PERNAH diunduh utuh.
 *
 * Alur file: Transformer menulis ke file cache dulu (ia butuh path file),
 * setelah selesai file disalin ke entri MediaStore tujuan.
 */
object ClipExporter {

    /**
     * Export satu klip. Kembalikan Uri hasil di MediaStore, atau null kalau gagal.
     * [onProgress] dipanggil dengan 0f..1f selama export berjalan.
     * [options] berisi rasio, watermark, dan subtitle (default = perilaku v1).
     */
    suspend fun exportClip(
        context: Context,
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        fileName: String,
        options: ExportOptions = ExportOptions(),
        isHls: Boolean = false,
        sourceAspectRatio: Float? = null,
        /** Sumber frame untuk deteksi wajah (null = crop tengah saja). */
        faceSampleUri: Uri? = null,
        onProgress: (Float) -> Unit
    ): Uri? = withContext(Dispatchers.Main) {
        // Hitung crop dulu di IO: baca dimensi + deteksi wajah itu berat
        // (apalagi dari URL jarak jauh) dan tidak boleh di Main thread.
        val crop = withContext(Dispatchers.IO) {
            cropForRatio(
                context, sourceUri, options.ratio.ratio,
                sourceAspectRatio, faceSampleUri, startMs, endMs
            )
        }
        suspendCancellableCoroutine { cont ->
            val cacheFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")
            val mediaItemBuilder = MediaItem.Builder().setUri(sourceUri)
            // URL HLS YouTube tidak berakhiran .m3u8, jadi tipe konten harus
            // disebut eksplisit — kalau tidak, ExoPlayer menebak progresif
            // dan gagal membaca manifest.
            if (isHls) mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            val mediaItem = mediaItemBuilder
                .setClippingConfiguration(
                    ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs)
                        .setEndPositionMs(endMs)
                        .build()
                )
                .build()

            // Efek video: crop dulu, lalu overlay (watermark + subtitle).
            // OverlayEffect harus jadi satu effect; daftar overlay kosong
            // berarti tidak ada watermark/subtitle.
            val videoEffects = mutableListOf<Effect>()
            crop?.let { videoEffects.add(it) }
            val overlays = VideoOverlays.buildOverlays(context, options)
            if (overlays.isNotEmpty()) videoEffects.add(OverlayEffect(ImmutableList.copyOf(overlays)))

            val edited = EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(emptyList(), videoEffects))
                .build()

            var finished = false
            val handler = Handler(Looper.getMainLooper())
            lateinit var transformer: Transformer

            fun finishWith(result: Uri?) {
                if (finished) return
                finished = true
                handler.removeCallbacksAndMessages(null)
                cacheFile.delete()
                if (cont.isActive) cont.resume(result)
            }

            transformer = Transformer.Builder(context)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        // Salin hasil dari cache ke galeri (Movies/ReelClipper).
                        val outUri = copyToGallery(context, cacheFile, fileName)
                        finishWith(outUri)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        finishWith(null)
                    }
                })
                .build()

            // Polling progress Transformer (Media3 tidak punya callback progress).
            val progressHolder = ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (finished) return
                    val state = transformer.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress((progressHolder.progress / 100f).coerceIn(0f, 1f))
                    }
                    handler.postDelayed(this, 300)
                }
            }
            handler.post(poll)

            cont.invokeOnCancellation {
                try { transformer.cancel() } catch (_: Exception) { }
                finishWith(null)
            }
            transformer.start(edited, cacheFile.absolutePath)
        }
    }

    /**
     * Crop ke rasio target ([OutputRatio.ratio]), mengikuti wajah pembicara
     * kalau terdeteksi — bukan crop tengah buta.
     * - Video lebih lebar dari target (mis. 16:9 ke 9:16): potong kiri-kanan,
     *   jendela crop digeser supaya wajah utama (pembicara) tetap utuh.
     * - Video lebih tinggi dari target: potong atas-bawah, sama-sama mengikuti wajah.
     * - Sudah sama: tidak di-crop (null).
     *
     * Dimensi dibaca dulu lewat MediaMetadataRetriever (jalan untuk file
     * lokal / stream progresif). Untuk HLS, retriever tidak bisa membaca
     * dimensi, jadi pakai [sourceAspectRatio] dari NewPipe (kalau ada).
     * Wajah dideteksi dari [faceSampleUri] (frame video-only / file lokal);
     * kalau tidak ada wajah, jatuh kembali ke crop tengah.
     * Panggil dari thread IO (baca frame + deteksi itu berat).
     */
    private suspend fun cropForRatio(
        context: Context,
        uri: Uri,
        targetRatio: Float,
        sourceAspectRatio: Float? = null,
        faceSampleUri: Uri? = null,
        startMs: Long = 0L,
        endMs: Long = 0L
    ): Crop? {
        val retrieverRatio = try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toFloatOrNull()
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toFloatOrNull()
                if (w != null && h != null && w > 0 && h > 0) w / h else null
            } finally {
                try { retriever.release() } catch (_: Exception) { }
            }
        } catch (e: Exception) {
            null
        }
        val ratio = retrieverRatio ?: sourceAspectRatio ?: return null
        // Jendela crop mengikuti wajah kalau ada; kalau tidak, crop tengah.
        val faceCenter = if (faceSampleUri != null && endMs > startMs) {
            FaceCropDetector.detectMainFaceCenter(context, faceSampleUri, startMs, endMs)
        } else {
            null
        }
        return when {
            ratio > targetRatio -> {
                // Potong kiri-kanan: pertahankan fraksi lebar = targetRatio / ratio.
                val kept = targetRatio / ratio
                val windowStart = faceCenter?.let { center ->
                    (center.first - kept / 2f).coerceIn(0f, 1f - kept)
                } ?: (1f - kept) / 2f
                // PENTING: Crop memakai koordinat NDC (-1..1), BUKAN fraksi
                // 0..1. Kode lama mengirim fraksi langsung (mis. 0.34, 0.34,
                // 0, 0) — itu jendela kosong (kiri == kanan, bawah == atas),
                // jadi crop TIDAK PERNAH bekerja dan semua export tetap 16:9.
                // Fraksi [windowStart, windowStart + kept] -> NDC
                // [-1 + 2*windowStart, -1 + 2*(windowStart + kept)].
                val left = -1f + 2f * windowStart
                val right = -1f + 2f * (windowStart + kept)
                Crop(left, right, -1f, 1f)
            }
            ratio < targetRatio -> {
                // Potong atas-bawah: pertahankan fraksi tinggi = ratio / targetRatio.
                val kept = ratio / targetRatio
                val windowStart = faceCenter?.let { center ->
                    (center.second - kept / 2f).coerceIn(0f, 1f - kept)
                } ?: (1f - kept) / 2f
                val bottom = -1f + 2f * windowStart
                val top = -1f + 2f * (windowStart + kept)
                Crop(-1f, 1f, bottom, top)
            }
            else -> null
        }
    }

    /** Salin file hasil export ke MediaStore (Movies/ReelClipper). */
    private fun copyToGallery(context: Context, file: File, fileName: String): Uri? {
        if (!file.exists()) return null
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, MimeTypes.VIDEO_MP4)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/ReelClipper"
                    )
                }
            }
            val uri = context.contentResolver.insert(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values
            ) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            }
            uri
        } catch (e: Exception) {
            null
        }
    }
}
