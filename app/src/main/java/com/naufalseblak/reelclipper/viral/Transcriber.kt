package com.naufalseblak.reelclipper.viral

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Transkrip gratis on-device memakai [SpeechRecognizer] bawaan Android
 * (bahasa Indonesia). TIDAK ADA API key, TIDAK ADA panggilan network ke AI.
 *
 * Cara kerja (jujur soal batasannya): Android tidak menyediakan API untuk
 * mentranskrip file audio secara langsung. Jadi transkrip dilakukan dengan
 * memutar audio video sambil SpeechRecognizer mendengarkan lewat mikrofon.
 * Kualitasnya tergantung HP dan paket bahasa yang terinstal; di sebagian HP
 * pengenalan suara memakai layanan Google dan butuh internet.
 *
 * Karena itu transkrip di sini murni BEST-EFFORT dan OPSIONAL:
 * - Kalau tidak tersedia / gagal / timeout -> kembalikan null.
 * - [ViralClipFinder] TIDAK PERNAH gagal hanya karena transkrip tidak ada;
 *   ia fallback penuh ke analisis audio + visual.
 *
 * Untuk video di atas 5 menit, transkrip dilewati supaya proses tidak
 * terlalu lama (lihat [ViralClipFinder]).
 */
object Transcriber {

    /** Satu potongan hasil dengar, beserta perkiraan waktunya di video. */
    data class TranscriptPiece(val text: String, val approxTimeMs: Long)

    fun isAvailable(context: Context): Boolean =
        SpeechRecognizer.isRecognitionAvailable(context)

    /**
     * Dengarkan audio video dari [startMs] sampai [endMs] (atau sampai
     * [maxListenMs]), kumpulkan hasil parsial beserta perkiraan waktunya.
     * Kembalikan null kalau tidak ada hasil sama sekali.
     * Harus dipanggil dari coroutine; pekerjaan SpeechRecognizer jalan di
     * main thread, MediaPlayer juga.
     */
    suspend fun transcribeRange(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        maxListenMs: Long = 300_000L
    ): List<TranscriptPiece>? = withContext(Dispatchers.Main) {
        if (!isAvailable(context)) return@withContext null
        val listenMs = minOf(endMs - startMs, maxListenMs).coerceAtLeast(1000L)
        suspendCancellableCoroutine { cont ->
            val pieces = mutableListOf<TranscriptPiece>()
            val mainHandler = Handler(Looper.getMainLooper())
            var player: MediaPlayer? = null
            var recognizer: SpeechRecognizer? = null
            var finished = false

            fun finish(result: List<TranscriptPiece>?) {
                if (finished) return
                finished = true
                mainHandler.removeCallbacksAndMessages(null)
                try { recognizer?.stopListening() } catch (_: Exception) { }
                try { recognizer?.destroy() } catch (_: Exception) { }
                try { player?.stop() } catch (_: Exception) { }
                try { player?.release() } catch (_: Exception) { }
                if (cont.isActive) cont.resume(result?.takeIf { it.isNotEmpty() })
            }

            try {
                val startElapsed = SystemClock.elapsedRealtime()
                recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) { finish(pieces) }
                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = list?.firstOrNull().orEmpty()
                        if (text.isNotBlank()) {
                            pieces.add(
                                TranscriptPiece(
                                    text,
                                    SystemClock.elapsedRealtime() - startElapsed + startMs
                                )
                            )
                        }
                        finish(pieces)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = list?.firstOrNull().orEmpty()
                        if (text.isNotBlank()) {
                            val approx = SystemClock.elapsedRealtime() - startElapsed + startMs
                            val last = pieces.lastOrNull()
                            // Gabung parsial yang berurutan supaya tidak duplikat.
                            if (last == null || !text.startsWith(last.text)) {
                                pieces.add(TranscriptPiece(text, approx))
                            }
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                }
                recognizer.startListening(intent)

                // Putar audio video supaya SpeechRecognizer bisa mendengarnya.
                player = MediaPlayer().apply {
                    setDataSource(context, uri)
                    prepare()
                    seekTo(startMs.toInt())
                    start()
                }
                // Berhenti tepat di akhir rentang + toleransi 4 detik.
                mainHandler.postDelayed({ finish(pieces) }, listenMs + 4000)
            } catch (e: Exception) {
                finish(null)
            }

            cont.invokeOnCancellation { finish(null) }
        }
    }
}
