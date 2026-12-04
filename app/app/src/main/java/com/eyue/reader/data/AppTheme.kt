package com.eyue.reader.data

enum class ThemeMode { LIGHT, DARK, SYSTEM }

/**
 * 界面皮肤。与 ThemeMode 是两个维度：ThemeMode 管明暗，皮肤管底色与玻璃材质。
 * GLASS 给书架、首页、设置铺一层柔光渐变，玻璃面才有颜色可透；
 * 阅读页始终保持各自的纸面配色，不跟着换。
 */
enum class AppSkin { BLUE, GLASS }

fun ThemeMode.isDark(systemDark: Boolean): Boolean = when (this) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> systemDark
}

fun LibraryState.withResolvedTheme(systemDark: Boolean): LibraryState {
    val dark = themeMode.isDark(systemDark)
    return copy(settings = settings.copy(nightMode = dark), comicSettings = comicSettings.copy(nightMode = dark))
}
