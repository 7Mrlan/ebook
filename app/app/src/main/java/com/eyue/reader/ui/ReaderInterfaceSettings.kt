package com.eyue.reader.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.ChineseConversion
import com.eyue.reader.data.PageTurnStyle
import com.eyue.reader.data.ReaderBackground
import com.eyue.reader.data.ReaderSettings
import com.eyue.reader.data.ReaderFonts
import com.eyue.reader.data.ReadingMode
import com.eyue.reader.data.autosaveAppearanceProfile
import com.eyue.reader.data.saveAppearanceProfile
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun ReaderCompactSettings(
    settings: ReaderSettings, raster: Boolean, onSettings: (ReaderSettings) -> Unit,
    onImportFont: () -> Unit, onImportBackground: () -> Unit,
    onFonts: () -> Unit = onImportFont, fontSelection: ReaderFontSelectionHandle? = null,
    layoutControls: Boolean = true, backgroundImageAvailable: Boolean = true
) {
    val sharedFontSelection = fontSelection ?: rememberReaderFontSelection(settings, onSettings)
    var editingProfileId by remember { mutableStateOf<String?>(null) }
    val themedSettings = remember(settings) { settings.autosaveAppearanceProfile() }
    LaunchedEffect(themedSettings) {
        if (themedSettings != settings) onSettings(themedSettings)
    }
    val editingProfile = themedSettings.appearanceProfiles.firstOrNull { it.id == editingProfileId }
    val updateSettings: (ReaderSettings) -> Unit = {
        // Invalidate at the action boundary as well as disposal: P -> Q -> P can
        // occur before composition observes Q, but its pending font is already stale.
        if (it.activeAppearanceProfileId != themedSettings.activeAppearanceProfileId) sharedFontSelection.invalidate()
        onSettings(it.autosaveAppearanceProfile())
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        ReaderSettingsHeading("阅读外观", if (editingProfile == null) "调整会保存到当前阅读配置" else "正在编辑 ${editingProfile.name}",
            Modifier.testTag("reader_interface_title"))
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            ReaderThemeProfiles(themedSettings, updateSettings, editingProfileId, { editingProfileId = it }, onNewProfile = {
                editingProfileId = null
                updateSettings(themedSettings.saveAppearanceProfile())
            })
            ReaderInterfaceSettings(themedSettings, raster, updateSettings, onImportBackground, onFonts, sharedFontSelection, layoutControls, backgroundImageAvailable)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
internal fun ReaderPreferencesPanel(settings: ReaderSettings, onSettings: (ReaderSettings) -> Unit,
    onResetDefaults: () -> Unit = {}, sourceCssAvailable: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        ReaderSettingsHeading("阅读设置", "屏幕、操作与朗读")
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            ReaderPreferenceSettings(settings, onSettings, onResetDefaults, sourceCssAvailable)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ReaderInterfaceSettings(settings: ReaderSettings, raster: Boolean, onSettings: (ReaderSettings) -> Unit,
    onImportBackground: () -> Unit, onFonts: () -> Unit, selectFont: ReaderFontSelectionHandle,
    layoutControls: Boolean = true, backgroundImageAvailable: Boolean = true) {
    if (!raster) ReaderSettingSection("文字与排版") {
        ReaderAdjustableSlider("字号", "阅读字号", settings.fontSize, 12f..36f, 1f,
            { onSettings(settings.copy(fontSize = it)) }, { it.roundToInt().toString() })
        ReaderSettingAction("字体", onFonts, Modifier.testTag("reader_more_fonts"), settings.fontName)
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (ReaderFonts.bundled.take(2).map { it.name to it.label } + listOf("跟随系统" to "系统")).forEach { (name, label) ->
                ReaderSettingChoice(label, settings.fontPath == null && settings.fontName == name,
                    { selectFont(name, null) }, Modifier.weight(1f).testTag("reader_font_$name"))
            }
        }
        ReaderSettingToggle("加粗文字", settings.bold) { onSettings(settings.copy(bold = it)) }
        ReaderAdjustableSlider("行距", "阅读行间距", settings.lineHeight, 1.2f..2.4f, .05f,
            { onSettings(settings.copy(lineHeight = it)) }, { String.format(Locale.getDefault(), "%.2f", it) })
        ReaderAdjustableSlider("段距", "阅读段间距", settings.paragraphSpacing, 0f..2f, .1f,
            { onSettings(settings.copy(paragraphSpacing = it)) }, { String.format(Locale.getDefault(), "%.1f", it) })
        ReaderAdjustableSlider("字距", "阅读字间距", settings.letterSpacing, -.2f..3f, .1f,
            { onSettings(settings.copy(letterSpacing = it)) }, { String.format(Locale.getDefault(), "%.1f", it) })
        Text("中文显示", Modifier.padding(top = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ChineseConversion.ORIGINAL to "原文", ChineseConversion.SIMPLIFIED to "简体", ChineseConversion.TRADITIONAL to "繁体").forEach { (value, label) ->
                ReaderSettingChoice(label, settings.chineseConversion == value, { onSettings(settings.copy(chineseConversion = value)) },
                    Modifier.weight(1f).testTag("reader_conversion_${value.name.lowercase()}"))
            }
        }
    }
    ReaderSettingSection(if (raster && !backgroundImageAvailable) "屏幕亮度" else "纸张与亮度",
        if (raster) "原页内容保持原书排版" else null) {
        if (!raster || backgroundImageAvailable) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Triple(ReaderBackground.PAPER, "纸白", MaterialTheme.colorScheme.background),
                Triple(ReaderBackground.WHITE, "纯白", Color.White),
                Triple(ReaderBackground.GREEN, "护眼", Color(0xFFE5EBD9))).forEach { (value, name, paper) ->
                ReaderSettingChoice(name, !settings.nightMode && settings.background == value,
                    { onSettings(settings.copy(background = value, nightMode = false)) }, Modifier.weight(1f), leading = {
                        Box(Modifier.size(13.dp).clip(appShape(3.dp)).background(paper).border(.5.dp, MaterialTheme.colorScheme.outlineVariant, appShape(3.dp)))
                    })
            }
        }
        if (backgroundImageAvailable) {
            if (settings.backgroundImagePath != null) ReaderSettingAction("背景图片", { onSettings(settings.copy(background = ReaderBackground.IMAGE)) },
                description = "使用已导入的图片", selected = settings.background == ReaderBackground.IMAGE)
            ReaderSettingAction("导入背景图片", onImportBackground)
        }
        if (!raster || backgroundImageAvailable) ReaderSettingToggle("夜间阅读", settings.nightMode) { onSettings(settings.copy(nightMode = it)) }
        ReaderAdjustableSlider("屏幕亮度", "阅读亮度", if (settings.brightness < 0f) .5f else settings.brightness, .01f..1f, .01f,
            { onSettings(settings.copy(brightness = it)) },
            { if (settings.brightness < 0f && it == .5f) "自动" else "${(it * 100).roundToInt()}%" }, trailing = {
                IconButton(onClick = { onSettings(settings.copy(brightness = -1f)) }, Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.BrightnessAuto, "亮度跟随系统", Modifier.size(22.dp))
                }
            })
    }
    if (layoutControls) {
        ReaderSettingSection("翻页方式") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple(ReadingMode.SCROLL, "滚动", Icons.Outlined.UnfoldMore),
                    Triple(ReadingMode.PAGED, "翻页", Icons.Outlined.SwapHoriz),
                    Triple(ReadingMode.VERTICAL_PAGED, "上下", Icons.Outlined.SwapVert)).forEach { (mode, label, icon) ->
                    ReaderSettingChoice(label, settings.readingMode == mode, { onSettings(settings.copy(readingMode = mode)) },
                        Modifier.weight(1f).testTag("reader_mode_${mode.name.lowercase()}"), leading = { Icon(icon, null, Modifier.size(16.dp)) })
                }
            }
            if (settings.readingMode == ReadingMode.PAGED) {
                Text("翻页效果", Modifier.padding(top = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(PageTurnStyle.COVER to "覆盖", PageTurnStyle.SLIDE to "滑动", PageTurnStyle.CURL to "仿真").forEach { (style, label) ->
                        ReaderSettingChoice(label, settings.pageTurnStyle == style, { onSettings(settings.copy(pageTurnStyle = style)) },
                            Modifier.weight(1f).testTag("reader_turn_${style.name.lowercase()}"))
                    }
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
}
