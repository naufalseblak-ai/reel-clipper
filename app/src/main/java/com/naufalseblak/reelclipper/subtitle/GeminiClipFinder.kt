package com.naufalseblak.reelclipper.subtitle

import com.naufalseblak.reelclipper.model.ClipCategory
import com.naufalseblak.reelclipper.model.ViralCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Cari klip viral pakai Gemini API (Google AI Studio).
 *
 * Beda dengan pencari on-device ([com.naufalseblak.reelclipper.viral.ViralClipFinder]
 * yang butuh file audio lokal): di sini link YouTube dikirim LANGSUNG ke
 * Gemini sebagai file_data, dan Gemini menonton videonya sendiri lalu
 * mengembalikan momen-momen viral beserta timestamp-nya. Jadi TIDAK ADA
 * download audio untuk langkah ini.
 *
 * - Model: gemini-2.5-flash (sama seperti subtitle).
 * - API key dari [com.naufalseblak.reelclipper.settings.ApiKeyStore]
 *   (key milik user, tersimpan di HP). Tanpa key, jangan panggil.
 * - Fitur YouTube URL di Gemini API masih preview: hanya video PUBLIK,
 *   1 video per request, maks 8 jam video YouTube per hari.
 * - Timestamp yang dikembalikan Gemini adalah perkiraan — kandidat tetap
 *   bisa di-preview sebelum di-export.
 */
object GeminiClipFinder {

    private const val ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/models/${GeminiSubtitleService.MODEL}:generateContent"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    sealed interface Result {
        data class Success(val candidates: List<ViralCandidate>) : Result
        data class Failure(val message: String) : Result
    }

    /**
     * Kirim link YouTube ke Gemini dan kembalikan kandidat klip viral.
     * Tidak pernah melempar exception; kegagalan dilaporkan lewat [Result.Failure].
     */
    suspend fun findClips(
        apiKey: String,
        youtubeUrl: String,
        durationMs: Long,
        category: ClipCategory,
        keywords: List<String>
    ): Result = withContext(Dispatchers.IO) {
        try {
            val canonicalUrl = canonicalYouTubeUrl(youtubeUrl)
                ?: return@withContext Result.Failure("Link YouTube tidak dikenali.")
            val durationSec = (durationMs / 1000).coerceAtLeast(1)

            val videoPart = JSONObject().put(
                "fileData",
                JSONObject().put("fileUri", canonicalUrl)
            )
            val textPart = JSONObject().put("text", buildPrompt(durationSec, category, keywords))
            val contents = JSONArray().put(
                JSONObject().put("parts", JSONArray().put(videoPart).put(textPart))
            )
            val bodyJson = JSONObject()
                .put("contents", contents)
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", 0.4)
                        .put("maxOutputTokens", 4096)
                        .put("responseMimeType", "application/json")
                )

            val request = Request.Builder()
                .url(ENDPOINT)
                .header("x-goog-api-key", apiKey)
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.Failure(
                        "Gemini error HTTP ${response.code}: ${extractErrorMessage(raw)}"
                    )
                }
                val reply = JSONObject(raw)
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                val candidates = parseCandidates(reply, durationMs, category)
                if (candidates.isEmpty()) {
                    Result.Failure(
                        "Gemini tidak mengembalikan kandidat klip. " +
                            "Coba kategori lain atau video lain."
                    )
                } else {
                    Result.Success(candidates)
                }
            }
        } catch (e: Exception) {
            Result.Failure(e.message ?: "Gagal menghubungi Gemini.")
        }
    }

    private fun buildPrompt(durationSec: Long, category: ClipCategory, keywords: List<String>): String {
        val focus = when (category) {
            ClipCategory.HUMOR -> "momen paling LUCU dan paling berpotensi viral untuk Reels: punchline, reaksi kocak, kejadian absurd, atau momen yang bikin orang tertawa dan ingin membagikannya"
            ClipCategory.SERIUS -> "bagian paling PADAT membahas kata kunci berikut: ${keywords.joinToString(", ")}. Cari bagian \"daging\" yang berisi penjelasan atau isi penting tentang kata kunci itu"
            ClipCategory.OTOMATIS -> "momen paling MENARIK dan paling berpotensi viral untuk Reels: hook kuat, momen mengejutkan, emosi tinggi, atau informasi berharga"
        }
        return "Video YouTube ini berdurasi $durationSec detik. Cari 5 $focus. " +
            "Kembalikan HANYA JSON array dengan format: " +
            "[{\"start\": detik, \"end\": detik, \"score\": 0-100, \"reason\": \"alasan singkat\"}]. " +
            "Aturan: start dan end dalam detik (angka, boleh desimal), setiap klip 15 sampai 30 detik, " +
            "start minimal 0, end maksimal $durationSec, urutkan dari skor tertinggi. " +
            "Jangan tulis penjelasan lain di luar JSON."
    }

    /** Ubah youtu.be/ID, shorts/ID, atau watch?v=ID menjadi URL youtube.com/watch standar. */
    internal fun canonicalYouTubeUrl(url: String): String? {
        val trimmed = url.trim()
        val id = Regex("[?&]v=([A-Za-z0-9_-]{6,})").find(trimmed)?.groupValues?.getOrNull(1)
            ?: Regex("youtu\\.be/([A-Za-z0-9_-]{6,})").find(trimmed)?.groupValues?.getOrNull(1)
            ?: Regex("youtube\\.com/(?:shorts|live|embed)/([A-Za-z0-9_-]{6,})").find(trimmed)?.groupValues?.getOrNull(1)
            ?: return null
        return "https://www.youtube.com/watch?v=$id"
    }

    /** Parse JSON array Gemini menjadi kandidat; buang yang tidak valid, urutkan, ambil 5 terbaik. */
    internal fun parseCandidates(json: String, durationMs: Long, category: ClipCategory): List<ViralCandidate> {
        return try {
            val arrayText = json.substring(json.indexOf('['), json.lastIndexOf(']') + 1)
            val array = JSONArray(arrayText)
            val parsed = mutableListOf<ViralCandidate>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val startMs = (obj.optDouble("start", -1.0) * 1000).toLong()
                var endMs = (obj.optDouble("end", -1.0) * 1000).toLong()
                val score = obj.optInt("score", 0).coerceIn(0, 100)
                val reason = obj.optString("reason", "").trim()
                if (startMs < 0 || endMs <= startMs) continue
                endMs = minOf(endMs, durationMs, startMs + 30_000)
                if (endMs - startMs < 5_000) continue
                parsed.add(
                    ViralCandidate(
                        startMs = startMs,
                        endMs = endMs,
                        score = score,
                        reasons = if (reason.isNotBlank()) listOf(reason) else listOf("Dipilih Gemini."),
                        volumeScore = 0f,
                        densityScore = 0f,
                        motionScore = 0f,
                        hookScore = 0f,
                        hookWords = emptyList(),
                        category = category
                    )
                )
            }
            parsed.sortedByDescending { it.score }.take(5)
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Ambil pesan error dari JSON error Gemini, kalau ada. */
    internal fun extractErrorMessage(raw: String): String {
        return try {
            JSONObject(raw).optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() } ?: raw.take(200)
        } catch (e: Exception) {
            raw.take(200)
        }
    }
}
