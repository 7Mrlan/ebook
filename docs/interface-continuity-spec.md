# 界面连续性动画规范（洛书 Android/Compose 版）

本文是对《Optimizing Animation in Desktop, Web and iOS Apps》（continuity animation，链接 https://zacharyzhang.com/blog/app-animation）的落地裁剪，只针对洛书 Android 端并用 Compose 实现。目标是让导航、展开、重排、选中态都具备"连续性"：元素消失/出现有来源与归属，位移与尺寸只用 transform 完成，时序有统一基线。

**唯一事实来源**：时长、缓动、节奏全部取 [`app/app/src/main/java/com/eyue/reader/ui/MotionTokens.kt`](../app/app/src/main/java/com/eyue/reader/ui/MotionTokens.kt)，组件内不得另写时长或 `CubicBezierEasing`。分享同一个源，跨组件才自然对齐。

**动效门控**：沿用 `LocalAppMotionEnabled`（含墨水屏与系统动画缩放的产品决策）与 `LocalAppEinkMode`；关闭时统一退化为 snap，本规范里不写第二条降级路径。

---

## 1. 范围与流程

- 动效改造前先盘点现状编码模式，排优先级，每次只实现一个模式；一个模式完成后做代码质量审查，复杂模式做对抗性审查，通过后再进入下一个。
- 不引入第三方动效依赖（如 MotionLayout、lottie），只用 Compose 动画 API。
- 不做假演示（fake demo setup）：过渡必须作用于真实界面与真实数据源。
- 不改路由架构。本应用是手写导航（`EReadApp.kt` 的 `when(tab)` + `if (book != null)` 阅读器接管），不在未询问前引入 Compose Navigation 或重构导航结构。

## 2. 过渡模式（本应用已有的八类场景）

| 模式 | 现状载体 | 目标 |
|---|---|---|
| a 页面导航 | 底部三个 tab 内容切换 | tab 内容淡入淡出/wrap 过渡，选中有胶囊 |
| b 卡片/封面展开 | 开书进入阅读器 | 书封面从书架卡片格连续放大进阅读器首屏（与 [性能台账](../docs/performance/README.md) 中 recent-open 交接契约共存，见 `2026-10-29-recent-open-handoff.md`） |
| c 半屏面板展开 | 阅读器半屏/全屏抽屉（`ReaderPanelSurfaces`）、底部书签/目录面板 | 面板自锚点元素展开，底层内容不整窗缩放（遵守性能文档禁整窗缩放），可用轻微压暗 |
| d 搜索与过滤 | 书架搜索框过滤网格 | 结果集以 insets/crossfade 过渡，输入不卡 `animateItem` |
| e 数据摘要展开 | 阅读首页统计格、详情摘要 | 摘要行展开/收起走高度连续（transform-only 内可行时） |
| f 控件开面板 + 手指跟位 | 导入、模式/操作面板 | 面板从触发按钮处展开，内容以 ~25ms 间隔级联进入；手势高亮跟随指针 |
| g 选中胶囊 | 底部导航、阅读/书架模式切换 | 前缘先动、尾缘跟随、整体伸展到目标并回落，高约压缩 15%，400–450ms |
| h 布局重排 FLIP | 书架网格↔列表、分组拖拽 | `Modifier.animateItem` + key 复用做 FLIP，无尺寸动画 |

## 3. 渲染与时序

- **只用 transform 与 alpha**：位移/缩放走 `graphicsLayer`，禁止动画 width/height/top/margin/layout。
- **交叉淡化**：旧内容在进度前 25–35% 淡出，新内容在 45–55% 后淡入，重叠在约 20% 窗口内完成；圆角随展开进程一起变化。
- **曲线**：展开/收起统一 `EaseOutExpo`（`cubic-bezier(.32,.72,0,1)`，快起慢收）；同屏内部位移（重排、胶囊前缘）用 `EaseInOut`。浮在内容之上的小浮层（居中对话框/弹层、气泡、选区工具条）例外，允许走 027 的进场弹簧，见 3.1。
- **时长基线（手机）**：全屏展开/收起 450–700ms（开书、全屏面板）；菜单与抽屉 350–500ms；胶囊 400–450ms。统一落在 `MotionTokens`。桌面端按 2/3 缩短，本应用当前只有手机端，不拆表。
- **级联**：面板内条目在展开到达大半后以 20–50ms（默认 25ms）间隔依次进入。
- **中断**：动画可被手势随时打断（`Animatable` + `snapTo`/新目标覆盖，不用不能取消的协程裸跑）；过渡期间不锁输入，任何时刻可交互。
- 动画结束且幕布处于稳态时，不得有残留合成层或长时间占用的 Bitmap（沿用 `AppThemeMotion` 的取消与帧回收纪律）。

### 3.1 弹性入场（kubai-design-tips 第 027 期）

上面「展开/收起统一 `EaseOutExpo`」约束的是面板、抽屉、页面这类大面积展开与收起。浮在内容之上、从触发点或锚点弹出的小浮层例外：它们允许走 027 的进场弹簧与短 tween，数值同样一律取自 `MotionTokens`，组件不得自写时长或 `CubicBezierEasing`。归口如下：

- **居中对话框 / 弹层**（`ReaderPanels` 的对话框、`ReaderFullscreenContents` 一类）：从 `OverlayEnterScale`（0.94）+ `OverlayEnterOffsetDp`（8dp）起步，位移与缩放走 `overlayIn`（弹簧，阻尼比 0.68，约 5% 过冲、约 180ms 落位），透明度先用 `overlayFade`（80ms）走完——元素先「全亮」再落位。
- **气泡 / tooltip**（锚点弹出）：从 `PopupEnterScale`（0.97）+ 朝锚点 `PopupEnterOffsetDp`（4dp）起步，`popupIn`（140ms、`EaseOutQuint`、无回弹），透明度 `popupFade`（100ms）。
- **选区工具条 / 选区胶囊**（`ReaderSelectionSheet`）：整体进场 `selectionIn`、内层按钮 `selectionItem`、级联间隔 `SelectionStaggerMs`（26ms）；三处原为手写 spring 与 `delay(index * 26L)`，现已收编为 token。
- **退场一律更快且不回弹**：对话框 / 气泡 / 选区工具条共用 `DismissMs`（140ms）配 `EaseIn`，即 `overlayOut`、`popupOut`、`selectionOut`；面板与页面内容的替换按 027 2j 用 `panelSwapIn`（240ms）+ `panelSwapOut`（120ms）。
- **独立窗口必须自己补进场**：`Dialog` / `Popup` 没有内置进场动画，首帧的 transform 与 alpha 由组件自己做（位移/缩放只走 `graphicsLayer`）；`ReaderPanelSurfaces` 已有的 520ms 全局淡入属大面积面板，仍按 `expandFull` 处理。
- **减弱动效 / 墨水屏**：上述进场一律退化为只留 `ReducedMotionFadeMs` 的透明度，不缩放、不位移、不级联。

## 4. 手机端专项

本应用只跑手机端，但保留以下原则：

- 不整窗缩放（整窗 x 方向压缩被性能文档明确禁止）。
- 状态栏/导航栏不做动画位移；就地内容拥有过渡。

## 5. 无障碍与验收

- 系统开启"减弱动态效果"或墨水屏模式：只保留 ~150ms 的短淡入淡出，位移/缩放一律 snap。时长常量 `ReducedMotionFadeMs`。
- 自检清单（每个模式完成后手工/半自动核对）：极端内容（超长标题、空网格、单本书）；动画中途打断再触发；浅色/深色两种色彩方案；键盘焦点迁移（焦点不应跳到背景元素）；无障碍语义（放大后 aria/contentDescription 跟随实际内容）。
- 性能验收：持久记录走 `docs/performance/README.md` 台账；帧率与内存结论必须有设备实测，未测不承诺。

## 6. 液态玻璃材质与图标

材质规范独立成文，实现集中在 `app/app/src/main/java/com/eyue/reader/ui/LiquidGlass.kt`，取自 vibedesign.tips 第 010 期（kubai-liquid-glass）。

- 玻璃不是主题，也不是可调参数：只有一套纸面配色，玻璃是浮在纸面上的材质。只给"浮在内容之上"的表面用：底部导航、顶栏按钮、书架搜索框、首书卡片、导入面板按钮、设置卡片、阅读设置面板的分组卡。纸面上的普通列表与正文保持原样。
- 背景模糊与边缘折射仍然省略：没有壁纸/视频层，模糊无内容可糊。玻璃靠四层读出来：上亮下暗的半透着色、顶部内高光、沿圆角走的上缘光、发丝边，外加 `Modifier.shadow` 的真实软投影。投影不再在手绘层里叠渐变色带——那会在浅色纸上留一条像多画出来的灰线。
- 导航条的边缘光与发丝边必须沿同一条圆角路径绘制，不能横跨整屏拉直线，否则圆角之外会悬空一道细线。
- 图标统一用 Kubai Icons 双色图形（`KubaiIcons.kt`，MIT，数据取自 icons.kubai.design 官方 duotone JSON）：背面层是图标色与白的 40/60 混合，正面层是本色。全应用只此一套，不再按皮肤切换。
- 按下反馈只加亮玻璃本身，禁止 Material 涟漪在整格上铺灰罩。

## 7. 平台实现（Compose 选型）

- 开书封面延续、面板承接：`androidx.compose.animation.SharedTransitionLayout` + `Modifier.sharedElement`（同一数据 key 的双端注册）。注意：共享元素默认要求两端同树或嵌套在同一 `SharedTransitionLayout` 内，本应用阅读器接管是 `if (book != null)` 的兄弟分支，键值传递与占位一致即可跨分支衔接。
- 数据摘要/列表条目进出：`Modifier.animateItem()`（Compose BOM `2026.09.00` 可用），重排由 key 驱动、禁止 size 动画。
- 阅读器页过渡已有 `AnimatedContent`，不重复造。
- 预测性返回手势属 `Activity`/`predictiveBack` 方案，本应用阅读器返回由自家 `onBack` 处理，暂不引入框架 BackHandler 动画，除非后续明确要求。
- View 系统（应用内无使用，保留不实现）：`MaterialContainerTransform` 是等价物，现不采用。