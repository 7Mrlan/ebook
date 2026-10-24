# 整书页码表接入（第一批：接线与全局页码门槛）

日期：2026-10-24。分支：`develop`（基线 1f16c59，v2.0.4-rc.2+build.48）。范围：**A1 页码表接线 + A2 全局页码门槛**；不含空闲预热（A3）与翻页动画。

## 背景与需求确认

- 台账 Q4 原记录"整书页索引未接生产；先确认需求，不能直接接入开书全书排版"。本轮用户明确要求接入，但选择不做预热——需求已确认，边界仍是"不在开书时排版全书"。
- 方案与调研依据见 [Google Play 图书调研](../research/2026-10-24-google-play-books-instant-open.md) 第七节；风险矩阵见 [实施计划](2026-10-24-page-map-prewarm-plan.md)。

## 改动

1. `ReaderBookPageIndex` 增加只读访问器：`pageCount(index): Int?`、`pageCounts()`。不暴露可变状态，避免外部误改索引。
2. `ReaderScreen` 按 `(book.id, currentLayoutKey)` 创建索引（仅分页模式、非 raster）；恢复后把页数镜像为 Compose 状态 `indexPageCounts`（索引本身不可观察）。
3. 打开/切章的 `prepare()` 把索引传入 `readerCachedChapterPages`，分页结果由既有 `record()` 自动持久化；每章完成后更新镜像。
4. `pageCounts` 合并：本会话页数优先，未在本会话排版的章节回落到索引页数；滚动模式与漫画/PDF 保持原行为。
5. 页脚（悬浮条与底部面板两处）：仅当全书每章都有页数时显示 `第 X / Y 页`，否则保持 `本章 X / Y 页`——不显示会随阅读增长的总数。

## 对抗性审查（发现与处理）

- **旧布局索引串用（已修）**：`produceState` 在 key 变化时保留旧值直到新生产者完成，这段窗口里 `prepare()` 会拿旧布局的索引去 `record` 新布局的页码，而 `record()` 用索引自身的 settings 计算缓存 key——会把页数写进错误指纹。修复：生产者启动时先 `value = null`。
- **切版路径有意不传索引**：阅读模式切换时用 `requestedSpec` 排版，而索引仍属旧布局；传入同样会造成 key 错配。改由新布局索引创建后的回填逻辑补齐。
- **回填守卫**：仅对 `paginatedChapters` 中的章节回填索引；布局变化时该集合与 `textPages` 同时清空，旧页无法跨指纹写入。
- **删除未使用 API**：一度新增的 `enabled` 访问器无调用点，已删除，避免重演"整书索引长期未接线"的死代码问题。

## 验证

- `:app:compileDebugKotlin` ── BUILD SUCCESSFUL（48s）。
- `:app:lintVitalRelease :app:assembleRelease` ── BUILD SUCCESSFUL（144 tasks，5m18s）。
- 项目已移除自有单测（`AGENTS.md`），本轮**没有运行期自动化证据**；未做设备验收，不声称任何帧率、耗时或内存数字。

## 剩余限制（重要）

- 页脚 `第 X / Y 页` 需要全书每章都有页数。只做接线时，它会在全书被逐章排版过之后才出现；要"开箱即用"必须先做 A3 预热（本轮按用户选择未做）。
- 开书多一次索引创建 IO：约每章一次文件 stat，加上可能读取一次 ≤4MB 快照；全部在 IO 线程执行，主线程影响未测量。
- 索引容量沿用既有实现：20 万页上限、单文件 4MB、最多 3 份布局 LRU。

## 回滚

单次提交，`git revert` 即恢复。不改变缓存 key、分页算法版本、翻页动画与任何视觉样式。
