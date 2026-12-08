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
import androidx.media3.common.MediaItem.ClippingConfiguration
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Crop
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * Export klip dengan Media3 Transformer — gratis, tanpa FFmpeg binary.
 *
 * - Trim ke rentang [startMs, endMs)
 * - Crop tengah ke vertikal 9:16 (supaya pas untuk Reels)
 * - Simpan ke galeri: Movies/ReelClipper
 *
 * Alur file: Transformer menulis ke file cache dulu (ia butuh path file),
 * setelah selesai file disalin ke entri MediaStore tujuan.
 */
object ClipExporter {

    /**
     * Export satu klip. Kembalikan Uri hasil di MediaStore, atau null kalau gagal.
     * [onProgress] dipanggil dengan 0f..1f selama export berjalan.
     */
    suspend fun exportClip(
        context: Context,
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        fileName: String,
        onProgress: (Float) -> Unit
    ): Uri? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val cacheFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")
            val crop = verticalCrop(context, sourceUri)
            val mediaItem = MediaItem.Builder()
                .setUri(sourceUri)
                .setClippingConfiguration(
                    ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs)
                        .setEndPositionMs(endMs)
                        .build()
                )
                .build()
            val edited = EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(emptyList(), listOfNotNull(crop)))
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

    /** Crop tengah ke rasio 9:16. Kalau video sudah vertikal, tidak di-crop. */
    private fun verticalCrop(context: Context, uri: Uri): Crop? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toFloatOrNull()
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toFloatOrNull()
            if (w == null || h == null || w <= 0 || h <= 0) return null
            val targetRatio = 9f / 16f
            val ratio = w / h
            if (ratio <= targetRatio) return null // sudah vertikal / lebih sempit
            // Potong kiri-kanan supaya rasio jadi 9:16.
            val cropFraction = (1f - targetRatio / ratio) / 2f
            Crop(cropFraction, cropFraction, 0f, 0f)
        } catch (e: Exception) {
            null
        } finally {
            try { retriever.release() } catch (_: Exception) { }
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
