# 2026-10-25 · 开书路径重设计：删除快照层、预热 WebView、手势根治、默认字体换思源黑体

## 背景

rc.2 基线（两次 feat 已 revert，见 2026-10-24-open-blur-and-swipe.md）用户实测仍存在三类致命症状：进书看到"文字卡死、完全滑不动"，加载动画尾段巨卡，字体糊。用户明确授权"完整大优化，不要小改小补"，参考 liseur（纯 Readium 客户端）的"引擎不添堵"哲学。

## 根因（第一性原理核实）

1. **"卡死假页"**：`ReaderOpenSnapshot.Placeholder` + `livePainted` 门控把整个阅读器盖在一张静态截图下，直到 WebView 报告位置 + 2 帧 + 60ms 才交接。位置信号不来或迟到时，用户盯着的根本不是活页面，而手势层又要求 `anchor != null` 才 `beginDrag`——任何滑动都无响应。这是结构性失败模式，不是参数问题。
2. **加载动画巨卡**：`ReaderLoadingSkeleton` 的 `drawBitmapMesh` 每帧在主线程做 23×11 网格 × 16 步积分（约 4048 次三角函数/帧），与 WebView 冷启动抢主线程。
3. **字体糊**：三个来源叠加——开书截图压缩链（已随快照层删除）、翻页截图 2.5MP 上限（1080p 屏也轻微降采样）、默认字体"霞鹜文楷屏幕版"是楷体类，笔画细软，小字号在 LCD 上天然发虚。

## 改动（全部在 develop 分支工作区，未提交）

- **删除快照层**：`ReaderOpenSnapshot.kt` 整文件删除；`EngineReaderScreen` 的 closeReader/ON_STOP 不再 PixelCopy，开书遮罩（livePainted/AnimatedVisibility）删除，`ReaderSessionHost.placeholder` 改为直接显示 `ReaderLoadingSkeleton`。新路径：加载动画 → 会话就绪 → 实况 WebView（Readium preferences 自带纸色底，无白闪）。保留 pendingTurn 在首个位置报告后重放。
- **加载动画减负**：mesh 预计算 96 个关键帧（`precomputedLoadingMeshes`，约 194KB），draw 时按 phase 取最近帧；motion=false 走单帧。
- **手势根治**（`EnginePageTurn`）：`drag()` 无条件 1:1 跟手（未就绪露旧页，重影好过冻指）；新增 depth-1 手势队列（beginDrag/press 忙碌时记 `QueuedTurn`，settle 后 `replayQueued`）；READY_TIMEOUT 800→400ms；翻页截图 buffer 2.5MP→6MP（1080p 原生不再降采样）。
- **WebView 预热（已撤销）**：曾新增 `EReadApplication` 启动 800ms 后建常驻 about:blank WebView 并在 TRIM 后重暖。模拟器复测发现它与崩溃无关且无实测收益，已删除；`EReadApplication` 现只保留启动时后台清扫遗留 `reader-open-*.webp`。
- **字体**：新增内置"思源黑体"（Noto Sans SC wght=400 实例化，10.6MB，全字符集，OFL 许可文件随 assets 附带），设为默认 FONT_NAME（letterSpacing 默认 2.2→1.2 只影响新装/重置）；现有用户保留各自设置，需在阅读设置中手动切换。

## 对抗性审查（独立代理）发现并已修复

1. 【阻断】drag() 不再维护 `target` 导致 ready 瞬间 `progress = target` 回跳起点——恢复 `target` 赋值。
2. reader_sans revision 与字节不符（其余字体的规则是 sha256 前 16 位）——改为 `566bcde50233ad1d`。
3. endDrag 非 animate 早退路径不 join turnInFlight 就重放，e-ink 手势丢失/乱序——补 `turnInFlight?.join()`。
4. TRIM 后"下次重暖"无人触发——TRIM 销毁后补 30s 延迟重暖调度。
5. turn.abandon 的 DisposableEffect 键用 book.id 不含 identity，队列可跨 session 存活——键改 identity。

审查同时核实干净：无 ReaderOpenSnapshot 残留引用；Compose 键与 stale state 无问题；骨架预计算边界（phase=1.0 coerceIn 兜住）；Application 多 WebView 无冲突；res/font 与 assets 打包无障碍。

## 验证

- `:app:compileDebugKotlin` 两轮通过；`:app:lintVitalRelease :app:assembleDebug` 最终构建（结果见台账 README 与本轮构建日志）。项目无自有单测（AGENTS.md）。
- 真机待验收：开书速度、加载动画流畅度、滑动跟手、连续快滑、字体清晰度（切「思源黑体」对比文楷）。

## 剩余限制

- anchor 迟迟不来的极端场景下，tap/音量翻页仍静默 no-op（窗口极短；音量键 pendingTurn 缓存为可选后续）。
- 正式签名包仍需用户惯用渠道（本机无签名材料）。

## 模拟器实测轮（同日追加）：Publication 缓存撤销、Chromium 崩溃根因与修复

### 实测环境与数据

Medium_Phone_API_36.0 模拟器（后段切 `-gpu swiftshader_indirect` 软件渲染），测试书《诡秘之主》1415 章 27.6MB EPUB。OpenTiming 计时（打点现已清理）：

- 冷开（全新安装首次开书）：约 11.6s 到 sessionCreated，其中 parse 占 ~10.1s——`onCreatePublication` 被 toolkit 执行**两次**（每次约 2s 的 fontWrap/coverage/链接构建），retrieve 0.4s、parser 1.2s。
- 热开：约 4.5-5.2s，仍是 parse 主导。

### Publication 进程内缓存实验（已撤销）

实测缓存后重开 parse 阶段降到 ~9ms（4.5s→近乎瞬时），但 toolkit rendition 销毁会关闭与缓存 Publication 共享的容器资源，下一次开书挂死在资源层并连带 Chromium 原生崩溃。结论：**跨 session 复用 Publication 在当前 toolkit 上不安全**，已在 ReadiumEngine.open 留注释说明；正路是 manifest 级缓存或 session-keep-alive，属 toolkit 级改造，本轮不做。

### 用户报告的"崩溃"根因（非 GPU 问题）

崩溃签名 `org.chromium.base.JniAndroid$UncaughtExceptionException`（Thread "ThreadPoolForeground"，TrichromeLibrary 原生栈）。完整因果链：

1. 关书 → `PublicationFonts.close()` 置 `closed`、`delegate.close()` 关闭 EPUB zip 容器；
2. WebView 仍在预取相邻章节，在途资源请求回调跑在 Chromium 线程池上；
3. 两条出口先后暴露：`checkOpen()` 抛 `CancellationException`（PublicationFonts.kt scriptResource/lazyResource），以及 Readium `FileZipContainer$Entry.read` 抛 `IllegalStateException: zip file closed`；
4. 异常穿出 Resource API 进入 Chromium 的 JNI 回调，`JniAndroid.handleException` 视为未捕获 → **整个进程被原生栈杀掉**。

与 GPU、缓存、预热 WebView 均无关（软件渲染下同样复现），此前多轮构建"怎么改都崩"的原因即在此。

### 修复：JNI 资源服务屏障

原则：**在 Resource API 与 Chromium JNI 回调的边界上，任何 Throwable 必须转成失败的 Try，绝不穿出**（Readium 的 Resource 契约本就以 `Try<_, ReadError>` 表达失败，穿出即违约）。PublicationFonts：

- 新增 `Resource.jniGuarded()` 装饰器：properties/length/read 三个挂起方法 catch Throwable → `ReadError.Decoding`；`wrap()` 返回的**每一个** Resource（script/subset/original/html map/buffered）都过屏障。
- `scriptResource` 的 lambda 与 `lazyResource.checkedResource` 各自兜底：IOException、CancellationException（session 关闭竞态）与其余 Exception 分别转为 FailureResource。
- `warm()` 保持 own-scope 内 CancellationException 透传（不受屏障影响）。

### 验证（软件渲染模拟器）

- 五轮快速开关书 + 四轮"开书 2s 即退出"的恶劣竞态循环：**0 崩溃、0 FATAL**（修复前同样操作稳定崩溃）。
- 全功能回归：冷开、热开、恢复上次位置、正文渲染清晰（思源黑体）、竖滚、图片预览开/关、目录菜单均正常。
- 调试打点（OpenTiming 全部 mark 与 plan 内联日志）已清理，最终 `:app:assembleDebug :app:assembleRelease` 构建通过。改动仍在 develop 工作区未提交，待真机验收。

## 同日第三轮：三种翻页动画回归、思源宋体、骨架动画去分配、预热字体并行化

用户反馈：加载动画"说的快实际卡几帧"、想要好看的字体、撤回的三种翻页动画要回来。四项改动：

1. **三种翻页动画恢复**（f2dc3a8 曾随基线回滚）：`git checkout f2dc3a8 --` 恢复 Models.kt（`PageTurnStyle` = DIRECT/PARALLAX/FOLD，默认 DIRECT）、ReaderPageTurn.kt（文本路径三样式 + `readerPaperFold` foldFraction）、ReaderInterfaceSettings.kt（直位移/纸叠视差/轻折）。EngineReaderPageTurn.kt 因本轮手势重写不能直接覆盖，手动集成：beginDrag/press 入口 `isVertical && FOLD → DIRECT` 降级、`exitMillis()`（120/140/260ms）、overlay 三样式分支（FOLD=平移+前缘折，PARALLAX 独有前缘影）。旧设置的 SLIDE/COVER/CURL 落回默认 DIRECT。
2. **骨架动画去 GC 压力**：`drawLoadingBook` 原每帧分配 1 Paint + 1 Path + 2 LinearGradient——改为 composable 级复用的 framePaint/outline，两个渐变缓存为按 ink 色的常量 shader + `paint.alpha` 调制（crease 用 0..1 单位空间 shader + 复用 Matrix 映射到实时 bounds）；关键帧 96→132（1.35s 周期 ≈ 98fps，消除 120Hz 步进感）。
3. **恢复预热 WebView**：当初删除基于"预热导致 Chromium 崩溃"的怀疑，后证实崩溃真凶是字体资源异常穿出 JNI 边界（已修），预热恢复以吸收首次开书的 Chromium 启动争抢；TRIM 销毁 + 30s 后重暖。
4. **新增「思源宋体」**（Noto Serif SC wght=400 实例化，14.85MB，revision=372637a46278aee8，OFL 文件随 assets 附带），走同一 per-chapter hb 子集管线；模拟器放大对比确认衬线渲染生效。

另：`ReadiumEngine.open` 的字体 warm 从阻塞前置改为 fire-and-forget（GlobalScope 全兜底，IO 线程）——warm 只是预填磁盘缓存，serving 路径本就按需生成同一子集，串行白等约 1s。

### 模拟器验证（SwiftShader 软件渲染）

- 三种效果在 PAGED 模式下逐一选择并翻页：均正常、0 崩溃；轻折动画中帧截屏可见位图前缘折出。
- 开书全程骨架连续帧相位各异（动画未冻结）；热开到正文恢复原位置（1090 节 76%）。
- 宋体/黑体切换即时生效，切字体后翻页、退书、重开均正常。
- `:app:assembleDebug :app:assembleRelease` 构建通过；改动仍在 develop 工作区未提交，待真机验收（动画手感、掉帧、字体清晰度）。
