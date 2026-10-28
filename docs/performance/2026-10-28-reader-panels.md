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
