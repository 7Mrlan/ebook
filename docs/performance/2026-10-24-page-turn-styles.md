# 翻页样式替换：直位移 / 纸叠视差 / 轻折

日期：2026-10-24。分支：`develop`（基线 836c72c）。性质：翻页动效与设置项替换，**删除旧的覆盖 / 滑动 / 仿真**，不做保留。

## 背景

用户选定了 `design-demos/page-turn/` 的三张方向板（原话见 `direction-approved.md`），并要求把系统现有的三种翻页效果全部删掉。旧实现里文本路径用 `AnimatedContent` 双活页、EPUB 路径用位图覆盖，两条路径的样式分支都需要改。

## 改动

1. `Models.kt`：`PageTurnStyle` 由 `COVER / SLIDE / CURL` 改为 `DIRECT / PARALLAX / FOLD`；默认值改为 `DIRECT`。旧设置里保存的旧名称由既有 `enumValue` 的 fallback 机制落回默认，不迁移成任何新样式。
2. `ReaderInterfaceSettings.kt`：效果选项改为「直位移 / 纸叠视差 / 轻折」。
3. `ReaderPageTurn.kt`（文本路径）：
   - `DIRECT`：120 ms，进出两页同幅对向滑动，无阴影。
   - `PARALLAX`：140 ms，旧页全幅滑出；新页从 ±12 px 归位，且 `targetContentZIndex = -1f` 垫在旧页下方（否则第一帧就盖住旧页）。
   - `FOLD`：260 ms，旧页滑出 + 前缘 18% 折叠；双页时降级为 `DIRECT`（双页没有单一先行边可折）。
   - `readerPaperFold` 增加 `foldFraction` 参数（默认 0.18），折线只在前缘 18% 内移动，弓形幅度按比例缩小。
   - 删除只写不读的 `ReaderPaperOrder.targetZ`。
4. `EngineReaderPageTurn.kt`（EPUB 路径）：
   - 时长按样式取：120 / 140 / 260 ms；前进与后退共用同一数值。
   - `FOLD` = 位图平移 + 前缘折；`DIRECT / PARALLAX` = 仅平移；前缘影只在 `PARALLAX` 出现。
5. 竖排与墨水屏仍走原有的静态分支（不进入动画），未改动。

## 方向成组

三条样式的前进与后退共用同一时长、曲线与判定阈值，只在 `sign` 上取反；折页的折带、前缘影都落在先行边（后退时换到左侧）。没有"一个动画两个方向共用"的分支。

## 对抗性审查（本轮，发现问题均已修）

1. **竖排时 FOLD 会折上下边（已修）**：`EnginePageTurn` 的 `beginDrag` / `press` 直接采用传入样式，竖排也会进入折叠分支，与"轻折只用于单页横向"的设计冲突。两处入口改为 `isVertical && FOLD → DIRECT`。
2. **PARALLAX 的 12 dp 偏移会露缝（已修）**：新页反向偏移时，`AnimatedContent` 容器背后没有底色；有背景图或夜间模式下会露出一条窄缝。容器补 `background(paper)`。
3. **12 px 在高密度屏几乎不可见（已修）**：改为 `with(LocalDensity.current) { 12.dp.roundToPx() }`，按设备密度换算。
4. **未使用的 `fadeOut` import 已删**：FOLD 现在只做 `fadeIn` + 滑出，`fadeOut` 不再被引用。
5. **FOLD 仍是三者中每帧成本最高的一档（未改，已知限制）**：折页绘制每帧要对正文 `drawContent()` 两次（正面裁剪、镜像背面），与旧 CURL 同源。窄折只减少可见面积，不减少绘制次数；低端机与 120Hz 屏需实机验收后再决定是否降级默认值。
6. **文本路径竖排的 `if (vertical)` 分支不可达（既有死分支，未改）**：`einkMode || vertical` 在进入过渡前已静态返回，分支保留只为将来恢复竖向动画时省事。属既有问题，不在本轮扩大改动。

## 已知限制

- **EPUB 的 `PARALLAX` 没有 12 px 位移**：Readium 的页面在 WebView 里，平移会牵动 WebView 而带来新风险，所以只用前缘影表达层次。文本路径与 EPUB 路径在这一档的观感会有细微差别。
- FOLD 的每帧绘制成本见审查第 5 条；三档的默认值未按设备分档。
- 未做设备验收；无自有单测（AGENTS.md），本轮只完成编译与打包验证。
- 旧设置中的 `SLIDE/COVER/CURL` 会静默变为 `DIRECT`，不保留旧手感。

## 验证

- 终版 `:app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease` ── BUILD SUCCESSFUL（2m50s）。
- 全仓检索确认 `PageTurnStyle.SLIDE|COVER|CURL`、`PAGE_TURN_MILLIS`、`PAGE_CURL_MILLIS`、`EXIT_MILLIS` 均无残留。
- 真机手感、双向镜像、双页降级与 EPUB 视差差异需设备验收，未测前不声称任何帧率。

## 回滚

单次提交，`git revert` 即恢复。
