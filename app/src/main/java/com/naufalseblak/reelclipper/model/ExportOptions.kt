package com.naufalseblak.reelclipper.model

import android.graphics.Color
import android.net.Uri

/**
 * Pilihan output v2: rasio, watermark, dan gaya subtitle.
 * Semua pilihan disimpan di [com.naufalseblak.reelclipper.ui.AppViewModel]
 * dan dipakai saat export oleh [com.naufalseblak.reelclipper.export.ClipExporter].
 */

/** Rasio video hasil export. Default 9:16 (Reels). */
enum class OutputRatio(val label: String, val ratio: Float) {
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_16_9("16:9", 16f / 9f)
}

/** Mode watermark: mati, tulisan saja, logo saja, atau keduanya. */
enum class WatermarkMode(val label: String) {
    OFF("Mati"),
    TEXT("Tulisan"),
    LOGO("Logo"),
    BOTH("Tulisan + Logo")
}

/** Posisi watermark di frame. */
enum class WatermarkPosition(val label: String) {
    TOP_RIGHT("Kanan atas"),
    BOTTOM_RIGHT("Kanan bawah")
}

/** Satu pilihan font bawaan sistem (dipakai lewat TypefaceSpan). */
data class AppFont(val id: String, val label: String, val family: String) {
    companion object {
        val SANS = AppFont("sans", "Sans", "sans-serif")
        val SERIF = AppFont("serif", "Serif", "serif")
        val MONO = AppFont("mono", "Mono", "monospace")
        val LIGHT = AppFont("light", "Ringan", "sans-serif-light")
        val BLACK = AppFont("black", "Tebal", "sans-serif-black")
        val CONDENSED = AppFont("condensed", "Ramping", "sans-serif-condensed")

        fun all(): List<AppFont> = listOf(SANS, SERIF, MONO, LIGHT, BLACK, CONDENSED)
        fun byId(id: String): AppFont = all().firstOrNull { it.id == id } ?: SANS
    }
}

/** Satu pilihan warna (label + nilai ARGB). */
data class AppColor(val label: String, val argb: Int) {
    companion object {
        val WHITE = AppColor("Putih", Color.WHITE)
        val YELLOW = AppColor("Kuning", Color.YELLOW)
        val CYAN = AppColor("Cyan", Color.CYAN)
        val GREEN = AppColor("Hijau", Color.GREEN)
        val PINK = AppColor("Pink", Color.MAGENTA)
        val ORANGE = AppColor("Oranye", 0xFFFF5722.toInt())
        val BLUE = AppColor("Biru", 0xFF2196F3.toInt())
        val BLACK = AppColor("Hitam", Color.BLACK)

        fun all(): List<AppColor> =
            listOf(WHITE, YELLOW, CYAN, GREEN, PINK, ORANGE, BLUE, BLACK)
    }
}

/** Konfigurasi watermark untuk satu export. */
data class WatermarkConfig(
    val mode: WatermarkMode = WatermarkMode.OFF,
    val text: String = "",
    val font: AppFont = AppFont.SANS,
    val color: AppColor = AppColor.WHITE,
    /** Gambar logo pilihan user (dari galeri), null kalau belum dipilih. */
    val logoUri: Uri? = null,
    val position: WatermarkPosition = WatermarkPosition.BOTTOM_RIGHT
)

/** Ukuran subtitle (dipakai sebagai skala overlay). */
enum class SubtitleSize(val label: String, val scale: Float) {
    SMALL("Kecil", 0.7f),
    MEDIUM("Sedang", 1.0f),
    LARGE("Besar", 1.4f)
}

/** Posisi subtitle di frame. */
enum class SubtitlePosition(val label: String) {
    BOTTOM("Bawah"),
    CENTER("Tengah"),
    TOP("Atas")
}

/** Gaya subtitle yang dibakar ke video export. */
data class SubtitleStyle(
    val font: AppFont = AppFont.SANS,
    val color: AppColor = AppColor.WHITE,
    val size: SubtitleSize = SubtitleSize.MEDIUM,
    val position: SubtitlePosition = SubtitlePosition.BOTTOM
)

/** Semua pilihan export dalam satu objek (diteruskan ke ClipExporter). */
data class ExportOptions(
    val ratio: OutputRatio = OutputRatio.RATIO_9_16,
    val watermark: WatermarkConfig = WatermarkConfig(),
    /** Subtitle yang sudah dibuat (kosong = tanpa subtitle). */
    val subtitles: List<SubtitleEntry> = emptyList(),
    val subtitleStyle: SubtitleStyle = SubtitleStyle()
)
