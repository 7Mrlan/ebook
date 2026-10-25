# 阅读背景与正文配色研究

日期：2026-10-23。研究时状态：调研与色样完成，尚未接入 Android；未进行设备视觉、交互或性能验收。

后续进展：2026-10-25 已在 `develop` 接入四套主推配色，详见[实现与验证记录](../../performance/2026-10-25-reader-palettes.md)。本文的色样、项目现状分析与 JSON 保留调研时的原始记录；当前实现以该接入记录与源码为准。

## 建议

保留现有纯白、纸白的行为，另主推 **羊皮、雾绿、雾灰、暖夜四套成对配色**。其中雾绿承担现有“护眼”的重新设计，暖夜是阅读正文独立的夜间方案；不把整个应用换皮肤当成阅读配色。加上保留项，建议首轮正式提供六套阅读外观。

雾蓝、墨夜完成色样但仅列为备选，不为了凑“额外六种”全部加入。若在设备比较中，雾灰与雾蓝只有一套值得保留，就只保留一套；墨夜只有在与暖夜、屏幕亮度控制相比仍有明确价值时再加入。

推荐数量和 HEX 均为这次调研后的设计判断。现有研究与产品源码能支持设计方法、可辨识门槛和候选方向，不能证明一组颜色是所有人的客观最佳选择。

## 四套主推

**羊皮：背景 `#ECE1CB`，正文 `#625135`，名义对比度 5.90:1。**优先保留用户图三的暖纸与棕墨关系。与当前近白的纸白相比，底色更明确地偏米黄，正文也同步转为棕墨。不是把纸白稍微染黄后继续用应用主题的正文色。来源是图三主色近似取样；Firefox 和 Foliate 的 Sepia 是同类成熟产品参照。细笔画或小字号需要更清楚时，可试正文 `#55462F`，7.03:1；不默认以更高数值替换用户喜欢的原貌。

**雾绿：背景 `#D8E2D0`，正文 `#3C4839`，7.21:1。**重做现有护眼，采用含灰的浅绿纸与深灰绿正文，减弱图一鲜亮黄绿的满屏色感。这组具体 HEX 是设计候选，借鉴 Foliate Grass 的成对思路，并非复制它的颜色。建议名称表达颜色，例如“雾绿”，而不是承诺视力保护。

**雾灰：背景 `#DCDCDC`，正文 `#404040`，7.56:1。**为不喜欢黄纸、绿纸的人提供中性色选择。它与近白纸白的区别主要在底色明度，而不是额外色相；仍保留浅底深字。参考 Foliate Gray，将正文由近黑调整为深灰是本次设计取舍。它不是为了补齐一排彩色选项。

**暖夜：背景 `#333333`，正文 `#B4ADA3`，5.68:1。**优先保留图二的中性炭灰底与暖米灰字，避免偏色深底配接近白色正文改变这张图的气质。来源为图二主色近似取样。清晰字色备选为 `#CEC6B9`，7.46:1；适合与原貌并排检查细笔画，仍保留暖灰关系。

“清晰字色”是色样中的对照变量，不等于已经决定在产品里新增一个按钮。是否做成界面选项，应在实际字体和字号下比较后决定。

## 备选与淘汰

**雾蓝：`#DCE3E8 / #36434D`，7.84:1。**提供冷调浅纸外观，参考 Foliate Sky/Nord 的冷调方向，具体配对由本次设计。与雾灰用途重叠，暂不占正式预设。若用户明确更喜欢冷调，它可以替换雾灰，不必两套都加。

**墨夜：`#191B1C / #A8ADAB`，7.60:1。**近黑底配中性浅灰字。背景 sRGB 相对亮度约 0.0107，暖夜约 0.0331；这是颜色的数学差异，不是屏幕实测亮度、功耗或眼疲劳结论。若仅调整手机亮度就足以满足需求，它不一定值得单独保留。

不增加多套相近奶油白、旧纸黄与浅米黄；这些容易和纸白、羊皮重复。高彩度粉、紫、蓝没有本轮目标下的独立必要性，不为了色差加入。浓棕底配金黄色正文虽有 Foliate Sepia dark 先例，但黄色倾向较强，优先级低于用户已经认可的暖灰夜间。

Solarized 与 Everforest 用作方法参照，不因流行就整套移植。Solarized 原版浅色的 `#FDF6E3 / #657B83` 只有约 4.13:1，未达到普通文字 AA 的 4.5:1；Foliate 还调整过 Solarized 字色，不能混为原版。Everforest 的深蓝灰底与暖米字给出了另一种关系，但终端多色语法高亮的设计目标与手机中文长文不同。

## 原图取样与项目现状

三张原始 JPEG 均为 1200 × 2670。取中央正文范围：横向 8%–92%，纵向 40%–90%；统计像素众数作为背景，在与背景平均通道值相差超过 65 的像素中观察高频文字色。图一背景约 `#CEEABA`，常见正文内部候选约 `#30362C`；图二约 `#333333 / #B4ADA3`；图三约 `#ECE1CB / #625135`。这不是从原应用配置导出的精确色值，压缩、抗锯齿和内容混合都会产生相邻颜色。

已核验当前工作区，包含用户或其他任务的未提交修改，以调研时文件内容为准：

- `app/app/src/main/java/com/eyue/reader/ui/ReaderInterfaceSettings.kt`：背景入口目前为纸白、纯白、护眼；夜间由另一个状态控制。
- `app/app/src/main/java/com/eyue/reader/ui/ReaderScreen.kt`：绿色背景固定为 `#E5EBD9`，但正文使用 `MaterialTheme.colorScheme.onBackground`；PAPER 也继续使用应用主题背景。夜间优先使用应用主题色。
- `app/app/src/main/java/com/eyue/reader/ui/AppTheme.kt`：清简日间纸白为 `#F8FAF9 / #17241F`，清简夜间为 `#121C18 / #EEF6F0`；软糖、点阵另有不同底色与字色。因此“纸白”目前并不是所有应用皮肤下都相同的固定色对。
- `app/app/src/main/java/com/eyue/reader/ui/ReaderThemeProfiles.kt`：缩略图的 PAPER 回退色 `#F6F6EF`、DARK 示意色 `#141B15` 并不等于上述所有实际正文背景。
- `app/app/src/main/java/com/eyue/reader/ui/EngineReaderScreen.kt`：传入引擎的 `ReaderStyle.backgroundColor/textColor` 直接来自应用主题；仅增加背景枚举或色块，不足以让新引擎采用成对配色。

后续接入时，应由统一的阅读色对同时提供正文背景与正文色，供旧正文、新引擎和缩略图使用，并明确与夜间状态的关系。保留现有纯白、纸白行为是本轮约束，不能为了统一而顺便重定义它们。页眉页脚、链接、选择、标注需单独检查；不能继续假定同一个透明度的辅助文字在所有底色上都可读。此段是后续接入约束，本轮未修改产品实现。

## 可读性证据如何使用

[W3C 普通文字 AA](https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum.html) 要求至少 4.5:1，[AAA](https://www.w3.org/WAI/WCAG22/Understanding/contrast-enhanced.html) 为 7:1；大号字另有条件。这里统一按普通正文计算，不把 Android 的 sp 直接换成网页的大号文字条件。数值来自不透明 sRGB 前景/背景名义值，不能代表字体抗锯齿后的每个像素。W3C 也提醒细字可能看起来更淡，因此必须看实际字体。

四套主推都达到 AA；雾绿、雾灰达到 7:1。羊皮、暖夜原貌约 5.90、5.68，保留了用户参照图的柔和关系；另外给出达到 7:1 的字色用于比较。没有把更高对比度直接当成更舒服，也没有为了柔和把正文推到最低门槛附近。

[Buchner 与 Baumgartner，2007](https://pubmed.ncbi.nlm.nih.gov/17510822/) 的校对实验支持浅底深字的表现优势，但表现、偏好与长期舒适不同，不能推导出某个黄纸 HEX 最优。[Piepenbrock 等，2014 原文](https://www.psychologie.hhu.de/fileadmin/redaktion/Oeffentliche_Medien/Fakultaeten/Mathematisch-Naturwissenschaftliche_Fakultaet/Psychologie/AAP/Publikationen/in_press/Piepenbrock-in_press-Smaller_pupil_size_and_better.pdf) 使用德语校对、LCD 与 Helvetica，不能直接当作手机中文长文或所有夜间场景的结论。这支持保留日间浅底基础，也支持将夜色作为另一个环境/偏好选择进行验证。

[2025 浅绿阅读研究](https://pmc.ncbi.nlm.nih.gov/articles/PMC12331638/) 比较了 40 名年轻大学生在笔记本上的浅绿与白底任务。正文结果中，中文反应时间、准确率没有显著差异，主观任务难度较低；未给出等实测亮度的色相隔离。它不能用来证明“绿色提高中文阅读速度”或长期保护视力。本次保留雾绿的理由是明确的颜色偏好与产品角色。

没有把暖色外观包装成改善睡眠的功能。[Duraccio 等，2021](https://www.sciencedirect.com/science/article/pii/S2352721821000607) 的 Night Shift 研究也不是纸色阅读配色试验，不能据此宣称某个暖纸色促进睡眠。

## 一手产品与设计来源

- [Firefox Reader Sepia 源码](https://github.com/mozilla-firefox/firefox/blob/main/toolkit/themes/shared/aboutReader.css#L74-L80)：暖纸配棕墨的独立实现参照。
- [Foliate 主题源码](https://github.com/johnfactotum/foliate/blob/gtk4/src/themes.js)：核验 Sepia、Grass、Gray、Gruvbox、Nord 等实际前景/背景值。具体配对与重新计算结果保存在 JSON 中。
- [Solarized 作者原文](https://ethanschoonover.com/solarized/)：明度关系与成对设计思路；作者的舒适度描述属于设计主张，不作为人体试验结果。
- [Everforest 官方调色板](https://github.com/sainnhe/everforest/blob/master/palette.md)：medium dark 的 `#2D353B / #D3C6AA` 作为冷底暖字参照。
- [Readium User Settings and Themes](https://readium.org/css/docs/CSS12-user_prefs.html#themes)：背景与文本变量共同使用，链接与选择等颜色需要配套处理。

## 工件与验证

- `palettes.json`：保留项、现状、四套主推、两套备选、图片取样、来源配对与原创中文示例。
- `measurements.json`：重新计算的 sRGB 相对亮度与对比度，包括 AA/AAA 门槛结果。
- `preview.png`：同一段落与应用内置 `reader_wenkai.ttf` 的六组固定色样。是排版色样，不是 Android 截图。
- `build_review.py`：可重算色值并生成固定对照图。需 Pillow。

复现命令：

```bash
python3 docs/research/2026-10-23-reader-palettes/build_review.py
```

本轮实际使用桌面工具提供的 Python/Pillow 执行计算和图片生成，并检查生成图。交互预览另使用本机系统楷体/宋体，不能把它的字体渲染当成 Android 内置字体表现。未改产品代码，未运行 Gradle 或启动模拟器/实机。色值确认后的手机亮度、不同内置字体、最小字号和标注叠加验收仍待进行。
