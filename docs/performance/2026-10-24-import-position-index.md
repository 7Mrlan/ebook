# 导入卡死与开书位置索引

日期：2026-10-24。基线：`e189d09`（2.0.0-rc.2）。用户报告：导入《诡秘之主》十几分钟仍停在书卡上的“准备阅读位置索引”。

## 现象与关系

RC2 为了让“每次进入不必重建索引”在导入事务里预建全书位置索引。用户反馈的卡死正是这一步：导入永远停在那个阶段，书也不进书架。因此本条同时决定“导入是否完成”和“开书是否需要等待”两件事。

## 根因

`DocumentImporter` 在 `StagedDocumentImport` 事务内调用 `ReadiumEngine.prepare`，最终落到 Readium 3.4.0 的 `EpubPositionsService`（被 `CachedPublicationPositions` 包装，未命中缓存时转调）。

用 1430 章、约 20KB/章的合成 EPUB 在 Robolectric 下复现：

| 阶段 | 结果 |
| --- | --- |
| `inspect`（解析 OPF/目录） | 280 ms |
| `cover`（取封面图） | 48 ms |
| `prepare` 内 publication 打开 | 41 ms |
| `prepare` 内 `positionsByReadingOrder()` | 600 s 超时仍未返回 |

线程 dump 显示所有 `DefaultDispatcher` 工作线程空闲，主线程停在 `runBlocking`：协程被挂起后没有任何线程唤醒它。所以这不是“慢”，而是这条路径永不完成。`open()` 里同样先 await 同一索引，navigator 的 `createRenditionState` 内部还会再 await 一次，开书被同一条路径挡住。

## 修改

- 新增 `reader-engine/.../ArchivePositionIndex.kt`：只用 ZIP 中央目录里的条目长度算全书索引，每 1024 字节一个 position，成本是 O(spine 项数)，不解码任何正文；按 Readium 的 locator 约定给出 `progression`、`totalProgression`、`position`。固定版式每项 1 个 position；条目缺失或长度未知时退化为 1 个 position，保证索引单调不跳。
- `ReadiumEngine`：位置服务装饰改为 `ArchivePositionIndex`；原 factory 只用于判断“该出版物是否提供位置”。删除 `prepare` 与 `CachedPublicationPositions`：不再持久化任何位置缓存，扫描本身就是毫秒级，同时省掉按来源身份/长度/修改时间失效的一整套逻辑。
- `DocumentImporter`：导入事务不再预建索引，导入耗时只与原文件复制、元数据与封面解析相关；进度文案从“准备阅读位置索引”改为“写入书架”。
- `open()` 仍在 IO 上预扫一次再由导航器取用，避免导航器在 Main 上等待。

## 验证

`ArchivePositionIndexTest`（5 例，Robolectric 仅因为 Readium 的 `Url` 走 `android.net.Uri`）：

- 1200 章长书：每章位置数由字节长度决定（4096 字节 → 5 个 position），2 s 预算内完成（防止有人把内容遍历塞回来）；
- position 全书连续、`totalProgression` 单调且末位小于 1；
- 固定版式每 spine 项 1 个 position；
- 压缩包条目缺失时仍给出单调索引；
- 用真实 parser 产出的 href（含 `%20` 百分号编码的 `c 0.xhtml`）验证 spine 路径与压缩包条目对齐，否则每章都会塌缩成 1 个 position。

一次性测量（临时脚本，已删除）：1430 章、60060 个 position，首次 27 ms，同会话后续 0 ms。旧实现在同一规模下 600 s 未返回。

命令与结果：

- `./gradlew :reader-engine:testDebugUnitTest` → 9 例全部通过。
- `./gradlew :app:testDebugUnitTest` → 1063 例，42 失败，3 跳过。失败集中在朗读/设置的 Compose 文案断言、`ReaderNarrationInteractionRobolectricTest` 超时、以及一个仍按 RC1 之前 `importEpub` 签名反射调用的旧测试；这些测试最后一次修改早于本轮（`c063601`、`f2f1f80`），RC2 提交时也没有执行单测，属既有失败，不是本轮引入。与本轮相关的 `ImportQueueRobolectricTest`（17）、`PendingImportQueueRobolectricTest`（1）、`DocumentImportTransactionRobolectricTest`（4）、`ReadiumEngineRobolectricTest`（1）、`FormatPositionPersistenceRobolectricTest`（3）全部通过。

## 限制

- 未做设备验收：WebView 初始化与首屏排版成本没有测量，不承诺“瞬时打开”的具体毫秒数，只确认原来挡在开书前的全书索引不再是瓶颈。
- 位置粒度沿用 1024 字节规则，与 Readium 自身的 EPUB 策略同源；中文 UTF-8 下每个 position 约 341 字，页码与百分比数值与旧版不可比（旧路径在该规模的书上从未完成过）。
- 旧版本写出的 `cacheDir/reader-positions` 不再使用，没有加清理逻辑。
- 未重跑 Release 构建；本轮只做编译与单元测试验证。
