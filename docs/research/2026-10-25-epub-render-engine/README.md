# EPUB 渲染引擎替代调研：把 Readium 换掉

日期：2026-10-25。状态：**纯调研，未改任何代码、未跑构建、未做设备实测。**

证据分级（全文按此标注，避免把文档说法当实测结论）：

- **【源码】** 本次实际读过本仓库代码，给出文件与行号。
- **【官方】** Readium / foliate-js / crengine / MuPDF 官方文档、README、release note。
- **【社区】** 第三方分析页、issue、讨论；只作参考，不作承诺。
- **【未验证】** 从截图与代码推断，必须在设备或 PoC 上确认。

---

## 0. 结论先行

1. **图二和图三的差异，有一大半不能归给 Readium 的解析能力。** 我们自己在 `PublicationDisplayBridge` 与 `ReaderStyle.preferences()` 里硬编码了"全覆盖颜色 / 强制字体 / 元素背景置透明"，而且 UI 上的"使用原书 CSS"开关在 EPUB 路径**没有接线**。这些注入与引擎无关——换成 foliate-js 或 crengine，同一套注入照样会把细节盖掉。**所以第一步不是选型，是归零对照。**
2. **如果目标真是"每个细节都在"，只有真 CSS 引擎能达成。** 候选里同时满足「MIT 许可 + 保留出版方 CSS + 仍在维护 + 可进 WebView」的只有 **foliate-js**。它也是 Readest 与 Foliate 两个成熟阅读器的渲染内核。**§10 有实测**：自建样章的六项排版细节在 foliate-js 下原样保留，同一本书加回我们的注入后当场丢掉三项。
3. **如果目标是"可控、省电、和 TXT 一致"，把项目里已有的原生排版推广到 EPUB 更划算**——同一份 `ReaderSession` 抽象下，TXT 走原生 Compose，EPUB 却走 Web 引擎，这件事本身就是现在排版不一致的根因之一。Readium 可以降级为**只做解析**（`readium-streamer`，BSD-3），渲染层整体替换。
4. **排除项要现在就排掉**：MuPDF（CSS 支持基本为零、不做重排，AGPL/商业双轨）、epub.js（维护停滞）、Legado（源码因法律事件下架，只可借鉴思路不可抄代码）、crengine（GPLv2 传染 + JNI 成本，保真很高但不适合当前阶段）。

---

## 1. 现状：EPUB 的一条渲染链路

**【源码】** 依赖固定为 Readium 3.4.0（`app/gradle/libs.versions.toml:10`），EPUB 用的是**新版 Web navigator**，不是老的 `EpubNavigatorFragment`：

| 层 | 现在的实现 | 位置 |
| --- | --- | --- |
| 解析 / 打开 | `DefaultPublicationParser` + `PublicationOpener` | `ReadiumEngine.kt:84-85` |
| 容器包装 | 显示桥 → 图片桥 → 字体子集服务 | `ReadiumEngine.kt:96-115` |
| 排版渲染 | `ReflowableWebRenditionFactory`（WebView + 注入的 Readium CSS） | `ReadiumEngine.kt:203-208` |
| 用户偏好 | `ReflowableWebPreferences(...)` | `ReadiumEngine.kt:619-626` |
| 页面级注入 | `eread/reader-display.js` 写 `<style>` | `assets/eread/reader-display.js:90-95` |
| 边距 | Compose `Modifier.padding` 包住 WebView | `ReadiumEngine.kt:412-416` |

**【官方】** Readium 自己的文档对这个 navigator 的原话是：*"These new navigators are still experimental and have not been battle tested. You may face bugs that didn't exist in the legacy EPUB navigator."*（`docs/guides/navigator/web-navigators.md`）。也就是说，我们把一个**实验性渲染器**放在了产品最核心的阅读路径上。

同一个文档还有一张"偏好可用性"表：`paragraphIndent`、`letterSpacing`、`wordSpacing`、`hyphens` 在 **CJK 下不可用**。对一本中文网文来说，段落缩进和字距恰好是"看起来对不对"的第一要素。

---

## 2. "细节丢失"的六个可定位原因

按可修性排序，前三条是**我们自己**的问题，与选哪家引擎无关。

### R1　所有元素背景被强制透明【源码】

`PublicationDisplayBridge.kt:91`：

```kotlin
'body,body :not(img):not(svg):not(image){color:...!important;background-color:transparent!important;}'
```

出版方用 CSS 背景做的色块、底纹、纸片阴影、高亮块、分隔装饰，**全部被置空**。图三那种"精心排的版"，一旦靠背景/底色实现，就会退化成一张白纸。

### R2　字体、字距、段距、字重被无条件覆盖【源码】

`ReadiumEngine.kt:619-626` 把 `fontFamily`、`letterSpacing`、`paragraphSpacing`、`fontWeight` 无条件传给偏好层，且 `overridePublisherColors = true` 写死。Readium 3 的迁移表里明确写了 `FONT_OVERRIDE_REF → N/A (handled automatically)`——**字体覆盖现在是引擎自动处理的**，只要用户选了字族，出版方字体就让位。图二里标题丢掉衬线字体，与这条一致【未验证：需用未覆盖字体的对照实验确认】。

### R3　"使用原书 CSS"开关在 EPUB 路径没有接线【源码】

- UI 开关：`ReaderPanels.kt:117`（"使用原书 CSS"）
- 映射到样式：`EngineReaderScreen.kt:65` → `overridePublisherStyle = !settings.useSourceCss`
- 但 EPUB 的偏好构造 `ReadiumEngine.kt:619-626` **完全不读这个字段**，`overridePublisherColors` 恒为 `true`。

结果：这个开关只对 TXT 原生路径（`NativeTextReaderSession.kt:117`）有效，对 EPUB 是个**假的开关**。这解释了"为什么我怎么调都还是一个样"。

### R4　实验性 navigator + CJK 偏好缺失【官方】

见 §1。CJK 分支下 `paragraphIndent` 不生效，意味着"中文首行缩进两字"这类细节由 Readium CSS 的默认值决定（`--RS__paraIndent` 中文默认 2em），而不是出版方 CSS 决定。

### R5　给 `<img>` 注入内在像素宽高【源码】

`PublicationImages.kt:30-39`：出版方没写 `width`/`height` 的图片，会被补上**图片的原始像素尺寸**：

```kotlin
append(" width=\"${bounds.width}\" height=\"${bounds.height}\" data-eread-intrinsic=\"true\"")
```

这对只约束单轴的出版方样式（`img{max-height:100%}`、`height:60%` 之类）是致命的：多出来的一根轴按像素写死，图片就被拉扁/裁切。**图一那张被压成一窄条的"小丑"图，形态与这条注入完全吻合**【未验证：需拿原书 XHTML + CSS 对照】。

### R6　末行被裁【未验证】

图二底部最后一行只露出半个字。可能是列高与可视区不一致（Readium 分栏高度 vs Compose padding 后的 WebView 视口），也可能只是截图裁切。**必须在设备上用同一本书复现后再判断**，现在不写结论。

> 记一条方法约定：以上 R1/R2/R3/R5 是**读源码得到的**，不是实测；R4 是官方文档写的；R6 是推测。按 `AGENTS.md` 的要求，没测量就不下结论。

---

## 3. 换引擎之前，先拆开三个概念

1. **解析 ≠ 渲染。** Readium 的 streamer（OPF/NCX/nav 解析、位置索引、容器抽象）是 BSD-3、稳定、我们已经深度适配（`ArchivePositionIndex`、字体子集、简繁转换、批注定位都挂在它的 Locator 上）。**"完全替换"可以只替换渲染层，把解析留下。** 全栈替换会让批注、阅读位置、云备份、TTS 边界全部重做一遍——那是重写产品，不是换引擎。
2. **保真 ≠ 好读。** "每个细节都在"和"字号/行距/主题由用户说了算"在架构上是互斥的两个开关。现在的代码默认站队"用户说了算"（全覆盖），却在 UI 上给了"原书 CSS"的承诺。**先决定默认站哪边，再选引擎。**
3. **一个 App 里两套排版 = 永远的错位。** TXT 走原生 Compose、EPUB 走 WebView，同一本书换个格式就换一张脸。图二/图三如果是同一本书的两种打开方式，那么"哪个是对的"这个问题本身就不该存在。

---

## 4. 候选清单

### C0　Readium（对照组，含"回退老 navigator"这一变体）

- **定位**：现状。BSD-3，官方维护，3.4.0 于 2026-09 发布。【官方】
- **保真上限**：取决于注入策略。Readium CSS 的设计目标是 *"not overriding authors' styles unless strictly necessary"*，它本身**不反对**保真；是我们用 `!important` 把它的退让空间填满了。【官方 readium.org/css】
- **变体 C0b**：回退到老 `EpubNavigatorFragment`（`readium-navigator`）。老 navigator 更成熟，且社区有成熟的 CSS 注入口（`readiumCssRsProperties`，见 discussion #612），但没有 Compose 化、API 是 Fragment 形态。【社区】
- **成本**：最低。**必须在做任何选型前把这条路走到黑**（见 §7 的归零实验）。

### C1　foliate-js + Android WebView

- **定位**：MIT，零依赖的原生 ES module 电子书渲染库，只做"渲染那一半"，UI 由你写。支持 EPUB/MOBI/KF8/FB2/CBZ（PDF 实验性）。作者明确说 API 不稳定、无 release，建议以 submodule 引入。【官方 README】
- **保真度**：**最高的一档**。它把出版方的 XHTML 原样放进 iframe，资源重写成 blob URL，**出版方 CSS 原封不动**；分页用 CSS multi-column（`column-width/column-gap/column-fill`）在一个 iframe 内实现，`paginator.js` 里显式重置 `position/margin/max-height/min-height` 这些"可能出问题的属性"，并写了 `-webkit-line-box-contain: block glyphs replaced` 这种针对 WebKit 字形裁切的补丁。**这正是一个"细节都在、且分页不裁字"的实现思路。**【源码：paginator.js 309-330】
- **落地证据**：Foliate（GTK 阅读器）多个稳定版在用；Readest 用它维护中的 fork 做六平台阅读器，25k star、AGPL。【社区】
- **成本**：中高。要自己实现：容器服务（`WebViewAssetLoader` 或自定义 scheme 代替 Readium 的 Container）、位置体系（CFI 或自建 Locator）、回调桥、字体子集、简繁转换、批注层（它有 `overlayer.js` 可直接用）。
- **风险**：① Android WebView 与 WebKitGTK 行为不同，`blob:` + iframe 沙箱 + CSP 在 WebView 上必须 PoC 验证【未验证】；② 上游 API 会变，升级需 diff；③ 无中文社区，文档英文且偏薄。
- **许可**：MIT，商用/闭源均可，只要保留版权声明。与我们现有 BSD-3 体系兼容。

### C2　原生 Compose 排版推广到 EPUB（自研）

- **定位**：**项目里已经有一半了**。`NativeTextReaderSession` + `ReaderScreen` + `ReaderSourceStyles/SourceStyleParser`（342 行，支持 tag/class/id/后代选择器、内联声明，覆盖 `font-size/font-weight/font-style/text-align/text-indent/margin-left/padding-left/line-height/letter-spacing`）。它的注释写得很诚实：*"It does not fetch resources or implement a browser layout engine."*【源码】
- **优点**：极致可控（逐行测量、无 WebView 冷启动、无 Chromium 内存峰值）、与 TXT 完全一致、可做逐字级批注/TTS 高亮、省电。
- **缺点**：**CSS 子集的天花板就是保真的天花板**。浮动、绝对定位、`background`、`border`、任意 `@font-face`、SVG、ruby、竖排、复杂表格，全都要一条条补。补到能覆盖"精排版网文 EPUB"是可行的；补到覆盖"任意 EPUB"是不现实的。
- **成本**：中（推广现有引擎）+ 长期（CSS 覆盖度持续投入）。
- **适合**：书库以网文/轻排版为主，追求一致性和性能。

### C3　crengine（KOReader / CoolReader 引擎）

- **定位**：C++ 的 DOM/XML/CSS 排版引擎，专为电子纸阅读器打磨二十年，KOReader 的内核。**GPLv2**（`README.TXT` 原文：*"All source codes (except thirdparty directory) are provided under the terms of GNU GPL license, version 2"*）。【官方】
- **保真**：KOReader 自带对比表里，CREngine 是唯一标 `CSS Styling: Full` + `Text Reflow: Full` 的引擎。【社区/官方文档】
- **优点**：分页按行精确、连字/断词/字距/首行缩进都是原生实现、中文支持经过大量墨水屏用户验证、内存占用极低、可把解析结果缓存成 `.cr3` 加速二次打开。
- **缺点**：**GPLv2 是传染性的**。本项目虽然私有自用，但走 GitHub Releases 分发 APK 就构成分发，届时需按 GPLv2 提供完整对应源码（且与现有闭源边界冲突）。JNI 桥 + 自己实现 Android View 渲染（它输出的是位图/绘制指令，不是 View 树），批注/选区要重做。
- **成本**：高。**许可证是硬门槛，不是成本问题。**

### C4　MuPDF

- **定位**：C，PDF 为主，附带 EPUB/FB2/CBZ/XPS。**AGPL-3.0 或商业授权**（商业 $299/月起）。【官方】
- **致命点**：KOReader 的引擎对比表里，MuPDF 的 `CSS Styling` 是 **None**、`Text Reflow` 是 **✗**——它是"把 EPUB 排成固定版面再缩放"，不是流式重排。【社区/官方文档】对手机阅读器等于不可用。
- **结论**：**排除**。顺带说明：它适合做 PDF，不适合做 EPUB。

### C5　epub.js

- **定位**：BSD-2，曾经的行业默认。npm 停在 0.3.93，最后的 tag 是 2020 年的 v0.3.88，最近一次 push 2026-03，社区判断"活动正在放缓"。【社区】
- **问题**：分页精度与性能都不如 foliate-js（foliate-js 作者本人的定位就是"接近 epub.js 的功能对等，但没有连续滚动"）；`blob:` + iframe 的安全模型同样依赖 CSP。
- **结论**：**不作为主选**。如果只是要一个成熟 API 做过渡可以看，但换过去等于从 Readium 的问题跳到 epub.js 的问题。

### C6　Vivliostyle / Paged.js（CSS Paged Media 派）

- **定位**：把 CSS 分页规范（`@page`、分页符、页眉页脚）在浏览器里实现，排版质量接近印刷。Vivliostyle 是 AGPL，Paged.js 是 MIT。【社区】
- **适用**：需要"页码/页眉/跨页段落/书籍级纸张"的场景。
- **结论**：**当前不需要**。手机阅读器是"视口分栏"，不是"纸张分页"；引入它们是增加复杂度而不是保真。

### C7　Legado / 阅读 3.0（做法参考，不可抄）

- **现状**：`gedoor/legado` 已在 2026-05 发布侵权公告并清空内容，仍在维护的是 `LegadoTeam/legado`（1.7k star，GPLv3）。【社区】
- **值得借鉴的**：它的 epub 排版是"自研 WebView + 自己的 CSS 注入 + 自己的分页"，证明**中文网文阅读器的排版必须自己做一层**，而不是把出版方 CSS 交给通用阅读系统。
- **不可做**：抄代码。GPLv3 + 上游法律风险，双重不可行。

---

## 5. 对比矩阵

| 候选 | 许可证 | 保真（出版方 CSS） | 中文/竖排 | 分页精度 | 集成成本 | 维护活跃 | 与现有 `ReaderSession` 契合 | 结论 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| C0 Readium 3.4 web navigator（现状） | BSD-3 | 中（受注入限制） | 中（CJK 偏好缺失） | 中 | 已有 | 高 | 已适配 | 对照组 |
| C0b Readium 老 navigator | BSD-3 | 中 | 中 | 中 | 低 | 高 | 需重写 UI 层 | 低成本变体 |
| C1 foliate-js | MIT | **高** | 高（原样渲染） | **高**（CSS columns + WebKit 补丁） | 中高 | 中（无 release，API 会变） | 高（纯渲染层，接口清晰） | **主选（保真优先）** |
| C2 原生 Compose 推广 | 自有 | 中（CSS 子集） | **高**（自己定） | **高**（逐行测量） | 中 + 长期 | 自有 | **最高**（同一抽象） | **主选（一致/性能优先）** |
| C3 crengine | GPLv2 | 高 | 高 | 高 | 高 | 中 | 中 | 许可门槛排除 |
| C4 MuPDF | AGPL/商业 | 无 | — | 无重排 | 高 | 高 | 低 | **排除** |
| C5 epub.js | BSD-2 | 中高 | 中 | 中 | 中 | **低** | 中 | 备选 |
| C6 Vivliostyle | AGPL/MIT | 高（印刷级） | 中 | 高（纸张语义） | 高 | 中 | 低 | 不适用 |

---

## 6. 三条可执行路线

**路线 Ⅰ：只换渲染策略（不换引擎）**
把 R1/R2/R3/R5 四条修掉：注入 CSS 只在用户主动选主题时生效、`background-color:transparent` 收窄到正文块、`overridePublisherStyle` 真正接到偏好层、图片只在双轴都无约束时才补宽度。工作量按天算，不是按周算。
→ 如果归零实验证明"Readium 默认偏好下已接近图三"，**这条路就是答案**，不要去换引擎。

**路线 Ⅱ：保留解析，替换渲染为 foliate-js**
Readium 只留 `readium-streamer`（OPF/位置索引/容器）或干脆用 foliate-js 自带 `epub.js` 解析；`ReflowableWebRendition*` 整体删除，WebView 里跑 `foliate-view`。
→ 保真最高，架构最干净；代价是重写桥接、位置体系、批注层。

**路线 Ⅲ：保留解析，替换渲染为原生 Compose**
把 `ReaderScreen` 的排版从"纯文本流"升级到"块级 HTML + CSS 子集"，EPUB 章节走同一条路径。
→ 与 TXT 完全统一、性能最好；代价是 CSS 覆盖度长期投入，复杂 EPUB 保真有限。

**推荐组合**：先做 §7 的归零实验 → 若 R1-R5 修完已达标，走 Ⅰ 并收工；若不达标，按"书库 CSS 复杂度"分流——网文为主走 Ⅲ，精排版为主走 Ⅱ。**不建议同时推进 Ⅱ 和 Ⅲ。**

---

## 7. 不动代码的验证方案（建议下一步就做这个）

目的：判断"图二的丑"是引擎上限，还是我们的注入。**全程不改代码，只做对照。**

1. **归零对照（必做）**：用同一个 EPUB、同一章，构造一次"零注入"渲染——不注入 `reader-display.js` 的样式、不传 `fontFamily/letterSpacing/paragraphSpacing/fontWeight`、`overridePublisherColors = false`、图片不注入宽高。截图与图三并排。
   - 若已接近图三 → 结论是"注入造成的"，走路线 Ⅰ。
   - 若仍明显劣化 → 结论是"引擎造成的"，进入第 2 步。
2. **单因素归零（建议）**：每次只恢复一个注入（颜色 / 字体 / 图片宽高），记录哪一条造成哪一处劣化。这张因果表是后面任何选型的依据。
3. **引擎 A/B（若第 1 步判定为引擎问题）**：同一本书，用 foliate-js 的官方 demo 在桌面浏览器里打开（不需要改 App），对比：标题层级、正文缩进、图片比例、分页末行是否完整、图注/脚注位置。**浏览器里就够判断保真度**，不必先集成。
4. **判定标准（写死，避免事后扯皮）**：
   - 必须项：图三中出现的每一项细节（标题字号层级、衬线字体、两字缩进、图片比例与位置、页脚页码）逐项打勾。
   - 必须项：翻页后末行不被裁切；同一章节正反向翻页页数一致。
   - 加分项：首屏时间、翻页帧时间、Chrome 内存峰值（这三项按 `docs/performance/README.md` 的规矩记录，不在本次调研下结论）。

---

## 8. 风险与回滚

- **批注/阅读位置的兼容**：现有 `ReaderAnchor.Publication` 存的是 Readium Locator JSON。换解析器意味着锚点体系要迁移；`ReaderSession` 抽象已经是好的隔离层，但**迁移必须有"无法精确迁移则保留原记录并提示"的路径**（这个规则项目里已经存在，别丢）。
- **字体子集服务**：`PublicationFonts` 是围绕 Readium 的 `Container` 写的。换 foliate-js 需要重做成 WebView 资源服务；换原生则大部分可复用。
- **简繁转换**：现在是 JS 里改 DOM 文本（`reader-display.js:34-61`），依赖"DOM 偏移与 Locator 偏移一致"这个前提。换引擎要重新论证这个前提。
- **回滚**：`ReaderSession` 是单一接口，引擎是它的实现。只要新实现挂在同一接口后面、旧实现保留一个版本，回滚就是换一行构造。**不要在这个过程里改动 `models`/数据库结构。**

---

## 9. 需要你确认的三件事

1. **图三是什么产出的？** 是我们自己的 TXT/书源原生排版（"使用原书 CSS"打开），还是别的阅读器（微信读书/静读天下）？这直接决定推荐是 Ⅰ/Ⅱ 还是 Ⅲ。
2. **"完全替换"的粒度**：只换渲染层（解析继续用 Readium，批注/位置不动），还是连解析一起换（等于重做阅读核心）？
3. **默认站队**：打开一本书，默认是"原书长什么样就什么样"，还是"按我的字号主题来"？现在代码是后者，但产品话术是前者。

---

## 10. 实测：foliate-js 到底扛不扛得住"每个细节都在"

这一节是**实测**，不是文档推断。方法：不改 foliate-js 官方 demo 一行代码，用 Chrome DevTools Protocol 在 `reader.html` 上注入文件打开样章，跑两轮截图。

- 样本：`design/engine-poc-foliate/sample.epub`（自建样章，六项检查点写在 `style.css` 注释里：衬线标题 / 棕色副题 / 米色装饰框 / 图片比例与投影 / 两字首行缩进 / 尾注虚线）。
- 第一轮：原样渲染。**六项全部保留**——标题衬线体与字距、副题棕色、装饰框的米色底+边框+圆角、图片比例与投影、图注小字、两字缩进、尾注虚线。分页 3 页，页码与进度正常。
- 第二轮：同一本书、同一个引擎，只通过 `renderer.setStyles()` 把 §2 里 R1/R2 那几条 `!important` 加回去。**当场走样三项**：正文字体从衬线变无衬线；装饰框的米色底消失（只剩边框）；副题棕色被覆盖成正文色。首行缩进、图片、尾注边框仍在——因为那几条 CSS 没碰它们。
- 证据：`design/engine-poc-foliate/evidence-1-publisher-css.png`、`evidence-2-app-injected.png`（`design/` 被 `.gitignore` 忽略，不进仓库）。

**这一轮实测回答了两个问题**：

1. "保真天花板卡在引擎上吗？"——不是。同一本书、同一个引擎，差别全部来自那几条注入。换成任何引擎，只要注入跟着走，结果一样。
2. "foliate-js 会不会反而更差？"——在桌面 Chromium 上没发现。它比 Readium 多做到的事：不重排出版方 CSS、不给图片补宽高、分页不裁末行。

**明确的限制（不许当成已验收）**：

- 只在桌面 Chromium 跑过，**没有在 Android WebView 上验证**。blob URL、iframe 沙箱、CSP 在 WebView 与桌面 Chromium 上行为不同，这是集成前必须补的一步。
- 样本是自建样章，不是用户的原书。六项检查点是"能不能保住细节"的最小集合，不等于覆盖真实 EPUB 的全部写法。
- 没测首屏时间、翻页帧时间、内存峰值。按 `AGENTS.md`，这些只能在设备上测，本节不承诺任何数字。

## 11. 参考

- Readium Kotlin Toolkit 3.4.0 release note：https://blog.readium.org/release-note-kotlin-toolkit-version-3-4-0
- Web navigator 官方指南（实验性声明、CJK 偏好限制）：https://github.com/readium/kotlin-toolkit/blob/HEAD/docs/guides/navigator/web-navigators.md
- Readium CSS 官方定位（"不覆盖作者样式，除非必要"）：https://readium.org/css/
- Readium CSS 路线图（CJK 支持在 Alpha 阶段才进入）：https://github.com/readium/readium-css/wiki/Roadmap
- Readium CSS 注入讨论（`readiumCssRsProperties` 口子）：https://github.com/readium/kotlin-toolkit/discussions/612
- foliate-js 仓库与 README（MIT、无依赖、API 不稳定声明、CSP 要求）：https://github.com/johnfactotum/foliate-js
- foliate-js `paginator.js`（CSS multi-column 分页实现）：https://github.com/johnfactotum/foliate-js/blob/main/paginator.js
- Readest 与 Foliate 的关系（Readest 用 foliate-js 的维护 fork）：https://www.readest.com/compare/readest-vs-foliate
- crengine 许可证（README.TXT，GPLv2）：https://github.com/koreader/crengine
- KOReader 引擎对比表（MuPDF `CSS Styling: none` / CREngine `Full CSS`）：https://deepwiki.com/koreader/koreader-base/3-document-processing-engines
- MuPDF 授权（AGPL / 商业 $299 起）：https://mupdf.com/
- epub.js 维护状态（0.3.93、最后 tag 2020）：https://github.com/futurepress/epub.js
- Legado 现状（原仓库公告下架、社区 fork 维护）：https://github.com/LegadoTeam/legado

---

维护约定：本文件是选型记录，结论变更时**追加**而不是改写历史；任何"已达标"的说法都必须附设备实测或对照截图，不能只引文档。
