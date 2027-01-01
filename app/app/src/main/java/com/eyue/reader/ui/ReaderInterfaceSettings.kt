package com.eyue.reader.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.ChineseConversion
import com.eyue.reader.data.PageTurnStyle
import com.eyue.reader.data.ReaderBackground
import com.eyue.reader.data.ReaderSettings
import com.eyue.reader.data.ReaderFonts
import com.eyue.reader.data.ReadingMode
import com.eyue.reader.data.autosaveAppearanceProfile
import com.eyue.reader.data.createDefaultAppearanceProfile
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun ReaderCompactSettings(
    settings: ReaderSettings, raster: Boolean, onSettings: (ReaderSettings) -> Unit,
    onImportFont: () -> Unit, onImportBackground: () -> Unit,
    onFonts: () -> Unit = onImportFont, fontSelection: ReaderFontSelectionHandle? = null,
    layoutControls: Boolean = true, backgroundImageAvailable: Boolean = true, pageTurnEffects: Boolean = true,
    fixedLayoutControls: Boolean = false
) {
    val sharedFontSelection = fontSelection ?: rememberReaderFontSelection(settings, onSettings)
    var editingProfileId by remember { mutableStateOf<String?>(null) }
    var appearanceInputGeneration by remember { mutableIntStateOf(0) }
    val themedSettings = remember(settings) { settings.autosaveAppearanceProfile() }
    LaunchedEffect(themedSettings) {
        if (themedSettings != settings) onSettings(themedSettings)
    }
    val updateSettings: (ReaderSettings) -> Unit = {
        // Invalidate at the action boundary as well as disposal: P -> Q -> P can
        // occur before composition observes Q, but its pending font is already stale.
        if (it.activeAppearanceProfileId != themedSettings.activeAppearanceProfileId) {
            appearanceInputGeneration++
            sharedFontSelection.invalidate()
        }
        onSettings(it.autosaveAppearanceProfile())
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val scrollState = rememberScrollState()
        // 滚动条叠在内容右缘（032）：命中区贴着容器真右缘，不占布局宽度。所以横向 20dp 的
        // 内边距加在滚动的**内容**上、不加在外壳上——否则拇指会画在距屏右缘 23dp 的面板中间。
        // 卡片自己的 14dp 内边距再加 4dp，让出右缘 16dp 的拇指命中区；拇指压在最上层，
        // 所以内容先退一步。滚动手势仍铺满整宽（verticalScroll 在内边距之前）。
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Column(Modifier.fillMaxWidth().verticalScroll(scrollState)
                .padding(horizontal = 20.dp).padding(end = 4.dp)) {
                ReaderThemeProfiles(themedSettings, updateSettings, editingProfileId, { editingProfileId = it }, onNewProfile = {
                    editingProfileId = null
                    updateSettings(themedSettings.createDefaultAppearanceProfile())
                })
                val controlGeneration = appearanceInputGeneration
                key(themedSettings.activeAppearanceProfileId, controlGeneration) {
                ReaderInterfaceSettings(themedSettings, raster, { next ->
                    // Profile selection can precede recomposition; an old finger-up must not save
                    // its previous settings snapshot over the profile just selected by another input.
                    if (controlGeneration == appearanceInputGeneration) updateSettings(next)
                }, onImportBackground, onFonts, sharedFontSelection,
                    layoutControls, backgroundImageAvailable, pageTurnEffects, fixedLayoutControls)
                }
                Spacer(Modifier.height(8.dp))
            }
            AppScrollThumb(state = scrollState, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
internal fun ReaderPreferencesPanel(settings: ReaderSettings, onSettings: (ReaderSettings) -> Unit,
    onResetDefaults: () -> Unit = {}, sourceCssAvailable: Boolean = false,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val scrollState = rememberScrollState()
        // 同 ReaderCompactSettings：横向 20dp 留在内容上，外层 Box 吃整宽，拇指才贴屏幕右缘。
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Column(Modifier.fillMaxWidth().verticalScroll(scrollState)
                .padding(horizontal = 20.dp).padding(end = 4.dp)) {
                extraContent?.invoke(this)
                ReaderPreferenceSettings(settings, onSettings, onResetDefaults, sourceCssAvailable)
                Spacer(Modifier.height(8.dp))
            }
            AppScrollThumb(state = scrollState, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun ReaderInterfaceSettings(settings: ReaderSettings, raster: Boolean, onSettings: (ReaderSettings) -> Unit,
    onImportBackground: () -> Unit, onFonts: () -> Unit, selectFont: ReaderFontSelectionHandle,
    layoutControls: Boolean = true, backgroundImageAvailable: Boolean = true, pageTurnEffects: Boolean = true,
    fixedLayoutControls: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val einkMode = LocalAppEinkMode.current
    val previewColors = appColors(dark = false, eink = einkMode)
    ReaderSettingSection("图标配色") {
        IconColorSettings(settings.iconAppearance, { onSettings(settings.copy(iconAppearance = it)) },
            "reader_icon_color")
    }
    if (!raster) ReaderSettingSection("文字与排版") {
        ReaderAdjustableSlider("字号", "阅读字号", settings.fontSize, 12f..36f, 1f,
            { onSettings(settings.copy(fontSize = it)) }, { it.roundToInt().toString() })
        val fontOptions = ReaderFonts.bundled.map { it.name to it.label } + ("跟随系统" to "系统")
        val selectedFontIndex = fontOptions.indexOfFirst { (name, _) -> settings.fontPath == null && settings.fontName == name }
        ReaderSettingRow("字体") {
            // 字体是一组互斥选项：共用一个滑动胶囊（规范 g），和底部导航同一节奏。
            ReaderChoiceGroup(selectedFontIndex) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    fontOptions.forEachIndexed { index, (name, label) ->
                        ReaderSettingChoice(label, index == selectedFontIndex,
                            { selectFont(name, null) }, Modifier.testTag("reader_font_$name"), groupIndex = index)
                    }
                }
            }
        }
        // 033：加粗不是那组互斥选项的一员，单独成一行开关；「全部字体」是跳转，行尾换成 chevron。
        ReaderSettingToggle("加粗", settings.bold, Modifier.testTag("reader_bold")) {
            onSettings(settings.copy(bold = !settings.bold))
        }
        ReaderSettingAction("全部字体", onFonts, Modifier.testTag("reader_more_fonts"))
        ReaderAdjustableSlider("行距", "阅读行间距", settings.lineHeight, 1.2f..2.4f, .05f,
            { onSettings(settings.copy(lineHeight = it)) }, { String.format(Locale.getDefault(), "%.2f", it) })
        ReaderAdjustableSlider("段距", "阅读段间距", settings.paragraphSpacing, 0f..2f, .1f,
            { onSettings(settings.copy(paragraphSpacing = it)) }, { String.format(Locale.getDefault(), "%.1f", it) })
        ReaderAdjustableSlider("字距", "阅读字间距", settings.letterSpacing, -.2f..3f, .1f,
            { onSettings(settings.copy(letterSpacing = it)) }, { String.format(Locale.getDefault(), "%.1f", it) })
        val conversions = listOf(ChineseConversion.ORIGINAL to "原文", ChineseConversion.SIMPLIFIED to "简体",
            ChineseConversion.TRADITIONAL to "繁体")
        val selectedConversion = conversions.indexOfFirst { it.first == settings.chineseConversion }.coerceAtLeast(0)
        ReaderSettingOptions("简繁") {
            // 三个等宽选项共用一个滑动胶囊；切换时前缘先动、尾缘跟上，与导航一致。
            ReaderChoiceGroup(selectedConversion, Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    conversions.forEachIndexed { index, (value, label) ->
                        ReaderSettingChoice(label, index == selectedConversion,
                            { onSettings(settings.copy(chineseConversion = value)) }, Modifier.weight(1f)
                                .testTag("reader_conversion_${value.name.lowercase()}"), groupIndex = index)
                    }
                }
            }
        }
    }
    ReaderSettingSection(if (raster && !backgroundImageAvailable) "屏幕亮度" else "纸张与亮度",
        if (raster) "原页内容保持原书排版" else null,
        trailing = if (!raster || backgroundImageAvailable) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("夜间", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Spacer(Modifier.width(2.dp))
                    Switch(settings.nightMode, onCheckedChange = { onSettings(settings.copy(nightMode = it)) },
                        modifier = Modifier.testTag("reader_night_mode")
                            .semantics { contentDescription = "夜间阅读" })
                }
            }
        } else null) {
        if (!raster || backgroundImageAvailable) {
            ReaderBackgroundChoices.chunked(3).forEach { choices ->
                ReaderSettingOptions(null) {
                    choices.forEach { (value, name) ->
                        val night = value == ReaderBackground.DARK
                        val palette = readerPalette(value, night, previewColors, einkMode, settings.blackText)
                        ReaderSettingChoice(name, if (night) settings.nightMode else !settings.nightMode && settings.background == value,
                            {
                                // Night is global; retain this profile's daytime paper for the return trip.
                                onSettings(if (night) settings.copy(nightMode = true)
                                    else settings.copy(background = value, nightMode = false))
                            }, Modifier.weight(1f).testTag("reader_background_${value.name.lowercase()}"), leading = {
                                Box(Modifier.size(20.dp).clip(appShape(3.dp)).background(palette.background)
                                    .border(.5.dp, colors.outlineVariant, appShape(3.dp)), contentAlignment = Alignment.Center) {
                                    Text("字", color = palette.foreground, fontSize = 12.sp)
                                }
                            })
                    }
                    repeat(3 - choices.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (backgroundImageAvailable) ReaderSettingRow(null) {
                if (settings.backgroundImagePath != null) {
                    ReaderSettingChoice("图片", !settings.nightMode && settings.background == ReaderBackground.IMAGE,
                        { onSettings(settings.copy(background = ReaderBackground.IMAGE, nightMode = false)) },
                        Modifier.testTag("reader_background_image"))
                }
                TextButton(onClick = onImportBackground, contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.height(34.dp).testTag("reader_import_background")) {
                    Text("导入图片", fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
            }
        }
        if (!raster) {
            val darkPaper = readerPalette(settings.background, settings.nightMode, colors, einkMode).dark
            val blackTextInteraction = rememberPressInteraction()
            Row(Modifier.fillMaxWidth().height(40.dp).pressTint(blackTextInteraction, 10.dp).toggleable(
                value = settings.blackText && !darkPaper, interactionSource = blackTextInteraction,
                indication = null, enabled = !darkPaper, role = Role.Switch,
                onValueChange = { onSettings(settings.copy(blackText = it)) })
                .testTag("reader_black_text"), verticalAlignment = Alignment.CenterVertically) {
                Text("字体颜色", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text(if (darkPaper) "深色保留浅字" else "黑色", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                Switch(settings.blackText && !darkPaper, onCheckedChange = null, enabled = !darkPaper,
                    modifier = Modifier.scale(.72f))
            }
        }
        ReaderAdjustableSlider("亮度", "阅读亮度", if (settings.brightness < 0f) .5f else settings.brightness, .01f..1f, .01f,
            { onSettings(settings.copy(brightness = it)) },
            { if (settings.brightness < 0f && it == .5f) "自动" else "${(it * 100).roundToInt()}%" }, trailing = {
                Box(Modifier.size(30.dp, 40.dp).clip(appShape(6.dp)).clickable {
                    onSettings(settings.copy(brightness = -1f))
                }.semantics { contentDescription = "亮度跟随系统" }, contentAlignment = Alignment.Center) {
                    KubaiGlyphIcon(KubaiIcon.SUN, modifier = Modifier.size(18.dp))
                }
            })
    }
    if (layoutControls) {
        ReaderSettingSection("翻页方式") {
            ReaderSettingOptions(null) {
                listOf(Triple(ReadingMode.SCROLL, "滚动", KubaiIcon.ARROW_UP_DOWN),
                    Triple(ReadingMode.PAGED, "翻页", KubaiIcon.ARROW_LEFT_RIGHT),
                    Triple(ReadingMode.VERTICAL_PAGED, "上下", KubaiIcon.READ)).forEach { (mode, label, icon) ->
                    ReaderSettingChoice(label, settings.readingMode == mode, { onSettings(settings.copy(readingMode = mode)) },
                        Modifier.weight(1f).testTag("reader_mode_${mode.name.lowercase()}"),
                        leading = { KubaiGlyphIcon(icon, modifier = Modifier.size(15.dp)) })
                }
            }
            if (pageTurnEffects && settings.readingMode == ReadingMode.PAGED) ReaderSettingOptions("效果") {
                listOf(PageTurnStyle.DIRECT to "直位移", PageTurnStyle.PARALLAX to "纸叠视差", PageTurnStyle.FOLD to "轻折").forEach { (style, label) ->
                    ReaderSettingChoice(label, settings.pageTurnStyle == style, { onSettings(settings.copy(pageTurnStyle = style)) },
                        Modifier.weight(1f).testTag("reader_turn_${style.name.lowercase()}"))
                }
            }
        }
        ReaderSettingSection("页边距") {
            ReaderAdjustableSlider("左边距", "阅读左边距", settings.marginLeft, 0f..64f, 1f,
                { onSettings(settings.copy(marginLeft = it)) }, { "${it.roundToInt()} dp" })
            ReaderAdjustableSlider("右边距", "阅读右边距", settings.marginRight, 0f..64f, 1f,
                { onSettings(settings.copy(marginRight = it)) }, { "${it.roundToInt()} dp" })
            ReaderAdjustableSlider("上边距", "阅读上边距", settings.marginTop, 0f..64f, 1f,
                { onSettings(settings.copy(marginTop = it)) }, { "${it.roundToInt()} dp" })
            ReaderAdjustableSlider("下边距", "阅读下边距", settings.marginBottom, 0f..64f, 1f,
                { onSettings(settings.copy(marginBottom = it)) }, { "${it.roundToInt()} dp" })
        }
    }
    if (fixedLayoutControls) ReaderSettingSection("固定版式", "整页排版的图书：竖屏按宽度铺满，横屏与双页始终完整显示") {
        ReaderSettingOptions(null) {
            ReaderSettingChoice("铺满宽度", settings.fixedLayoutFitWidth,
                { onSettings(settings.copy(fixedLayoutFitWidth = true)) },
                Modifier.weight(1f).testTag("reader_fixed_fit_width"))
            ReaderSettingChoice("完整显示", !settings.fixedLayoutFitWidth,
                { onSettings(settings.copy(fixedLayoutFitWidth = false)) },
                Modifier.weight(1f).testTag("reader_fixed_fit_page"))
        }
    }
}
