# ERead / ebook 性能与代码质量审查

审查日期：2026-10-20（Asia/Shanghai）。审查基线：`9f421a401dee11b3f2ca40680f1be8d6b5ddffde`，Android 1.9.8。原仓库 `byonesheart/ERead`，后续仓库 [7Mrlan/ebook](https://github.com/7Mrlan/ebook)。

## 结论与边界

用户提供的 6 项性能判断全部有实际生产调用链支持，但部分表述需要限定条件。另确认 2 项独立的性能放大问题。建议先处理章节驻留内存，再处理阅读位置存储与云备份增量计算，然后处理朗读与缓存状态查询。

本文的性能问题是源码可证明的多余读取、重复计算或无界驻留；没有真机测量结果，不给出虚构的延迟、内存占用或提升百分比。P1 表示应优先解决的会话内存增长问题，并不表示已复现 OOM；P2 表示特定操作或规模下持续产生的额外开销。没有把大文件行数、未使用实现、一般性复杂度猜测直接算作性能缺陷。

本次只迁移仓库和审查，没有修改业务代码。以下代码链接固定到上述提交，便于后续重构时复核原始证据。

## 仓库交付

- 本地目录：`/Users/lanwenxing/Documents/code/ebook`。
- `origin`：`https://github.com/7Mrlan/ebook.git`，`main` 跟踪 `origin/main`。
- `upstream`：`https://github.com/byonesheart/ERead.git`，保留用于查询原项目更新。
- 原仓库目标分支 `main` 与 9 个标签已推送，完整提交历史保留；标签的 annotated-tag 对象及其 peeled commit 不重复计数。
- 目标仓库原本为空、可见性为 PRIVATE；没有覆盖既有分支，也没有修改可见性。
- Git 推送后的远端 `main` 与本地 HEAD 均为 `9f421a401dee11b3f2ca40680f1be8d6b5ddffde`；`git fsck --full` 通过。

## 已证实的性能问题

### F1 · P1 · 六章 LRU 无法约束整个阅读界面的章节驻留量

**原判断：成立。** 一次阅读会话持续跨章或用目录跳转多章时，早期正文、样式和滚动块仍被界面持有，缓存层的逐出不能使它们回收。

证据：[ReaderChapterStore.kt:29](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ui/ReaderChapterStore.kt#L29) 限制 store 的 LinkedHashMap 为 6 章；[ReaderScreen.kt:330](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ui/ReaderScreen.kt#L330) 的 `publishChapter` 又将 `loaded.text`、`loaded.styles`、`loaded.blocks`、准备后的 Chapter 发布到按全书长度建立的列表，并只增加 `readyChapters`。`document` 由 `remember(book.id)` 持有；当前章与邻章加载、滚动占位加载都会发布到这里。没有按阅读距离逐出 document 中重型数据的逻辑。

**影响：** 驻留对象随已访问章节总量增长，增加堆占用与 GC 压力；大书和长阅读会话具有内存耗尽风险。store 和 document 经常共享同一对象，不能说它们始终各复制一份正文。再次访问已被 store 逐出的章节时仍需重新读文件并构造数据，产生额外瞬时分配。

**现有保护：** 六章 store、同章加载 Mutex、后台样式/块构造、约 1,024 字符的滚动块、16 项 textLayouts 上限、按章磁盘分页缓存均已存在；这些保护没有截断 document 的强引用。

**方案：** 让 `ChapterProvider` 或统一章节缓存负责重型章节对象的所有权与逐出。界面只 pin 可见章、邻章及正在选区/跳转的章节；远章保留章节长度、页边界、块偏移等轻量索引。远章再次进入视口时重新加载。逐出时同步 ready 状态，避免正文释放后仍被标为可读。

**验收：** 用 30–50 个内容不同且带样式的章节连续跳转，比较第 5、15、30 章后的 GC 后堆与引用链，远章重型对象不再由 ReaderDocument 保活；回跳、跨章滚动、脚注、选区和模式切换仍正确。不能只测 store.size。

### F2 · P2 · 阅读位置保存触发整库 JSON 重建与写入

**原判断：成立，需要说明是整库结构数据，不是所有正文文件。**

证据：[ReaderViewModel.kt:603](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ReaderViewModel.kt#L603) 的 `progress()` 更新目标 Book 后走 `changed()`；[502](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ReaderViewModel.kt#L502) 取消旧任务、延迟 350 ms，再到 [536](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ReaderViewModel.kt#L536) 调 `repository.save(snapshot)`。[LibraryRepository.kt:57](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/LibraryRepository.kt#L57) 每次构造所有 books、annotations、settings；[130](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/LibraryRepository.kt#L130) 与 145 起包含全库章节、图片页引用、样式和脚注，随后写完整 `library.json`。

**影响：** 单本书的一次位置落盘，工作量取决于整个书架的结构数据和标注量。大量漫画页、EPUB 样式及标注会扩大 JSON 对象、字符串和 UTF-8 数组分配，以及磁盘写入量。

**现有保护：** 350 ms 防抖、IO 线程、saveMutex、跨 repository 共享锁和 AtomicFile。不能说每滚动一像素都立刻写磁盘，也不能直接断言主线程进行全量文件写入。正文主要在独立文本文件，JSON 保存路径和元数据。

**方案：** 第一阶段引入按 bookId 的 `ReadingPositionStore`，只写位置、进度和必要时间字段；图书结构、设置、标注走各自修改路径。读取时合并，并设计从旧 JSON 的一次性迁移与版本标记；避免旧位置字段在结构保存时覆盖新位置。若后续引入 Room，以独立 reading_position 表和按行 UPDATE 实现，不必等待全量数据库迁移才能消除当前开销。

**验收：** 同一书架中只翻 A 的页，记录落盘次数、写入字节、序列化分配量；B…N 的章节与样式不重新序列化。覆盖退出 flush、进程重建和旧数据迁移，确保最后位置不丢。

### F3 · P2 · 单书变化引起所有云备份书指纹重算

**原判断：成立；只要配置了云账户并有 cloudEnabled 本地图书即可，不要求自动备份开关打开。**

证据：[ReaderViewModel.kt:173](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ReaderViewModel.kt#L173) 监听整个 `state`，经 120 ms 延迟后调用 `cloudDirtyBookIds`；[CloudBackupAutomation.kt:121](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/CloudBackupAutomation.kt#L121) 为每本 `cloudEnabled && !cloudOnly` 的书计算指纹。[101](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/CloudBackupAutomation.kt#L101) 起重新序列化整本书结构、筛选全库标注、序列化设置，并对去重后的本地资源路径调用 length/lastModified。

**影响：** 单次阅读变化的 CPU、分配与 stat 工作量扩大到整个已备份书架。每本书还筛选全库标注，进一步放大标注量的影响。

**现有保护：** IO、collectLatest、120 ms 合并、单书路径去重、content URI 跳过本地属性查询；指纹忽略 lastReadAt/cloudBackupAt，不含全局 readingSeconds，但这些状态变化依旧会触发计算。此路径不读取图片/PDF 全内容，也不代表所有图书会重新上传。

**方案：** 按 bookId 缓存结果，使用记录版本、标注版本、内容版本、相关设置版本作为输入。只有 A 进度变化就只失效 A；公共设置变化再失效相应阅读模式的书。外部文件变化保留打开时/周期性校验。将标注按 bookId 建索引，避免每书扫描全库标注。

**验收：** 给 writeBook 和属性读取加计数，更新 A 后 B…N 不执行重算；修改公共设置、标注、外部资源时仍准确标脏。现有“只有 A 判脏”的测试不等同于“只计算 A”。

### F4 · P2 · 朗读从末章开始仍先读取并持有全书正文

**原判断：成立，适用于非 raster 的文本小说路径。**

证据：[ReaderScreen.kt:652](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ui/ReaderScreen.kt#L652) 先 `importedBook.chapters.map` 读全部 textPath 并存到 speechTexts，661 才按 startChapter 构造播放片段，686 才开始播放。段落快进/后退和部分恢复路径也会重新走 startSpeechAt；正常 resume 成功的路径不会重复读取。

**影响：** 首次发声之前的读取量与整本小说总文本相关，并在界面保留完整文本；仅需末尾几章也要支付前文读取成本。不能将内部 TTS 的短 utterance 队列或 AI 两块预取当作输入文本已经按需加载。

**现有保护：** IO、逐章取消检查、重新启动时取消旧准备任务；音频预取有界。

**方案：** 控制器接收章节/片段提供器，当前章准备完即播放，后续章有限预取，完成后释放前章。角色连续性需要的前文单独用摘要/seed 索引处理。只将 map 改为 drop(startChapter) 不足以解决从书首播放时的整书等待和保留问题。

**验收：** 从末章启动时，首次 speech.start 前只读所需章节和必要摘要；从首章启动也不等待全书。记录读次数、首声延迟、存活字符量，并覆盖快进、停止、引擎切换与角色上下文一致性。

### F5 · P2 · 只更新云端阅读记录之前仍全量读资源算 SHA

**原判断：成立；原实现已避免大文件重传，剩余问题是本地重读与计算。**

证据：[CloudBackupService.kt:132](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/cloud/CloudBackupService.kt#L132) 先 materialize 章节；141 无条件 `CloudArchive.inspect(assetList)`，142 再算 `cloudBookContentIdentity`，144–145 才读旧 manifest 判断是否仅更新记录。[CloudArchive.kt:83](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/cloud/CloudArchive.kt#L83) 对各资源流读到 EOF 并哈希。[CloudBookIdentity.kt:38](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/cloud/CloudBookIdentity.kt#L38) 漫画身份还会读取页面资源。

**影响：** 不变的漫画图片常在两个阶段各读一遍；小说模式 PDF 在 inspect 至少全读原 PDF，身份阶段读提取文本。整书阅读记录很小，本地读取量却仍由全书资源总字节数决定。

**现有保护：** 资源按 canonical path 去重；漫画身份也缓存同路径 hash，因此不能说 PDF 按每页重复读整份。metadata-only 分支确实复用旧归档与 revision，避免重压缩和大文件上传。分块取消、IO、断点上传均应保留。

**方案：** 分离 `contentRevision` 与 `recordRevision`，持久化可信内容版本下的资源清单、摘要与 portable 内容快照。只改位置/标注/设置时复用未变资源摘要；资源发生变化时只重验相关资源并重建必要产物。对于外部可变文件、缺乏稳定版本的 content provider，保留完整哈希回退，不能仅凭大小相同就认定内容未变。

**验收：** 首次备份后只改位置，用 counting stream 统计本地读取字节；应避免重读原图/PDF，且保留原 revision。再改变一项资源，验证 hash 失效与归档一致性。现有复用 revision 测试没有约束本地读取量。

### F6 · P2 · AI 缓存徽标查询重新读全书并规划分段

**原判断：成立，但不是每次 Compose 重组都触发，也不是无条件全书规划。**

证据：[ReaderSpeechCacheStatus.kt:24](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ui/ReaderSpeechCacheStatus.kt#L24) 以内容、配置、角色和 revision 为 produceState key；目录打开或 key 变化后，28 调 chapterCacheStatus，再于 29–30 读全书确定 readable。[AiSpeechCache.kt:62](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/AiSpeechCache.kt#L62) 对全部章节重新规划/key hash，117 的 sourceDigest 再读正文，完整章节还会重新原子写 manifest。

**影响：** 有缓存目录且配置存在时，普通 textPath 章节一次刷新通常包含规划、源摘要与 readable 三轮全书读；开启角色提示还增加一轮前缀角色扫描。这是源码调用次数，不是实测磁盘耗时。全局 revision 在某本书完成章节/任务时更新，目录保持打开时会再算，其他书的事件也可能触发当前书刷新。

**现有保护：** 只在目录面板调用，key 不变不重算；无缓存目录时 chapterCacheStatus 快速返回，不规划全书，但 UI 的 readable 仍全书读取；config 为 null 不走当前配置规划。深层有 IO 和取消检查，外层 readable 同步循环缺少逐章取消检查。

**方案：** 复用已有章节 manifest，建立按内容/配置/角色/源版本失效的完成索引与 readable 标记；生成、编辑、删除、配置变化按受影响章更新。查询不应重复改写未变 manifest。对旧索引或无法确认来源版本时再做校验，保留“源文本变更后徽标失效”的现有语义。

**验收：** 单章完成后只重验该章，未相关书目录不刷新全书；覆盖无缓存、部分缓存、完整缓存、配置/角色切换、文本修改、删除及取消。不能只测徽标绘制。

### F7 · P2 · 角色音色连续朗读反复扫描书首，累计工作量呈平方增长

**新增问题，独立于打开目录。** 触发条件是 AI 朗读开启 rolePromptEnabled，并连续完成多个章节。

证据：[AiReaderSpeech.kt:259](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ui/AiReaderSpeech.kt#L259) 每章结束等待 `recordChapterCompletion`；[AiSpeechCache.kt:106](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/AiSpeechCache.kt#L106) 为当前章单独求 seed；[AiSpeechBatch.kt:70](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/AiSpeechBatch.kt#L70) 每次从 `0..chapters.max()` 重新读章、规划角色。

**影响：** 从书首连续完成 N 章，单这一步累计扫描 `N(N+1)/2` 个章节，且位于下一章继续播放之前。它不是必要的首次上下文推断，而是已播放过程中的重复重建。

**现有保护：** IO、逐章/planner 取消；角色提示关闭时 seed 直接返回空；中途首次启动需要前文上下文有功能理由。

**方案：** 把当前播放 planner 已知的章首/章末 seed、已生成 chunk keys 交给完成记录；或保存按内容与角色身份失效的前缀 seed 索引，从最近有效点继续。正文前文编辑时使后继相关 seed 失效，避免角色串错。

**验收：** N 章连续播放的 seed 读取/规划次数呈线性增长；跨章角色、段中起读与前文编辑失效仍正确。音频预取命中率不能替代此指标。

### F8 · P2 · 批量备份每本变化书都两次拉取全部云端 manifest

**新增问题。** 云端有 C 本书，本轮有 B 本变化书时，现有稳定 catalog 路径就会产生约 `2×B×C` 次 manifest GET，尚不计 preflight/publish 的其他请求。

证据：[CloudBackupAutomation.kt:260](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/CloudBackupAutomation.kt#L260) 顺序处理候选书；[295](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/CloudBackupAutomation.kt#L295) 与 304 分别在获取书锁前后 `service.list(account)`；[CloudBackupService.kt:243](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/cloud/CloudBackupService.kt#L243) 每次顺序取全部 ids 的 manifest，没有条件缓存。

**影响：** 首次批量备份或修改公共设置导致多书变更时，高延迟 WebDAV 的无关 metadata 往返显著扩大；即使只是更新位置，也要重复两轮全云书单读取。

**现有保护：** 干净书与暂停书提前返回，不执行该链；20 s + KEEP 合并自动任务；封面按 revision 已缓存。锁后第二轮有正确性目的：等待锁后必须重新验证源身份、目标 ID 和冲突授权。

**方案：** catalog 提供冲突匹配所需索引，或为 catalog/manifest 引入 ETag 与条件缓存；锁后验证版本，只重新读取发生变化且与匹配相关的 manifest。不能直接删除第二次检查，也不能整轮无条件沿用旧授权。

**验收：** mock CloudTransport 记录请求数和字节，变化 B 本时不再对所有 C 本做两遍无条件 GET；保留锁等待期间远端改变、同名冲突、别名变化及配置切换测试。

## 限定场景的候选优化

**非 seekable 的关联 PDF：源码可证明每页回退复制，真实 provider 性能尚待验证。** [DocumentSource.kt:30](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/data/DocumentSource.kt#L30) 对 pipe/asset slice 等不能直接提供完整可 seek FD 的来源回退临时整文档复制，70–77 渲染后删除；[ReaderImagePage.kt:176](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ui/ReaderImagePage.kt#L176) 每个未命中页面单独进入这一过程。N 个新页面可能产生 N 次整 PDF 复制。

此项不适用于普通本地文件或可 seek 的 provider，不应泛化为“PDF 每页都复制”。若目标用户确实使用这类 provider，可在阅读会话复用一次适配后的临时文件，按源 identity 失效并在关闭时清理。先用 pipe provider 统计 10 个不同页的复制字节，确认实际频率后再排期。位图已有约 12 MiB LRU、并发 2、像素上限，不存在足够证据支持“所有图片无限缓存”的笼统判断。

## 代码质量建议的复核

### Q1 · 职责集中：成立，行数只是信号

ReaderViewModel 1,928 行、ReaderScreen 1,537 行与用户给出的数值一致。实际问题是进度、云备份、编辑事务、朗读任务与界面布局状态横跨同一宿主，多条路径争用相似输入但独立重建结果。

建议按数据所有权逐步抽离：`ReadingPositionStore` 管位置落盘；`ChapterProvider` 管章节重型对象与窗口；`SpeechSession` 管准备、预取、停止和错误；云端指纹由按书版本索引维护。界面订阅所需状态，避免仅把同一份共享可变状态搬到多个文件。优先随 F1–F6 的修改抽离，不做没有行为收益的全项目重写。

### Q2 · 读失败转空正文：成立，属于正确性与可维护性

[ReaderScreen.kt:655](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ui/ReaderScreen.kt#L655) 将 readText 异常变为空串；880 的备用读取也同样处理。合法空章、缓存丢失和读取失败无法区分。分页系统 TTS 随后在 669–675 用旧 pageSnapshot 的 page.end 对空串/变短文本 substring，可能抛越界异常；准备协程没有将这类失败转换成 speech.error。AI/滚动路径可能静默跳过失败章。

方案：加载结果区分成功、空章与失败；准备层错误进入可见、可恢复状态并释放会话；CancellationException 单独抛出。分页快照与文本不一致时重建或报错，不能仅将下标 clamp 后静默省略内容。当前逐章 ensureActive 在 runCatching 外，不能笼统说这处吞掉所有协程取消。

验收：排版后注入 IOException/文件变短，系统分页、滚动、AI 三种路径不发生未处理异常、不静默跳章，停止与重试状态可恢复。

### Q3 · 异步布局状态分散：成立，但尚不据此断言已有竞态缺陷

[ReaderScreen.kt:233](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ui/ReaderScreen.kt#L233) 起维护 layoutGeneration、prepared/restoredGeneration、reflowing/restoring、activeLayoutKey 等状态。多个条件组合出现在布局、恢复、滚动同步和进度回写处，后续修改容易遗漏约束。

方案：围绕布局任务建立 `Loading / Paginating / Restoring / Ready / Failed` 等明确阶段，携带 book/content/layout token 与恢复位置；过期结果保护、owner identity 与取消检查继续保留。不要用一个布尔 ready 替换现有 generation。以快速切换书籍、字体、模式、跳转及取消的现有交互测试约束迁移。

### Q4 · 整书页索引未接入生产：成立，但不是性能缺陷

[ReaderBookPageIndex.kt:47](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/main/java/com/eyue/reader/ui/ReaderBookPageIndex.kt#L47) 的构建函数在 main 源码只有定义。readerCachedChapterPages 的 bookPageIndex 默认 null，ReaderScreen 两处调用均未传；进度路径也不传。

更关键的是 [ReaderScreenBookPageIndexRobolectricTest.kt:140](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/src/test/java/com/eyue/reader/ui/ReaderScreenBookPageIndexRobolectricTest.kt#L140) 明确断言不开全书 index，只准备当前和邻章。因此保留实现属于维护面与命名误导问题。确认未来是否需要精确全书页码；无需求则删除未使用实现及专属测试，有需求再设计后台增量接入。不能为了“有现成优化”就恢复开书全书分页。

## 技术升级与实施顺序

1. **先留一份可比较基线，再修 F1 与 F2。** 开书与连续跨章用 Macrobenchmark，heap dump/分配与 I/O 计数补足它不能直接证明的驻留与读取量。无需先建设完整基准平台才开始修明显的引用和访问问题。
2. **F3 与 F5 一起梳理版本边界。** 先有明确的内容版本、记录版本和外部源失效规则，再缓存摘要；避免把省 I/O 换成错误复用旧内容。
3. **F4、F6、F7 合并共享规划产物。** 章节提供器、朗读片段、角色 seed、完成索引共享可失效结果；UI 徽标只查索引，不重新执行生成流水线。
4. **F8 独立处理云端 metadata 缓存与索引。** 保持并发冲突协议与锁后新鲜度校验，不用削弱一致性换少量请求。
5. **Room 是可选的增量存储实现，不是所有优化的前提。** 如果需要多实体更新、查询与事务，按 books/chapters/positions/annotations 等拆表，用单书/单行更新；DAO 的 Flow 也要检查观察粒度，不能以为迁入数据库后自动没有无关重算。[Android Room 异步查询文档](https://developer.android.com/training/data-storage/room/async-queries) 说明表内其他行更新也可能触发 observable query 重跑。
6. **评估 R8 与 Baseline Profiles。** [app/build.gradle.kts:19](https://github.com/7Mrlan/ebook/blob/9f421a401dee11b3f2ca40680f1be8d6b5ddffde/app/app/build.gradle.kts#L19) 当前 release `isMinifyEnabled = false`。在独立分支开启与现有 AGP 8.9.2 兼容的 R8/资源收缩配置，针对 PDFBox、反射、序列化和发布功能验证 keep rules；随后为开书、翻页、目录、朗读准备等稳定关键路径生成 profile，并用 release/profileable 构建测量。R8 与 AOT 不能消除上述算法性的重复 I/O。[R8 官方说明](https://developer.android.com/topic/performance/app-optimization/enable-app-optimization)、[Baseline Profiles 官方说明](https://developer.android.com/topic/performance/baselineprofiles/overview)。

没有证据支持为这些问题替换 Compose，或引入 Rust/C++。当前主要成本来自持有范围、数据访问粒度和重复规划；换 UI 框架或语言不会自动改变调用链。

建议性能场景：30–50 章长会话的 GC 后驻留量；从末章朗读的首声前读取数；单书翻页的持久化字节和其他书重算次数；单章 AI 缓存完成后的全书读取数；大漫画/PDF 仅记录备份的资源读取字节；批量备份 manifest 请求数。先记录基线，再为对应修复设结构性约束和可接受回归阈值，不预先承诺未经测量的百分比。[Android 性能基准官方入口](https://developer.android.com/topic/performance/benchmarking/benchmarking-overview)。

## 没有纳入缺陷的判断

- 未证明普通开书会读取/分页整书：生产有按章加载和按章磁盘缓存，启动测试也约束不读取远章。
- 未证明每次进度变化重新上传整书：现有云服务会复用归档，问题是复用判定前的本地成本。
- 未把“部分 AI 缓存时整章重做”直接算缺陷：已有明确契约测试要求该行为，缺块续传是可另行评估的行为改变。
- 未发现足够证据支持“取消后继续重试/清理后缓存复活”：现有取消检查、临时文件清理、generation 屏障和请求并发上限需要保留。
- 未因 Compose、Kotlin 或单个类行数直接推断性能差。

## 验证记录

- 仓库迁移：远端 main SHA 与本地 HEAD 一致；9 个标签推送完成；Git 对象完整性检查通过。
- 静态审查：三个独立领域只读审查后，由主审复核实际调用链和限定条件；没有合并纯猜测的性能结论。
- 现有测试：使用 Android Studio 自带 JDK 21、Android SDK 35 和项目 Gradle 8.11.1 Wrapper 执行 `:app:testDebugUnitTest`，最终 `BUILD SUCCESSFUL`。XML 汇总为 122 个测试套件、910 个用例，其中 907 个通过、3 个跳过、0 个失败、0 个错误。首次尝试因 Maven 下载 PDFBox AAR 超时失败；增加网络超时后重试完成。测试摘要另存于同目录 `test-summary.json`。
- 以上通过的是现有单元测试（含 Robolectric），没有执行设备端 instrumentation 测试。现有测试通过不代表本文指出的性能问题被覆盖，修复验收仍应采用各项给出的读取/分配/请求计数与性能测量。
- 3 个跳过项为可选真实 MOBI/Gutenberg 语料测试：`readsOptionalOfficialGutenbergCorpus`、`optionalRealMobiWritebackUsesAnIsolatedCopyAndPreservesEveryOtherChapter`、`realGutenbergMobiUsesTitlesFromItsNativeIndex`；未将它们计入通过数。
- 真机/模拟器性能基准：本次未执行，因此没有实测帧时、峰值内存或提升幅度结论。

另：Git 迁移不等于发布身份迁移。当前应用更新清单及下载地址白名单仍指向 byonesheart/ERead；后续若以你的仓库发布独立版本，应在发布配置工作中统一处理。此项没有被列为性能缺陷，也未在本次擅自修改。
