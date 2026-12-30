package com.duzajanda.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duzajanda.app.Font
import com.duzajanda.app.Settings
import com.duzajanda.app.Tone
import com.duzajanda.app.core.Palette

/** Köşeler nesnenin boyuyla birlikte küçülür; iç içe duranlar birbirine uyar. */
object Corner {
    val bubble = 20.dp
    val control = RoundedCornerShape(12.dp)
    val inner = RoundedCornerShape(8.dp)
    val box = 6.dp
}

class AjandaTheme(private val palette: Palette, val dark: Boolean, private val font: FontFamily, val scale: Float) {
    val canvas = color(palette.canvas)
    val ink = color(palette.ink)
    val accent = color(palette.accent)
    val onAccent = color(palette.onAccent)
    val muted = color(palette.muted)
    val frame = color(palette.frame)
    val line = color(palette.line)
    val bubble = color(palette.bubble)

    fun text(size: TextUnit = 16.sp, bold: Boolean = false, color: Color = ink) = TextStyle(
        color = color,
        fontSize = size * scale,
        lineHeight = size * scale * 1.55,
        fontFamily = font,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    )
}

fun color(rgb: Int) = Color(0xFF000000 or rgb.toLong())

val LocalAjandaTheme = staticCompositionLocalOf<AjandaTheme> { error("Tema yok") }

@Composable
fun themeFor(settings: Settings): AjandaTheme {
    val dark = when (settings.tone) {
        Tone.SYSTEM -> isSystemInDarkTheme()
        Tone.LIGHT -> false
        Tone.DARK -> true
    }
    val hue = if (settings.rawMode) null else settings.hue
    return remember(dark, hue, settings.tinted, settings.font, settings.textScale) {
        val font = when (settings.font) {
            Font.MONO -> FontFamily.Monospace
            Font.SANS -> FontFamily.SansSerif
            Font.SERIF -> FontFamily.Serif
        }
        AjandaTheme(Palette.of(hue, settings.tinted, dark), dark, font, settings.textScale.factor)
    }
}
