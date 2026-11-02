# 正文编辑实施记录

2026-11-02，用户授权开始计划、编码和代码对抗性审查。develop基线761f4b5。方案见../superpowers/plans/2026-11-02-editing.md，前置研究2026-11-02-editing-research.md。

当前进入B1：主Agent负责EPUB及接线；TXT源保真、云条件提交、持久草稿辅助独立并行。未完成构建/设备验收，未发布。

## TXT 原文保真映射

新增 `TxtSourceEdit.apply(originalBytes, oldChapters, replacementsByChapter, rule)`。先用与现有解析一致的 `TextParser.decode/split` 校验章节快照，再复刻解析器按目录正则分段和正文 trim 的边界，按章节序号把局部 UTF-16 编辑区间映射回原文；重复正文不会走全文 `indexOf` 猜位置。返回 `sourceBytes`、原章坐标的 `replacementsByChapter`（可传给 `TxtEdit`）及校验后的章节文本。

偏移映射会把 CRLF/CR 视作解析器的 LF，并记录回原始字符与字节边界；实际写出时只替换目标原字节切片，其他空白、换行、BOM 和编码字节保留。按 `TextParser` 编码顺序识别 UTF-8 BOM、UTF-16LE/BE BOM、无 BOM UTF-8、GB18030；新增内容严格编码，失败明确拒绝；写出后重新解码/解析并校验目标章节。旧章节与源文件不一致、区间重叠或结果不匹配时均拒绝。

修正无目录规则时也按 `TextParser.split` 对全篇执行 trim 的边界映射；字符归一化偏移表改为预分配 `IntArray`，源编码边界通过单个复用 `CharsetEncoder` 逐字符计算，避免每字符创建子串/编码器/字节数组。JBR 21 下将生产 `TextParser.kt`、`TextReplacement.kt`、`TxtSourceEdit.kt` 与临时探针直接编译运行通过：无目录正文 trim+CRLF、重复章节只改目标章、UTF-8 BOM、UTF-16LE BOM、GB18030 多字节偏移、陈旧快照拒绝和错误代理项拒绝均为 PASS。临时探针与 stub 已运行后删除，未加入仓库。随后已在 `ReaderViewModel.editBookText` 接入源 bytes 映射：首次编辑读取当前原件，后续编辑读取上一版预览的保真 `source.txt`，并校验当前章节快照；`TxtEdit` 和源映射共用同一组章内 replacement，预览章节取自源文件重解析结果且与位置/批注映射章节一致。`EbookSourceWriteback.txt` 现在按源字节写候选，并使用严格源编码解码和 byte hash 校验。未启动 Gradle 主构建；接线后的设备验收仍未做。

## 云端 manifest 冲突的显式恢复

记录更新与内容归档提交均使用观察到的 manifest ETag 条件写。若条件写发现远端变化，服务以 `CloudManifestConflictException` 结束上传并留下本地 conflict 标记；内容路径同时保留原 revision、归档和 checkpoint。`CloudBackupAutomation` 将该异常作为不可自动重试的失败结果输出 `KEY_MANIFEST_CONFLICT`，后续自动队列看到持久冲突标记会跳过该书，不会换用新 ETag 重基。

单书手动上传入口先在 IO 线程检查账号与冲突标记；发现冲突时弹出「使用此本地版本更新云端 / 取消」确认。确认前检查账号 identity、待办标记和本地书籍 fingerprint/contentVersion；确认后在书籍锁内再次校验本地已持久版本、账号与冲突标记，才通过 `discardPendingUpload(bookId, expectedIdentity)` 丢弃旧 checkpoint 并重新走现有上传入口。未授权的同名多副本流程保持原样，未清除其自动暂停标记。自动重试与定时备份都不能自行清除冲突标记。UI 接线代码已完成；尚未构建或设备验收。

## 外部原件可恢复提交

新增 `SourceRevisionTransaction`。`prepare(context, bookId, externalSource, oldPrivateSource, candidate, newSha)` 校验旧私有版本和目标候选 hash；外部源存在且不是旧私有文件本身时，先备份原件、确认其 hash 等于旧私有版本，再写 `PREPARED` journal。实例 API 为 `commitExternal()`、`rollback()`、`finish()`；恢复 API 为 `recover(context, books): List<String>`。

提交前重查外部 base hash，并确认候选仍匹配目标 hash。普通文件使用同目录 staging + move，SAF 使用 `rwt` 写入并读回验证；阶段通过 `AtomicFile` 持久记录 `PREPARED/WRITING/WRITTEN`。`finish()` 只在书架已持久化成功后调用，永久候选由调用方管理。启动恢复按书架 `sourcePath` 与候选路径/目标 hash 判断提交完成；否则外部现状仍为 target 时恢复有效备份，仍为 base 时不写，未知状态、路径不匹配或备份异常时保留记录并返回 issue，不覆盖外部新内容。

`recover` 限定扫描对应 `filesDir/books/{bookId}/source-transactions/{UUID}`，校验 journal 记录的私有路径处于该书目录内，并核对记录外部源仍属于当前书架记录。初次探测未指定JBR，系统java启动器找不到运行时；随后明确使用Android Studio JBR21完成编译与临时生产源码探针。未做设备验收。

## 主流程接线与两轮增量修正

EPUB走新EpubTextEditor/PublicationTextPatch，沿真实资源href和相同搜索原文投影编辑，不走旧hasTextEdits降级分支；保存为独立revision文件，重算SHA，源新鲜度验证后由SourceRevisionTransaction写回外部原件，库文件持久化后发布新Book。草稿完整原文和目标只在IO线程构造/落盘，编辑字段保留选区范围，恢复不会把整本资源强塞入输入框。输入500ms合并存草稿，保存前cancelAndJoin autosave；跨实例Store条带锁解决删除后旧稿复活竞态。

ReaderSessionHost最多一个可见/一个候选，会话内容READY并经过帧边界才交接。EReadApp现代出版物key不因contentVersion销毁整Reader，宿主在失败时保留旧页面、显示重试入口；旧session回调由原件SHA过滤，新API经过ReaderSessionLease取消/关闭保护。第一次打开原件不并发全文件哈希，外部检查只在之后ON_RESUME/明确按钮触发。

显式编辑/新书签动作可通过真实CFI获取当前原文quote和精确compact位置，哈希确认DOM原文与资源提取一致后迁移。相同资源重叠/不唯一/未知SHA的批注保留原记录，界面要求核对，不能猜位置。sourceHighlight保留用户原选区，不把它替换为阅读位置32字符quote。未改资源可验证后继承新SHA；外部reload也必须核对旧anchor SHA，不能把早已过期的记录重新授权。

外部reload的三种持久策略已接设置与只读检测；默认询问，有草稿拒绝reload，空闲自动策略准备及提交前都要确认UI与renderer空闲。变更当前章无法精确迁移时必须手动确认近似进度，原anchor另存，不伪称完全精确。现代保存/重载仍不做设备体验通过声明。

对抗审查修复包括：单次parse紧凑源码映射替代每字符盒装数组/重复parse；跨块/歧义修改拒绝；ZIP实际解压硬上限与候选临时写入/取消/未改资源hash校验；外部新URI授权journal恢复；PREPARED不得误回滚另一写者同字节候选；已提交后备份删除的恢复窗口；UTF16代理对定位；云manifest冲突需显式授权重试；旧记录SHA及双会话回调；清理失败不把已提交保存误报回滚。

当前临时验证：真实Jsoup1.18.3/Kotlin生产源码覆盖节点/实体/emoji/BR/CRLF/重复边界、ZIP UTF16/取消/超实际解压大小/非改资源SHA；TXT生产源码多编码/连续编辑；Store生产源码配平台shim验证跨实例并发与JSON限额；阶段/代理对生产函数probe。主AgentChrome加载实际epubcfi.js，捕获第二个重复词CFI：compactStart5/length9，两套hash在简繁显示转换前后相同。shim不代表Android文件系统/设备验收。整合compileDebugKotlin已通过一轮，后续源码仍有增量，最终规定三项构建待冻结后重跑。


## 收尾修正与真实样书证据

主Agent使用当前生产EpubArchive/EpubTextEditor，在《易中天中华史》原书只读输入上生成独立候选：目标正文资源投影1967字，修改后重读一致，其余2486个ZIP条目解压内容SHA逐一相同，原用户文件SHA前后不变。临时候选已删除。桌面Chrome实际epubcfi.js重复词定位与等长简繁原文映射通过；不作为Android帧率/页面视觉验收。

迁移与写回共享同一份bounded diff补丁，避免LCP/LCS把两处改动之间的未改文字误判成改动；指纹及紧凑偏移前缀每个目标资源只算一次，迁移在Default线程，不能在主线程逐批注重扫整章。无精确原文点的阅读定位保留旧anchor文件并明确近似恢复；不确定批注不升级SHA，UI提供核对原章节。

TXT保存改用独立revision候选和SourceRevisionTransaction，与EPUB共享启动恢复合同，不再仅靠进程内双副本回滚。TXT预览内容版本的hash缓存按整代4组/每组4096文件有界复用，1000章实际计数首次1001次摘要、仅位置/批注再次保存0次摘要。无效/冲突预览不自动应用、不删除JSON或相关edit目录；启动提示保留待核对。

内容提交增加独立尾沿trigger：替换的是20秒合并的轻量调度任务，真实上传仍KEEP；若上传仍在运行则trigger重试，结束后安排读取最新书库的备份，避免上传退出窗口漏掉最后一次内容提交。关闭自动备份会取消此trigger；未启用用户同步设置时不擅自上传。条件写冲突不能自动重基，必须显式确认本地版本覆盖。

范围：本轮交付TXT保真编辑及持久预览、重排EPUB选区/章节与搜索摘录编辑/替换、原件写回、阅读版本交接、重载策略和保存后备份保护。跨文本节点/结构不确定的修改会拒绝；单资源4MiB、编辑字段10万字符、bounded diff保护保留。MOBI/PDF写回和EPUB整书批量替换作为后续独立功能，不开放旧EPUB/MOBI编辑降级入口来伪装支持。现有TXT全书替换仍走原安全入口。设备视觉/内存/FPS尚未测量。

## 最终验证与交付

2026-11-02最后源码冻结后，从app目录以Android Studio JBR21/SDK37执行`:app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain`，BUILD SUCCESSFUL in 1m14s，160任务/21执行。JS模块语法、git diff --check均通过。最后只读增量审查复核云尾沿、TXT冲突保留和跨进程事务，未发现未处理的数据丢失、自锁、旧版本覆盖阻塞；此前搜索excerpt误报已对照完整caller撤回。

实际APK `app/app/build/outputs/apk/release/app-release.apk` 为31,897,021 bytes，SHA-256 `c1d1560153353491e664a9fba51ba26460e0d1deebc673a57b4a0620d1f5f142`。包名com.luoshu.reader，3.0.0/code46；本地Android Debug证书SHA-256 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`，不能称远端正式签名包。APK host.js与源码字节一致，DEX含编辑/重载/草稿/源事务/同步尾沿五项标记；UPSTREAM登记摘要全部匹配。

未启动模拟器/实机，未执行真实Android杀进程、SAF供应商或云服务器并发集成、手指交互、帧率、峰值内存验收。原始样书未被修改；临时探针清理，不重建永久测试体系。验证证明源码规则与已列桌面/函数场景，不承诺所有书籍完全无感或0ms保存。只本地提交，不推送发布。

设备建议验收：TXT连续两次编辑后重开/重启、文件管理器重开原件；EPUB长按选区、搜索替换及设置中当前章编辑，简繁显示下核对改的是原文；保存后仍使用Foliate滚动/翻页；当前页与其他章编辑的交接；外部修改再返回，三种重载策略与当前章变化确认；关闭自动同步时不上传、开启时等尾沿上传、离线重试和云端冲突确认；保存阶段进程中断恢复。

## 发布授权

用户随后要求推送发布供实机验收，撤销本轮只本地提交限制。源码提交dc3c25d；发布前合回main的build73自动清单提交a0ef2ca，仅update.json/release/update.json变化，无新增远端业务源码。将已构建验证的develop内容推送main，触发Android Release自动递增、正式签名及7Mrlan/luoshu-release公开产物镜像流程。不持续监听，不把已触发工作流说成安装包已发布。
