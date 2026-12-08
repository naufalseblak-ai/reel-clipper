package com.naufalseblak.reelclipper.model

/**
 * Satu baris subtitle: teks yang tampil dari [startMs] sampai [endMs].
 * Waktu di sini relatif terhadap awal klip yang diekspor (bukan video asli),
 * karena subtitle dibuat dari potongan audio klip itu sendiri.
 */
data class SubtitleEntry(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

/**
 * Parser SRT sederhana (format yang diminta dari Gemini).
 * Toleran: menerima pemisah milidetik koma (`,`) atau titik (`.`),
 * melewati blok yang tidak lengkap, dan menggabungkan baris teks multi-baris.
 */
object SrtParser {

    fun parse(srt: String): List<SubtitleEntry> {
        val entries = mutableListOf<SubtitleEntry>()
        // Blok dipisah baris kosong.
        val blocks = srt.trim().split(Regex("\\R\\s*\\R"))
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            // Baris timestamp adalah baris yang mengandung "-->".
            val timeLine = lines.firstOrNull { it.contains("-->") } ?: continue
            val timeIndex = lines.indexOf(timeLine)
            val parts = timeLine.split("-->").map { it.trim() }
            if (parts.size != 2) continue
            val start = parseTimestamp(parts[0]) ?: continue
            val end = parseTimestamp(parts[1]) ?: continue
            if (end <= start) continue
            // Teks = semua baris setelah baris timestamp.
            val text = lines.drop(timeIndex + 1).joinToString("\n").trim()
            if (text.isEmpty()) continue
            entries.add(SubtitleEntry(start, end, text))
        }
        return entries.sortedBy { it.startMs }
    }

    /** "00:00:01,000" atau "00:01:02.500" -> milidetik. Null kalau tidak cocok. */
    fun parseTimestamp(raw: String): Long? {
        val match = Regex("""(\d+):(\d{2}):(\d{2})[,.](\d{3})""").find(raw.trim())
            ?: return null
        val (h, m, s, ms) = match.destructured
        return h.toLong() * 3_600_000L + m.toLong() * 60_000L +
            s.toLong() * 1_000L + ms.toLong()
    }
}
