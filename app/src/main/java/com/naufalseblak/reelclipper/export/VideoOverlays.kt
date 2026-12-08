@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.naufalseblak.reelclipper.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import com.naufalseblak.reelclipper.model.AppFont
import com.naufalseblak.reelclipper.model.ExportOptions
import com.naufalseblak.reelclipper.model.SubtitleEntry
import com.naufalseblak.reelclipper.model.SubtitlePosition
import com.naufalseblak.reelclipper.model.SubtitleStyle
import com.naufalseblak.reelclipper.model.WatermarkConfig
import com.naufalseblak.reelclipper.model.WatermarkMode
import com.naufalseblak.reelclipper.model.WatermarkPosition

/**
 * Overlay Media3 untuk export v2: watermark (tulisan/logo) dan subtitle.
 *
 * Semua overlay dibakar ke video saat export lewat [androidx.media3.effect.OverlayEffect].
 * Catatan posisi: anchor memakai Normalised Device Coordinates [-1, 1],
 * (0,0) = tengah frame, (1,1) = pojok kanan ATAS, (1,-1) = pojok kanan BAWAH.
 * Nilai skala di sini adalah perkiraan awal — kalau di HP hasilnya terlalu
 * besar/kecil, ubah konstanta SCALE_* di bawah.
 */
object VideoOverlays {

    private const val WATERMARK_TEXT_SCALE = 0.6f
    private const val WATERMARK_LOGO_SCALE = 0.25f
    private const val LOGO_MAX_WIDTH_PX = 512

    /** Bangun semua overlay untuk satu export (kosong kalau tidak ada yang aktif). */
    fun buildOverlays(context: Context, options: ExportOptions): List<TextureOverlay> {
        val overlays = mutableListOf<TextureOverlay>()
        buildWatermarkOverlays(context, options.watermark)?.let { overlays.addAll(it) }
        if (options.subtitles.isNotEmpty()) {
            overlays.add(TimedTextOverlay(options.subtitles, options.subtitleStyle))
        }
        return overlays
    }

    /** Overlay watermark sesuai mode (null kalau mode Mati / belum lengkap). */
    fun buildWatermarkOverlays(
        context: Context,
        config: WatermarkConfig
    ): List<TextureOverlay>? {
        val overlays = mutableListOf<TextureOverlay>()
        when (config.mode) {
            WatermarkMode.OFF -> return null
            WatermarkMode.TEXT, WatermarkMode.BOTH -> {
                if (config.text.isBlank()) {
                    if (config.mode == WatermarkMode.TEXT) return null
                } else {
                    val text = styledText(config.text.trim(), config.font, config.color.argb)
                    overlays.add(
                        TextOverlay.createStaticTextOverlay(
                            text,
                            overlaySettingsFor(config.position, WATERMARK_TEXT_SCALE)
                        )
                    )
                }
            }
            WatermarkMode.LOGO -> Unit
        }
        if (config.mode == WatermarkMode.LOGO || config.mode == WatermarkMode.BOTH) {
            val logoUri = config.logoUri ?: return overlays.ifEmpty { null }
            loadLogoBitmap(context, logoUri)?.let { bitmap ->
                overlays.add(
                    BitmapOverlay.createStaticBitmapOverlay(
                        bitmap,
                        overlaySettingsFor(config.position, WATERMARK_LOGO_SCALE)
                    )
                )
            }
        }
        return overlays.ifEmpty { null }
    }

    /** Teks dengan font + warna + latar semi-transparan supaya terbaca. */
    fun styledText(text: String, font: AppFont, colorArgb: Int): SpannableString {
        return SpannableString(text).apply {
            setSpan(ForegroundColorSpan(colorArgb), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            // Latar hitam transparan di belakang tiap baris (lebih mudah dibaca).
            setSpan(BackgroundColorSpan(0x99000000.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(TypefaceSpan(font.family), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Posisi anchor + skala untuk watermark (kanan atas / kanan bawah). */
    fun overlaySettingsFor(
        position: WatermarkPosition,
        scale: Float
    ): StaticOverlaySettings {
        val builder = StaticOverlaySettings.Builder().setScale(scale, scale)
        when (position) {
            WatermarkPosition.TOP_RIGHT -> builder
                .setBackgroundFrameAnchor(0.92f, 0.92f)
                .setOverlayFrameAnchor(1f, 1f)
            WatermarkPosition.BOTTOM_RIGHT -> builder
                .setBackgroundFrameAnchor(0.92f, -0.92f)
                .setOverlayFrameAnchor(1f, -1f)
        }
        return builder.build()
    }

    /** Posisi anchor + skala untuk subtitle (bawah / tengah / atas). */
    fun subtitleSettingsFor(
        position: SubtitlePosition,
        scale: Float,
        visible: Boolean
    ): StaticOverlaySettings {
        val builder = StaticOverlaySettings.Builder().setScale(scale, scale)
        if (!visible) builder.setAlphaScale(0f)
        when (position) {
            SubtitlePosition.BOTTOM -> builder
                .setBackgroundFrameAnchor(0f, -0.85f)
                .setOverlayFrameAnchor(0f, -1f)
            SubtitlePosition.CENTER -> builder
                .setBackgroundFrameAnchor(0f, 0f)
                .setOverlayFrameAnchor(0f, 0f)
            SubtitlePosition.TOP -> builder
                .setBackgroundFrameAnchor(0f, 0.85f)
                .setOverlayFrameAnchor(0f, 1f)
        }
        return builder.build()
    }

    /** Muat logo dari galeri, diperkecil supaya tekstur overlay tidak terlalu besar. */
    private fun loadLogoBitmap(context: Context, uri: Uri): Bitmap? {
        return try {
            val bitmap = context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input)
            } ?: return null
            if (bitmap.width <= LOGO_MAX_WIDTH_PX) return bitmap
            val ratio = LOGO_MAX_WIDTH_PX.toFloat() / bitmap.width
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                LOGO_MAX_WIDTH_PX,
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
            if (scaled != bitmap) bitmap.recycle()
            scaled
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Subtitle yang mengikuti waktu: tiap frame menampilkan teks subtitle yang
 * aktif pada timestamp itu, dan tidak menampilkan apa pun di luar itu.
 *
 * Hanya [getText] yang di-override — [TextOverlay.getBitmap] sudah
 * mengurus render teks ke bitmap (StaticLayout, ukuran huruf 100px).
 * Saat tidak ada subtitle aktif, dikembalikan satu spasi + alpha 0 supaya
 * tidak ada bitmap kosong (lebar 0 akan crash) dan overlay tidak terlihat.
 */
class TimedTextOverlay(
    private val entries: List<SubtitleEntry>,
    private val style: SubtitleStyle
) : TextOverlay() {

    override fun getText(presentationTimeUs: Long): SpannableString {
        val ms = presentationTimeUs / 1000
        val entry = entries.firstOrNull { ms in it.startMs until it.endMs }
            ?: return SpannableString(" ")
        return VideoOverlays.styledText(entry.text, style.font, style.color.argb)
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val ms = presentationTimeUs / 1000
        val visible = entries.any { ms in it.startMs until it.endMs }
        return VideoOverlays.subtitleSettingsFor(
            style.position,
            style.size.scale,
            visible
        )
    }
}
