package com.eyue.reader.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentHashMap

internal enum class AppIcon { CLOUD_RESTORE, GRID, SEARCH, LIST, CHEVRON, SECTION, ARROW, CHAPTER, SPARK, DUAL_PAGE, SIGNAL, CLOUD_PENDING, RENAME, SETTINGS, DOWNLOAD, NOTE, VOLUME, READ, NARRATOR, STOP, EXTERNAL, ADD, CHECK, AUDIO_CACHED, WIFI, INFO, CLOSE, PREV, DRAFT, REFRESH, IMAGE, SAVE, BACK, LIBRARY, PLAY, MORE, TRASH, EDIT, NEXT, FOOTNOTE, CLOCK, EYE, HEADPHONES, SORT, UNDO, CLOUD, CHARACTER, UPLOAD, PAUSE, REPLACE, BOOKMARK, BRIGHTNESS, HISTORY, FOLDER, AUDIO_OTHER, MOON, HEART, NOVEL, COMIC, SUN, BOOKMARK_FILLED }

private data class IconPath(val path: String, val filled: Boolean)

private val paths = mapOf(
    AppIcon.BOOKMARK_FILLED to IconPath("M6 3 H18 V22 L12 17 L6 22 Z", true),
    AppIcon.SUN to IconPath("M12 7 A5 5 0 1 1 12 17 A5 5 0 0 1 12 7 M12 1 V4 M12 20 V23 M1 12 H4 M20 12 H23 M4 4 L6 6 M18 18 L20 20", false),
    AppIcon.CLOUD_RESTORE to IconPath("M6 13 A5 5 0 0 1 7 4 A6 6 0 0 1 18 5 A4 4 0 0 1 20 13 M6 16 H19 V22 H6 Z M9 19 H16", false),
    AppIcon.GRID to IconPath("M3 3 H9 V9 H3 Z M15 3 H21 V9 H15 Z M3 15 H9 V21 H3 Z M15 15 H21 V21 H15 Z", false),
    AppIcon.SEARCH to IconPath("M10.5 18 A7.5 7.5 0 1 1 10.5 3 A7.5 7.5 0 0 1 10.5 18 M16 16 L22 22", false),
    AppIcon.LIST to IconPath("M8 6 H21 M8 12 H21 M8 18 H21 M3 6 H4 M3 12 H4 M3 18 H4", false),
    AppIcon.CHEVRON to IconPath("M9 5 L16 12 L9 19", false),
    AppIcon.SECTION to IconPath("M4 4 V12 H11 M11 8 H21 V15 H11 Z M4 12 V20 H11 M11 17 H21 V23 H11 Z", false),
    AppIcon.ARROW to IconPath("M4 12 H20 M13 5 L20 12 L13 19", false),
    AppIcon.CHAPTER to IconPath("M4 3 H20 V21 H4 Z M8 7 H16 M8 11 H13 M8 15 H16 M8 18 H11", false),
    AppIcon.SPARK to IconPath("M12 2 L14 10 L22 12 L14 14 L12 22 L10 14 L2 12 L10 10 Z", false),
    AppIcon.DUAL_PAGE to IconPath("M2 4 H10 V21 H2 Z M14 4 H22 V21 H14 Z M6 8 V16 M18 8 V16", false),
    AppIcon.SIGNAL to IconPath("M4 19 V15 M9 19 V11 M14 19 V7 M19 19 V3", false),
    AppIcon.CLOUD_PENDING to IconPath("M5 17 A4 4 0 0 1 6 9 A6 6 0 0 1 18 8 A4 4 0 0 1 19 16 M14 16 H21 M18 13 L21 16 L18 19 M4 21 H11", false),
    AppIcon.RENAME to IconPath("M3 5 H12 M7 5 V20 M3 20 H12 M15 18 L22 11 L19 8 L12 15 L11 19 Z", false),
    AppIcon.SETTINGS to IconPath("M3 5 H21 V6.5 H3 Z M3 17.5 H21 V19 H3 Z M6.5 2.5 H11 V9 H6.5 Z M14 14.5 H18.5 V21.5 H14 Z", true),
    AppIcon.DOWNLOAD to IconPath("M12 3 V16 M6 10 L12 16 L18 10 M4 18 V21 H20 V18", false),
    AppIcon.NOTE to IconPath("M5 3 H19 V21 H5 Z M9 8 H15 M9 12 H15 M9 16 H13", false),
    AppIcon.VOLUME to IconPath("M3 9 H7 L13 4 V20 L7 15 H3 Z M17 8 Q22 12 17 16", false),
    AppIcon.READ to IconPath("M3 5 Q6.5 4.2 10.5 6.8 V21 Q6.5 18.8 3 19 Z M13 7 Q17 5.2 21 6 V19 Q17 18.6 13 21 Z M14 3.3 L19.8 2.2 L21 4.6 L15.2 5.7 Z", true),
    AppIcon.NARRATOR to IconPath("M7 4 H14 V20 H7 Z M17 8 Q22 12 17 16 M4 7 H7 M4 17 H7", false),
    AppIcon.STOP to IconPath("M5 5 H19 V19 H5 Z", false),
    AppIcon.EXTERNAL to IconPath("M14 3 H21 V10 M21 3 L10 14 M10 5 H3 V21 H19 V14", false),
    AppIcon.ADD to IconPath("M12 4 V20 M4 12 H20", false),
    AppIcon.CHECK to IconPath("M5 12 L10 17 L20 6", false),
    AppIcon.AUDIO_CACHED to IconPath("M3 12 V8 A7 7 0 0 1 17 8 V12 M3 10 H6 V17 H3 Z M14 10 H17 V14 M12 19 L15 22 L22 15", false),
    AppIcon.WIFI to IconPath("M3 8 Q12 0 21 8 M6 12 Q12 6 18 12 M10 16 Q12 14 14 16 M12 20 H12.1", false),
    AppIcon.INFO to IconPath("M12 3 A9 9 0 1 1 12 21 A9 9 0 0 1 12 3 M12 10 V17 M12 6 V7", false),
    AppIcon.CLOSE to IconPath("M6 6 L18 18 M18 6 L6 18", false),
    AppIcon.PREV to IconPath("M6 5 V19 M20 5 L8 12 L20 19 Z", false),
    AppIcon.DRAFT to IconPath("M4 3 H15 L20 8 V21 H4 Z M15 3 V8 H20 M8 12 H15 M8 16 H13 M19 16 L23 20", false),
    AppIcon.REFRESH to IconPath("M4 10 A8 8 0 0 1 20 7 M20 2 V8 H14 M20 14 A8 8 0 0 1 4 17 M4 22 V16 H10", false),
    AppIcon.IMAGE to IconPath("M3 3 H21 V21 H3 Z M3 17 L9 10 L14 16 L18 12 L21 16 M16 6 A2 2 0 1 1 16 10 A2 2 0 0 1 16 6", false),
    AppIcon.SAVE to IconPath("M4 3 H17 L21 7 V21 H4 Z M8 3 V9 H16 V3 M8 15 H17 V21 H8 Z", false),
    AppIcon.BACK to IconPath("M20 12 H4 M11 5 L4 12 L11 19", false),
    AppIcon.LIBRARY to IconPath("M3 4 H7 V19 H3 Z M9.5 7 H13.5 V19 H9.5 Z M16 3.6 L19.6 2.6 L22 17.3 L18.4 18.3 Z M2.5 21 H22 V22.5 H2.5 Z", true),
    AppIcon.PLAY to IconPath("M8 4 L21 12 L8 20 Z", false),
    AppIcon.MORE to IconPath("M4 12 H5 M11 12 H12 M19 12 H20", false),
    AppIcon.TRASH to IconPath("M4 6 H20 M9 3 H15 M6 6 L7 21 H17 L18 6 M10 10 V17 M14 10 V17", false),
    AppIcon.EDIT to IconPath("M4 20 L5 14 L17 2 L22 7 L10 19 Z M14 5 L19 10", false),
    AppIcon.NEXT to IconPath("M18 5 V19 M4 5 L16 12 L4 19 Z", false),
    AppIcon.FOOTNOTE to IconPath("M4 5 H17 M4 10 H14 M4 15 H10 M16 13 L21 10 V20 M17 20 H23", false),
    AppIcon.CLOCK to IconPath("M12 3 A9 9 0 1 1 12 21 A9 9 0 0 1 12 3 M12 7 V12 L16 15", false),
    AppIcon.EYE to IconPath("M2 12 Q12 -1 22 12 Q12 25 2 12 Z M12 8 A4 4 0 1 1 12 16 A4 4 0 0 1 12 8", false),
    AppIcon.HEADPHONES to IconPath("M4 15 V11 A8 8 0 0 1 20 11 V15 M4 13 H8 V21 H4 Z M16 13 H20 V21 H16 Z", false),
    AppIcon.SORT to IconPath("M5 6 H21 M5 12 H16 M5 18 H11", false),
    AppIcon.UNDO to IconPath("M8 5 L3 10 L8 15 M3 10 H14 A6 6 0 0 1 14 22", false),
    AppIcon.CLOUD to IconPath("M7 18 H18 A4 4 0 0 0 19 10 A7 7 0 0 0 6 9 A4.5 4.5 0 0 0 7 18", false),
    AppIcon.CHARACTER to IconPath("M8 3 A4 4 0 1 1 8 11 A4 4 0 0 1 8 3 M2 21 V18 Q2 13 8 13 H10 M15 4 H22 V14 H15 L12 17 V7 Z", false),
    AppIcon.UPLOAD to IconPath("M12 17 V4 M6 10 L12 4 L18 10 M4 18 V21 H20 V18", false),
    AppIcon.PAUSE to IconPath("M8 5 V19 M16 5 V19", false),
    AppIcon.REPLACE to IconPath("M3 7 H18 M14 3 L18 7 L14 11 M21 17 H6 M10 13 L6 17 L10 21", false),
    AppIcon.BOOKMARK to IconPath("M6 3 H18 V22 L12 17 L6 22 Z", false),
    AppIcon.BRIGHTNESS to IconPath("M12 7 A5 5 0 1 1 12 17 A5 5 0 0 1 12 7 M12 2 V4 M12 20 V22 M2 12 H4 M20 12 H22 M4 4 L6 6 M18 18 L20 20", false),
    AppIcon.HISTORY to IconPath("M4 9 A9 9 0 1 1 3 16 M3 3 V9 H9 M12 7 V13 L16 15", false),
    AppIcon.FOLDER to IconPath("M3 6 H10 L12 9 H21 V21 H3 Z", false),
    AppIcon.AUDIO_OTHER to IconPath("M3 12 V8 A7 7 0 0 1 17 8 V12 M3 10 H6 V17 H3 Z M14 10 H17 V14 M13 20 H22 M18 16 L22 20 L18 23", false),
    AppIcon.MOON to IconPath("M20 15 A9 9 0 1 1 9 3 A7 7 0 0 0 20 15 Z", false),
    AppIcon.HEART to IconPath("M12 21 L3 12 A5.5 5.5 0 0 1 12 4 A5.5 5.5 0 0 1 21 12 Z", false),
    AppIcon.NOVEL to IconPath("M3 5 Q6.5 4.2 10.5 6.8 V21 Q6.5 18.8 3 19 Z M13 7 Q17 5.2 21 6 V19 Q17 18.6 13 21 Z M14 3.3 L19.8 2.2 L21 4.6 L15.2 5.7 Z", true),
    AppIcon.COMIC to IconPath("M3 4 H21 V20 H3 Z M3 11 H21 M11 4 V11 M15 11 V20", false),
)

private val iconCache = ConcurrentHashMap<AppIcon, ImageVector>()

/** Parse each glyph once. Theme/navigation recompositions only look up a stable vector. */
@Composable internal fun appIcon(icon: AppIcon): ImageVector = iconCache.getOrPut(icon) {
    val base = paths.getValue(icon)
    ImageVector.Builder("ERead.${icon.name}", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(PathParser().parsePathString(base.path).toNodes(),
            pathFillType = PathFillType.NonZero,
            fill = if (base.filled) SolidColor(Color.Black) else null,
            stroke = if (base.filled) null else SolidColor(Color.Black),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round)
    }.build()
}
