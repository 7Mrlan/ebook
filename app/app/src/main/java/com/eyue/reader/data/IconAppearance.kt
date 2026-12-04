package com.eyue.reader.data

/**
 * 图标配色。与 Kubai 站点同一套选项：
 * - MIXED：每个图标用图标自带的主色（站点 mixed 模式）
 * - MONO：统一用界面墨色，单色
 * - CUSTOM：统一用用户选的一个颜色
 *
 * 只影响颜色，不影响双色结构（浅色主体仍是主色 40% 混白），也不影响点击动效。
 */
enum class IconColorMode { MIXED, MONO, CUSTOM }

data class IconAppearance(
    val mode: IconColorMode = IconColorMode.MIXED,
    /** CUSTOM 模式下的颜色，ARGB。 */
    val color: Long = 0xFF3D64C5,
) {
    companion object {
        val Default = IconAppearance()
        /** 预设色，与站点色板一致。 */
        val Presets = listOf(
            0xFF5393FF, 0xFF8B5CF6, 0xFFEC4899, 0xFFF97316,
            0xFF22C55E, 0xFF14B8A6, 0xFFF59E0B, 0xFF64748B,
        )
    }
}
