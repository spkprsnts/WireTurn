package com.wireturn.app.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontStyle as PlatformFontStyle
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import android.graphics.fonts.FontFamily as PlatformFontFamily

/*
 * The look follows the system Settings, and on a Pixel they set their text in the system's own
 * fonts: per-role families (/product/etc/fonts_customization.xml: variable-title-medium,
 * variable-body-medium...) that are Google Sans Flex at the role's optical size, falling back to
 * Google Sans (google-sans-text) for what Flex lacks - all of Cyrillic. Those named families
 * hold just two weights each, and a FontWeight between them would snap to one, so the app
 * builds the same chain from the font files instead, at whatever weight a style asks for.
 *
 * Without the files (not a Pixel) or before Android 10 (no custom fallback) the text stays in
 * the system's default font, which is what that system's own Settings use.
 */

private const val FLEX = "/product/fonts/GoogleSansFlex-Regular.ttf"
private const val TEXT = "/product/fonts/GoogleSans-Regular.ttf"

// The weights a style can come to: Normal to Bold, plus the system's bold text setting (+300).
// Font matching takes the nearest, so 1000 gets 900.
private val WEIGHTS = 400..900 step 100

private val available = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        File(FLEX).canRead() && File(TEXT).canRead()

/** The system Settings' font for a role whose text is [opticalSize] sp. */
internal fun systemSans(opticalSize: Float): FontFamily =
    if (available) FontFamily(WEIGHTS.map { SystemSansFont(FontWeight(it), opticalSize) })
    else FontFamily.Default

// One weight of a role, built the first time a style uses it (Compose keeps what it loaded).
private class SystemSansFont(override val weight: FontWeight, val opticalSize: Float) :
    AndroidFont(FontLoadingStrategy.Blocking, Loader, FontVariation.Settings()) {
    override val style = FontStyle.Normal

    object Loader : TypefaceLoader {
        // Never null: a blocking font that fails to load is an exception in Compose, and a
        // font that won't build is better shown in the default one at the same weight. Only
        // used from Android 10 (see available), the check is for the compiler.
        override fun loadBlocking(context: Context, font: AndroidFont): Typeface {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return Typeface.DEFAULT
            val weight = (font as SystemSansFont).weight.weight
            return typeface(weight, font.opticalSize) ?: Typeface.create(Typeface.DEFAULT, weight, false)
        }

        override suspend fun awaitLoad(context: Context, font: AndroidFont) = loadBlocking(context, font)
    }

    override fun equals(other: Any?) =
        other is SystemSansFont && other.weight == weight && other.opticalSize == opticalSize

    override fun hashCode() = 31 * weight.hashCode() + opticalSize.hashCode()
}

// One mapping per file, shared by every font built from it.
private val flexFile: ByteBuffer by lazy { map(FLEX) }
private val textFile: ByteBuffer by lazy { map(TEXT) }

private fun map(path: String): ByteBuffer =
    FileInputStream(path).use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.channel.size()) }

@RequiresApi(Build.VERSION_CODES.Q)
private fun family(file: ByteBuffer, weight: Int, axes: String) = PlatformFontFamily.Builder(
    Font.Builder(file).setWeight(weight).setFontVariationSettings(axes).build()
).build()

// As google-sans-text: one optical size for every role, so one per weight; its weights end at
// 700.
private val textFamilies = mutableMapOf<Int, PlatformFontFamily>()

@RequiresApi(Build.VERSION_CODES.Q)
private fun typeface(weight: Int, opticalSize: Float): Typeface? = runCatching {
    val text = synchronized(textFamilies) {
        textFamilies.getOrPut(weight) {
            family(textFile, weight, "'wght' ${weight.coerceAtMost(700)}, 'GRAD' 0, 'opsz' 17")
        }
    }
    // As variable-<role>: width 100, grade 0, the role's optical size.
    Typeface.CustomFallbackBuilder(
        family(flexFile, weight, "'wght' $weight, 'wdth' 100, 'GRAD' 0, 'opsz' $opticalSize")
    )
        .addCustomFallback(text)
        .setSystemFallback("sans-serif")
        .setStyle(PlatformFontStyle(weight, PlatformFontStyle.FONT_SLANT_UPRIGHT))
        .build()
}.getOrNull()
