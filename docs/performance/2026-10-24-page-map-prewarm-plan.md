# 页码表接线与空闲预热：实施计划（待确认，尚未改代码）

日期：2026-10-24。分支：`develop` @ 1f16c59（与 origin/develop 完全一致）。性质：底层数据层改动，**不含翻页动画与渲染改动**（那部分留给用户后续设计）。

> 状态（2026-10-24 晚）：A1+A2 **已实施**，编译 / lintVitalRelease / assembleRelease 通过；A3 空闲预热按用户选择**未实施**。实施与对抗性审查记录见 [页码表接线记录](2026-10-24-page-map-wiring.md)。

## 先说结论：不是"完全正向、零风险"

三块改动的风险等级不同，不能打包承诺：

| 改动 | 风险 | 说明 |
| --- | --- | --- |
| A1 页码表接线 | 低 | 纯增量：创建/恢复索引、把已有分页结果记录下来。不改现有渲染与跳转逻辑 |
| A2 全局页码 | 低 | 合并页数 + 页脚文案。属于 UI 文案级改动 |
| A3 空闲预热 | **中** | 与阅读争抢 CPU/IO——如果调度不当，**会让翻页变卡**，与目标相反 |

因此建议拆成两轮：本轮只做 A1+A2（可见收益、可随时回滚），A3 单独一轮并加约束或先测量。

## 一、现状证据（源码，develop 1f16c59）

- `ReaderBookPageIndex` 已实现按章 checkpoint、合并快照、SHA-256 指纹、页区间校验、3 份 LRU 清理，但 `readerBookPageIndex()` **全仓无调用点**（死代码）。
- `ReaderScreen` 的 `pageCounts` 只统计会话内已分页的章节，未分页章计 0，所以 `totalPages` 是部分和；页脚显示"本章 X / Y 页"。
- 打开与切版只分页"当前章 ± 1 章"（`ReaderScreen` 打开协程、切版协程）。
- 导入预排版 `prepareImportedBooks` 仅 TXT + NOVEL + 非滚动，且只预热恢复位置那一章。

## 二、方案

### A1 页码表接线（低风险）

1. 在 `ReaderScreen` 按 `(book.id, currentLayoutKey)` 创建 `readerBookPageIndex(...)`（`produceState`，`raster`/滚动模式跳过）。
2. 恢复后把索引页数镜像进 Compose 状态（`indexPageCounts`），供页脚与计数使用。
3. 打开路径与切版路径的 `readerCachedChapterPages(...)` 传入索引；分页完成自动 `record()`（该方法已内建校验与原子写）。
4. `ReaderBookPageIndex` 增加只读访问器：`pageCount(index): Int?`、`pageCounts(): Map<Int, Int>`、`enabled`。

### A2 全局页码（低风险）

1. `pageCounts` 合并：会话内页数优先，空章回落到索引页数（仅分页模式、非 raster）。
2. 全书页数齐全时，页脚（含阅读悬浮条与底部面板两处文案）显示 `第 X / Y 页`；否则保持 `本章 X / Y 页`。
3. 滑块与进度计算逻辑不动（文本路径仍用字符偏移进度，语义更稳）。

### A3 空闲预热（中风险，建议单独一轮）

1. 当前章与邻章就绪并停顿 2s 后，按"距当前章由近到远"逐章分页并 `record`。
2. `reflowing` / `restoring` / 面板打开期间暂停；每章 `yield` + 16ms 间隔；离开阅读页自动取消。
3. 字体/字号/边距/视口任一变化 → 指纹变化，本轮预热自然作废（由索引 identity 保证不串用）。

## 三、风险矩阵（逐项）

| 改动 | 可能引入的问题 | 概率 | 影响 | 兜底 |
| --- | --- | --- | --- | --- |
| A1 创建索引 | 开书多一次 IO（1420 章约 1400 次 stat + 可能读一次 ≤4MB 快照） | 确定发生 | 开书增加数十 ms（IO 线程，不阻塞主线程） | 只在视口就绪后创建；可随时去掉 |
| A1 记录 | 每章一次 AtomicFile 写；与 `cacheIo` 共用锁 | 中 | 翻页时若恰好写入，可能多等一次小文件写 | 写入在 IO 线程；失败静默放弃 |
| A1 记录 | 文本被编辑后文件身份变化 → 索引 `invalid` | 低 | 该次会话不再记录（安全降级） | 校验已有，不会写错 |
| A2 合并页数 | 索引与会话页数短暂不一致 → 页脚总数跳变 | 低 | 观感 | 布局变化时两者同时清空；identity 校验兜底 |
| A3 预热 | 与翻页争抢 CPU → 掉帧（与目标相反） | **中高** | 阅读手感变差 | 2s 停顿才启动、逐章让出、交互即暂停 |
| A3 预热 | 电池/发热（1430 章 × 数十至数百 ms） | 中 | 耗电 | 只在阅读前台、可取消；或改为仅充电/息屏 |
| A3 预热 | 与阅读路径重复分页同一章，共享锁 | 中 | 偶发翻页变慢 | 预热前检查 `hasChapter` 与 `paginatedChapters` |
| A3 预热 | 换字体后全部作废 | 确定 | 白算 | 属预期；按指纹隔离，不影响正确性 |

## 四、不做的事（边界）

- 不改 `ReaderPageTurn.kt` / `EngineReaderPageTurn.kt`——翻页动画与视觉归用户设计。
- 不改 EPUB/Readium 路径、不改缓存 key 与分页算法版本、不改导入流程。
- 不新增后台常驻服务；A3 若实施也只在阅读前台运行（或按用户要求改为 WorkManager + 充电/息屏约束）。

## 五、验证与回滚

- 静态验证：`./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain`（本机需 `-Dorg.gradle.vfs.watch=false`，且需在非沙箱环境执行）。
- 项目已移除自有单测（AGENTS.md），运行期回归**只能靠设备验收**；本轮不声称任何帧率或耗时数字。
- 回滚：单次提交，`git revert` 即恢复。
