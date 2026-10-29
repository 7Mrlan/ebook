package com.eyue.reader.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Appearance only: applying a theme never changes navigation, speech, chapter rules or global theme mode. */
data class ReaderAppearance(
    val fontSize: Float = ReaderTypographyDefaults.FONT_SIZE,
    val lineHeight: Float = ReaderTypographyDefaults.LINE_HEIGHT,
    val paragraphSpacing: Float = ReaderTypographyDefaults.PARAGRAPH_SPACING,
    val letterSpacing: Float = ReaderTypographyDefaults.LETTER_SPACING,
    val fontName: String = ReaderTypographyDefaults.FONT_NAME,
    val fontPath: String? = null,
    val bold: Boolean = false,
    val background: ReaderBackground = ReaderBackground.PAPER,
    val backgroundImagePath: String? = null,
    val brightness: Float = -1f,
    val showTime: Boolean = true,
    val showBattery: Boolean = true,
    val showChapter: Boolean = true,
    val marginLeft: Float = ReaderTypographyDefaults.HORIZONTAL_MARGIN,
    val marginRight: Float = ReaderTypographyDefaults.HORIZONTAL_MARGIN,
    val marginTop: Float = 18f,
    val marginBottom: Float = 18f,
    val blackText: Boolean = false
) {
    fun mapPaths(path: (String?) -> String?): ReaderAppearance = copy(fontPath = path(fontPath),
        backgroundImagePath = path(backgroundImagePath))

    internal fun toJson(): JSONObject = JSONObject()
        .put("fontSize", fontSize.toDouble()).put("lineHeight", lineHeight.toDouble())
        .put("paragraphSpacing", paragraphSpacing.toDouble()).put("letterSpacing", letterSpacing.toDouble())
        .put("fontName", fontName).put("fontPath", fontPath).put("bold", bold)
        .put("background", background.name).put("backgroundImagePath", backgroundImagePath)
        .put("blackText", blackText)
        .put("brightness", brightness.toDouble()).put("showTime", showTime)
        .put("showBattery", showBattery).put("showChapter", showChapter)
        .put("marginLeft", marginLeft.toDouble()).put("marginRight", marginRight.toDouble())
        .put("marginTop", marginTop.toDouble()).put("marginBottom", marginBottom.toDouble())

    companion object {
        internal fun fromJson(json: JSONObject, defaults: ReaderAppearance = legacyReaderTypography().appearanceSnapshot()): ReaderAppearance {
            fun number(key: String, fallback: Float, range: ClosedFloatingPointRange<Float>): Float =
                json.optDouble(key, fallback.toDouble()).toFloat().let { if (it.isFinite()) it.coerceIn(range) else fallback }
            fun path(key: String): String? = if (json.isNull(key)) null else json.optString(key).takeIf { it.isNotBlank() }
            return ReaderAppearance(
                fontSize = number("fontSize", defaults.fontSize, 12f..36f),
                lineHeight = number("lineHeight", defaults.lineHeight, 1.2f..2.4f),
                paragraphSpacing = number("paragraphSpacing", defaults.paragraphSpacing, 0f..2f),
                letterSpacing = number("letterSpacing", defaults.letterSpacing, -.2f..3f),
                fontName = json.optString("fontName", defaults.fontName), fontPath = path("fontPath"),
                bold = json.optBoolean("bold", defaults.bold),
                background = runCatching { ReaderBackground.valueOf(json.optString("background")) }.getOrDefault(defaults.background),
                backgroundImagePath = path("backgroundImagePath"),
                blackText = json.optBoolean("blackText", false),
                brightness = number("brightness", defaults.brightness, -1f..1f),
                showTime = json.optBoolean("showTime", defaults.showTime),
                showBattery = json.optBoolean("showBattery", defaults.showBattery),
                showChapter = json.optBoolean("showChapter", defaults.showChapter),
                marginLeft = number("marginLeft", defaults.marginLeft, 0f..64f),
                marginRight = number("marginRight", defaults.marginRight, 0f..64f),
                marginTop = number("marginTop", defaults.marginTop, 0f..64f),
                marginBottom = number("marginBottom", defaults.marginBottom, 0f..64f)).withAvailableReaderFont()
        }
    }
}

data class ReaderThemeProfile(val id: String = UUID.randomUUID().toString(), val name: String, val appearance: ReaderAppearance) {
    fun mapPaths(path: (String?) -> String?): ReaderThemeProfile = copy(appearance = appearance.mapPaths(path))
    internal fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("appearance", appearance.toJson())
}

internal fun readReaderThemeProfiles(array: JSONArray?, defaults: ReaderAppearance = legacyReaderTypography().appearanceSnapshot()): List<ReaderThemeProfile> =
    (0 until (array?.length() ?: 0)).mapNotNull { index ->
        val json = array?.optJSONObject(index) ?: return@mapNotNull null
        val id = json.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val name = json.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val appearance = json.optJSONObject("appearance") ?: return@mapNotNull null
        ReaderThemeProfile(id, name, ReaderAppearance.fromJson(appearance, defaults))
    }.distinctBy { it.id }

fun ReaderSettings.appearanceSnapshot(): ReaderAppearance = ReaderAppearance(fontSize, lineHeight, paragraphSpacing,
    letterSpacing, fontName, fontPath, bold, background, backgroundImagePath, brightness, showTime, showBattery, showChapter,
    marginLeft, marginRight, marginTop, marginBottom, blackText)

fun ReaderSettings.applyAppearanceProfile(profile: ReaderThemeProfile): ReaderSettings = with(profile.appearance) {
    this@applyAppearanceProfile.copy(fontSize = fontSize, lineHeight = lineHeight, paragraphSpacing = paragraphSpacing,
        letterSpacing = letterSpacing, fontName = fontName, fontPath = fontPath, bold = bold, background = background,
        backgroundImagePath = backgroundImagePath, brightness = brightness, showTime = showTime,
        blackText = blackText,
        showBattery = showBattery, showChapter = showChapter, activeAppearanceProfileId = profile.id,
        marginLeft = marginLeft, marginRight = marginRight, marginTop = marginTop, marginBottom = marginBottom)
}

private val numberedProfileName = Regex("配置[0-9]+")

/** New means a factory appearance, not a duplicate. Preserve the outgoing profile and all
 * non-appearance settings; source/default migration still uses saveAppearanceProfile. */
fun ReaderSettings.createDefaultAppearanceProfile(): ReaderSettings {
    val saved = autosaveAppearanceProfile()
    val number = saved.appearanceProfiles.count { numberedProfileName.matches(it.name) } + 1
    val profile = ReaderThemeProfile(name = "配置$number", appearance = ReaderAppearance())
    return saved.copy(appearanceProfiles = saved.appearanceProfiles + profile).applyAppearanceProfile(profile)
}

/** Display numbers follow list order; IDs remain the ownership keys for selection,
 * pending font loads and stored appearance. Custom names from backups remain untouched. */
private fun List<ReaderThemeProfile>.withContiguousNumbers(): List<ReaderThemeProfile> {
    var number = 0
    return map { profile ->
        if (numberedProfileName.matches(profile.name)) profile.copy(name = "配置${++number}") else profile
    }
}

fun ReaderSettings.saveAppearanceProfile(profileId: String? = null): ReaderSettings {
    val profiles = appearanceProfiles.withContiguousNumbers()
    if (profileId != null) {
        if (profiles.none { it.id == profileId }) return this
        return copy(appearanceProfiles = profiles.map { profile ->
            if (profile.id == profileId) profile.copy(appearance = appearanceSnapshot()) else profile
        }, activeAppearanceProfileId = profileId)
    }
    val number = profiles.count { numberedProfileName.matches(it.name) } + 1
    val profile = ReaderThemeProfile(name = "配置$number", appearance = appearanceSnapshot())
    return copy(appearanceProfiles = profiles + profile, activeAppearanceProfileId = profile.id)
}

/** Version 1 belongs to the two generated 1.9.10 defaults. The user's replacement
 * promotes its second profile once, retaining its measurements and ID. Version 2
 * prevents removed profiles or later font/spacing edits from being restored on autosave. */
internal fun ReaderSettings.withCurrentAppearancePresets(): ReaderSettings {
    if (appearancePresetsVersion != 1) {
        val numbered = appearanceProfiles.withContiguousNumbers()
        return if (numbered == appearanceProfiles) this else copy(appearanceProfiles = numbered)
    }
    // Version 1 sometimes reused an existing UUID when its appearance exactly
    // matched a factory preset. Names alone also belong to private imported profiles.
    fun ReaderAppearance.isOldPreset(tracking: Float): Boolean {
        val expected = ReaderAppearance(fontName = "霞鹜臻楷", fontSize = 21f,
            letterSpacing = tracking, lineHeight = 2f, paragraphSpacing = .85f,
            marginLeft = 30f, marginRight = 30f, marginTop = 18f, marginBottom = 18f)
        return this == expected || this == expected.copy(marginLeft = 0f, marginRight = 0f, marginTop = 0f, marginBottom = 0f)
    }
    val oldWide = appearanceProfiles.firstOrNull { it.id == "builtin-wide-v1" }
        ?: appearanceProfiles.firstOrNull { it.name == "配置2" && it.appearance.isOldPreset(2.2f) }
    val oldNatural = appearanceProfiles.firstOrNull { it.id == "builtin-natural-v1" }
        ?: appearanceProfiles.firstOrNull { it.name == "配置1" && it.appearance.isOldPreset(0f) }
    val appearance = (oldWide?.appearance ?: ReaderAppearance().let {
        if (marginLeft == 0f && marginRight == 0f && marginTop == 0f && marginBottom == 0f)
            it.copy(marginLeft = 0f, marginRight = 0f, marginTop = 0f, marginBottom = 0f) else it
    }).copy(fontName = ReaderTypographyDefaults.FONT_NAME, fontPath = null)
    val promoted = oldWide?.copy(appearance = appearance)
        ?: ReaderThemeProfile(name = "配置1", appearance = appearance)
    val profiles = appearanceProfiles.filterNot { it.id == oldNatural?.id && it.id != promoted.id }
        .map { if (it.id == promoted.id) promoted else it }.toMutableList()
    if (profiles.none { it.id == promoted.id }) profiles.add(0, promoted)
    return copy(appearanceProfiles = profiles.withContiguousNumbers(), appearancePresetsVersion = 2)
        .applyAppearanceProfile(promoted)
}

fun ReaderSettings.ensureActiveAppearanceProfile(): ReaderSettings {
    val migrated = withCurrentAppearancePresets()
    val initialized = if (migrated.appearancePresetsVersion < 2) migrated.copy(appearancePresetsVersion = 2) else migrated
    if (initialized.appearanceProfiles.isEmpty()) return initialized.saveAppearanceProfile()
    if (initialized.appearanceProfiles.any { it.id == initialized.activeAppearanceProfileId }) return initialized
    // A missing active ID must not overwrite the first saved profile with unrelated live values.
    return initialized.saveAppearanceProfile()
}

fun ReaderSettings.autosaveAppearanceProfile(): ReaderSettings {
    val selected = ensureActiveAppearanceProfile()
    return selected.saveAppearanceProfile(selected.activeAppearanceProfileId)
}

fun ReaderSettings.removeAppearanceProfile(profileId: String): ReaderSettings {
    val current = withCurrentAppearancePresets()
    val remaining = current.appearanceProfiles.filterNot { it.id == profileId }.withContiguousNumbers()
    val result = current.copy(appearanceProfiles = remaining,
        activeAppearanceProfileId = current.activeAppearanceProfileId.takeUnless { it == profileId })
    return if (current.activeAppearanceProfileId == profileId && remaining.isNotEmpty()) result.applyAppearanceProfile(remaining.first())
        else result.ensureActiveAppearanceProfile()
}
