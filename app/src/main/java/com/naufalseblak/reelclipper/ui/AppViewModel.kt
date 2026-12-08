package com.naufalseblak.reelclipper.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.naufalseblak.reelclipper.export.ClipExporter
import com.naufalseblak.reelclipper.model.ClipCategory
import com.naufalseblak.reelclipper.model.ClipItem
import com.naufalseblak.reelclipper.model.ViralProgress
import com.naufalseblak.reelclipper.viral.ViralClipFinder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AppViewModel : ViewModel() {

    private val _videoUri = MutableStateFlow<Uri?>(null)
    val videoUri: StateFlow<Uri?> = _videoUri.asStateFlow()

    private val _videoName = MutableStateFlow("")
    val videoName: StateFlow<String> = _videoName.asStateFlow()

    private val _videoDurationMs = MutableStateFlow(0L)
    val videoDurationMs: StateFlow<Long> = _videoDurationMs.asStateFlow()

    private val _clips = MutableStateFlow<List<ClipItem>>(emptyList())
    val clips: StateFlow<List<ClipItem>> = _clips.asStateFlow()

    private val _exportProgress = MutableStateFlow<Float?>(null)
    val exportProgress: StateFlow<Float?> = _exportProgress.asStateFlow()

    private val _statusMessage = MutableStateFlow("")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _viralProgress = MutableStateFlow<ViralProgress?>(null)
    val viralProgress: StateFlow<ViralProgress?> = _viralProgress.asStateFlow()

    /** Rentang trim yang diminta dari layar viral (untuk Preview di editor). */
    private val _pendingTrim = MutableStateFlow<Pair<Long, Long>?>(null)
    val pendingTrim: StateFlow<Pair<Long, Long>?> = _pendingTrim.asStateFlow()

    private var clipCounter = 0

    fun setVideo(context: Context, uri: Uri, name: String) {
        _videoUri.value = uri
        _videoName.value = name
        _videoDurationMs.value = getDurationMs(context, uri)
        _viralProgress.value = null
        _pendingTrim.value = null
    }

    fun requestPreview(startMs: Long, endMs: Long) {
        _pendingTrim.value = startMs to endMs
    }

    fun consumePendingTrim(): Pair<Long, Long>? {
        val value = _pendingTrim.value
        _pendingTrim.value = null
        return value
    }

    /** Export satu rentang sebagai klip. */
    fun exportRange(context: Context, startMs: Long, endMs: Long) {
        val uri = _videoUri.value ?: return
        viewModelScope.launch {
            _exportProgress.value = 0f
            _statusMessage.value = "Mengekspor klip..."
            val name = nextClipName()
            val out = ClipExporter.exportClip(context, uri, startMs, endMs, name) { p ->
                _exportProgress.value = p
            }
            _exportProgress.value = null
            _statusMessage.value = if (out != null) "Klip tersimpan: $name" else "Export gagal, coba lagi"
            if (out != null) refreshClips(context)
        }
    }

    /** Bagi rentang menjadi klip-klip sepanjang [chunkMs], export satu per satu. */
    fun splitRange(context: Context, startMs: Long, endMs: Long, chunkMs: Long) {
        val uri = _videoUri.value ?: return
        viewModelScope.launch {
            var cursor = startMs
            var index = 1
            val total = ((endMs - startMs + chunkMs - 1) / chunkMs).toInt().coerceAtLeast(1)
            while (cursor < endMs) {
                val clipEnd = minOf(cursor + chunkMs, endMs)
                _statusMessage.value = "Mengekspor klip $index dari $total..."
                val name = nextClipName()
                val out = ClipExporter.exportClip(context, uri, cursor, clipEnd, name) { p ->
                    _exportProgress.value = p
                }
                if (out == null) {
                    _statusMessage.value = "Export berhenti di klip $index"
                    _exportProgress.value = null
                    refreshClips(context)
                    return@launch
                }
                index++
                cursor = clipEnd
            }
            _exportProgress.value = null
            _statusMessage.value = "Selesai! ${index - 1} klip tersimpan di Movies/ReelClipper"
            refreshClips(context)
        }
    }

    /** Jalankan pencari klip viral (100% on-device, tanpa API key). */
    fun findViralClips(context: Context) {
        findViralClips(context, ClipCategory.OTOMATIS, emptyList())
    }

    /**
     * Jalankan pencari klip viral dengan kategori yang dipilih user.
     * Kategori WAJIB dipilih di layar — HUMOR memakai logika tawa + mundur
     * cari setup, SERIUS memakai kata kunci user, OTOMATIS memakai skor lama.
     */
    fun findViralClips(context: Context, category: ClipCategory, keywords: List<String>) {
        val uri = _videoUri.value ?: return
        viewModelScope.launch {
            _viralProgress.value = ViralProgress.Analyzing("Mulai menganalisis...")
            val candidates = ViralClipFinder().findCandidates(context, uri, category, keywords) { message ->
                _viralProgress.value = ViralProgress.Analyzing(message)
            }
            _viralProgress.value = if (candidates.isEmpty()) {
                ViralProgress.Failed(
                    when (category) {
                        ClipCategory.HUMOR -> "Tidak ada momen tawa yang jelas. Coba video lain yang lebih ramai, atau pakai kategori Otomatis."
                        ClipCategory.SERIUS -> "Tidak ada bagian yang cocok dengan kata kunci kamu. Coba kata kunci lain yang lebih umum, atau cek ejaan katanya."
                        ClipCategory.OTOMATIS -> "Tidak ada kandidat yang ditemukan. Coba video lain yang lebih ramai / lebih panjang dari 15 detik."
                    }
                )
            } else {
                ViralProgress.Done(candidates)
            }
        }
    }

    /** Baca ulang daftar klip hasil export dari galeri. */
    fun refreshClips(context: Context) {
        viewModelScope.launch {
            _clips.value = queryClips(context)
        }
    }

    private fun nextClipName(): String {
        clipCounter++
        return "ReelClipper_%03d.mp4".format(clipCounter)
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

    private fun queryClips(context: Context): List<ClipItem> {
        val result = mutableListOf<ClipItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_ADDED
        )
        val selection = "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("ReelClipper_%")
        val sort = "${MediaStore.Video.Media.DATE_ADDED} DESC"
        try {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection, selection, args, sort
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    result.add(
                        ClipItem(
                            name = cursor.getString(nameCol),
                            uri = ContentUris.withAppendedId(
                                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id
                            ),
                            durationMs = cursor.getLong(durCol),
                            createdAtMs = cursor.getLong(dateCol) * 1000
                        )
                    )
                }
            }
        } catch (e: Exception) {
            // Galeri belum bisa dibaca — daftar kosong saja.
        }
        return result
    }

    /** Bagikan klip. Coba aplikasi Facebook dulu, kalau tidak ada pakai chooser umum. */
    fun shareClip(context: Context, clip: ClipItem) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "video/*"
            putExtra(Intent.EXTRA_STREAM, clip.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val facebookIntent = Intent(send).apply { `package` = "com.facebook.katana" }
        val chooser = if (facebookIntent.resolveActivity(context.packageManager) != null) {
            Intent.createChooser(facebookIntent, "Bagikan ke Facebook / Reels")
        } else {
            Intent.createChooser(send, "Bagikan klip")
        }
        context.startActivity(chooser)
    }
}
