package com.naufalseblak.reelclipper.subtitle

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.naufalseblak.reelclipper.model.SrtParser
import com.naufalseblak.reelclipper.model.SubtitleEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Subtitle otomatis lewat Gemini API (Google AI Studio, gratis).
 *
 * Alur: potongan audio klip (file .m4a dari [AudioSegmentExtractor])
 * dikirim sebagai base64 ke `generateContent`, lalu Gemini diminta
 * mengembalikan subtitle Bahasa Indonesia format SRT.
 *
 * - Model default: gemini-2.5-flash (stabil, multimodal, murah).
 * - API key HANYA dari [com.naufalseblak.reelclipper.settings.ApiKeyStore]
 *   (key milik user, tersimpan terenkripsi di HP). Tanpa key, jangan panggil.
 * - Timestamp SRT yang dikembalikan Gemini relatif terhadap awal audio
 *   yang dikirim (= awal klip), jadi langsung cocok dengan timeline klip
 *   hasil export.
 */
object GeminiSubtitleService {

    const val MODEL = "gemini-2.5-flash"

    private const val ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    sealed interface Result {
        data class Success(val entries: List<SubtitleEntry>) : Result
        data class Failure(val message: String) : Result
    }

    private const val PROMPT = "Transkripsikan audio ini menjadi subtitle Bahasa Indonesia " +
        "format SRT. Aturan: setiap subtitle maksimal 2 baris teks, durasi tiap " +
        "subtitle 1 sampai 6 detik, timestamp format jam:menit:detik,milidetik " +
        "(contoh 00:00:01,000 --> 00:00:04,500), dan timestamp dimulai dari " +
        "00:00:00,000 yaitu awal audio ini. Bagian tanpa ucapan jangan dibuatkan " +
        "subtitle. Tulis HANYA blok SRT di dalam ```srt ... ```, tanpa penjelasan lain."

    /**
     * Kirim [audioFile] (.m4a, potongan sepanjang klip) ke Gemini dan
     * kembalikan daftar subtitle hasil parse. Tidak pernah melempar exception.
     */
    suspend fun generateSubtitles(apiKey: String, audioFile: File): Result =
        withContext(Dispatchers.IO) {
            try {
                val base64 = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)

                val audioPart = JSONObject().put(
                    "inlineData",
                    JSONObject().put("mimeType", "audio/mp4").put("data", base64)
                )
                val textPart = JSONObject().put("text", PROMPT)
                val contents = JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(audioPart).put(textPart))
                )
                val bodyJson = JSONObject()
                    .put("contents", contents)
                    .put(
                        "generationConfig",
                        JSONObject()
                            .put("temperature", 0.2)
                            .put("maxOutputTokens", 8192)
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
                    val entries = SrtParser.parse(extractSrtBlock(reply))
                    if (entries.isEmpty()) {
                        Result.Failure(
                            "Gemini tidak mengembalikan subtitle. " +
                                "Mungkin klip ini tidak ada ucapan yang jelas."
                        )
                    } else {
                        Result.Success(entries)
                    }
                }
            } catch (e: Exception) {
                Result.Failure(e.message ?: "Gagal menghubungi Gemini.")
            }
        }

    /**
     * Subtitle TANPA download audio: kirim link YouTube langsung ke Gemini
     * (file_data, sama seperti pencari klip) dan minta SRT untuk rentang
     * [startMs, endMs). Timestamp SRT relatif terhadap awal rentang.
     * Dipakai untuk sumber YouTube; tanpa key jangan panggil.
     * Kalau gagal, pemanggil jatuh kembali ke jalur audio.
     */
    suspend fun generateSubtitlesFromUrl(
        apiKey: String,
        youtubeUrl: String,
        startMs: Long,
        endMs: Long
    ): Result = withContext(Dispatchers.IO) {
        try {
            val startSec = startMs / 1000.0
            val endSec = endMs / 1000.0
            val prompt = "Transkripsikan ucapan dalam video YouTube ini dari detik " +
                "$startSec sampai detik $endSec menjadi subtitle Bahasa Indonesia " +
                "format SRT. Aturan: setiap subtitle maksimal 2 baris teks, durasi " +
                "tiap subtitle 1 sampai 6 detik, timestamp format jam:menit:detik," +
                "milidetik (contoh 00:00:01,000 --> 00:00:04,500), dan timestamp " +
                "dimulai dari 00:00:00,000 yaitu awal rentang ini (detik $startSec " +
                "di video). Bagian tanpa ucapan jangan dibuatkan subtitle. Tulis " +
                "HANYA blok SRT di dalam ```srt ... ```, tanpa penjelasan lain."

            val filePart = JSONObject().put(
                "fileData",
                JSONObject()
                    .put("fileUri", youtubeUrl)
                    .put("mimeType", "video/*")
            )
            val textPart = JSONObject().put("text", prompt)
            val contents = JSONArray().put(
                JSONObject().put("parts", JSONArray().put(filePart).put(textPart))
            )
            val bodyJson = JSONObject()
                .put("contents", contents)
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", 0.2)
                        .put("maxOutputTokens", 8192)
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
                val entries = SrtParser.parse(extractSrtBlock(reply))
                if (entries.isEmpty()) {
                    Result.Failure(
                        "Gemini tidak mengembalikan subtitle. " +
                            "Mungkin rentang ini tidak ada ucapan yang jelas."
                    )
                } else {
                    Result.Success(entries)
                }
            }
        } catch (e: Exception) {
            Result.Failure(e.message ?: "Gagal menghubungi Gemini.")
        }
    }

    /** Ambil isi blok ```srt ... ```, atau seluruh teks kalau tidak ada blok kode. */
    internal fun extractSrtBlock(text: String): String {
        val srtBlock = Regex("```srt\\s*(.*?)```", RegexOption.DOT_MATCHES_ALL)
            .find(text)?.groupValues?.getOrNull(1)
        if (!srtBlock.isNullOrBlank()) return srtBlock.trim()
        val anyBlock = Regex("```\\s*(.*?)```", RegexOption.DOT_MATCHES_ALL)
            .find(text)?.groupValues?.getOrNull(1)
        if (!anyBlock.isNullOrBlank()) return anyBlock.trim()
        return text.trim()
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
