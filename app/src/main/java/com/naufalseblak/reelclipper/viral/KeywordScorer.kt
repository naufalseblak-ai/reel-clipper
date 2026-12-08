package com.naufalseblak.reelclipper.viral

/**
 * Skor kata kunci untuk kategori SERIUS / EDUKASI — gratis, on-device.
 *
 * User memasukkan 3-5 kata kunci, misalnya "cara, tips, rahasia".
 * Segmen yang skornya tinggi adalah segmen "daging": kata kuncinya muncul
 * berkali-kali (bukan sekali lewat) DAN ada penjelasan setelahnya, yang
 * diukur lewat kepadatan bicara di [ViralClipFinder].
 *
 * Kalau transkrip tidak tersedia, skor ini 0 dan [ViralClipFinder] fallback
 * ke kepadatan bicara + volume, supaya pencarian tidak gagal total.
 * Tidak ada API key, tidak ada panggilan network.
 */
object KeywordScorer {

    /** Hasil: skor 0..1, kata kunci yang ketemu, dan jumlah kemunculannya. */
    data class KeywordResult(
        val score: Float,
        val matchedKeywords: List<String>,
        val occurrences: Int
    )

    /**
     * Skor teks [text] (gabungan transkrip dalam satu segmen) terhadap
     * [keywords]. Kata kunci dicocokkan sebagai kata utuh bila memungkinkan,
     * kalau tidak sebagai substring — transkrip SpeechRecognizer sering
     * tidak punya tanda baca yang rapi.
     */
    fun score(text: String, keywords: List<String>): KeywordResult {
        val cleanKeywords = keywords.map { it.trim().lowercase() }.filter { it.isNotBlank() }.distinct()
        if (cleanKeywords.isEmpty()) return KeywordResult(0f, emptyList(), 0)
        val lower = " ${text.lowercase()} "
        var occurrences = 0
        val matched = mutableListOf<String>()
        for (keyword in cleanKeywords) {
            // Hitung kemunculan, batasi 5 per kata kunci supaya satu kata
            // yang diulang terus tidak mendominasi skor sendirian.
            var count = 0
            var from = 0
            while (count < 5) {
                val idx = lower.indexOf(keyword, from)
                if (idx < 0) break
                count++
                from = idx + keyword.length
            }
            if (count > 0) {
                matched.add(keyword)
                occurrences += count
            }
        }
        if (matched.isEmpty()) return KeywordResult(0f, emptyList(), 0)
        // 50% dari berapa banyak kata kunci yang ketemu, 50% dari seberapa
        // sering kata kunci itu muncul (dibatasi 5 kemunculan total).
        val coverage = matched.size.toFloat() / cleanKeywords.size
        val frequency = (occurrences.coerceAtMost(5).toFloat() / 5f)
        val score = (0.5f * coverage + 0.5f * frequency).coerceIn(0f, 1f)
        return KeywordResult(score, matched, occurrences)
    }
}
