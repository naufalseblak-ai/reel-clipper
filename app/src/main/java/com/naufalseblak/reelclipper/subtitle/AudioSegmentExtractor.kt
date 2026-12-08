package com.naufalseblak.reelclipper.subtitle

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * Potong trek audio dari sebuah sumber (file video galeri ATAU file audio
 * YouTube yang sudah diunduh) pada rentang [startMs, endMs) menjadi file
 * .m4a baru di cache. Trek audio disalin apa adanya (tanpa re-encode),
 * jadi prosesnya cepat dan hasilnya cocok dikirim ke Gemini.
 *
 * Dipakai untuk subtitle: Gemini hanya butuh audio sepanjang klip yang
 * dipilih (15-30 detik, sekitar 0,5 MB), bukan audio video utuh.
 */
object AudioSegmentExtractor {

    /** Kembalikan file .m4a hasil potongan, atau null kalau gagal. */
    fun extract(context: Context, uri: Uri, startMs: Long, endMs: Long): File? {
        val out = File(context.cacheDir, "subtitle_audio_${System.currentTimeMillis()}.m4a")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    break
                }
            }
            if (audioTrack < 0) return null

            extractor.selectTrack(audioTrack)
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrack = muxer.addTrack(extractor.getTrackFormat(audioTrack))
            muxer.start()

            extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val read = extractor.readSampleData(buffer, 0)
                if (read < 0) break
                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs >= endMs * 1000) break
                info.set(0, read, sampleTimeUs, extractor.sampleFlags)
                muxer.writeSampleData(outTrack, buffer, info)
                extractor.advance()
            }
            muxer.stop()
            return out
        } catch (e: Exception) {
            try { out.delete() } catch (_: Exception) { }
            return null
        } finally {
            try { muxer?.release() } catch (_: Exception) { }
            try { extractor.release() } catch (_: Exception) { }
        }
    }
}
