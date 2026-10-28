# 阅读面板固定高度与全屏目录

日期：2026-10-28；分支：develop。用户要求：书签和设置沿用外观的固定半屏，内部滚动；目录全屏，使用搜索已接入的剑形返回图标。

## 实施计划与修改路径

- [x] 新增 `ReaderPanelSurfaces.kt`：统一不可拖动的半屏 ModalBottomSheet 与全屏目录 Dialog；保留安全区、窗口亮度和日夜状态，剑形返回复用搜索日夜 vector 与 48dp IconButton。
- [x] `EngineReaderScreen.kt`：interface/preferences/annotations 使用固定半屏；contents 独立全屏，保留真实章节定位、折叠与朗读缓存。
- [x] `EngineReaderContents.kt`：目录使用剩余全屏高度的 LazyColumn，移除 500dp 上限；不改目录索引、当前章定位与导航。
- [x] `ReaderPanels.kt`/`ReaderScreen.kt`：书签列表在半屏中分配剩余高度并内部滚动，TXT 设置保持固定半屏；TXT 目录返回复用同一剑形按钮。
- [x] 仅增量检查：所有调用点有限高度、列表不嵌套无界滚动、返回只关闭目录、日夜图标正确，不动阅读引擎、手势或数据。执行规定 compileDebugKotlin/lintVitalRelease/assembleRelease 并核验实际 APK。此小界面改动不新增复述实现的永久测试；本轮不启动设备，视觉交互由用户验收。

## 初查

基线为 `94e7648`（全屏搜索与洛书更名）。开始时其他任务正提交搜索资源，待其提交后工作区已干净；本轮基于已提交资源做增量，不覆盖其他任务。搜索剑形图标已有 light/dark 两个 Android Vector 版本，直接复用 `ReaderSearchGlyph("sword", dark)`。EPUB 仅 interface 禁拖和限高，preferences 与 annotations 仍可拖；contents 也在同 Modal 且列表最高 500dp。原生 TXT 目录已全屏但使用旧返回箭头，书签 Modal 可拖，settings 固定高度仅有 max 约束。

## 已实施

增加共享 ReaderFixedHalfSheet：复用已验证的内容半屏约束（扣除默认48dp拖柄），统一 skipPartiallyExpanded 与 sheetGesturesEnabled=false，不在 Modal 外层限制锚点；设置/外观自身的内部滚动保留。书签标题、搜索、筛选保持在半屏内，LazyColumn分配剩余高度，替代原固定360dp列表，避免挤高面板。TXT设置把最大半屏改为精确半屏，书签使用同一固定Modal。

现代出版物目录脱离半屏Modal，使用全屏Dialog与safeDrawingPadding；顶部48dp剑形按钮只执行关闭目录，硬件返回也走Dialog dismissal，不关闭书籍。目录原500dp上限改为weight占满剩余高度，原TOC树/折叠/当前章定位/缓存朗读和精确anchor导航保持。TXT已有全屏目录仅替换同一剑形按钮，复用日夜图标，不复制或改写SVG。

## 验证与交付边界

gpt-6-luna/high只读增量审查未发现阻断：核对半屏与全屏约束链均有有限高度，书签/目录LazyColumn占用剩余空间，没有无界嵌套滚动；目录剑形按钮与Dialog dismissal仅关闭panel，不退出书籍；safeDrawingPadding与ReaderDialogAppearance保留，章节折叠/定位主体未改。

规定命令 `./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain` 成功（2m11s，160任务/35执行）。`git diff --check`通过。实际APK为 `app/app/build/outputs/apk/release/app-release.apk`，31,624,978bytes，SHA256 `a7153cfa5d22368d21225a602c6cc912bc865b23be1f973334e3e6be5943a711`；label洛书、version2.0.6/code46、包名com.eyue.reader、target37，host.js与源码逐字节相同，日夜两种剑形drawable均在资源表中。apksigner验证通过，本轮未传外部正式签名配置，证书为Android Debug（SHA256 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`）；这是本地验证产物，不是正式发布包。

本轮没有启动模拟器/实机；面板高度、输入法/Insets、拖动手感、日夜图标的设备视觉验收由用户完成。源码/构建检查不冒称设备验收通过。

用户最新明确要求“做好不要发布，提交就行”：仅在develop做本地Git提交，不推送、不触发Actions，不改发布清单。此前只读取远端Git引用，没有执行本轮push。

## 目录固定父级与宝剑开合（2026-10-28）

用户要求：展开某部后父级标题常驻顶部，当前章紧贴父级条下方；子级可双向滚动；手指落在父级条上竖滑等于在「第几部」之间快跳；开合图标改用阅读器已有的宝剑图形（收起朝右、展开朝下）并带点击动效；**明确不改任何字号**，也不加面板进场动画。

实现：`EngineReaderContents` 按 depth 0 切片成 `TocSection`，**每个部头一律 stickyHeader**——钉住项必须由下一个钉住项顶出，否则上一个部的标题会压住后面的部。子级用 `items` 追加。`sectionStarts` 与 `flatIndex` 按「1 个部头 + N 个子级」计算，供快跳与当前定位使用。

当前定位：只有当前节点**在可见行里精确命中**时才滚动（`currentExact`），避免用祖先回退值把列表停在部头；滚动后 `scrollBy(-48dp)` 把当前章压到钉住条下沿（部行实际高 48dp，来自 48dp 开合按钮）。首次定位完成前列表 `alpha=0`，避免打开目录时先看到折叠列表再跳；700ms 兜底防止定位不收敛时列表一直不可见。

手势：部头上的 `pointerInput` 吃掉竖向拖动并按方向 `animateScrollToItem` 到相邻部；`rememberUpdatedState` 保证展开状态变化后仍用最新的 section 索引。子级区域不接管手势，保持双向滚动。

图标与动效：复用 `reader_search_sword_light/dark`，展开时 `rotationZ=-90°`（剑尖朝下），240ms 带轻微过冲；同时画一道 1px 玉色弧线（剑气）320ms 淡出。首次组合不播放弧线（打开目录会自动展开当前部）。`LocalAppMotionEnabled` 关闭或墨水屏时不做动画。深色判定用目录 Surface 的亮度，与面板底色天然一致。

边界：没有改动任何 `Text`/`TextButton` 的默认字号、`缓存朗读章节` 的勾选流程、`已缓存`/`当前` 标记与导航行为。`./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease` 通过（BUILD SUCCESSFUL，1m 22s，160 tasks/21 executed）。正式签名 APK `2.0.6+build.62 / 62`，31,641,382 bytes，SHA-256 `e5505fcc409eba69685f56b73683c7b74faee3bacec072b4e53096da0f8511d9`，证书 SHA-256 `d725d104…aedee2`，label「洛书」。**未启动设备**：钉住条手感、父级条竖滑阈值（38dp）、剑气弧在实机上的观感仍需用户验收；《第一部→卷→章》三层目录里卷行也有宝剑入口，但未实测长目录滚动稳定性。

## 方向箭头统一为宝剑（2026-10-28，build.63）

用户要求把全 App 的方向箭头换成「对应方向的那把剑」，切换方向时加动画。实施后用户对「列表行右侧的剑」提出异议，据此明确一条边界，并已按此收敛：

**剑只用于方向控制（点它会改变位置/展开状态）**：返回箭头（同意页、设置子页、TXT 顶栏、引擎阅读器顶栏）、目录展开收起（引擎目录与 TXT 目录统一为「收起朝右、展开朝下」）、「返回较前/较后位置」。**行内被动提示（`设置 → 清理缓存` 这类右侧 chevron）保持 Material chevron**——一行里同时出现剑与 chevron，或每条设置行都挂一把剑，会让装饰压过内容。

`SwordIcons.kt` 提供 `SwordArrow(direction, dark, size, enabledAlpha, animate)`：复用 `reader_search_sword_light/dark`（剑尖朝左、珊瑚点在柄），方向变化时按最短弧转向（`shortestTurn`，180° 平局固定同一方向）并画一道「实际扫过的那段」玉色弧；首次组合只 snap 不动画，`animate=false` 供目录首帧自动展开使用。深色判定改为 `!LocalContentColor.current.luminanceIsDark()`，让彩色顶栏与 tonal 按钮也能选对图，不再依赖 `surface` 恰好同侧。

字体、字号、其它图标、点击区域（48dp IconButton）与 `contentDescription` 均未改。`lintVitalRelease`＋`assembleRelease` 通过（2m36s，160 tasks/22 executed）；正式签名 APK `2.0.6+build.63 / 63`，SHA-256 `6d932726bb127c5b02f67b396f1578d35de98a556823168538c4f90222d29eb2`，证书 `d725d104…aedee2`，label「洛书」。**未启动设备**：剑在深色/彩色底上的可读性、转向动画的手感仍需实机验收。
