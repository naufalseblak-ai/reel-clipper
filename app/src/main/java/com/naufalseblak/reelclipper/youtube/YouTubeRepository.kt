package com.naufalseblak.reelclipper.youtube

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request as OkHttpRequest
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Satu pilihan kualitas video. */
data class YouTubeQuality(
    /** Label tampil, mis. "720p" atau "HLS (otomatis)". */
    val label: String,
    val height: Int,
    /** URL stream langsung (ditandatangani YouTube, berlaku beberapa jam). */
    val url: String,
    /** True kalau sumbernya HLS (fallback saat tidak ada stream gabungan). */
    val isHls: Boolean = false
)

/** Info video YouTube hasil ekstraksi — TANPA download file video. */
data class YouTubeVideoInfo(
    val url: String,
    val title: String,
    val uploader: String,
    val durationMs: Long,
    val qualities: List<YouTubeQuality>,
    /** URL stream audio saja (untuk analisis + subtitle, jauh lebih kecil). */
    val audioUrl: String,
    /** Itag audio (140 = m4a/AAC; dipakai untuk ekstensi file). */
    val audioItag: Int,
    /**
     * Rasio aspek video (lebar/tinggi, mis. 1.78 untuk 16:9), dari stream
     * video resolusi tertinggi. Dipakai untuk crop saat export, karena
     * MediaMetadataRetriever tidak bisa membaca dimensi dari manifest HLS.
     * Null kalau tidak ada stream video berdimensi.
     */
    val aspectRatio: Float? = null,
    /**
     * URL stream video-only resolusi tertinggi (progresif). Dipakai untuk
     * sampling frame deteksi wajah saat export — frame HLS tidak bisa
     * dibaca oleh MediaMetadataRetriever. Null kalau tidak ada.
     */
    val videoOnlyUrl: String? = null
)

/** Status pengambilan info/download YouTube di layar. */
sealed interface YouTubeFetchState {
    data object Idle : YouTubeFetchState
    data object Loading : YouTubeFetchState
    data class Ready(val info: YouTubeVideoInfo) : YouTubeFetchState
    data class Downloading(val progress: Float) : YouTubeFetchState
    data class Failed(val message: String) : YouTubeFetchState
}

/**
 * YouTube ala Opus Clip: analisis dulu, download HANYA yang dipilih.
 *
 * PENTING — tidak ada download video utuh di mana pun di aplikasi ini:
 * 1. [fetchInfo] hanya mengambil metadata + daftar stream (tanpa file video).
 * 2. [downloadAudio] hanya mengunduh trek AUDIO saja (sekitar 1 MB/menit)
 *    untuk analisis klip viral dan subtitle.
 * 3. Video TIDAK PERNAH diunduh utuh. Saat export, Transformer membaca
 *    stream progresif (muxed) lewat URL-nya langsung dan — berkat
 *    ClippingConfiguration + HTTP Range — hanya mengambil byte yang
 *    mencakup rentang klip yang dipilih. Kalau video tidak punya stream
 *    gabungan (banyak video 60fps begitu), dipakai HLS: Transformer
 *    hanya mengambil segmen dalam rentang klip. Jadi "download hanya
 *    klipnya" dikerjakan oleh ExoPlayer/Transformer sendiri, bukan dengan
 *    download manual segmen DASH (yang rapuh dan tidak sempat diuji).
 *
 * Catatan: URL stream YouTube ditandatangani dan kedaluwarsa (biasanya
 * beberapa jam). URL hanya disimpan di memori selama sesi berjalan;
 * kalau export gagal karena URL kedaluwarsa, ambil info lagi.
 */
object YouTubeRepository {

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Volatile
    private var initialized = false

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                NewPipe.init(OkHttpDownloader(httpClient), Localization.DEFAULT)
                initialized = true
            }
        }
    }

    /**
     * Ambil info video dari link YouTube (judul, durasi, daftar kualitas,
     * URL audio). Tidak mengunduh file video apa pun.
     * Melempar exception kalau link tidak valid / video tidak bisa dibaca.
     */
    suspend fun fetchInfo(url: String): YouTubeVideoInfo = withContext(Dispatchers.IO) {
        ensureInitialized()
        val cleanUrl = url.trim()
        require(cleanUrl.isNotBlank()) { "Link YouTube kosong." }
        val service = NewPipe.getServiceByUrl(cleanUrl)
        val info = StreamInfo.getInfo(service, cleanUrl)

        val title = info.name?.takeIf { it.isNotBlank() } ?: "Video YouTube"
        val durationMs = (info.duration * 1000L).coerceAtLeast(0L)

        // Utamakan stream gabungan (video+audio). Tapi banyak video YouTube
        // — termasuk yang 60fps — TIDAK PUNYA stream gabungan sama sekali,
        // hanya video-only + audio-only terpisah. Untuk video seperti itu
        // pakai HLS (manifest gabungan dari YouTube) sebagai fallback:
        // Transformer tetap hanya mengambil segmen dalam rentang klip.
        val muxed = info.videoStreams
            .filter { !it.isVideoOnly }
            .sortedByDescending { it.height }
            .distinctBy { it.height }
            .map { YouTubeQuality(label = it.resolution, height = it.height, url = it.content) }
        val qualities = if (muxed.isNotEmpty()) {
            muxed
        } else {
            val hlsUrl = info.hlsUrl
            if (!hlsUrl.isNullOrBlank()) {
                listOf(YouTubeQuality(label = "HLS (otomatis)", height = 0, url = hlsUrl, isHls = true))
            } else {
                emptyList()
            }
        }
        require(qualities.isNotEmpty()) {
            "Video ini tidak menyediakan stream gabungan video+audio maupun HLS. Coba video lain."
        }

        val audio = pickAudioStream(info.audioStreams)
        // Rasio aspek dari stream video resolusi tertinggi (video-only
        // DASH pun punya width/height). Ini satu-satunya sumber dimensi
        // yang bisa diandalkan untuk video HLS — MediaMetadataRetriever
        // tidak bisa membaca dimensi dari manifest HLS.
        val bestVideo = info.videoStreams
            .filter { it.width > 0 && it.height > 0 }
            .maxByOrNull { it.width * it.height }
        val aspectRatio = bestVideo?.let { it.width.toFloat() / it.height }
        // Stream video-only resolusi tertinggi — sumber frame untuk deteksi
        // wajah (progresif, jadi MediaMetadataRetriever bisa membacanya).
        val videoOnlyUrl = info.videoStreams
            .filter { it.isVideoOnly && it.width > 0 && it.height > 0 }
            .maxByOrNull { it.width * it.height }
            ?.content
        YouTubeVideoInfo(
            url = cleanUrl,
            title = title,
            uploader = info.uploaderName ?: "",
            durationMs = durationMs,
            qualities = qualities,
            audioUrl = audio.content,
            audioItag = audio.itag,
            aspectRatio = aspectRatio,
            videoOnlyUrl = videoOnlyUrl
        )
    }

    /** Pilih trek audio: utamakan itag 140 (m4a/AAC 128k), kalau tidak ada ambil bitrate tertinggi. */
    private fun pickAudioStream(streams: List<AudioStream>): AudioStream {
        require(streams.isNotEmpty()) { "Video ini tidak punya trek audio." }
        return streams.firstOrNull { it.itag == 140 }
            ?: streams.maxByOrNull { it.averageBitrate }
            ?: streams.first()
    }

    /**
     * Download HANYA trek audio ke file cache. Jauh lebih kecil dari video
     * (sekitar 1 MB/menit) sehingga analisis cepat. [onProgress] 0f..1f.
     */
    suspend fun downloadAudio(
        context: Context,
        audioUrl: String,
        audioItag: Int,
        onProgress: (Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val ext = if (audioItag == 140) ".m4a" else ".webm"
        val out = File(context.cacheDir, "yt_audio_${System.currentTimeMillis()}$ext")
        val request = OkHttpRequest.Builder().url(audioUrl).build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Download audio gagal: HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Tidak ada isi audio.")
            val total = body.contentLength()
            var done = 0L
            FileOutputStream(out).use { fos ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        fos.write(buffer, 0, read)
                        done += read
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        out
    }
}
