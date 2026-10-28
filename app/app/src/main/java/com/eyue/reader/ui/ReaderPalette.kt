package com.eyue.reader.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.eyue.reader.data.ReaderBackground

internal data class ReaderPalette(val background: Color, val foreground: Color, val secondary: Color,
    val dark: Boolean = false, val overridePublisherColors: Boolean = false)

internal val ReaderBackgroundChoices = listOf(
    ReaderBackground.PAPER to "纸白",
    ReaderBackground.WHITE to "纯白",
    ReaderBackground.PARCHMENT to "羊皮",
    ReaderBackground.GREEN to "雾绿",
    ReaderBackground.GRAY to "雾灰",
    ReaderBackground.CHARCOAL to "深灰",
    ReaderBackground.DARK to "暖夜",
)

// Opaque secondary ink keeps small status text readable; a shared alpha would wash it out on paper.
private val ParchmentPalette = ReaderPalette(Color(0xFFECE1CB), Color(0xFF625135), Color(0xFF6E5B3F), overridePublisherColors = true)
private val SagePalette = ReaderPalette(Color(0xFFD8E2D0), Color(0xFF3C4839), Color(0xFF56614F), overridePublisherColors = true)
private val GrayPalette = ReaderPalette(Color(0xFFDCDCDC), Color(0xFF404040), Color(0xFF5B5B5B), overridePublisherColors = true)
private val CharcoalPalette = ReaderPalette(Color(0xFF44474C), Color(0xFFBFC0C4), Color(0xFFB3B4B8), dark = true, overridePublisherColors = true)
private val WarmNightPalette = ReaderPalette(Color(0xFF333333), Color(0xFFB4ADA3), Color(0xFFA49D93), dark = true, overridePublisherColors = true)

/**
 * Reading ink and paper belong to one palette, shared by both rendering paths and their previews.
 * PAPER/WHITE retain the app skin's existing daytime behavior; explicit reading pairs stay
 * independent of that skin. Night is an override, so leaving it restores the saved daytime paper.
 * DARK remains a legacy serialized value; new night selections change nightMode, not that paper.
 */
internal fun readerPalette(background: ReaderBackground, nightMode: Boolean, colors: ColorScheme,
    einkMode: Boolean = false, blackText: Boolean = false): ReaderPalette {
    val dark = nightMode || background == ReaderBackground.CHARCOAL
    val palette = if (einkMode) {
        val ink = if (dark) Color.White else Color.Black
        ReaderPalette(if (dark) Color.Black else Color.White, ink, ink, dark, overridePublisherColors = true)
    } else if (nightMode) WarmNightPalette else when (background) {
        ReaderBackground.PARCHMENT -> ParchmentPalette
        ReaderBackground.GREEN -> SagePalette
        ReaderBackground.GRAY -> GrayPalette
        ReaderBackground.CHARCOAL -> CharcoalPalette
        else -> ReaderPalette(if (background == ReaderBackground.WHITE) Color.White else colors.background,
            colors.onBackground, colors.onBackground.copy(alpha = .56f))
    }
    // The profile owns the preference, not its temporary applicability. Never turn dark paper's
    // ink black; retaining the preference lets a return to light paper restore it without a write.
    return if (blackText && !palette.dark) palette.copy(foreground = Color.Black,
        secondary = Color.Black, overridePublisherColors = true) else palette
}
