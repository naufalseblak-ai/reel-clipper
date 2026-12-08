package com.naufalseblak.reelclipper.viral

/**
 * Skor hook dari transkrip bahasa Indonesia — gratis, tanpa API key.
 *
 * Hook yang kuat di 3 detik pertama membuat orang tidak skip. Kata-kata di
 * bawah ini menandai kalimat pembuka yang memancing rasa penasaran.
 * Dipakai hanya kalau transkrip tersedia; kalau tidak ada transkrip,
 * komponen ini bernilai 0 dan bobotnya dialihkan ke audio + visual.
 */
object HookScorer {

    /** Kata/frasa hook -> bobot (0..1). */
    private val hookWords: Map<String, Float> = mapOf(
        "ternyata" to 1.0f,
        "jangan skip" to 1.0f,
        "tunggu sampai akhir" to 1.0f,
        "rahasia" to 1.0f,
        "jangan sampai" to 0.9f,
        "tunggu dulu" to 0.9f,
        "kok bisa" to 0.9f,
        "viral" to 0.9f,
        "jangan" to 0.8f,
        "parah" to 0.8f,
        "gila" to 0.8f,
        "bayangin" to 0.8f,
        "lucu" to 0.7f,
        "serius" to 0.7f,
        "dengerin" to 0.7f,
        "gratis" to 0.6f,
        "sumpah" to 0.6f,
        "coba" to 0.5f
    )

    private val questionStarters = listOf(
        "apa", "siapa", "kapan", "di mana", "dimana", "kenapa", "bagaimana",
        "kok", "pernah", "tahu nggak", "tau nggak"
    )

    /** Hasil: skor 0..1 dan kata hook yang ketemu (untuk ditampilkan). */
    data class HookResult(val score: Float, val matchedWords: List<String>)

    fun score(transcript: String): HookResult {
        val text = transcript.lowercase().trim()
        if (text.isBlank()) return HookResult(0f, emptyList())
        var score = 0f
        val matched = mutableListOf<String>()
        for ((word, weight) in hookWords) {
            if (text.contains(word)) {
                score += weight
                matched.add(word)
            }
        }
        // Pertanyaan di awal = hook yang kuat.
        val firstWords = text.split(" ").take(3).joinToString(" ")
        val isQuestion = text.contains("?") ||
            questionStarters.any { text.startsWith(it) || firstWords.contains(it) }
        if (isQuestion) score += 0.3f
        return HookResult(score.coerceIn(0f, 1f), matched)
    }
}
