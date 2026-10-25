package com.eyue.reader.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.eyue.reader.data.ReaderBackground

internal data class ReaderPalette(val background: Color, val foreground: Color, val secondary: Color)

internal val ReaderBackgroundChoices = listOf(
    ReaderBackground.PAPER to "纸白",
    ReaderBackground.WHITE to "纯白",
    ReaderBackground.PARCHMENT to "羊皮",
    ReaderBackground.GREEN to "雾绿",
    ReaderBackground.GRAY to "雾灰",
    ReaderBackground.DARK to "暖夜",
)

// Opaque secondary ink keeps small status text readable; a shared alpha would wash it out on paper.
private val ParchmentPalette = ReaderPalette(Color(0xFFECE1CB), Color(0xFF625135), Color(0xFF6E5B3F))
private val SagePalette = ReaderPalette(Color(0xFFD8E2D0), Color(0xFF3C4839), Color(0xFF56614F))
private val GrayPalette = ReaderPalette(Color(0xFFDCDCDC), Color(0xFF404040), Color(0xFF5B5B5B))
private val WarmNightPalette = ReaderPalette(Color(0xFF333333), Color(0xFFB4ADA3), Color(0xFFA49D93))

/**
 * Reading ink and paper belong to one palette, shared by both rendering paths and their previews.
 * PAPER/WHITE retain the app skin's existing daytime behavior; the four researched pairs stay
 * independent of that skin. Night is an override, so leaving it restores the saved daytime paper.
 * DARK remains a legacy serialized value; new night selections change nightMode, not that paper.
 */
internal fun readerPalette(background: ReaderBackground, nightMode: Boolean, colors: ColorScheme,
    einkMode: Boolean = false): ReaderPalette {
    if (einkMode) {
        val ink = if (nightMode) Color.White else Color.Black
        return ReaderPalette(if (nightMode) Color.Black else Color.White, ink, ink)
    }
    if (nightMode) return WarmNightPalette
    return when (background) {
        ReaderBackground.PARCHMENT -> ParchmentPalette
        ReaderBackground.GREEN -> SagePalette
        ReaderBackground.GRAY -> GrayPalette
        else -> ReaderPalette(if (background == ReaderBackground.WHITE) Color.White else colors.background,
            colors.onBackground, colors.onBackground.copy(alpha = .56f))
    }
}
