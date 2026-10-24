# Google Play 图书「一次导入、秒开、万页丝滑」调研

日期：2026-10-24。性质：**纯调研，零代码改动**。仓库状态：`develop` = 1f16c59（v2.0.4-rc.2+build.48）、`main` = 07900db，均与 `origin` 一致。触发：用户截图（阅读页 4791 / 11205）提问 Google Play 图书如何做到一次导入后每次秒进、一万页切换丝滑。

## 结论（TL;DR）

不是单一黑科技，是三件事的组合：

1. **导入时把重活一次性做完**——Google 在服务端转换格式并预切页；本地单机应用的等价物是"导入期预处理"。
2. **完整页码表在第一次跳转之前就已存在**——跳转 = O(1) 查表 + 加载一页，单页成本与全书总页数无关。
3. **翻页动画只碰合成属性**（transform / opacity），一切测量与预渲染都发生在用户交互之前。

本项目的基础设施（按章分页、指纹缓存、checkpoint、快照）已经齐备，卡点在第 2 条：**页码表是按需累积的，不是导入时算全的**。

## 一、公开可验证的事实（Google 侧）

### 1.1 上传即入服务端流水线

- 上传的 EPUB/PDF 进入 "Processing" 状态，由 Google 服务端转换成自家阅读格式后才可阅读（合作商中心可见每个文件的处理记录与"侦测到的页数"）。
- 出版商文档记录转换会替换不支持的嵌入字体、归一段落间距、重排图片、自动生成目录——说明"导入"在 Google 侧是一次完整的重处理，不是原样透传。
- 上传文件本身无 DRM；客户端拿到的是转换后的资产。

### 1.2 交付格式（由三个开源逆向项目揭示）

- `kuchingneko28/google-play-book-downloader`（TypeScript/Bun）：从阅读页 HTML 提取 base64 负载解出 16 字节 AES 密钥；拉取书籍 JSON manifest；PDF 模式按页下载加密页图（AES-128-CBC）合并成 PDF；EPUB 模式按章下载加密 XHTML 片段（IV + 长度 + 密文块）并内嵌资源重打包。
- `devnoname120 / leptoid` 的 `google-play-book-downloader`（Python，AGPL）：面向互操作的原版页面模式抓取；`manifest.json` 含**全书页清单**（每页 pid + src）、`toc.json`、`pages.txt` 按序页文件名。
- **强推论**：服务端在导入时已经把书切成"页 / 片段"大小的单元，客户端手中的 manifest 就是全书页码表——跳转到第 9000 页不需要任何排版计算，直接取第 9000 个单元。

### 1.3 阅读位置

- 跨设备同步的是内容相对位置（章节 + 字符/元素偏移语义），不是物理页码——字体、视口变化后位置依然正确。笔记、书签、进度随账号同步。

## 二、三段流水线（架构模型）

```
导入时（一次性重活）                每次打开（应全部命中缓存）            跳转/翻页（O(1)）
─────────────────────            ────────────────────────            ──────────────────────
解析 EPUB/PDF/TXT                  样式指纹 → 缓存 key                 查页码表 → (章, 偏移)
规范化（字体/间距/结构）            读页码表（O(1) 随机访问）            只加载目标章 ± 邻章
预分页 / 切段  ←—— 关键            只渲染当前页                       渲染一页
建索引（目录/锚点/位置）           先画上次退出页位图                   动画只动 transform/opacity
全部落盘                           实况就绪后交叉淡入接管               进度防抖落库
```

要点：**贵的工作全部左移**。打开和翻页路径上不允许出现"测量"这个量级的操作。

## 三、「第一页跳九千页也丝滑」的第一性原理

单页翻页成本 O(1) 的前提是**完整页码表在第一次跳转前已存在**。Google 靠导入时的服务端计算满足这个前提。

行业实测参照（他人数据，非本项目测量）：

- Atrium（epub.js 栈）：全书预分页走一遍，24MB EPUB 约 2.8s；按"书籍身份 + 字体设置 + 舞台尺寸"缓存后同书重开 376ms。
- CrossPoint（嵌入式阅读器）：每个 spine item 首次阅读时生成含页 LUT 的二进制缓存，之后任意页 O(1) 随机访问，不再解析 HTML 或重新排版。
- EPub-InkPlate：页码位置存 `.locs` 文件，`std::map` 二分查找 O(log n)，按需计算 + 持久缓存。

### 本项目的源码证据（截至 develop 1f16c59）

**已经具备的机制**（`ReaderBookPageIndex.kt` / `ReaderPageCache.kt` / `ReaderLayoutPreparation.kt` / `ReaderPagination.kt`）：

- 按章分页：Compose `TextMeasurer` 分块测量切页，章节级缓存落盘（`reader-chapter-page-cache`）。
- 指纹失效：SHA-256 key 覆盖字体族/字重/字号/行距/字距/段距/边距/视口/密度/平台指纹/章节文本哈希/内嵌图身份/算法版本号——换任何排版参数即自然失效。
- 书级页码索引：`ReaderBookPageIndex` 按章存行（每章页数组），AtomicFile 按章 checkpoint（`.parts/{index}.bin`），全书完成后合并为快照，最多保留 3 份布局 LRU。
- 事务与校验：页区间连续性校验、文件身份 token（dev/ino/mtime/ctime）防缓存下暗改、写失败回滚内存行。

**结构性缺口**：

- `record()` 的触发时机是"读到哪章记哪章"（visit-driven）。冷启动从第 1 页跳第 9000 页时，中间章的页数尚不存在，全局页号无法翻译成（章，偏移），必须先补算中间每一章（取章节文本 + 完整 TextMeasurer 测量）——这正是"不如谷歌丝滑"的原因：**不是渲染慢，是页码表还不全**。
- EPUB 路径（`EngineReaderScreen.kt` / `ReadiumEngine.kt`）走 WebView locator，按 spine item 装载；跨章装载超过 800ms 会出现"停一下再翻"（v2.0.4-rc.2 prerelease 文档自述的已知边界）。

## 四、对照表

| 机制 | Google Play 图书 | 本项目现状（develop 1f16c59） |
| --- | --- | --- |
| 导入时重处理 | 服务端转换 + 预切页（事实） | 导入做解析与位置索引；**无全书分页预热** |
| 页码表 | manifest 即页码表，开箱完整（强推论） | 按需累积，冷跳远页需补算中间章 |
| 按章分页缓存 | 按段交付 | 已有且指纹完备（ReaderPageCache） |
| 打开速度 | 秒开 | EPUB 已做到"快照 + 200ms 淡入"观感秒进（1f16c59），排版 1s 级成本仍在快照下 |
| 上次页恢复 | 回到上次页面 | ReaderOpenSnapshot 已上线（PixelCopy→WebP，样式指纹命名） |
| 翻页手感 | 滑动即翻、不露白 | 1f16c59 已实现：先导航后播 140ms 动画、丢弃连滑 |
| 进度保存 | 防抖 + 账号同步 | 本地防抖；无云端同步（设计为私有自用） |
| 万页远跳 | O(1) 取片段 | 页码表不全时需补算；补全后同构 O(1) |

## 五、可选方向（本轮不实施，仅记录）

1. **导入期 / 首开后后台全书预热分页**：复用 `ReaderBookPageIndex` 现成的 checkpoint 机制，后台逐章 `readerPaginate` + `record`，全部完成后自动合并为快照。成本参照 Atrium 量级：分钟级、一次性、可中断、断点续跑（checkpoint 已天然支持）。
2. 预热按"当前样式指纹"计算；用户改字体/字号后指纹变化、缓存自然失效——这与 Google 换字号后重算页码的行为同构。
3. EPUB 远跳取决于 Readium 资源装载策略，不属于本仓库分页体系，需单独评估。
4. 任何性能结论须按 `AGENTS.md` 约定区分源码证据 / 自动化验证 / 设备实测；真机帧时间与开书耗时未测，不做数字承诺。

## 六、直接逆向 Play 图书：现状与选项

- **REA**（`github.com/morluto/rea`，MIT）：近期流行的逆向工程 MCP 平台，把 Ghidra / JADX / Frida / Hopper 桥接给 AI Agent 调用，支持 APK 反编译、资源解码、抓包解析，结论带证据分级（observed / derived / inferred）。可承担"直接拆 Play Books APK"的任务。运行前提：Node ≥ 22.23.4（本机为 22.22.2 / 24.15.0，需先安装新版 Node）。
- **本次尝试**：从 APKPure 直连下载 APK 被当前网络策略挡回（无响应文件），未取得样本。若继续需要先解决 APK 来源与 Node 版本两件事。
- **已有逆向项目**（第 1.2 节三个）已给出最关键的架构证据（manifest = 页码表、按段交付、加密方式）。继续拆 APK 的边际收益主要在客户端渲染与动画细节，对"秒开 + 丝滑跳转"这个问题的答案增量有限。
- 边界：以上仅用于架构理解；不涉及、也不协助绕过 DRM 获取付费内容。

## 七、本项目改造方案探索（源码级，未实施）

### 7.1 现状链路（源码证据，develop 1f16c59）

| 环节 | 现状 | 位置 |
| --- | --- | --- |
| 导入预处理 | 仅 TXT + NOVEL + 非滚动模式，且只预热"恢复位置那一章" | `ReaderViewModel.prepareImportedBooks` → `prepaginateBook` |
| 打开 / 切版 | 只分页"当前章 ± 1 章" | `ReaderScreen` 打开协程 |
| 页码状态 | `textPages` 按章累积；未分页章节计 0 页，全局总页数是**部分和** | `ReaderScreen` 的 `pageCounts / totalPages` |
| 跳转 | 文本书按**字符偏移**定位（`ReaderScrollIndex` 前缀和，O(log n)），到达后分页目标章；`seekGlobal(page)` 仅用于 raster（漫画/PDF） | `ReaderScreen.seekProgress`、`ReaderScrollIndex.kt` |
| 页码表持久化 | `ReaderBookPageIndex` 已实现按章 checkpoint / 合并快照 / 指纹 / 区间校验，但 `readerBookPageIndex()` **无任何调用点（死代码）** | `ReaderBookPageIndex.kt`；全仓 grep 确认 |
| 后台任务 | 已有 WorkManager 范式（`CloudBackupWorker`、`AiSpeechConversionWorker`） | `CloudBackupAutomation.kt`、`AiSpeechAutomation.kt` |
| 页脚 | 显示"本章 X / Y 页"，不是全局页码 | `ReaderScreen` 页脚文案 |

结论：**与 Google 的差距不在跳转算法**——字符偏移定位已经等价于 Google 的内容相对位置（这也是跨设备同步稳定的前提）；差距在"页码表是否提前算全"和"全局页码是否存在"。

### 7.2 分阶段方案

- **Phase 0 测量（先行）**：同一本书埋点测冷跳远章的四段耗时（章节文本加载 / 分页（缓存命中与未命中）/ 渲染 / 恢复机制等待）。没有这组数据，任何优化都是猜测。
- **Phase 1 接线（小）**：把 `readerBookPageIndex()` 接回阅读路径：打开时 `restore()`，分页完成时 `record()`，暴露 `totalPages` 与前缀和。即使不预热，重开已读过的书也能立刻得到完整页码表。
- **Phase 2 后台预热（核心）**：WorkManager 低优先级任务，按当前样式指纹逐章 `readerCachedChapterPages` + `record`；checkpoint 天然支持断点续跑，完成后自动合并快照。触发时机：导入结束、首次打开后闲置、字体/字号变更后。
  - 约束：交互即取消、逐章 `yield`、低优先级调度、只预热当前指纹、可选用充电/闲置条件。
- **Phase 3 全局页码**：页脚改"第 X / Y 页"，文本书增加按页跳转（页码 → 章节前缀和二分）。
- **Phase 4 EPUB 路径单独评估**：Readium/WebView 的预装载是另一套成本模型，不与文本分页表方案混在一起。

### 7.3 改动量评估（基于代码结构，非工期承诺）

- Phase 1：ReaderViewModel / ReaderScreen 各十行级，主要是生命周期接线。
- Phase 2：新增 1 个 Worker/调度文件（参照 `AiSpeechAutomation` 形态），复用现有 checkpoint 机制，约 150–300 行。
- Phase 3：页脚、滑块、跳转函数，约 50–100 行。
- 合计约 5–8 个文件、数百行。真正的难点在并发与取消语义，不在行数。

### 7.4 风险清单

| 风险 | 机制 | 缓解 |
| --- | --- | --- |
| 预热与阅读争抢 CPU/IO → 翻页卡顿 | 共用 TextMeasurer 与 IO 路径 | 低优先级调度、逐章 yield、交互即取消 |
| 缓存膨胀 | 索引上限 4MB × 3 布局 + 章节页缓存 | 只预热当前指纹；沿用 3 份 LRU 清理 |
| 锁竞争 | `bookIndexIo` / `cacheIo` 与阅读路径共用 | 批量合并写入，避免在翻页关键路径抢锁 |
| 索引抖动 | preparedToken / 文件身份变化导致整表失效 | 预热前检查，失败即停，不重试风暴 |
| 语义变化 | 页脚"本章"改"全局"、滑块含义变化 | 文案明确；批注与朗读仍用偏移锚点，不受影响 |
| 首次打开无收益 | 预热尚未跑完 | 预期管理：首开仍依赖上次页面快照 |
| 回归保护弱 | 项目已移除自有单测 | 为索引/预热补最小回归测试（数据一致性属于该范围） |

## 八、翻页丝滑度：帧级对比（源码证据 + 工程推断，未做设备测量）

### 8.1 谷歌的翻页为什么"零成本"

- 重排 EPUB 被切成列（CSS multicolumn）后，一页 = 一列；翻页 = 滚动一屏宽度。**翻页路径里没有任何排版动作**。
- 翻页动画作用在已绘制好的表面（图层/位图）上；卷曲是着色器效果，不重新绘制正文。
- 相邻资源预载是行业通行做法（Readium 的 ViewPager 即预载相邻 spine item）。

结论：Google 的翻页是**合成器操作**——一页的绘制成本在翻页发生之前就已支付完毕。

### 8.2 本项目翻页时在帧里做了什么

**文本路径（`ReaderPageTurn.kt`）**

- `AnimatedContent` 同时保留**两张活页面**：进出两页都是真实 `content()` 组合，翻页期间每帧绘制两页正文，进入页还要在首帧**完整体局**。
- `CURL` 样式下 `readerPaperFold` 每帧对正文执行 `drawContent()` **最多 3 次**（正面裁剪、镜像背面裁剪、折痕），并**每帧新建** 4 个 `Path` 与多个渐变 `Brush`。
- 即：翻页帧预算 = 文字排版 + 多份正文绘制 + 路径/渐变分配。60Hz 的 16.6ms、120Hz 的 8.3ms 都很难稳住。

**EPUB 路径（`EngineReaderPageTurn.kt`）**

- 架构本身是对的（位图覆盖 + `translationX/Y` 合成），但**翻页起播被导航门控**：PixelCopy 抓帧（约 1 帧）→ `session.next()` → 等 `session.location` 变化 → **再等 2 帧** → 才开始 140ms 补间。
- `drag()` 在 `ready` 之前把 `progress` 固定为 0——手指拖动的最初几百毫秒画面不动。这是"跟手感"差距的直接来源，**不是掉帧**。

### 8.3 差距的本质

| | Google | 本项目 |
| --- | --- | --- |
| 翻页动作 | 两张**已绘制**表面位移 | 文本路径：**在翻页过程中**完成布局与绘制 |
| 起播时机 | 手势第 0 帧 | EPUB：等导航 + 2 帧；文本：等首帧布局 |
| 每帧分配 | 无 | 文本路径每帧新建 Path/Brush |

所以即使帧率够，观感仍是"起手不动、慢半拍"，而不是单纯掉帧。

### 8.4 可执行的改进（按收益排序，未实施）

1. **文本路径改位图翻页**：抓当前页位图 → 动画只动位图 → 目标页在下方预先布局；`CURL` 对位图做折页（复用 EPUB 路径对 `readerPaperFold` 的用法）。
2. **目标页预布局**：空闲时用现有 `TextMeasurer` 预先测量下一页，翻页首帧不再支付布局成本。
3. **帧内零分配、零重排**：动画进度只在 `graphicsLayer`/`drawWithContent` 的 draw 阶段读取；`Path`/`Brush` 预先构造。
4. **EPUB 路径削减门控**：位置变化后立即起播（2 帧等待改为超时兜底），`EXIT_MILLIS` 由 140ms 调到约 110–120ms；拖拽阶段允许位图从第 0 帧跟手，未就绪时用"旧页继续跟随 + 到位后回弹"替代"原地不动"。
5. **先测量再改**：用 JankStats/Perfetto 记录每次翻页的掉帧数与"松手 → 新页首帧"延迟，作为验收基线（符合 `docs/performance/` 的约定）。

## 参考来源

- Google Play Books 合作商文件处理与页数：https://support.google.com/books/partner/answer/3297415
- EPUB 文件要求（Google 官方）：https://support.google.com/books/partner/answer/3316879
- Play Books 转换行为记录（预检视角）：https://www.thenovelkit.com/resources/preflight-for-google-play-books
- EPUB 上传失败与转换：https://ostechnix.com/fix-epub-processing-error-google-play-books/
- google-play-book-downloader（TS/Bun，wire format 证据）：https://github.com/kuchingneko28/google-play-book-downloader
- google-play-book-downloader（Python，manifest 格式）：https://github.com/leptoid/google-play-book-downloader
- REA 逆向平台：https://github.com/morluto/rea
- Readium CSS 多栏分页模型：https://readium.org/css/docs/CSS03-injection_and_pagination.html
- foliate-js 分页器（iframe + columnize + expand 测量栏数）：https://deepwiki.com/johnfactotum/foliate-js/3.1-pagination-system
- CrossPoint 按章二进制缓存 + 页 LUT：https://deepwiki.com/daveallie/crosspoint-reader/5.5-epub-reader-activity
- EPub-InkPlate 页码位置系统（.locs + 二分）：https://deepwiki.com/turgu1/EPub-InkPlate/4.1-page-location-system
- Atrium 全书预分页与缓存实测数据：https://github.com/gandolh/atrium/blob/main/corpus/wiki/reader.md
- 浏览器端阅读器工程实践（窗口化渲染、位置即内容偏移、动画合成）：https://www.ileafsolutions.com/insights/rendering-a-book-in-a-browser-without-fighting-the-browser
- 本项目当日改动记录：`release/PAGE_TURN_INSTANT_OPEN_PRERELEASE.md`、`docs/performance/2026-10-24-page-turn-instant-open.md`
