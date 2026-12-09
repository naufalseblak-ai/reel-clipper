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
import com.naufalseblak.reelclipper.model.ExportOptions
import com.naufalseblak.reelclipper.model.OutputRatio
import com.naufalseblak.reelclipper.model.SubtitleEntry
import com.naufalseblak.reelclipper.model.SubtitleStyle
import com.naufalseblak.reelclipper.model.ViralProgress
import com.naufalseblak.reelclipper.model.WatermarkConfig
import com.naufalseblak.reelclipper.settings.ApiKeyStore
import com.naufalseblak.reelclipper.subtitle.AudioSegmentExtractor
import com.naufalseblak.reelclipper.subtitle.GeminiClipFinder
import com.naufalseblak.reelclipper.subtitle.GeminiSubtitleService
import com.naufalseblak.reelclipper.viral.ViralClipFinder
import com.naufalseblak.reelclipper.youtube.YouTubeFetchState
import com.naufalseblak.reelclipper.youtube.YouTubeQuality
import com.naufalseblak.reelclipper.youtube.YouTubeRepository
import com.naufalseblak.reelclipper.youtube.YouTubeVideoInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class AppViewModel : ViewModel() {

    private val _videoUri = MutableStateFlow<Uri?>(null)
    val videoUri: StateFlow<Uri?> = _videoUri.asStateFlow()

    /** True kalau sumber video adalah HLS YouTube (tanpa stream gabungan). */
    private val _videoIsHls = MutableStateFlow(false)
    val videoIsHls: StateFlow<Boolean> = _videoIsHls.asStateFlow()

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

    // ---------------------------------------------------------------
    // v2 — YouTube (tanpa download video utuh)
    // ---------------------------------------------------------------

    private val _youtubeState = MutableStateFlow<YouTubeFetchState>(YouTubeFetchState.Idle)
    val youtubeState: StateFlow<YouTubeFetchState> = _youtubeState.asStateFlow()

    /**
     * File audio lokal (hanya untuk sumber YouTube): trek audio yang
     * diunduh untuk analisis klip viral + subtitle. Null untuk galeri.
     * Kalau ini tidak null, sumber video adalah URL stream YouTube.
     */
    private val _audioUri = MutableStateFlow<Uri?>(null)
    val audioUri: StateFlow<Uri?> = _audioUri.asStateFlow()

    private val _isYouTubeSource = MutableStateFlow(false)
    val isYouTubeSource: Boolean get() = _isYouTubeSource.value
    /** Rasio aspek sumber video YouTube (null untuk galeri / belum diketahui). */
    private val _sourceAspectRatio = MutableStateFlow<Float?>(null)

    // ---------------------------------------------------------------
    // v2 — Pilihan export (rasio, watermark) + subtitle Gemini
    // ---------------------------------------------------------------

    private val _exportOptions = MutableStateFlow(ExportOptions())
    val exportOptions: StateFlow<ExportOptions> = _exportOptions.asStateFlow()

    private val _subtitleEntries = MutableStateFlow<List<SubtitleEntry>>(emptyList())
    val subtitleEntries: StateFlow<List<SubtitleEntry>> = _subtitleEntries.asStateFlow()

    private val _subtitleStatus = MutableStateFlow("")
    val subtitleStatus: StateFlow<String> = _subtitleStatus.asStateFlow()

    private val _hasGeminiKey = MutableStateFlow(false)
    val hasGeminiKey: StateFlow<Boolean> = _hasGeminiKey.asStateFlow()

    private var clipCounter = 0

    fun setVideo(context: Context, uri: Uri, name: String) {
        _videoUri.value = uri
        _videoIsHls.value = false
        _videoName.value = name
        _videoDurationMs.value = getDurationMs(context, uri)
        _audioUri.value = null
        _isYouTubeSource.value = false
        _sourceAspectRatio.value = null
        _subtitleEntries.value = emptyList()
        _subtitleStatus.value = ""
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

    // ---------------------------------------------------------------
    // YouTube v2
    // ---------------------------------------------------------------

    /** Ambil info video dari link (judul, durasi, kualitas) — tanpa download video. */
    fun fetchYouTubeInfo(url: String) {
        viewModelScope.launch {
            _youtubeState.value = YouTubeFetchState.Loading
            try {
                val info = YouTubeRepository.fetchInfo(url)
                _youtubeState.value = YouTubeFetchState.Ready(info)
            } catch (e: Exception) {
                _youtubeState.value = YouTubeFetchState.Failed(
                    e.message ?: "Link tidak bisa dibaca. Pastikan link YouTube valid."
                )
            }
        }
    }

    /**
     * Setelah user pilih kualitas: langsung jadikan URL stream kualitas itu
     * sebagai sumber video — TANPA download audio. Audio hanya diunduh nanti
     * kalau dibutuhkan (pencari on-device atau subtitle); pencari Gemini
     * tidak butuh audio sama sekali karena Gemini menonton link YouTube
     * langsung. Video utuh TIDAK PERNAH diunduh — saat export, Transformer
     * hanya mengambil byte rentang klip lewat HTTP Range.
     */
    fun prepareYouTubeVideo(context: Context, quality: YouTubeQuality) {
        val info = (_youtubeState.value as? YouTubeFetchState.Ready)?.info ?: return
        setYouTubeVideo(info, quality, audioFile = null)
        _statusMessage.value =
            "Siap: ${info.title} (${formatDuration(info.durationMs)}). " +
                "Video siap — audio tidak diunduh."
    }

    private fun setYouTubeVideo(info: YouTubeVideoInfo, quality: YouTubeQuality, audioFile: File?) {
        _videoUri.value = Uri.parse(quality.url)
        _videoIsHls.value = quality.isHls
        _isYouTubeSource.value = true
        _sourceAspectRatio.value = info.aspectRatio
        _videoName.value = info.title
        _videoDurationMs.value = info.durationMs
        _audioUri.value = audioFile?.let { Uri.fromFile(it) }
        _subtitleEntries.value = emptyList()
        _subtitleStatus.value = ""
        _viralProgress.value = null
        _pendingTrim.value = null
    }

    /**
     * Download trek audio YouTube kalau belum ada. Dipakai HANYA oleh
     * pencari on-device dan subtitle — pencari Gemini tidak memanggil ini.
     * Mengembalikan Uri file audio, atau null kalau info video / download
     * tidak tersedia. Harus dipanggil dari dalam coroutine.
     * [onProgress] 0f..1f — dipakai untuk menampilkan progres download.
     */
    private suspend fun ensureYouTubeAudio(
        context: Context,
        onProgress: (Float) -> Unit = {}
    ): Uri? {
        _audioUri.value?.let { return it }
        val info = (_youtubeState.value as? YouTubeFetchState.Ready)?.info ?: return null
        return try {
            val file = YouTubeRepository.downloadAudio(context, info.audioUrl, info.audioItag, onProgress)
            Uri.fromFile(file).also { _audioUri.value = it }
        } catch (e: Exception) {
            null
        }
    }

    // ---------------------------------------------------------------
    // Pilihan export v2
    // ---------------------------------------------------------------

    fun updateExportOptions(options: ExportOptions) {
        _exportOptions.value = options
    }

    fun updateRatio(ratio: OutputRatio) {
        _exportOptions.value = _exportOptions.value.copy(ratio = ratio)
    }

    fun updateWatermark(config: WatermarkConfig) {
        _exportOptions.value = _exportOptions.value.copy(watermark = config)
    }

    fun updateSubtitleStyle(style: SubtitleStyle) {
        _exportOptions.value = _exportOptions.value.copy(subtitleStyle = style)
    }

    fun clearSubtitles() {
        _subtitleEntries.value = emptyList()
        _subtitleStatus.value = ""
    }

    fun refreshGeminiKey(context: Context) {
        _hasGeminiKey.value = ApiKeyStore.hasKey(context)
    }

    /** Opsi export lengkap: pilihan user + subtitle yang sudah dibuat (kalau ada). */
    private fun currentExportOptions(): ExportOptions =
        _exportOptions.value.copy(subtitles = _subtitleEntries.value)

    // ---------------------------------------------------------------
    // Subtitle Gemini v2
    // ---------------------------------------------------------------

    /**
     * Buat subtitle untuk rentang [startMs, endMs) (biasanya rentang klip
     * yang sedang diedit). Audio dipotong dulu dari sumber (video galeri
     * atau file audio YouTube), lalu dikirim ke Gemini.
     * Kalau API key belum diisi, beri pesan dan jangan panggil Gemini.
     */
    fun generateSubtitles(context: Context, startMs: Long, endMs: Long) {
        viewModelScope.launch {
            val key = ApiKeyStore.getKey(context)
            if (key == null) {
                _subtitleStatus.value = "Isi API key Gemini dulu di Pengaturan."
                return@launch
            }
            // YouTube: kirim link langsung ke Gemini — TANPA download audio.
            // (Dulu: download audio utuh dulu, itu yang bikin lama.)
            if (isYouTubeSource) {
                val info = (_youtubeState.value as? YouTubeFetchState.Ready)?.info
                val ytUrl = info?.url
                if (ytUrl != null) {
                    _subtitleStatus.value = "Meminta subtitle ke Gemini (langsung dari link)..."
                    when (val result = GeminiSubtitleService.generateSubtitlesFromUrl(
                        key, ytUrl, startMs, endMs
                    )) {
                        is GeminiSubtitleService.Result.Success -> {
                            _subtitleEntries.value = result.entries
                            _subtitleStatus.value =
                                "Subtitle siap: ${result.entries.size} baris. " +
                                    "Subtitle akan dibakar saat export."
                            return@launch
                        }
                        is GeminiSubtitleService.Result.Failure -> {
                            // Gagal via link (mis. video tidak publik / kuota
                            // YouTube Gemini habis) — jatuh ke jalur audio.
                            _subtitleStatus.value =
                                "Subtitle via link gagal, coba lewat audio..."
                        }
                    }
                }
            }
            if (isYouTubeSource && _audioUri.value == null) {
                _subtitleStatus.value = "Mengunduh audio untuk subtitle... 0%"
                val downloaded = ensureYouTubeAudio(context) { p ->
                    _subtitleStatus.value =
                        "Mengunduh audio untuk subtitle... ${(p * 100).toInt()}%"
                }
                if (downloaded == null) {
                    _subtitleStatus.value =
                        "Download audio gagal. Link videonya mungkin sudah kedaluwarsa — " +
                            "ambil info video lagi dari layar utama, lalu coba lagi."
                    return@launch
                }
            }
            val sourceUri = _audioUri.value ?: _videoUri.value ?: return@launch
            _subtitleStatus.value = "Menyiapkan audio klip..."
            val audioFile = withContext(Dispatchers.IO) {
                AudioSegmentExtractor.extract(context, sourceUri, startMs, endMs)
            }
            if (audioFile == null) {
                _subtitleStatus.value = "Gagal mengambil audio untuk subtitle."
                return@launch
            }
            _subtitleStatus.value = "Meminta subtitle ke Gemini..."
            when (val result = GeminiSubtitleService.generateSubtitles(key, audioFile)) {
                is GeminiSubtitleService.Result.Success -> {
                    _subtitleEntries.value = result.entries
                    _subtitleStatus.value =
                        "Subtitle siap: ${result.entries.size} baris. " +
                            "Subtitle akan dibakar saat export."
                }
                is GeminiSubtitleService.Result.Failure -> {
                    _subtitleStatus.value = "Subtitle gagal: ${result.message}"
                }
            }
            try { audioFile.delete() } catch (_: Exception) { }
        }
    }

    // ---------------------------------------------------------------
    // Export (v1, dengan opsi v2)
    // ---------------------------------------------------------------

    /** Export satu rentang sebagai klip. */
    /**
     * Sumber frame untuk deteksi wajah saat export: stream video-only
     * YouTube (progresif, bisa dibaca frame-nya) kalau ada; kalau tidak,
     * pakai sumber video itu sendiri (file galeri / stream muxed).
     */
    private fun faceSourceUri(): Uri? {
        val info = (_youtubeState.value as? YouTubeFetchState.Ready)?.info
        info?.videoOnlyUrl?.let { return Uri.parse(it) }
        return _videoUri.value
    }

    fun exportRange(context: Context, startMs: Long, endMs: Long) {
        val uri = _videoUri.value ?: return
        viewModelScope.launch {
            _exportProgress.value = 0f
            _statusMessage.value = "Mengekspor klip..."
            val name = nextClipName()
            val out = ClipExporter.exportClip(
                context, uri, startMs, endMs, name, currentExportOptions(),
                isHls = _videoIsHls.value,
                sourceAspectRatio = _sourceAspectRatio.value,
                faceSampleUri = faceSourceUri()
            ) { p -> _exportProgress.value = p }
            _exportProgress.value = null
            _statusMessage.value = if (out != null) {
                "Klip tersimpan: $name"
            } else {
                "Export gagal. Kalau link videonya sudah lama diambil, ambil info video lagi " +
                    "dari layar utama lalu export ulang."
            }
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
                val out = ClipExporter.exportClip(
                    context, uri, cursor, clipEnd, name, currentExportOptions(),
                    isHls = _videoIsHls.value,
                    sourceAspectRatio = _sourceAspectRatio.value,
                    faceSampleUri = faceSourceUri()
                ) { p -> _exportProgress.value = p }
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
     *
     * Sumber YouTube: analisis memakai file AUDIO yang sudah diunduh
     * (tanpa video utuh), jadi tanpa skor gerakan. Sumber galeri: seperti v1.
     */
    fun findViralClips(context: Context, category: ClipCategory, keywords: List<String>) {
        val uri = _videoUri.value ?: return
        viewModelScope.launch {
            _viralProgress.value = ViralProgress.Analyzing("Mulai menganalisis...")
            // Sumber YouTube: analisis on-device butuh file audio. Kalau
            // belum diunduh, unduh dulu sekarang (bukan di awal).
            var audioUri = _audioUri.value
            if (audioUri == null && isYouTubeSource) {
                _viralProgress.value = ViralProgress.Analyzing("Mengunduh audio dulu untuk analisis... 0%")
                audioUri = ensureYouTubeAudio(context) { p ->
                    _viralProgress.value = ViralProgress.Analyzing(
                        "Mengunduh audio dulu untuk analisis... ${(p * 100).toInt()}%"
                    )
                }
                if (audioUri == null) {
                    _viralProgress.value = ViralProgress.Failed(
                        "Download audio gagal. Coba lagi, atau pakai cari pakai Gemini."
                    )
                    return@launch
                }
            }
            val finder = ViralClipFinder()
            val candidates = if (audioUri != null) {
                finder.findCandidatesAudioOnly(
                    context, audioUri, category, keywords, _videoDurationMs.value
                ) { message -> _viralProgress.value = ViralProgress.Analyzing(message) }
            } else {
                finder.findCandidates(context, uri, category, keywords) { message ->
                    _viralProgress.value = ViralProgress.Analyzing(message)
                }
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

    /**
     * Cari klip viral pakai Gemini: kirim link YouTube langsung ke Gemini
     * (tanpa download audio — Gemini menonton videonya sendiri).
     * Hanya untuk sumber YouTube; butuh API key di Pengaturan.
     */
    fun findViralClipsWithGemini(context: Context, category: ClipCategory, keywords: List<String>) {
        val info = (_youtubeState.value as? YouTubeFetchState.Ready)?.info ?: return
        viewModelScope.launch {
            val key = ApiKeyStore.getKey(context)
            if (key == null) {
                _viralProgress.value = ViralProgress.Failed(
                    "API key Gemini belum diisi. Isi dulu di Pengaturan, lalu coba lagi."
                )
                return@launch
            }
            _viralProgress.value = ViralProgress.Analyzing("Gemini sedang menonton videonya...")
            when (val result = GeminiClipFinder.findClips(key, info.url, info.durationMs, category, keywords)) {
                is GeminiClipFinder.Result.Success -> {
                    _viralProgress.value = if (result.candidates.isEmpty()) {
                        ViralProgress.Failed(
                            "Gemini tidak menemukan momen yang cocok. " +
                                "Coba kategori lain atau video lain."
                        )
                    } else {
                        ViralProgress.Done(result.candidates)
                    }
                }
                is GeminiClipFinder.Result.Failure -> {
                    _viralProgress.value = ViralProgress.Failed(result.message)
                }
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
