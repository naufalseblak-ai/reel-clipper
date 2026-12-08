package com.naufalseblak.reelclipper.viral

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Analisis audio on-device, gratis, tanpa API key.
 *
 * Mendekode trek audio dengan [MediaCodec] bawaan Android lalu menghitung
 * energi (RMS) tiap 0,5 detik. Dari sini didapat:
 * - lonjakan volume (ketawa, teriakan, reaksi kaget),
 * - jeda sunyi (dipakai sebagai batas segmen supaya potongan tidak memotong
 *   kata di tengah),
 * - kepadatan bicara (bagian yang terus ngomong vs banyak diam).
 */
data class AudioAnalysis(
    val durationMs: Long,
    /** RMS tiap 0,5 detik, dinormalisasi 0..1 terhadap peak video ini. */
    val rmsPerHalfSecond: List<Float>,
    /** Ambang sunyi: di bawah nilai ini dianggap diam. */
    val silenceThreshold: Float
) {
    /** true kalau bin ke-[index] dianggap diam. */
    fun isSilent(index: Int): Boolean =
        index !in rmsPerHalfSecond.indices || rmsPerHalfSecond[index] < silenceThreshold

    /** Fraksi bin yang TIDAK diam di rentang [startMs, endMs). */
    fun speechDensity(startMs: Long, endMs: Long): Float {
        val from = (startMs / 500).toInt().coerceIn(0, rmsPerHalfSecond.size)
        val to = (endMs / 500).toInt().coerceIn(from, rmsPerHalfSecond.size)
        if (to <= from) return 0f
        val talking = (from until to).count { !isSilent(it) }
        return talking.toFloat() / (to - from)
    }

    /** RMS rata-rata dari 3 bin terkeras di rentang [startMs, endMs). */
    fun peakVolume(startMs: Long, endMs: Long): Float {
        val from = (startMs / 500).toInt().coerceIn(0, rmsPerHalfSecond.size)
        val to = (endMs / 500).toInt().coerceIn(from, rmsPerHalfSecond.size)
        if (to <= from) return 0f
        return rmsPerHalfSecond.subList(from, to).sortedDescending().take(3).average().toFloat()
    }

    /** Persentil ke-90 RMS, dipakai sebagai patokan "ramai" untuk video ini. */
    fun p90(): Float {
        if (rmsPerHalfSecond.isEmpty()) return 0f
        val sorted = rmsPerHalfSecond.sorted()
        return sorted[(sorted.size * 0.9).toInt().coerceIn(0, sorted.size - 1)]
    }
}

object AudioAnalyzer {

    /** Analisis audio sebuah video. Tidak pernah melempar exception. */
    fun analyze(context: Context, uri: Uri, durationMs: Long): AudioAnalysis {
        return try {
            analyzeInternal(context, uri, durationMs)
        } catch (e: Exception) {
            // Audio tidak bisa didekode (misalnya video tanpa suara):
            // kembalikan analisis kosong, bukan gagal total.
            AudioAnalysis(durationMs, emptyList(), 0.05f)
        }
    }

    private fun analyzeInternal(context: Context, uri: Uri, durationMs: Long): AudioAnalysis {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)

        var audioTrack = -1
        var mime: String? = null
        var sampleRate = 44100
        var channelCount = 1
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val m = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (m.startsWith("audio/")) {
                audioTrack = i
                mime = m
                sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                break
            }
        }
        if (audioTrack < 0 || mime == null) {
            extractor.release()
            return AudioAnalysis(durationMs, emptyList(), 0.05f)
        }

        extractor.selectTrack(audioTrack)
        val format = extractor.getTrackFormat(audioTrack)
        val decoder = MediaCodec.createDecoderByType(mime)
        decoder.configure(format, null, null, 0)
        decoder.start()

        // Jumlah sample (per channel) dalam 0,5 detik.
        val samplesPerWindow = sampleRate / 2
        val windowSums = mutableListOf<Double>()
        val windowCounts = mutableListOf<Int>()
        fun ensureWindow(index: Int) {
            while (windowSums.size <= index) {
                windowSums.add(0.0)
                windowCounts.add(0)
            }
        }

        val bufferInfo = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var safety = 0
        while (!outputDone && safety < 200_000) {
            safety++
            if (!inputDone) {
                val inIndex = decoder.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    val inBuf = decoder.getInputBuffer(inIndex)!!
                    val read = extractor.readSampleData(inBuf, 0)
                    if (read < 0) {
                        decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(inIndex, 0, read, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val outIndex = decoder.dequeueOutputBuffer(bufferInfo, 10_000)
            when {
                outIndex >= 0 -> {
                    val outBuf = decoder.getOutputBuffer(outIndex)!!
                    val windowIndex = (bufferInfo.presentationTimeUs / 500_000L).toInt()
                    accumulatePcm(outBuf, bufferInfo, channelCount, samplesPerWindow, windowIndex, ::ensureWindow, windowSums, windowCounts)
                    decoder.releaseOutputBuffer(outIndex, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { /* abaikan */ }
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> if (inputDone) outputDone = true
            }
        }
        decoder.stop()
        decoder.release()
        extractor.release()

        val rawRms = windowSums.mapIndexed { i, sum ->
            val count = windowCounts[i].coerceAtLeast(1)
            sqrt(sum / count).toFloat()
        }
        val peak = rawRms.maxOrNull() ?: 0f
        val normalized = if (peak > 0f) rawRms.map { it / peak } else rawRms
        // Ambang sunyi: 12% dari peak. Video yang pelan tetap punya ambang relatif.
        val threshold = 0.12f
        return AudioAnalysis(durationMs, normalized, threshold)
    }

    private fun accumulatePcm(
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
        channelCount: Int,
        samplesPerWindow: Int,
        startWindow: Int,
        ensureWindow: (Int) -> Unit,
        windowSums: MutableList<Double>,
        windowCounts: MutableList<Int>
    ) {
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        dup.position(info.offset)
        dup.limit(info.offset + info.size)
        var sampleInWindow = 0
        var window = startWindow
        var channel = 0
        while (dup.remaining() >= 2) {
            val sample = dup.short / 32768.0
            ensureWindow(window)
            windowSums[window] = windowSums[window] + sample * sample
            windowCounts[window] = windowCounts[window] + 1
            channel++
            if (channel >= channelCount) {
                channel = 0
                sampleInWindow++
                if (sampleInWindow >= samplesPerWindow) {
                    sampleInWindow = 0
                    window++
                }
            }
        }
    }
}
