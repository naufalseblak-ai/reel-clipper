package com.naufalseblak.reelclipper.model

/**
 * Kategori yang WAJIB dipilih user sebelum "Cari Klip Viral".
 *
 * Sinyal "viral" itu beda per kategori, jadi satu skor untuk semua video
 * hasilnya sering meleset. Ide ini dari najih (diolah, bukan mentah):
 * - Humor: tawa itu punchline, bukan awal. Cari tawanya dulu, lalu mundur
 *   untuk menemukan setup / awal percakapannya.
 * - Serius / edukasi: user yang tahu kata kuncinya. Cari bagian "daging"
 *   di mana kata kunci itu paling padat dan diikuti penjelasan.
 * - Otomatis / umum: skor lama, kalau user tidak mau mikir kategori.
 *
 * Semua kategori tetap 100% gratis, on-device, tanpa API key.
 */
enum class ClipCategory(
    val label: String,
    val description: String
) {
    HUMOR(
        label = "Humor",
        description = "Akan dicari tawanya, lalu mundur ke awal ceritanya."
    ),
    SERIUS(
        label = "Serius / Edukasi",
        description = "Masukkan kata kunci, dicari bagian daging yang paling berisi."
    ),
    OTOMATIS(
        label = "Otomatis / Umum",
        description = "Pakai skor lama: suara ramai + bicara padat + gerakan."
    );

    companion object {
        /** Daftar kategori dalam urutan tampil di layar. */
        fun all(): List<ClipCategory> = listOf(HUMOR, SERIUS, OTOMATIS)
    }
}

/** Permintaan pencarian viral: kategori + kata kunci (hanya untuk SERIUS). */
data class ViralSearchRequest(
    val category: ClipCategory,
    /** Kata kunci user, sudah dibersihkan: huruf kecil, tanpa spasi berlebih, unik, maks 5. */
    val keywords: List<String> = emptyList()
) {
    companion object {
        /** Parse input user "cara, tips, rahasia" menjadi daftar kata kunci bersih. */
        fun parseKeywords(raw: String): List<String> =
            raw.split(",")
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .distinct()
                .take(5)
    }
}
