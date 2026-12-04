package com.eyue.reader.ui

import androidx.compose.ui.graphics.Color

/**
 * Kubai Icons 双色（duotone）图标数据，MIT 许可（icons.kubai.design，版权 2026 Kubai087）。
 *
 * 由官方仓库 icons-duotone 目录的 JSON 完整生成：层路径、描边宽度、层间留白（gap）、
 * 裁剪（clip/cut）、静置姿态（rest）与每层动效（moves）全部保留，不手改。
 * 图形为 16×16 视区；square 类图标按官方规则绕中心放大 13/12。
 */
internal enum class KubaiIcon {
    READ,
    LIBRARY,
    SETTINGS,
    SUN,
    MOON,
    NOTEBOOK,
    BOOKMARK,
    PLUS_SQUARE,
    SEARCH,
    CLOSE,
    CHECK,
    CHEVRON_RIGHT,
    FOLDER_OPEN,
    LIST_CHECKS,
    ARROW_UP_DOWN,
    LAYOUT_GRID,
    LAYOUT_LIST,
    CLOUD,
    CLOUD_UPLOAD,
    CLOUD_DOWNLOAD,
    CLOUD_CHECK,
    ERASER,
    MESSAGE,
    INFO,
    HEADPHONES,
    USERS,
    HISTORY,
    TRASH,
    PEN,
    DOWNLOAD,
    UPLOAD,
    PLAY,
    PAUSE,
    SKIP_BACK,
    SKIP_FORWARD,
    SLIDERS,
    MONITOR,
    TABLET,
    SHIELD,
    FILE_TEXT,
    FILE_CODE,
    SPARKLE,
    COPY,
    EXTERNAL,
    IMAGE,
    VOLUME,
    MIC,
    ROTATE_CW,
    ROTATE_CCW,
    MORE,
    WIFI,
    CLOCK,
    EYE,
    HEART,
    FOLDER,
    STICKY_NOTE,
    PAINTBRUSH,
    UNDERLINE,
    LINK,
    UNLINK,
    AUDIO_LINES,
    CLOUD_FOG,
    TRIANGLE_ALERT,
    ARROW_LEFT_RIGHT
}

internal data class KubaiLayer(
    val d: String,
    /** 浅色主体层：主色 40% 与白 60% 混合。 */
    val light: Boolean,
    /** 描边宽度；0 表示填充。 */
    val stroke: Float,
    /** 层间留白：用本层描边（宽 gap×2）从更早的、不同 part 的层里挖掉。 */
    val gap: Float,
    val clip: String?,
    val cut: List<String>,
    val part: String,
    /** 动效分组 id，对应 moves 的键。 */
    val id: String,
)

internal class KubaiMove(
    val keys: Map<String, FloatArray>,
    val originX: Float,
    val originY: Float,
    /** 静置姿态（只含与默认值不同的键）。 */
    val rest: Map<String, Float>,
)

internal class KubaiDef(
    val key: String,
    val ms: Int,
    val layers: List<KubaiLayer>,
    val moves: Map<String, KubaiMove>,
    /** 每个图标自带的主色。 */
    val accent: Color,
)

private val accents: Map<KubaiIcon, Color> = mapOf(
    KubaiIcon.READ to Color(0xFF5393FF),
    KubaiIcon.LIBRARY to Color(0xFF8B5CF6),
    KubaiIcon.SETTINGS to Color(0xFF22C55E),
    KubaiIcon.SUN to Color(0xFFF59E0B),
    KubaiIcon.MOON to Color(0xFF818CF8),
    KubaiIcon.NOTEBOOK to Color(0xFF5393FF),
    KubaiIcon.BOOKMARK to Color(0xFF14B8A6),
    KubaiIcon.PLUS_SQUARE to Color(0xFF5393FF),
    KubaiIcon.SEARCH to Color(0xFF5393FF),
    KubaiIcon.CLOSE to Color(0xFF64748B),
    KubaiIcon.CHECK to Color(0xFF22C55E),
    KubaiIcon.CHEVRON_RIGHT to Color(0xFF64748B),
    KubaiIcon.FOLDER_OPEN to Color(0xFF5393FF),
    KubaiIcon.LIST_CHECKS to Color(0xFF8B5CF6),
    KubaiIcon.ARROW_UP_DOWN to Color(0xFF64748B),
    KubaiIcon.LAYOUT_GRID to Color(0xFF5393FF),
    KubaiIcon.LAYOUT_LIST to Color(0xFF5393FF),
    KubaiIcon.CLOUD to Color(0xFF5393FF),
    KubaiIcon.CLOUD_UPLOAD to Color(0xFFF97316),
    KubaiIcon.CLOUD_DOWNLOAD to Color(0xFF5393FF),
    KubaiIcon.CLOUD_CHECK to Color(0xFF22C55E),
    KubaiIcon.ERASER to Color(0xFFF97316),
    KubaiIcon.MESSAGE to Color(0xFF5393FF),
    KubaiIcon.INFO to Color(0xFF5393FF),
    KubaiIcon.HEADPHONES to Color(0xFF8B5CF6),
    KubaiIcon.USERS to Color(0xFF6366F1),
    KubaiIcon.HISTORY to Color(0xFF64748B),
    KubaiIcon.TRASH to Color(0xFF06B6D4),
    KubaiIcon.PEN to Color(0xFFF97316),
    KubaiIcon.DOWNLOAD to Color(0xFFEC4899),
    KubaiIcon.UPLOAD to Color(0xFFF97316),
    KubaiIcon.PLAY to Color(0xFF22C55E),
    KubaiIcon.PAUSE to Color(0xFFF59E0B),
    KubaiIcon.SKIP_BACK to Color(0xFF64748B),
    KubaiIcon.SKIP_FORWARD to Color(0xFF64748B),
    KubaiIcon.SLIDERS to Color(0xFF8B5CF6),
    KubaiIcon.MONITOR to Color(0xFF64748B),
    KubaiIcon.TABLET to Color(0xFF5393FF),
    KubaiIcon.SHIELD to Color(0xFF22C55E),
    KubaiIcon.FILE_TEXT to Color(0xFF5393FF),
    KubaiIcon.FILE_CODE to Color(0xFF8B5CF6),
    KubaiIcon.SPARKLE to Color(0xFF8B5CF6),
    KubaiIcon.COPY to Color(0xFF64748B),
    KubaiIcon.EXTERNAL to Color(0xFF5393FF),
    KubaiIcon.IMAGE to Color(0xFFEC4899),
    KubaiIcon.VOLUME to Color(0xFFF97316),
    KubaiIcon.MIC to Color(0xFFEC4899),
    KubaiIcon.ROTATE_CW to Color(0xFF64748B),
    KubaiIcon.ROTATE_CCW to Color(0xFF64748B),
    KubaiIcon.MORE to Color(0xFF64748B),
    KubaiIcon.WIFI to Color(0xFF5393FF),
    KubaiIcon.CLOCK to Color(0xFFF59E0B),
    KubaiIcon.EYE to Color(0xFF5393FF),
    KubaiIcon.HEART to Color(0xFF8B5CF6),
    KubaiIcon.FOLDER to Color(0xFF5393FF),
    KubaiIcon.STICKY_NOTE to Color(0xFFF59E0B),
    KubaiIcon.PAINTBRUSH to Color(0xFFEC4899),
    KubaiIcon.UNDERLINE to Color(0xFFF59E0B),
    KubaiIcon.LINK to Color(0xFF5393FF),
    KubaiIcon.UNLINK to Color(0xFF64748B),
    KubaiIcon.AUDIO_LINES to Color(0xFF8B5CF6),
    KubaiIcon.CLOUD_FOG to Color(0xFF64748B),
    KubaiIcon.TRIANGLE_ALERT to Color(0xFFF59E0B),
    KubaiIcon.ARROW_LEFT_RIGHT to Color(0xFF64748B)
)

internal val KubaiIcon.accent: Color get() = accents.getValue(this)

internal val KubaiIcon.isSquare: Boolean get() = defs.getValue(this).key == "square"
internal val KubaiIcon.motionMillis: Int get() = defs.getValue(this).ms

internal val defs: Map<KubaiIcon, KubaiDef> = mapOf(
    KubaiIcon.READ to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 7.4C1 5.171 1 3.757 1.879 2.879C2.757 2 4.171 2 6.4 2L7.5 2L7.5 14L6.4 14C4.171 14 2.757 14 1.879 13.121C1 12.243 1 10.829 1 8.6Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M8.5 2L9.6 2C11.829 2 13.243 2 14.121 2.879C15 3.757 15 5.171 15 7.4L15 8.6C15 10.829 15 12.243 14.121 13.121C13.243 14 11.829 14 9.6 14L8.5 14Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M3 6.625C3 6.28 3.28 6 3.625 6L4.875 6C5.22 6 5.5 6.28 5.5 6.625L5.5 6.625C5.5 6.97 5.22 7.25 4.875 7.25L3.625 7.25C3.28 7.25 3 6.97 3 6.625ZM3 9.375C3 9.03 3.28 8.75 3.625 8.75L4.875 8.75C5.22 8.75 5.5 9.03 5.5 9.375L5.5 9.375C5.5 9.72 5.22 10 4.875 10L3.625 10C3.28 10 3 9.72 3 9.375Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        ),
        KubaiLayer(
            d = "M10.5 6.625C10.5 6.28 10.78 6 11.125 6L12.375 6C12.72 6 13 6.28 13 6.625L13 6.625C13 6.97 12.72 7.25 12.375 7.25L11.125 7.25C10.78 7.25 10.5 6.97 10.5 6.625ZM10.5 9.375C10.5 9.03 10.78 8.75 11.125 8.75L12.375 8.75C12.72 8.75 13 9.03 13 9.375L13 9.375C13 9.72 12.72 10 12.375 10L11.125 10C10.78 10 10.5 9.72 10.5 9.375Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#3",
            id = "3",
        ),
        KubaiLayer(
            d = "M8.5 2L9.6 2C11.829 2 13.243 2 14.121 2.879C15 3.757 15 5.171 15 7.4L15 8.6C15 10.829 15 12.243 14.121 13.121C13.243 14 11.829 14 9.6 14L8.5 14Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "c0",
        ),
        KubaiLayer(
            d = "M10.5 6.625C10.5 6.28 10.78 6 11.125 6L12.375 6C12.72 6 13 6.28 13 6.625L13 6.625C13 6.97 12.72 7.25 12.375 7.25L11.125 7.25C10.78 7.25 10.5 6.97 10.5 6.625ZM10.5 9.375C10.5 9.03 10.78 8.75 11.125 8.75L12.375 8.75C12.72 8.75 13 9.03 13 9.375L13 9.375C13 9.72 12.72 10 12.375 10L11.125 10C10.78 10 10.5 9.72 10.5 9.375Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#3",
            id = "c1",
        )
        ),
        moves = mapOf(
        "c0" to KubaiMove(
            keys = mapOf(
            "sx" to floatArrayOf(-1.0f, -1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "c1" to KubaiMove(
            keys = mapOf(
            "sx" to floatArrayOf(-1.0f, -1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.READ),
    ),
    KubaiIcon.LIBRARY to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 3.655C1 3.057 1 2.586 1.293 2.293C1.586 2 2.057 2 2.655 2L2.655 2C3.253 2 3.724 2 4.017 2.293C4.31 2.586 4.31 3.057 4.31 3.655L4.31 12.345C4.31 12.943 4.31 13.414 4.017 13.707C3.724 14 3.253 14 2.655 14L2.655 14C2.057 14 1.586 14 1.293 13.707C1 13.414 1 12.943 1 12.345Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5.31 5.5C5.31 5.057 5.31 4.586 5.603 4.293C5.896 4 6.367 4 6.81 4L6.81 4C7.253 4 7.724 4 8.017 4.293C8.31 4.586 8.31 5.057 8.31 5.5L8.31 12.5C8.31 12.943 8.31 13.414 8.017 13.707C7.724 14 7.253 14 6.81 14L6.81 14C6.367 14 5.896 14 5.603 13.707C5.31 13.414 5.31 12.943 5.31 12.5Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M11.959 3.832C12.096 3.411 12.242 2.963 12.611 2.775C12.98 2.587 13.428 2.732 13.85 2.869L13.85 2.869C14.271 3.006 14.719 3.152 14.907 3.521C15.095 3.89 14.95 4.338 14.813 4.759L12.341 12.368C12.204 12.789 12.058 13.237 11.689 13.425C11.32 13.613 10.872 13.468 10.45 13.331L10.45 13.331C10.029 13.194 9.581 13.048 9.393 12.679C9.205 12.31 9.35 11.862 9.487 11.441Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(-1.5f, -1.5f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.LIBRARY),
    ),
    KubaiIcon.SETTINGS to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2.75 8A5.25 5.25 0 1 1 13.25 8A5.25 5.25 0 1 1 2.75 8ZM12.2 8C12.2 7.493 12.2 7.139 12.42 6.92C12.639 6.7 12.993 6.7 13.5 6.7L13.7 6.7C14.207 6.7 14.561 6.7 14.78 6.92C15 7.139 15 7.493 15 8L15 8C15 8.507 15 8.861 14.78 9.08C14.561 9.3 14.207 9.3 13.7 9.3L13.5 9.3C12.993 9.3 12.639 9.3 12.42 9.08C12.2 8.861 12.2 8.507 12.2 8ZM10.97 10.97C11.329 10.611 11.578 10.361 11.889 10.361C12.2 10.361 12.45 10.611 12.808 10.97L12.95 11.111C13.308 11.47 13.558 11.72 13.558 12.031C13.558 12.341 13.308 12.591 12.95 12.95L12.95 12.95C12.591 13.308 12.341 13.558 12.031 13.558C11.72 13.558 11.47 13.308 11.111 12.95L10.97 12.808C10.611 12.45 10.361 12.2 10.361 11.889C10.361 11.578 10.611 11.329 10.97 10.97ZM8 12.2C8.507 12.2 8.861 12.2 9.08 12.42C9.3 12.639 9.3 12.993 9.3 13.5L9.3 13.7C9.3 14.207 9.3 14.561 9.08 14.78C8.861 15 8.507 15 8 15L8 15C7.493 15 7.139 15 6.92 14.78C6.7 14.561 6.7 14.207 6.7 13.7L6.7 13.5C6.7 12.993 6.7 12.639 6.92 12.42C7.139 12.2 7.493 12.2 8 12.2ZM5.03 10.97C5.389 11.329 5.639 11.578 5.639 11.889C5.639 12.2 5.389 12.45 5.03 12.808L4.889 12.95C4.53 13.308 4.28 13.558 3.969 13.558C3.659 13.558 3.409 13.308 3.05 12.95L3.05 12.95C2.692 12.591 2.442 12.341 2.442 12.031C2.442 11.72 2.692 11.47 3.05 11.111L3.192 10.97C3.55 10.611 3.8 10.361 4.111 10.361C4.422 10.361 4.671 10.611 5.03 10.97ZM3.8 8C3.8 8.507 3.8 8.861 3.58 9.08C3.361 9.3 3.007 9.3 2.5 9.3L2.3 9.3C1.793 9.3 1.439 9.3 1.22 9.08C1 8.861 1 8.507 1 8L1 8C1 7.493 1 7.139 1.22 6.92C1.439 6.7 1.793 6.7 2.3 6.7L2.5 6.7C3.007 6.7 3.361 6.7 3.58 6.92C3.8 7.139 3.8 7.493 3.8 8ZM5.03 5.03C4.671 5.389 4.422 5.639 4.111 5.639C3.8 5.639 3.55 5.389 3.192 5.03L3.05 4.889C2.692 4.53 2.442 4.28 2.442 3.969C2.442 3.659 2.692 3.409 3.05 3.05L3.05 3.05C3.409 2.692 3.659 2.442 3.969 2.442C4.28 2.442 4.53 2.692 4.889 3.05L5.03 3.192C5.389 3.55 5.639 3.8 5.639 4.111C5.639 4.422 5.389 4.671 5.03 5.03ZM8 3.8C7.493 3.8 7.139 3.8 6.92 3.58C6.7 3.361 6.7 3.007 6.7 2.5L6.7 2.3C6.7 1.793 6.7 1.439 6.92 1.22C7.139 1 7.493 1 8 1L8 1C8.507 1 8.861 1 9.08 1.22C9.3 1.439 9.3 1.793 9.3 2.3L9.3 2.5C9.3 3.007 9.3 3.361 9.08 3.58C8.861 3.8 8.507 3.8 8 3.8ZM10.97 5.03C10.611 4.671 10.361 4.422 10.361 4.111C10.361 3.8 10.611 3.55 10.97 3.192L11.111 3.05C11.47 2.692 11.72 2.442 12.031 2.442C12.341 2.442 12.591 2.692 12.95 3.05L12.95 3.05C13.308 3.409 13.558 3.659 13.558 3.969C13.558 4.28 13.308 4.53 12.95 4.889L12.808 5.03C12.45 5.389 12.2 5.639 11.889 5.639C11.578 5.639 11.329 5.389 10.97 5.03Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5.75 8A2.25 2.25 0 1 1 10.25 8A2.25 2.25 0 1 1 5.75 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(180.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.SETTINGS),
    ),
    KubaiIcon.SUN to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M3.75 8A4.25 4.25 0 1 1 12.25 8A4.25 4.25 0 1 1 3.75 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M13.25 8A0.875 0.875 0 1 1 15 8A0.875 0.875 0 1 1 13.25 8ZM7.125 14.125A0.875 0.875 0 1 1 8.875 14.125A0.875 0.875 0 1 1 7.125 14.125ZM1 8A0.875 0.875 0 1 1 2.75 8A0.875 0.875 0 1 1 1 8ZM7.125 1.875A0.875 0.875 0 1 1 8.875 1.875A0.875 0.875 0 1 1 7.125 1.875Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M11.456 12.331A0.875 0.875 0 1 1 13.206 12.331A0.875 0.875 0 1 1 11.456 12.331ZM2.794 12.331A0.875 0.875 0 1 1 4.544 12.331A0.875 0.875 0 1 1 2.794 12.331ZM2.794 3.669A0.875 0.875 0 1 1 4.544 3.669A0.875 0.875 0 1 1 2.794 3.669ZM11.456 3.669A0.875 0.875 0 1 1 13.206 3.669A0.875 0.875 0 1 1 11.456 3.669Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(0.0f, 45.0f),
            "s" to floatArrayOf(0.75f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(0.0f, 45.0f),
            "s" to floatArrayOf(0.75f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.SUN),
    ),
    KubaiIcon.MOON to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M6.921 1.084A7 7 0 1 0 14.916 9.079A0.5 0.5 0 0 0 14.07 8.648A4.75 4.75 0 0 1 7.352 1.93A0.5 0.5 0 0 0 6.921 1.084Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M3.75 9.5A4.5 4.5 0 0 0 6.5 12.25",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "all" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(0.75f, -0.5f, 0.0f),
            "a" to floatArrayOf(0.3f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.MOON),
    ),
    KubaiIcon.NOTEBOOK to KubaiDef(
        key = "portrait",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M3.5 4.6C3.5 3.114 3.5 2.172 4.086 1.586C4.672 1 5.614 1 7.1 1L10.4 1C11.886 1 12.828 1 13.414 1.586C14 2.172 14 3.114 14 4.6L14 11.4C14 12.886 14 13.828 13.414 14.414C12.828 15 11.886 15 10.4 15L7.1 15C5.614 15 4.672 15 4.086 14.414C3.5 13.828 3.5 12.886 3.5 11.4Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "+0",
            id = "a0",
        ),
        KubaiLayer(
            d = "M8.5 5.125C8.5 4.78 8.78 4.5 9.125 4.5L11.875 4.5C12.22 4.5 12.5 4.78 12.5 5.125L12.5 5.125C12.5 5.47 12.22 5.75 11.875 5.75L9.125 5.75C8.78 5.75 8.5 5.47 8.5 5.125ZM8.5 7.625C8.5 7.28 8.78 7 9.125 7L11.875 7C12.22 7 12.5 7.28 12.5 7.625L12.5 7.625C12.5 7.97 12.22 8.25 11.875 8.25L9.125 8.25C8.78 8.25 8.5 7.97 8.5 7.625ZM8.5 10.125C8.5 9.78 8.78 9.5 9.125 9.5L10.375 9.5C10.72 9.5 11 9.78 11 10.125L11 10.125C11 10.47 10.72 10.75 10.375 10.75L9.125 10.75C8.78 10.75 8.5 10.47 8.5 10.125Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "+1",
            id = "a1",
        ),
        KubaiLayer(
            d = "M3.5 4.6C3.5 3.114 3.5 2.172 4.086 1.586C4.672 1 5.614 1 7.1 1L10.4 1C11.886 1 12.828 1 13.414 1.586C14 2.172 14 3.114 14 4.6L14 11.4C14 12.886 14 13.828 13.414 14.414C12.828 15 11.886 15 10.4 15L7.1 15C5.614 15 4.672 15 4.086 14.414C3.5 13.828 3.5 12.886 3.5 11.4Z",
            light = true,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "+2",
            id = "a2",
        ),
        KubaiLayer(
            d = "M3.5 4.6C3.5 3.114 3.5 2.172 4.086 1.586C4.672 1 5.614 1 7.1 1L10.4 1C11.886 1 12.828 1 13.414 1.586C14 2.172 14 3.114 14 4.6L14 11.4C14 12.886 14 13.828 13.414 14.414C12.828 15 11.886 15 10.4 15L7.1 15C5.614 15 4.672 15 4.086 14.414C3.5 13.828 3.5 12.886 3.5 11.4Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M7.25 5.625C7.25 5.28 7.53 5 7.875 5L10.625 5C10.97 5 11.25 5.28 11.25 5.625L11.25 5.625C11.25 5.97 10.97 6.25 10.625 6.25L7.875 6.25C7.53 6.25 7.25 5.97 7.25 5.625Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M2 4C2 3.655 2.28 3.375 2.625 3.375L4.375 3.375C4.72 3.375 5 3.655 5 4L5 4C5 4.345 4.72 4.625 4.375 4.625L2.625 4.625C2.28 4.625 2 4.345 2 4ZM2 8C2 7.655 2.28 7.375 2.625 7.375L4.375 7.375C4.72 7.375 5 7.655 5 8L5 8C5 8.345 4.72 8.625 4.375 8.625L2.625 8.625C2.28 8.625 2 8.345 2 8ZM2 12C2 11.655 2.28 11.375 2.625 11.375L4.375 11.375C4.72 11.375 5 11.655 5 12L5 12C5 12.345 4.72 12.625 4.375 12.625L2.625 12.625C2.28 12.625 2 12.345 2 12Z",
            light = false,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "sx" to floatArrayOf(0.35f, 0.35f, 1.0f)
            ),
            originX = 3.5f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "1" to KubaiMove(
            keys = mapOf(
            "sx" to floatArrayOf(0.35f, 0.35f, 1.0f)
            ),
            originX = 3.5f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "a0" to KubaiMove(
            keys = mapOf(
            "a" to floatArrayOf(1.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f
            ),
        ),
        "a1" to KubaiMove(
            keys = mapOf(
            "a" to floatArrayOf(1.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f
            ),
        ),
        "a2" to KubaiMove(
            keys = mapOf(
            "sx" to floatArrayOf(0.35f, 0.35f, 1.0f),
            "a" to floatArrayOf(1.0f, 1.0f, 0.0f)
            ),
            originX = 3.5f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f
            ),
        )
        ),
        accent = accents.getValue(KubaiIcon.NOTEBOOK),
    ),
    KubaiIcon.BOOKMARK to KubaiDef(
        key = "portrait",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 4.6C2 3.114 2 2.172 2.586 1.586C3.172 1 4.114 1 5.6 1L10.4 1C11.886 1 12.828 1 13.414 1.586C14 2.172 14 3.114 14 4.6L14 11.4C14 12.886 14 13.828 13.414 14.414C12.828 15 11.886 15 10.4 15L5.6 15C4.114 15 3.172 15 2.586 14.414C2 13.828 2 12.886 2 11.4Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M6.75 1L10.25 1L10.25 8.5L6.75 8.5Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = listOf("M7.5 8.5A1 1 0 1 1 9.5 8.5A1 1 0 1 1 7.5 8.5Z"),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(1.5f, 1.35f)
            ),
            originX = 8.5f,
            originY = 1.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.BOOKMARK),
    ),
    KubaiIcon.PLUS_SQUARE to KubaiDef(
        key = "square",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 6.5C2 4.643 2 3.464 2.732 2.732C3.464 2 4.643 2 6.5 2L9.5 2C11.357 2 12.536 2 13.268 2.732C14 3.464 14 4.643 14 6.5L14 9.5C14 11.357 14 12.536 13.268 13.268C12.536 14 11.357 14 9.5 14L6.5 14C4.643 14 3.464 14 2.732 13.268C2 12.536 2 11.357 2 9.5Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M8 5V11",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M5 8H11",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.PLUS_SQUARE),
    ),
    KubaiIcon.SEARCH to KubaiDef(
        key = "live",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M10.379 10.379C10.867 9.891 11.658 9.891 12.146 10.379L14.621 12.854C15.109 13.342 15.109 14.133 14.621 14.621L14.621 14.621C14.133 15.109 13.342 15.109 12.854 14.621L10.379 12.146C9.891 11.658 9.891 10.867 10.379 10.379Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M1 6.75A5.75 5.75 0 1 1 12.5 6.75A5.75 5.75 0 1 1 1 6.75Z",
            light = true,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M4 7A3 3 0 0 1 7 4",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "all" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-0.75f, 0.75f, -0.4f, 0.0f),
            "y" to floatArrayOf(0.75f, -0.75f, 0.4f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.SEARCH),
    ),
    KubaiIcon.CLOSE to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5.75 5.75L10.25 10.25",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M10.25 5.75L5.75 10.25",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.CLOSE),
    ),
    KubaiIcon.CHECK to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5.25 7.75L7.25 9.75L10.75 6.25",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.CHECK),
    ),
    KubaiIcon.CHEVRON_RIGHT to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M6.5 5L9.5 8L6.5 11",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(1.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.CHEVRON_RIGHT),
    ),
    KubaiIcon.FOLDER_OPEN to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 4.7C1 3.586 1 2.879 1.439 2.439C1.879 2 2.586 2 3.7 2L5 2C5.415 2 6.121 2 6.561 2.439C7 2.879 7 3.586 7 4L7 4L9 4C10.857 4 12.036 4 12.768 4.732C13.5 5.464 13.5 6.643 13.5 8.5L13.5 9.5C13.5 11.357 13.5 12.536 12.768 13.268C12.036 14 10.857 14 9 14L5.5 14C3.643 14 2.464 14 1.732 13.268C1 12.536 1 11.357 1 9.5Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M4.5 6.8C4.5 6.057 4.5 5.586 4.793 5.293C5.086 5 5.557 5 6.3 5L9.2 5C9.943 5 10.414 5 10.707 5.293C11 5.586 11 6.057 11 6.8L11 9.7C11 10.443 11 10.914 10.707 11.207C10.414 11.5 9.943 11.5 9.2 11.5L6.3 11.5C5.557 11.5 5.086 11.5 4.793 11.207C4.5 10.914 4.5 10.443 4.5 9.7Z",
            light = true,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "+0",
            id = "a0",
        ),
        KubaiLayer(
            d = "M1 9.3C1 8.557 1 8.086 1.293 7.793C1.586 7.5 2.057 7.5 2.8 7.5L11.718 7.5C13.424 7.5 14.366 7.5 14.81 8.179C15.254 8.859 14.876 9.722 14.191 11.284L13.945 11.846C13.555 12.735 13.286 13.349 12.787 13.674C12.289 14 11.619 14 10.648 14L5.5 14C3.643 14 2.464 14 1.732 13.268C1 12.536 1 11.357 1 9.5Z",
            light = true,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "a0" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(-2.25f, -2.0f),
            "a" to floatArrayOf(1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f
            ),
        )
        ),
        accent = accents.getValue(KubaiIcon.FOLDER_OPEN),
    ),
    KubaiIcon.LIST_CHECKS to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1.75 4L3.75 6L7 2.75",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M1.75 11.25L3.75 13.25L7 10",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M8.28 4.375C8.28 3.685 8.84 3.125 9.53 3.125L13.75 3.125C14.44 3.125 15 3.685 15 4.375L15 4.375C15 5.065 14.44 5.625 13.75 5.625L9.53 5.625C8.84 5.625 8.28 5.065 8.28 4.375ZM8.28 11.625C8.28 10.935 8.84 10.375 9.53 10.375L13.75 10.375C14.44 10.375 15 10.935 15 11.625L15 11.625C15 12.315 14.44 12.875 13.75 12.875L9.53 12.875C8.84 12.875 8.28 12.315 8.28 11.625Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "1" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.LIST_CHECKS),
    ),
    KubaiIcon.ARROW_UP_DOWN to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M6 11V5M4.75 6.25L6 5L7.25 6.25",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M10 5V11M8.75 9.75L10 11L11.25 9.75",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(-0.75f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(0.75f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.ARROW_UP_DOWN),
    ),
    KubaiIcon.LAYOUT_GRID to KubaiDef(
        key = "square",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 5.6C2 4.114 2 3.172 2.586 2.586C3.172 2 4.114 2 5.6 2L5.7 2C6.443 2 6.914 2 7.207 2.293C7.5 2.586 7.5 3.057 7.5 3.8L7.5 5.7C7.5 6.443 7.5 6.914 7.207 7.207C6.914 7.5 6.443 7.5 5.7 7.5L3.8 7.5C3.057 7.5 2.586 7.5 2.293 7.207C2 6.914 2 6.443 2 5.7ZM8.5 3.8C8.5 3.057 8.5 2.586 8.793 2.293C9.086 2 9.557 2 10.3 2L10.4 2C11.886 2 12.828 2 13.414 2.586C14 3.172 14 4.114 14 5.6L14 5.7C14 6.443 14 6.914 13.707 7.207C13.414 7.5 12.943 7.5 12.2 7.5L10.3 7.5C9.557 7.5 9.086 7.5 8.793 7.207C8.5 6.914 8.5 6.443 8.5 5.7ZM8.5 10.3C8.5 9.557 8.5 9.086 8.793 8.793C9.086 8.5 9.557 8.5 10.3 8.5L12.2 8.5C12.943 8.5 13.414 8.5 13.707 8.793C14 9.086 14 9.557 14 10.3L14 10.4C14 11.886 14 12.828 13.414 13.414C12.828 14 11.886 14 10.4 14L10.3 14C9.557 14 9.086 14 8.793 13.707C8.5 13.414 8.5 12.943 8.5 12.2ZM2 10.3C2 9.557 2 9.086 2.293 8.793C2.586 8.5 3.057 8.5 3.8 8.5L5.7 8.5C6.443 8.5 6.914 8.5 7.207 8.793C7.5 9.086 7.5 9.557 7.5 10.3L7.5 12.2C7.5 12.943 7.5 13.414 7.207 13.707C6.914 14 6.443 14 5.7 14L5.6 14C4.114 14 3.172 14 2.586 13.414C2 12.828 2 11.886 2 10.4Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M2 5.6C2 4.114 2 3.172 2.586 2.586C3.172 2 4.114 2 5.6 2L5.7 2C6.443 2 6.914 2 7.207 2.293C7.5 2.586 7.5 3.057 7.5 3.8L7.5 5.7C7.5 6.443 7.5 6.914 7.207 7.207C6.914 7.5 6.443 7.5 5.7 7.5L3.8 7.5C3.057 7.5 2.586 7.5 2.293 7.207C2 6.914 2 6.443 2 5.7Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M8.5 3.8C8.5 3.057 8.5 2.586 8.793 2.293C9.086 2 9.557 2 10.3 2L10.4 2C11.886 2 12.828 2 13.414 2.586C14 3.172 14 4.114 14 5.6L14 5.7C14 6.443 14 6.914 13.707 7.207C13.414 7.5 12.943 7.5 12.2 7.5L10.3 7.5C9.557 7.5 9.086 7.5 8.793 7.207C8.5 6.914 8.5 6.443 8.5 5.7Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "+0",
            id = "a0",
        ),
        KubaiLayer(
            d = "M8.5 10.3C8.5 9.557 8.5 9.086 8.793 8.793C9.086 8.5 9.557 8.5 10.3 8.5L12.2 8.5C12.943 8.5 13.414 8.5 13.707 8.793C14 9.086 14 9.557 14 10.3L14 10.4C14 11.886 14 12.828 13.414 13.414C12.828 14 11.886 14 10.4 14L10.3 14C9.557 14 9.086 14 8.793 13.707C8.5 13.414 8.5 12.943 8.5 12.2Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "+1",
            id = "a1",
        ),
        KubaiLayer(
            d = "M2 10.3C2 9.557 2 9.086 2.293 8.793C2.586 8.5 3.057 8.5 3.8 8.5L5.7 8.5C6.443 8.5 6.914 8.5 7.207 8.793C7.5 9.086 7.5 9.557 7.5 10.3L7.5 12.2C7.5 12.943 7.5 13.414 7.207 13.707C6.914 14 6.443 14 5.7 14L5.6 14C4.114 14 3.172 14 2.586 13.414C2 12.828 2 11.886 2 10.4Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "+2",
            id = "a2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "a" to floatArrayOf(0.0f, 0.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "a0" to KubaiMove(
            keys = mapOf(
            "a" to floatArrayOf(1.0f, 0.0f, 0.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f
            ),
        ),
        "a1" to KubaiMove(
            keys = mapOf(
            "a" to floatArrayOf(0.0f, 1.0f, 0.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f
            ),
        ),
        "a2" to KubaiMove(
            keys = mapOf(
            "a" to floatArrayOf(0.0f, 0.0f, 1.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f
            ),
        )
        ),
        accent = accents.getValue(KubaiIcon.LAYOUT_GRID),
    ),
    KubaiIcon.LAYOUT_LIST to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 6.125C1 5.171 1 3.757 1.879 2.879C2.757 2 4.171 2 5.125 2L5.125 2C5.443 2 5.914 2 6.207 2.293C6.5 2.586 6.5 3.057 6.5 3.375L6.5 5.7C6.5 6.443 6.5 6.914 6.207 7.207C5.914 7.5 5.443 7.5 4.7 7.5L2.375 7.5C2.057 7.5 1.586 7.5 1.293 7.207C1 6.914 1 6.443 1 6.125ZM1 9.875C1 9.557 1 9.086 1.293 8.793C1.586 8.5 2.057 8.5 2.375 8.5L4.7 8.5C5.443 8.5 5.914 8.5 6.207 8.793C6.5 9.086 6.5 9.557 6.5 10.3L6.5 12.625C6.5 12.943 6.5 13.414 6.207 13.707C5.914 14 5.443 14 5.125 14L5.125 14C4.171 14 2.757 14 1.879 13.121C1 12.243 1 10.829 1 9.875Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M7.5 3.125C7.5 2.504 8.004 2 8.625 2L13.875 2C14.496 2 15 2.504 15 3.125L15 3.125C15 3.746 14.496 4.25 13.875 4.25L8.625 4.25C8.004 4.25 7.5 3.746 7.5 3.125ZM7.5 6.375C7.5 5.754 8.004 5.25 8.625 5.25L11.375 5.25C11.996 5.25 12.5 5.754 12.5 6.375L12.5 6.375C12.5 6.996 11.996 7.5 11.375 7.5L8.625 7.5C8.004 7.5 7.5 6.996 7.5 6.375Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M7.5 9.625C7.5 9.004 8.004 8.5 8.625 8.5L13.875 8.5C14.496 8.5 15 9.004 15 9.625L15 9.625C15 10.246 14.496 10.75 13.875 10.75L8.625 10.75C8.004 10.75 7.5 10.246 7.5 9.625ZM7.5 12.875C7.5 12.254 8.004 11.75 8.625 11.75L11.375 11.75C11.996 11.75 12.5 12.254 12.5 12.875L12.5 12.875C12.5 13.496 11.996 14 11.375 14L8.625 14C8.004 14 7.5 13.496 7.5 12.875Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(1.5f, 0.0f, 0.0f),
            "a" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(0.0f, 1.5f, 0.0f),
            "a" to floatArrayOf(1.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.LAYOUT_LIST),
    ),
    KubaiIcon.CLOUD to KubaiDef(
        key = "wide",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M7.75 6A3.5 3.5 0 1 1 14.75 6A3.5 3.5 0 1 1 7.75 6Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M1 11C1 9.619 2.119 8.5 3.5 8.5L10 8.5C11.381 8.5 12.5 9.619 12.5 11L12.5 11C12.5 12.381 11.381 13.5 10 13.5L3.5 13.5C2.119 13.5 1 12.381 1 11ZM2.75 8.5A3.5 3.5 0 1 1 9.75 8.5A3.5 3.5 0 1 1 2.75 8.5Z",
            light = true,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(0.75f, 0.75f),
            "y" to floatArrayOf(-1.0f, -1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-0.75f, -0.75f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.CLOUD),
    ),
    KubaiIcon.CLOUD_UPLOAD to KubaiDef(
        key = "wide",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 10.25C1 8.455 2.455 7 4.25 7L11.75 7C13.545 7 15 8.455 15 10.25L15 10.25C15 12.045 13.545 13.5 11.75 13.5L4.25 13.5C2.455 13.5 1 12.045 1 10.25ZM4 7A4.5 4.5 0 1 1 13 7A4.5 4.5 0 1 1 4 7Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M6.708 6.094C7.198 5.523 7.541 5.125 8 5.125C8.459 5.125 8.802 5.523 9.292 6.094L9.36 6.173C9.75 6.627 9.999 6.917 9.866 7.209C9.732 7.5 9.349 7.5 8.75 7.5L8.75 7.5L8.75 10.75C8.75 11.164 8.414 11.5 8 11.5L8 11.5C7.586 11.5 7.25 11.164 7.25 10.75L7.25 7.5L7.25 7.5C6.651 7.5 6.268 7.5 6.134 7.209C6.001 6.917 6.25 6.627 6.64 6.173Z",
            light = false,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 11.5f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.CLOUD_UPLOAD),
    ),
    KubaiIcon.CLOUD_DOWNLOAD to KubaiDef(
        key = "wide",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 10.25C1 8.455 2.455 7 4.25 7L11.75 7C13.545 7 15 8.455 15 10.25L15 10.25C15 12.045 13.545 13.5 11.75 13.5L4.25 13.5C2.455 13.5 1 12.045 1 10.25ZM4 7A4.5 4.5 0 1 1 13 7A4.5 4.5 0 1 1 4 7Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M7.25 5.5C7.25 5.086 7.586 4.75 8 4.75L8 4.75C8.414 4.75 8.75 5.086 8.75 5.5L8.75 9L8.75 9C9.349 9 9.732 9 9.866 9.291C9.999 9.583 9.75 9.873 9.36 10.327L9.292 10.406C8.802 10.977 8.459 11.375 8 11.375C7.541 11.375 7.198 10.977 6.708 10.406L6.64 10.327C6.25 9.873 6.001 9.583 6.134 9.291C6.268 9 6.651 9 7.25 9L7.25 9Z",
            light = false,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 4.5f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.CLOUD_DOWNLOAD),
    ),
    KubaiIcon.CLOUD_CHECK to KubaiDef(
        key = "wide",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 10.25C1 8.455 2.455 7 4.25 7L11.75 7C13.545 7 15 8.455 15 10.25L15 10.25C15 12.045 13.545 13.5 11.75 13.5L4.25 13.5C2.455 13.5 1 12.045 1 10.25ZM4 7A4.5 4.5 0 1 1 13 7A4.5 4.5 0 1 1 4 7Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5.75 9.25L7.25 10.75L10.25 7.75",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "badge",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.CLOUD_CHECK),
    ),
    KubaiIcon.ERASER to KubaiDef(
        key = "square",
        ms = 800,
        layers = listOf(
        KubaiLayer(
            d = "M3.121 12.879C2.474 12.232 1.974 11.732 1.974 11.111C1.974 10.49 2.474 9.99 3.121 9.343L4.641 7.823L8.177 11.359L6.657 12.879C6.01 13.526 5.51 14.026 4.889 14.026C4.268 14.026 3.768 13.526 3.121 12.879Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5.348 7.116L9.343 3.121C9.99 2.474 10.49 1.974 11.111 1.974C11.732 1.974 12.232 2.474 12.879 3.121L12.879 3.121C13.526 3.768 14.026 4.268 14.026 4.889C14.026 5.51 13.526 6.01 12.879 6.657L8.884 10.652Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "all" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-0.53f, 0.53f, -0.53f, 0.0f),
            "y" to floatArrayOf(0.53f, -0.53f, 0.53f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.ERASER),
    ),
    KubaiIcon.MESSAGE to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 8 15H1Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M4 8A1 1 0 1 1 6 8A1 1 0 1 1 4 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M7 8A1 1 0 1 1 9 8A1 1 0 1 1 7 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        ),
        KubaiLayer(
            d = "M10 8A1 1 0 1 1 12 8A1 1 0 1 1 10 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#3",
            id = "3",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(-1.0f, 0.0f, 0.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(0.0f, -1.0f, 0.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "3" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(0.0f, 0.0f, -1.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.MESSAGE),
    ),
    KubaiIcon.INFO to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M8 7.625V11.625",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M6.875 4.75A1.125 1.125 0 1 1 9.125 4.75A1.125 1.125 0 1 1 6.875 4.75Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(1.0f, 0.85f, 1.0f)
            ),
            originX = 8.0f,
            originY = 12.375f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(-2.5f, 0.5f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.INFO),
    ),
    KubaiIcon.HEADPHONES to KubaiDef(
        key = "live",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1.625 10V8a6.375 6.375 0 0 1 12.75 0V10",
            light = true,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M1 10.75C1 10.585 1 9.879 1.439 9.439C1.879 9 2.586 9 2.75 9L2.75 9C2.914 9 3.621 9 4.061 9.439C4.5 9.879 4.5 10.585 4.5 10.75L4.5 13.25C4.5 13.415 4.5 14.121 4.061 14.561C3.621 15 2.914 15 2.75 15L2.75 15C2.586 15 1.879 15 1.439 14.561C1 14.121 1 13.415 1 13.25Z",
            light = false,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M11.5 10.75C11.5 10.585 11.5 9.879 11.939 9.439C12.379 9 13.085 9 13.25 9L13.25 9C13.415 9 14.121 9 14.561 9.439C15 9.879 15 10.585 15 10.75L15 13.25C15 13.415 15 14.121 14.561 14.561C14.121 15 13.415 15 13.25 15L13.25 15C13.085 15 12.379 15 11.939 14.561C11.5 14.121 11.5 13.415 11.5 13.25Z",
            light = false,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.HEADPHONES),
    ),
    KubaiIcon.USERS to KubaiDef(
        key = "square",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M8 4.25A2.25 2.25 0 1 1 12.5 4.25A2.25 2.25 0 1 1 8 4.25ZM6.5 11.25C6.5 10.671 6.5 9.257 7.379 8.379C8.257 7.5 9.671 7.5 10.25 7.5L10.25 7.5C10.829 7.5 12.243 7.5 13.121 8.379C14 9.257 14 10.671 14 11.25L14 11.833C14 12.415 14 13.121 13.561 13.561C13.121 14 12.415 14 11.833 14L8.667 14C8.085 14 7.379 14 6.939 13.561C6.5 13.121 6.5 12.415 6.5 11.833Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M3.563 7.5A2.25 2.25 0 1 1 8.063 7.5A2.25 2.25 0 1 1 3.563 7.5Z",
            light = false,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "front",
            id = "1",
        ),
        KubaiLayer(
            d = "M2 12.917C2 11.72 2.97 10.75 4.167 10.75L7.458 10.75C8.655 10.75 9.625 11.72 9.625 12.917L9.625 12.917C9.625 13.515 9.14 14 8.542 14L3.083 14C2.485 14 2 13.515 2 12.917Z",
            light = true,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "front",
            id = "2",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(1.0f, 0.75f),
            "y" to floatArrayOf(-1.25f, -1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.USERS),
    ),
    KubaiIcon.HISTORY to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M3.757 3.757A6 6 0 1 1 2.091 9.042",
            light = true,
            stroke = 2.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "arrow",
            id = "0",
        ),
        KubaiLayer(
            d = "M1.089 4.777C1.152 3.644 1.194 2.869 1.8 2.637C2.406 2.406 2.955 2.955 3.757 3.757L3.757 3.757C4.56 4.56 5.109 5.109 4.877 5.714C4.646 6.32 3.871 6.363 2.738 6.425L2.738 6.425C2.172 6.457 1.662 6.485 1.346 6.169C1.03 5.853 1.058 5.343 1.089 4.777Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "arrow",
            id = "1",
        ),
        KubaiLayer(
            d = "M8 4.75V8",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        ),
        KubaiLayer(
            d = "M8 8H10.25",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#3",
            id = "3",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(-20.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "1" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(-20.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(-360.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "3" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(-30.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.HISTORY),
    ),
    KubaiIcon.TRASH to KubaiDef(
        key = "portrait",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 3.25C2 3.134 2 2.851 2.176 2.676C2.351 2.5 2.634 2.5 2.75 2.5L6.5 2.5L6.5 2.08C6.5 1.634 6.5 1.351 6.676 1.176C6.851 1 7.134 1 7.58 1L8.42 1C8.866 1 9.149 1 9.324 1.176C9.5 1.351 9.5 1.634 9.5 2.08L9.5 2.5L13.25 2.5C13.366 2.5 13.649 2.5 13.824 2.676C14 2.851 14 3.134 14 3.25L14 3.25C14 3.366 14 3.649 13.824 3.824C13.649 4 13.366 4 13.25 4L2.75 4C2.634 4 2.351 4 2.176 3.824C2 3.649 2 3.366 2 3.25Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M3 6.8C3 6.057 3 5.586 3.293 5.293C3.586 5 4.057 5 4.8 5L11.2 5C11.943 5 12.414 5 12.707 5.293C13 5.586 13 6.057 13 6.8L13 10.5C13 12.357 13 13.536 12.268 14.268C11.536 15 10.357 15 8.5 15L7.5 15C5.643 15 4.464 15 3.732 14.268C3 13.536 3 12.357 3 10.5Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M6.25 8.125C6.25 7.78 6.53 7.5 6.875 7.5L6.875 7.5C7.22 7.5 7.5 7.78 7.5 8.125L7.5 11.875C7.5 12.22 7.22 12.5 6.875 12.5L6.875 12.5C6.53 12.5 6.25 12.22 6.25 11.875ZM8.75 8.125C8.75 7.78 9.03 7.5 9.375 7.5L9.375 7.5C9.72 7.5 10 7.78 10 8.125L10 11.875C10 12.22 9.72 12.5 9.375 12.5L9.375 12.5C9.03 12.5 8.75 12.22 8.75 11.875Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(-0.25f, -0.25f),
            "r" to floatArrayOf(-6.0f, -6.0f)
            ),
            originX = 2.0f,
            originY = 4.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.TRASH),
    ),
    KubaiIcon.PEN to KubaiDef(
        key = "square",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 8.5C2 6.643 2 5.464 2.732 4.732C3.464 4 4.643 4 6.5 4L7.5 4C9.357 4 10.536 4 11.268 4.732C12 5.464 12 6.643 12 8.5L12 9.5C12 11.357 12 12.536 11.268 13.268C10.536 14 9.357 14 7.5 14L6.5 14C4.643 14 3.464 14 2.732 13.268C2 12.536 2 11.357 2 9.5Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M8.764 7.236C8.764 7.236 8.764 7.236 8.764 7.236C8.764 7.236 8.764 7.236 8.764 7.236L9.824 8.297L13.36 4.762C13.673 4.448 14.007 4.115 14.007 3.701C14.007 3.287 13.674 2.954 13.36 2.64L13.36 2.64C13.046 2.326 12.713 1.993 12.299 1.993C11.885 1.993 11.552 2.327 11.238 2.64L7.703 6.176Z",
            light = false,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(-7.0f, 5.0f, -3.0f, 1.0f, 0.0f)
            ),
            originX = 7.35f,
            originY = 8.65f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.PEN),
    ),
    KubaiIcon.DOWNLOAD to KubaiDef(
        key = "square",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 10.1C2 8.614 2 7.672 2.586 7.086C3.172 6.5 4.114 6.5 5.6 6.5L10.4 6.5C11.886 6.5 12.828 6.5 13.414 7.086C14 7.672 14 8.614 14 10.1L14 10.4C14 11.886 14 12.828 13.414 13.414C12.828 14 11.886 14 10.4 14L5.6 14C4.114 14 3.172 14 2.586 13.414C2 12.828 2 11.886 2 10.4Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M7.25 2.75C7.25 2.336 7.586 2 8 2L8 2C8.414 2 8.75 2.336 8.75 2.75L8.75 7.5L8.75 7.5C9.135 7.5 9.911 7.5 10.176 8.092C10.44 8.684 9.923 9.262 9.666 9.549L9.166 10.108C8.788 10.53 8.447 10.911 8 10.911C7.553 10.911 7.212 10.53 6.834 10.108L6.334 9.549C6.077 9.262 5.56 8.684 5.824 8.092C6.089 7.5 6.865 7.5 7.25 7.5L7.25 7.5Z",
            light = false,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 2.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.DOWNLOAD),
    ),
    KubaiIcon.UPLOAD to KubaiDef(
        key = "square",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 10.1C2 8.614 2 7.672 2.586 7.086C3.172 6.5 4.114 6.5 5.6 6.5L10.4 6.5C11.886 6.5 12.828 6.5 13.414 7.086C14 7.672 14 8.614 14 10.1L14 10.4C14 11.886 14 12.828 13.414 13.414C12.828 14 11.886 14 10.4 14L5.6 14C4.114 14 3.172 14 2.586 13.414C2 12.828 2 11.886 2 10.4Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M6.834 2.892C7.212 2.47 7.553 2.089 8 2.089C8.447 2.089 8.788 2.47 9.166 2.892L9.666 3.451C9.923 3.738 10.44 4.316 10.176 4.908C9.911 5.5 9.135 5.5 8.75 5.5L8.75 5.5L8.75 10.75C8.75 11.164 8.414 11.5 8 11.5L8 11.5C7.586 11.5 7.25 11.164 7.25 10.75L7.25 5.5L7.25 5.5C6.865 5.5 6.089 5.5 5.824 4.908C5.56 4.316 6.077 3.738 6.334 3.451Z",
            light = false,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 11.5f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.UPLOAD),
    ),
    KubaiIcon.PLAY to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5.75 7.289C5.75 5.931 5.75 5.235 6.27 4.95C6.79 4.666 7.377 5.041 8.52 5.773L9.631 6.484C10.609 7.11 11.145 7.453 11.145 8C11.145 8.547 10.609 8.89 9.631 9.516L8.52 10.227C7.377 10.959 6.79 11.334 6.27 11.05C5.75 10.765 5.75 10.069 5.75 8.711Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(1.5f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "all" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(0.85f, 1.05f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.PLAY),
    ),
    KubaiIcon.PAUSE to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5.25 6C5.25 5.448 5.698 5 6.25 5L6.25 5C6.802 5 7.25 5.448 7.25 6L7.25 10C7.25 10.552 6.802 11 6.25 11L6.25 11C5.698 11 5.25 10.552 5.25 10Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M8.75 6C8.75 5.448 9.198 5 9.75 5L9.75 5C10.302 5 10.75 5.448 10.75 6L10.75 10C10.75 10.552 10.302 11 9.75 11L9.75 11C9.198 11 8.75 10.552 8.75 10Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.PAUSE),
    ),
    KubaiIcon.SKIP_BACK to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M8.974 6.619C9.873 6.043 10.46 5.667 10.98 5.951C11.5 6.236 11.5 6.933 11.5 8L11.5 8C11.5 9.067 11.5 9.764 10.98 10.049C10.46 10.333 9.873 9.957 8.974 9.381L8.974 9.381C8.208 8.89 7.673 8.547 7.673 8C7.673 7.453 8.208 7.11 8.974 6.619Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M4.5 5.75C4.5 5.336 4.836 5 5.25 5L5.25 5C5.664 5 6 5.336 6 5.75L6 10.25C6 10.664 5.664 11 5.25 11L5.25 11C4.836 11 4.5 10.664 4.5 10.25Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-0.75f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.SKIP_BACK),
    ),
    KubaiIcon.SKIP_FORWARD to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M4.5 8C4.5 6.933 4.5 6.236 5.02 5.951C5.54 5.667 6.127 6.043 7.026 6.619L7.026 6.619C7.792 7.11 8.327 7.453 8.327 8C8.327 8.547 7.792 8.89 7.026 9.381L7.026 9.381C6.127 9.957 5.54 10.333 5.02 10.049C4.5 9.764 4.5 9.067 4.5 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M10 5.75C10 5.336 10.336 5 10.75 5L10.75 5C11.164 5 11.5 5.336 11.5 5.75L11.5 10.25C11.5 10.664 11.164 11 10.75 11L10.75 11C10.336 11 10 10.664 10 10.25Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(0.75f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.SKIP_FORWARD),
    ),
    KubaiIcon.SLIDERS to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 4.5C1 4.086 1.336 3.75 1.75 3.75L14.25 3.75C14.664 3.75 15 4.086 15 4.5L15 4.5C15 4.914 14.664 5.25 14.25 5.25L1.75 5.25C1.336 5.25 1 4.914 1 4.5ZM1 11.5C1 11.086 1.336 10.75 1.75 10.75L14.25 10.75C14.664 10.75 15 11.086 15 11.5L15 11.5C15 11.914 14.664 12.25 14.25 12.25L1.75 12.25C1.336 12.25 1 11.914 1 11.5Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M7 4.5A2.5 2.5 0 1 1 12 4.5A2.5 2.5 0 1 1 7 4.5Z",
            light = true,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M4 11.5A2.5 2.5 0 1 1 9 11.5A2.5 2.5 0 1 1 4 11.5Z",
            light = true,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-3.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(3.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.SLIDERS),
    ),
    KubaiIcon.MONITOR to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 5.6C1 4.114 1 3.172 1.586 2.586C2.172 2 3.114 2 4.6 2L11.4 2C12.886 2 13.828 2 14.414 2.586C15 3.172 15 4.114 15 5.6L15 6.9C15 8.386 15 9.328 14.414 9.914C13.828 10.5 12.886 10.5 11.4 10.5L4.6 10.5C3.114 10.5 2.172 10.5 1.586 9.914C1 9.328 1 8.386 1 6.9Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M4.5 13.25C4.5 13.028 4.5 12.793 4.646 12.646C4.793 12.5 5.029 12.5 5.25 12.5L7 12.5L7 11.5L9 11.5L9 12.5L10.75 12.5C10.972 12.5 11.207 12.5 11.354 12.646C11.5 12.793 11.5 13.028 11.5 13.25L11.5 13.25C11.5 13.472 11.5 13.707 11.354 13.854C11.207 14 10.972 14 10.75 14L5.25 14C5.029 14 4.793 14 4.646 13.854C4.5 13.707 4.5 13.472 4.5 13.25Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M5.75 6.25L7.25 7.75L10.25 4.75",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "badge",
            id = "2",
        )
        ),
        moves = mapOf(
        "2" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.MONITOR),
    ),
    KubaiIcon.TABLET to KubaiDef(
        key = "portrait",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 5.5C2 3.643 2 2.464 2.732 1.732C3.464 1 4.643 1 6.5 1L9.5 1C11.357 1 12.536 1 13.268 1.732C14 2.464 14 3.643 14 5.5L14 10.5C14 12.357 14 13.536 13.268 14.268C12.536 15 11.357 15 9.5 15L6.5 15C4.643 15 3.464 15 2.732 14.268C2 13.536 2 12.357 2 10.5Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M6.5 3.625C6.5 3.28 6.78 3 7.125 3L8.875 3C9.22 3 9.5 3.28 9.5 3.625L9.5 3.625C9.5 3.97 9.22 4.25 8.875 4.25L7.125 4.25C6.78 4.25 6.5 3.97 6.5 3.625ZM6 12.375C6 12.03 6.28 11.75 6.625 11.75L9.375 11.75C9.72 11.75 10 12.03 10 12.375L10 12.375C10 12.72 9.72 13 9.375 13L6.625 13C6.28 13 6 12.72 6 12.375Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "all" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(90.0f, 90.0f, 0.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.TABLET),
    ),
    KubaiIcon.SHIELD to KubaiDef(
        key = "portrait",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 5.968L2 4.6C2 3.114 2 2.172 2.586 1.586C3.172 1 4.114 1 5.6 1L10.4 1C11.886 1 12.828 1 13.414 1.586C14 2.172 14 3.114 14 4.6L14 5.968A10 10 0 0 1 8.571 14.862A1.25 1.25 0 0 1 7.429 14.862A10 10 0 0 1 2 5.968Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5.5 7.75L7.25 9.5L10.5 6.25",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "all" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(1.0f, -0.5f, 0.0f),
            "s" to floatArrayOf(0.9f, 1.04f, 1.0f)
            ),
            originX = 8.0f,
            originY = 15.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.SHIELD),
    ),
    KubaiIcon.FILE_TEXT to KubaiDef(
        key = "portrait",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 4.6C2 3.114 2 2.172 2.586 1.586C3.172 1 4.114 1 5.6 1L10.4 1C11.886 1 12.828 1 13.414 1.586C14 2.172 14 3.114 14 4.6L14 11.4C14 12.886 14 13.828 13.414 14.414C12.828 15 11.886 15 10.4 15L5.6 15C4.114 15 3.172 15 2.586 14.414C2 13.828 2 12.886 2 11.4Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5 5.875C5 5.53 5.28 5.25 5.625 5.25L10.375 5.25C10.72 5.25 11 5.53 11 5.875L11 5.875C11 6.22 10.72 6.5 10.375 6.5L5.625 6.5C5.28 6.5 5 6.22 5 5.875Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M5 8.5C5 8.155 5.28 7.875 5.625 7.875L10.375 7.875C10.72 7.875 11 8.155 11 8.5L11 8.5C11 8.845 10.72 9.125 10.375 9.125L5.625 9.125C5.28 9.125 5 8.845 5 8.5Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        ),
        KubaiLayer(
            d = "M5 11.125C5 10.78 5.28 10.5 5.625 10.5L7.875 10.5C8.22 10.5 8.5 10.78 8.5 11.125L8.5 11.125C8.5 11.47 8.22 11.75 7.875 11.75L5.625 11.75C5.28 11.75 5 11.47 5 11.125Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#3",
            id = "3",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "sx" to floatArrayOf(0.0f, 1.0f, 1.0f, 1.0f)
            ),
            originX = 5.0f,
            originY = 5.875f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "sx" to floatArrayOf(0.0f, 0.0f, 1.0f, 1.0f)
            ),
            originX = 5.0f,
            originY = 8.5f,
            rest = emptyMap(),
        ),
        "3" to KubaiMove(
            keys = mapOf(
            "sx" to floatArrayOf(0.0f, 0.0f, 0.0f, 1.0f)
            ),
            originX = 5.0f,
            originY = 11.125f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.FILE_TEXT),
    ),
    KubaiIcon.FILE_CODE to KubaiDef(
        key = "portrait",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 4.6C2 3.114 2 2.172 2.586 1.586C3.172 1 4.114 1 5.6 1L10.4 1C11.886 1 12.828 1 13.414 1.586C14 2.172 14 3.114 14 4.6L14 11.4C14 12.886 14 13.828 13.414 14.414C12.828 15 11.886 15 10.4 15L5.6 15C4.114 15 3.172 15 2.586 14.414C2 13.828 2 12.886 2 11.4Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M6.75 6L4.75 8L6.75 10",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M9.25 6L11.25 8L9.25 10",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-0.5f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(0.5f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.FILE_CODE),
    ),
    KubaiIcon.SPARKLE to KubaiDef(
        key = "square",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M6.041 5.101A0.75 0.75 0 0 1 7.519 5.101A2.917 2.917 0 0 0 10.899 8.481A0.75 0.75 0 0 1 10.899 9.959A2.917 2.917 0 0 0 7.519 13.339A0.75 0.75 0 0 1 6.041 13.339A2.917 2.917 0 0 0 2.661 9.959A0.75 0.75 0 0 1 2.661 8.481A2.917 2.917 0 0 0 6.041 5.101Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M11.25 2.483A0.5 0.5 0 0 1 12.25 2.483A1.313 1.313 0 0 0 13.517 3.75A0.5 0.5 0 0 1 13.517 4.75A1.313 1.313 0 0 0 12.25 6.017A0.5 0.5 0 0 1 11.25 6.017A1.313 1.313 0 0 0 9.983 4.75A0.5 0.5 0 0 1 9.983 3.75A1.313 1.313 0 0 0 11.25 2.483Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(0.75f, 1.06f, 1.0f)
            ),
            originX = 6.78f,
            originY = 9.22f,
            rest = emptyMap(),
        ),
        "1" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(0.0f, 0.0f, 90.0f, 90.0f),
            "s" to floatArrayOf(1.0f, 0.4f, 1.15f, 1.0f)
            ),
            originX = 11.75f,
            originY = 4.25f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.SPARKLE),
    ),
    KubaiIcon.COPY to KubaiDef(
        key = "portrait",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M5.5 4.6C5.5 3.114 5.5 2.172 6.086 1.586C6.672 1 7.614 1 9.1 1L10.4 1C11.886 1 12.828 1 13.414 1.586C14 2.172 14 3.114 14 4.6L14 7.4C14 8.886 14 9.828 13.414 10.414C12.828 11 11.886 11 10.4 11L9.1 11C7.614 11 6.672 11 6.086 10.414C5.5 9.828 5.5 8.886 5.5 7.4Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M2 8.6C2 7.114 2 6.172 2.586 5.586C3.172 5 4.114 5 5.6 5L6.9 5C8.386 5 9.328 5 9.914 5.586C10.5 6.172 10.5 7.114 10.5 8.6L10.5 11.4C10.5 12.886 10.5 13.828 9.914 14.414C9.328 15 8.386 15 6.9 15L5.6 15C4.114 15 3.172 15 2.586 14.414C2 13.828 2 12.886 2 11.4Z",
            light = true,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(0.75f, 0.75f),
            "y" to floatArrayOf(-0.75f, -0.75f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-1.0f, -0.9f),
            "y" to floatArrayOf(0.75f, 0.75f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.COPY),
    ),
    KubaiIcon.EXTERNAL to KubaiDef(
        key = "square",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 8.98C2 7.123 2 5.944 2.732 5.212C3.464 4.48 4.643 4.48 6.5 4.48L7.02 4.48C8.877 4.48 10.056 4.48 10.788 5.212C11.52 5.944 11.52 7.123 11.52 8.98L11.52 9.5C11.52 11.357 11.52 12.536 10.788 13.268C10.056 14 8.877 14 7.02 14L6.5 14C4.643 14 3.464 14 2.732 13.268C2 12.536 2 11.357 2 9.5Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M6.76 9.24L12 4",
            light = false,
            stroke = 1.5f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "arrow",
            id = "1",
        ),
        KubaiLayer(
            d = "M10.536 3.536C9.902 2.902 9.617 2.617 9.745 2.309C9.873 2 10.276 2 11.173 2L12.2 2C12.943 2 13.414 2 13.707 2.293C14 2.586 14 3.057 14 3.8L14 4.827C14 5.724 14 6.127 13.691 6.255C13.383 6.383 13.098 6.098 12.464 5.464Z",
            light = false,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "arrow",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(0.4f, 0.4f, 1.0f),
            "a" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 12.75f,
            originY = 3.25f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.EXTERNAL),
    ),
    KubaiIcon.IMAGE to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 7.4C1 5.171 1 3.757 1.879 2.879C2.757 2 4.171 2 6.4 2L9.6 2C11.829 2 13.243 2 14.121 2.879C15 3.757 15 5.171 15 7.4L15 8.6C15 10.829 15 12.243 14.121 13.121C13.243 14 11.829 14 9.6 14L6.4 14C4.171 14 2.757 14 1.879 13.121C1 12.243 1 10.829 1 8.6Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M0.5 16A6 6 0 1 1 12.5 16A6 6 0 1 1 0.5 16Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = "M1 7.4C1 5.171 1 3.757 1.879 2.879C2.757 2 4.171 2 6.4 2L9.6 2C11.829 2 13.243 2 14.121 2.879C15 3.757 15 5.171 15 7.4L15 8.6C15 10.829 15 12.243 14.121 13.121C13.243 14 11.829 14 9.6 14L6.4 14C4.171 14 2.757 14 1.879 13.121C1 12.243 1 10.829 1 8.6Z",
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M10.25 5.5A1.25 1.25 0 1 1 12.75 5.5A1.25 1.25 0 1 1 10.25 5.5Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "2" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(-2.5f, -2.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.IMAGE),
    ),
    KubaiIcon.VOLUME to KubaiDef(
        key = "wide",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 7.3C1 6.557 1 6.086 1.293 5.793C1.586 5.5 2.057 5.5 2.8 5.5L3.25 5.5L3.779 5.047C5.005 3.996 5.586 3.498 6.168 3.766C6.75 4.033 6.75 4.798 6.75 6.414L6.75 9.586C6.75 11.202 6.75 11.967 6.168 12.234C5.586 12.502 5.005 12.004 3.779 10.953L3.25 10.5L2.8 10.5C2.057 10.5 1.586 10.5 1.293 10.207C1 9.914 1 9.443 1 8.7Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M8.518 6.232A2.5 2.5 0 0 1 8.518 9.768",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M10.466 4.654A5 5 0 0 1 10.466 11.346",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        ),
        KubaiLayer(
            d = "M12.66 3.383A7.5 7.5 0 0 1 12.66 12.617",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#3",
            id = "3",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "3" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 0.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.VOLUME),
    ),
    KubaiIcon.MIC to KubaiDef(
        key = "portrait",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M4.5 4.5C4.5 2.567 6.067 1 8 1L8 1C9.933 1 11.5 2.567 11.5 4.5L11.5 6C11.5 7.933 9.933 9.5 8 9.5L8 9.5C6.067 9.5 4.5 7.933 4.5 6Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M2.75 4.75V6a5.25 5.25 0 0 0 10.5 0V4.75",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M5 14.25C5 13.836 5.336 13.5 5.75 13.5L7.375 13.5L7.375 11L8.625 11L8.625 13.5L10.25 13.5C10.664 13.5 11 13.836 11 14.25L11 14.25C11 14.664 10.664 15 10.25 15L5.75 15C5.336 15 5 14.664 5 14.25Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        ),
        KubaiLayer(
            d = "M1.75 0.75A4 4 0 0 0 1.75 3.5",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "+0",
            id = "a0",
        ),
        KubaiLayer(
            d = "M14.25 0.75A4 4 0 0 1 14.25 3.5",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "+1",
            id = "a1",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(1.06f, 1.0f)
            ),
            originX = 8.0f,
            originY = 5.0f,
            rest = emptyMap(),
        ),
        "a0" to KubaiMove(
            keys = mapOf(
            "a" to floatArrayOf(1.0f),
            "w" to floatArrayOf(1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f,
            "w" to 0.0f
            ),
        ),
        "a1" to KubaiMove(
            keys = mapOf(
            "a" to floatArrayOf(1.0f),
            "w" to floatArrayOf(1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f,
            "w" to 0.0f
            ),
        )
        ),
        accent = accents.getValue(KubaiIcon.MIC),
    ),
    KubaiIcon.ROTATE_CW to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M13.909 9.042A6 6 0 1 1 12.243 3.757",
            light = true,
            stroke = 2.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "arrow",
            id = "0",
        ),
        KubaiLayer(
            d = "M14.911 4.777C14.943 5.343 14.971 5.853 14.655 6.169C14.339 6.485 13.829 6.457 13.263 6.425L13.263 6.425C12.129 6.363 11.354 6.32 11.123 5.714C10.891 5.109 11.44 4.56 12.243 3.757L12.243 3.757C13.046 2.954 13.595 2.405 14.2 2.637C14.806 2.868 14.849 3.643 14.911 4.777Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "arrow",
            id = "1",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "1" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(0.4f, 0.4f, 1.0f),
            "a" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 12.243f,
            originY = 3.757f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.ROTATE_CW),
    ),
    KubaiIcon.ROTATE_CCW to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2.091 9.042A6 6 0 1 0 3.757 3.757",
            light = true,
            stroke = 2.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "arrow",
            id = "0",
        ),
        KubaiLayer(
            d = "M1.089 4.777C1.151 3.643 1.194 2.868 1.8 2.637C2.405 2.405 2.954 2.954 3.757 3.757L3.757 3.757C4.56 4.56 5.109 5.109 4.877 5.714C4.646 6.32 3.871 6.363 2.737 6.425L2.737 6.425C2.171 6.457 1.661 6.485 1.345 6.169C1.029 5.853 1.057 5.343 1.089 4.777Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "arrow",
            id = "1",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "1" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(0.4f, 0.4f, 1.0f),
            "a" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 3.757f,
            originY = 3.757f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.ROTATE_CCW),
    ),
    KubaiIcon.MORE to KubaiDef(
        key = "flat",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8C1 5.791 2.791 4 5 4L11 4C13.209 4 15 5.791 15 8L15 8C15 10.209 13.209 12 11 12L5 12C2.791 12 1 10.209 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M4 8A1 1 0 1 1 6 8A1 1 0 1 1 4 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M7 8A1 1 0 1 1 9 8A1 1 0 1 1 7 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        ),
        KubaiLayer(
            d = "M10 8A1 1 0 1 1 12 8A1 1 0 1 1 10 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#3",
            id = "3",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(0.0f, 1.0f, 1.0f, 1.0f)
            ),
            originX = 5.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(0.0f, 0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "3" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(0.0f, 0.0f, 0.0f, 1.0f)
            ),
            originX = 11.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.MORE),
    ),
    KubaiIcon.WIFI to KubaiDef(
        key = "wide",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1.368 4.625A11.556 11.556 0 0 1 14.632 4.625A0.75 0.75 0 0 1 14.784 5.711L14.626 5.906A0.75 0.75 0 0 1 13.614 6.049A9.806 9.806 0 0 0 2.386 6.049A0.75 0.75 0 0 1 1.374 5.906L1.216 5.711A0.75 0.75 0 0 1 1.368 4.625Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M1.368 4.625A11.556 11.556 0 0 1 14.632 4.625A0.75 0.75 0 0 1 14.784 5.711L14.626 5.906A0.75 0.75 0 0 1 13.614 6.049A9.806 9.806 0 0 0 2.386 6.049A0.75 0.75 0 0 1 1.374 5.906L1.216 5.711A0.75 0.75 0 0 1 1.368 4.625Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "+1",
            id = "a1",
        ),
        KubaiLayer(
            d = "M3.119 6.759A8.806 8.806 0 0 1 12.881 6.759A0.75 0.75 0 0 1 13.048 7.856L12.89 8.051A0.75 0.75 0 0 1 11.893 8.204A7.056 7.056 0 0 0 4.107 8.204A0.75 0.75 0 0 1 3.11 8.051L2.952 7.856A0.75 0.75 0 0 1 3.119 6.759Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M3.119 6.759A8.806 8.806 0 0 1 12.881 6.759A0.75 0.75 0 0 1 13.048 7.856L12.89 8.051A0.75 0.75 0 0 1 11.893 8.204A7.056 7.056 0 0 0 4.107 8.204A0.75 0.75 0 0 1 3.11 8.051L2.952 7.856A0.75 0.75 0 0 1 3.119 6.759Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "+0",
            id = "a0",
        ),
        KubaiLayer(
            d = "M4.892 8.891A6.056 6.056 0 0 1 11.108 8.891A0.75 0.75 0 0 1 11.306 10.007L11.147 10.203A0.75 0.75 0 0 1 10.183 10.378A4.306 4.306 0 0 0 5.817 10.378A0.75 0.75 0 0 1 4.853 10.203L4.694 10.007A0.75 0.75 0 0 1 4.892 8.891Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        ),
        KubaiLayer(
            d = "M6.765 11.022A3.306 3.306 0 0 1 9.235 11.022A0.75 0.75 0 0 1 9.538 12.19L8.777 13.129A1 1 0 0 1 7.223 13.129L6.462 12.19A0.75 0.75 0 0 1 6.765 11.022Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#3",
            id = "3",
        )
        ),
        moves = mapOf(
        "3" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(1.2f, 1.0f)
            ),
            originX = 8.0f,
            originY = 13.0f,
            rest = emptyMap(),
        ),
        "a0" to KubaiMove(
            keys = mapOf(
            "a" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f
            ),
        ),
        "a1" to KubaiMove(
            keys = mapOf(
            "a" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = mapOf(
            "a" to 0.0f
            ),
        )
        ),
        accent = accents.getValue(KubaiIcon.WIFI),
    ),
    KubaiIcon.CLOCK to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M8 4.75V8",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M8 8H10.5",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(360.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(30.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.CLOCK),
    ),
    KubaiIcon.EYE to KubaiDef(
        key = "wide",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1.055 7.633A7.265 7.265 0 0 1 14.945 7.633A1.25 1.25 0 0 1 14.945 8.367A7.265 7.265 0 0 1 1.055 8.367A1.25 1.25 0 0 1 1.055 7.633Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5 8A3 3 0 1 1 11 8A3 3 0 1 1 5 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(0.0f, 1.75f, -1.75f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "all" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(0.08f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.EYE),
    ),
    KubaiIcon.HEART to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M8 3.354A4 4 0 0 1 14.695 7.531A12 12 0 0 1 8.511 13.891A1.25 1.25 0 0 1 7.489 13.891A12 12 0 0 1 1.305 7.531A4 4 0 0 1 8 3.354Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M3.625 6A1.375 1.375 0 0 1 5 4.625",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "all" to KubaiMove(
            keys = mapOf(
            "s" to floatArrayOf(1.1f, 0.94f, 1.06f, 1.06f)
            ),
            originX = 8.0f,
            originY = 8.5f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.HEART),
    ),
    KubaiIcon.FOLDER to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M6.5 8.2C6.5 7.085 6.5 6.379 6.939 5.939C7.379 5.5 8.085 5.5 9.2 5.5L10.3 5.5C11.415 5.5 12.121 5.5 12.561 5.939C13 6.379 13 7.085 13 8.2L13 9.3C13 10.415 13 11.121 12.561 11.561C12.121 12 11.415 12 10.3 12L9.2 12C8.085 12 7.379 12 6.939 11.561C6.5 11.121 6.5 10.415 6.5 9.3Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M1 4.7C1 3.586 1 2.879 1.439 2.439C1.879 2 2.586 2 3.7 2L5 2C5.415 2 6.121 2 6.561 2.439C7 2.879 7 3.586 7 4L7 4L10.5 4C12.357 4 13.536 4 14.268 4.732C15 5.464 15 6.643 15 8.5L15 9.5C15 11.357 15 12.536 14.268 13.268C13.536 14 12.357 14 10.5 14L5.5 14C3.643 14 2.464 14 1.732 13.268C1 12.536 1 11.357 1 9.5Z",
            light = true,
            stroke = 0.0f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M9 11.375C9 11.03 9.28 10.75 9.625 10.75L12.375 10.75C12.72 10.75 13 11.03 13 11.375L13 11.375C13 11.72 12.72 12 12.375 12L9.625 12C9.28 12 9 11.72 9 11.375Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "y" to floatArrayOf(-5.5f, -4.5f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.FOLDER),
    ),
    KubaiIcon.STICKY_NOTE to KubaiDef(
        key = "square",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 6.5C2 4.643 2 3.464 2.732 2.732C3.464 2 4.643 2 6.5 2L9.5 2C11.357 2 12.536 2 13.268 2.732C14 3.464 14 4.643 14 6.5L14 9.254C14 9.562 14 9.785 13.924 9.968C13.848 10.152 13.69 10.31 13.473 10.527L10.527 13.473C10.31 13.69 10.152 13.848 9.968 13.924C9.785 14 9.562 14 9.254 14L6.5 14C4.643 14 3.464 14 2.732 13.268C2 12.536 2 11.357 2 9.5Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M2 6.5C2 4.643 2 3.464 2.732 2.732C3.464 2 4.643 2 6.5 2L9.5 2C11.357 2 12.536 2 13.268 2.732C14 3.464 14 4.643 14 6.5L14 9.254C14 9.562 14 9.785 13.924 9.968C13.848 10.152 13.69 10.31 13.473 10.527L10.527 13.473C10.31 13.69 10.152 13.848 9.968 13.924C9.785 14 9.562 14 9.254 14L6.5 14C4.643 14 3.464 14 2.732 13.268C2 12.536 2 11.357 2 9.5Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = "M10 11.8C10 11.057 10 10.586 10.293 10.293C10.586 10 11.057 10 11.8 10L16 10L16 16L10 16Z",
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M5 5.5H11",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        ),
        KubaiLayer(
            d = "M5 8.25H8.5",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#3",
            id = "3",
        )
        ),
        moves = mapOf(
        "2" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "3" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.STICKY_NOTE),
    ),
    KubaiIcon.PAINTBRUSH to KubaiDef(
        key = "square",
        ms = 800,
        layers = listOf(
        KubaiLayer(
            d = "M2.626 13.374C1.845 12.593 1.845 11.327 2.626 10.546L4.641 8.53L7.47 11.359L5.454 13.374C4.673 14.155 3.407 14.155 2.626 13.374Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M6.762 9.237C6.275 8.75 6.275 7.958 6.762 7.47L11.854 2.378C12.342 1.891 13.134 1.891 13.621 2.378L13.621 2.378C14.109 2.866 14.109 3.658 13.621 4.146L8.53 9.237C8.042 9.725 7.25 9.725 6.762 9.237Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "all" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-0.5f, 0.5f, -0.5f, 0.0f),
            "y" to floatArrayOf(-0.5f, 0.5f, -0.5f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.PAINTBRUSH),
    ),
    KubaiIcon.UNDERLINE to KubaiDef(
        key = "square",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 6.5C2 4.643 2 3.464 2.732 2.732C3.464 2 4.643 2 6.5 2L9.5 2C11.357 2 12.536 2 13.268 2.732C14 3.464 14 4.643 14 6.5L14 9.5C14 11.357 14 12.536 13.268 13.268C12.536 14 11.357 14 9.5 14L6.5 14C4.643 14 3.464 14 2.732 13.268C2 12.536 2 11.357 2 9.5Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M6 4.75V6.75A2 2 0 0 0 10 6.75V4.75",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M4.75 11.25H11.25",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.UNDERLINE),
    ),
    KubaiIcon.LINK to KubaiDef(
        key = "flat",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M5.75 5H5a3 3 0 0 0 0 6H5.75M10.25 5H11a3 3 0 0 1 0 6H10.25",
            light = true,
            stroke = 2.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M4 8C4 7.448 4.448 7 5 7L11 7C11.552 7 12 7.448 12 8L12 8C12 8.552 11.552 9 11 9L5 9C4.448 9 4 8.552 4 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "sx" to floatArrayOf(1.08f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "1" to KubaiMove(
            keys = mapOf(
            "sx" to floatArrayOf(0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.LINK),
    ),
    KubaiIcon.UNLINK to KubaiDef(
        key = "flat",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M5.75 5H5a3 3 0 0 0 0 6H5.75M10.25 5H11a3 3 0 0 1 0 6H10.25",
            light = true,
            stroke = 2.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M4 8C4 7.448 4.448 7 5 7L11 7C11.552 7 12 7.448 12 8L12 8C12 8.552 11.552 9 11 9L5 9C4.448 9 4 8.552 4 8Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M4.75 4.75L11.25 11.25",
            light = false,
            stroke = 1.5f,
            gap = 1.0f,
            clip = null,
            cut = emptyList(),
            part = "badge",
            id = "2",
        )
        ),
        moves = mapOf(
        "2" to KubaiMove(
            keys = mapOf(
            "w" to floatArrayOf(0.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.UNLINK),
    ),
    KubaiIcon.AUDIO_LINES to KubaiDef(
        key = "live",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M2 7V9",
            light = true,
            stroke = 2.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5 4.5V11.5",
            light = true,
            stroke = 2.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M8 2V14",
            light = false,
            stroke = 2.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        ),
        KubaiLayer(
            d = "M11 4.5V11.5",
            light = true,
            stroke = 2.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#3",
            id = "3",
        ),
        KubaiLayer(
            d = "M14 7V9",
            light = true,
            stroke = 2.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#4",
            id = "4",
        )
        ),
        moves = mapOf(
        "0" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(1.0f, 1.0f, 2.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "1" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(1.0f, 0.5f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(0.6f, 1.0f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "3" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(1.0f, 0.5f, 1.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "4" to KubaiMove(
            keys = mapOf(
            "sy" to floatArrayOf(1.0f, 1.0f, 2.0f, 1.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.AUDIO_LINES),
    ),
    KubaiIcon.CLOUD_FOG to KubaiDef(
        key = "landscape",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 6.5C1 5.119 2.119 4 3.5 4L12.5 4C13.881 4 15 5.119 15 6.5L15 6.5C15 7.881 13.881 9 12.5 9L3.5 9C2.119 9 1 7.881 1 6.5ZM5.5 5A3 3 0 1 1 11.5 5A3 3 0 1 1 5.5 5Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M1 10.75C1 10.336 1.336 10 1.75 10L10.75 10C11.164 10 11.5 10.336 11.5 10.75L11.5 10.75C11.5 11.164 11.164 11.5 10.75 11.5L1.75 11.5C1.336 11.5 1 11.164 1 10.75Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M4.5 13.25C4.5 12.836 4.836 12.5 5.25 12.5L14.25 12.5C14.664 12.5 15 12.836 15 13.25L15 13.25C15 13.664 14.664 14 14.25 14L5.25 14C4.836 14 4.5 13.664 4.5 13.25Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(1.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-1.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.CLOUD_FOG),
    ),
    KubaiIcon.TRIANGLE_ALERT to KubaiDef(
        key = "landscape",
        ms = 800,
        layers = listOf(
        KubaiLayer(
            d = "M4.913 5.145C6.187 3.021 6.868 1.887 8 1.887C9.132 1.887 9.813 3.021 11.087 5.145L13.129 8.548C14.479 10.798 15.182 11.971 14.608 12.985C14.034 14 12.666 14 10.042 14L5.958 14C3.334 14 1.966 14 1.392 12.985C0.818 11.971 1.521 10.798 2.871 8.548Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M8 6V8.5",
            light = false,
            stroke = 1.5f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M6.875 11.375A1.125 1.125 0 1 1 9.125 11.375A1.125 1.125 0 1 1 6.875 11.375Z",
            light = false,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(-18.0f, 14.0f, -9.0f, 5.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 12.5f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "r" to floatArrayOf(-18.0f, 14.0f, -9.0f, 5.0f, 0.0f)
            ),
            originX = 8.0f,
            originY = 12.5f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.TRIANGLE_ALERT),
    ),
    KubaiIcon.ARROW_LEFT_RIGHT to KubaiDef(
        key = "circle",
        ms = 0,
        layers = listOf(
        KubaiLayer(
            d = "M1 8A7 7 0 1 1 15 8A7 7 0 1 1 1 8Z",
            light = true,
            stroke = 0.0f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#0",
            id = "0",
        ),
        KubaiLayer(
            d = "M5 6H11M9.75 4.75L11 6L9.75 7.25",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#1",
            id = "1",
        ),
        KubaiLayer(
            d = "M11 10H5M6.25 8.75L5 10L6.25 11.25",
            light = false,
            stroke = 1.25f,
            gap = 0.0f,
            clip = null,
            cut = emptyList(),
            part = "#2",
            id = "2",
        )
        ),
        moves = mapOf(
        "1" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(0.75f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        ),
        "2" to KubaiMove(
            keys = mapOf(
            "x" to floatArrayOf(-0.75f, 0.0f)
            ),
            originX = 8.0f,
            originY = 8.0f,
            rest = emptyMap(),
        )
        ),
        accent = accents.getValue(KubaiIcon.ARROW_LEFT_RIGHT),
    )
)
