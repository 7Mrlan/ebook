# 编辑、原文件替换与同步：源码研究

2026-11-02。本轮仅研究，不实现。当前develop基线761f4b5073e5836e80020188856e80c8f71bd28c；上游byonesheart/ERead默认HEAD b1afcda901ee0287da3a3cb9bb59c8f2021fd56f，日期2026-11-02。未运行测试、构建或设备；仅新增研究记录与台账入口，不提交发布。

## ERead实际实现

1. ReaderScreen支持长按选区、当前章编辑；搜索有单处及全书替换。小说TXT/EPUB/MOBI进入正文编辑，PDF/图片不走此路径。
2. ReaderViewModel.editBookText在单书锁下写edit-UUID草稿，EbookTextEdit调整字符位置和批注。BookDraft保存baseBook、previewBook、批注及临时目录。先预览，右上角保存才覆盖文件，不是每次输入即时写原件。
3. saveBookDraft检查base contentVersion，准备候选。最新TXT保存时用TxtEdit整理章节；EPUB支持LegacyEpubIndex/延迟章节，通过SourceHtmlEdit建立纯文本到源HTML的补丁；MOBI另有容器重建。
4. EbookSourceWriteback先备份、准备并重读校验候选；提交前检查原文件hash，写后读回hash，失败尝试恢复。File使用同目录暂存与atomic move（不支持则回退），SAF使用rwt覆盖。后者不能称为原子替换。
5. 最新上游优先sourceUri，新增mirror事务，同时提交/回滚外部原件与独立私有EPUB/MOBI副本。只改变source优先级不能替代mirror。
6. 文件写回后保存书架与批注、清理缓存；云备份归档并分片上传，资源就绪后发布manifest，内容不变可只更新记录。这是保存后的备份体系，不是逐字符实时协同。

固定版本源码入口：

- [编辑与保存](https://github.com/byonesheart/ERead/blob/b1afcda901ee0287da3a3cb9bb59c8f2021fd56f/app/app/src/main/java/com/eyue/reader/ReaderViewModel.kt#L2140)
- [原件与私有副本写回](https://github.com/byonesheart/ERead/blob/b1afcda901ee0287da3a3cb9bb59c8f2021fd56f/app/app/src/main/java/com/eyue/reader/data/EbookSourceWriteback.kt#L113)
- [HTML原文补丁](https://github.com/byonesheart/ERead/blob/b1afcda901ee0287da3a3cb9bb59c8f2021fd56f/app/app/src/main/java/com/eyue/reader/data/SourceHtmlEdit.kt)
- [云端归档与manifest](https://github.com/byonesheart/ERead/blob/b1afcda901ee0287da3a3cb9bb59c8f2021fd56f/app/app/src/main/java/com/eyue/reader/data/cloud/CloudBackupService.kt#L100)

阅读了上游外部/私有副本同改、源变化拒写、回滚、SAF权限、二次编辑、云端往返等测试定义，未运行，不声称通过。内存草稿和异常回滚不能单独证明杀进程后的恢复。

## 我们已有的基础与缺口

- ReaderViewModel已有BookDraft、单书锁、expectedText校验、TxtEdit/EbookTextEdit映射、saveBookDraft、失败保留草稿和写权限重授。persistNow会通知CloudBackupAutomation.changed。不是从零开发。
- EngineReaderScreen现代出版物搜索明确没有编辑/替换回调，并提示暂不支持。这是映射边界保护，不应简单打开按钮。
- reader-engine/EpubArchive.text用Jsoup body.wholeText().trim，旧SourceHtmlEdit用HtmlChapterParser.readPlain，host.js也已说明搜索提取与DOM的BR/空白表示不同。这些偏移不能直接互换。目录节点不等于spine资源，一个XHTML也可包含多个目录锚点。
- DocumentImporter保存私有sourcePath与外部sourceUri，sourceLinked=false。当前阅读、备份及旧写回通常选择私有源。修改私有副本不代表导入前那份外部原件也改了。
- Publication锚点绑定originalSha256和CFI，FoliateEngine拒绝明确跨hash定位。旧保存只增加contentVersion；hydrateBookSourceIdentity仅更新名字/长度，不计算新sourceSha256；EbookTextEdit没有迁移现代readerAnchor。不能靠绕过身份保护解决。
- TXT的TxtEdit将章节用两个换行拼接后重新拆章，不能承诺原BOM、编码、换行及章间空白完全保留。应编辑真实源文本，目录只是派生索引。
- 旧ZIP句柄、Blob、当前/相邻页、搜索、分页、简繁原文快照和音频都可能仍属于旧版本，必须统一处理版本失效。
- 云备份已有单书/身份锁、锁后重新读源与目录、冲突授权、hash和最后发布manifest。需要保留；但上传manifest使用putMetadata，本地锁不等于跨设备并发保护。

## 推荐方案（未实现）

保留Foliate，以源文件版本为依据、原文最小补丁为单位，新增独立编辑事务协调。只改显示DOM/章节缓存会造成重开或同步恢复旧文；把EPUB转纯文本重建会损坏插图、题签、字体、目录、脚注，均不推荐。

### 原文映射

编辑计划包含bookId、baseRevision、实际base SHA256、资源href/源范围、期望原文与上下文、替换文本。简繁显示与源原文分开，编辑器以原文为准。重复句子不能靠indexOf第一次命中定位。

EPUB建立统一原文投影和source map，供选区、搜索、写回使用；CFI/节点位置必须验证后才能转换为源范围。保留未改标签、属性、id、CSS和资源路径；不能保存注入样式、Blob URL和转换后文本组成的WebView outerHTML。跨span、实体、隐藏文本、ruby或不唯一定位不能近似覆盖。

只解析/验证受影响正文资源，其他资源流式复制并核对解压内容hash。普通ZIP重打包仍遍历容器，不承诺几字修改等于物理O(几字)写入，也不把未改资源内容相同说成整个压缩包字节不变。

TXT直接对真实源文本范围打补丁，保留BOM、换行与未改部分；新字符原编码不可表达时明确升级UTF-8或拒绝，不能静默乱码。正文纠错与拆合章/目录结构编辑分开设计。

### 可恢复提交

草稿、撤销和事务阶段持久化。记录base/target hash、备份、外部URI、私有候选、批注迁移和同步待办。

顺序：准备候选→验证→再查原件新鲜度→写外部并读回→提交私有版本/书架/批注→登记待同步→清备份。SAF、内部文件和书架之间没有万能原子重命名，必须实现恢复状态机。

私有文件采用不可变revision目录，旧阅读/打包持有者释放前保留旧ZIP。启动先恢复事务再清临时文件；权限不足保留草稿，重授后确认同一本原件。外部原件已被替换时暂停，不能把私有保存说成原件替换成功。

### 定位与流畅阅读

bookId不变，内容revision和实际SHA改变。未改资源验证结构后关联新revision；修改资源通过补丁映射和上下文重建CFI。重叠/已删除批注保留原quote和待确认状态，不挪到另一句相同文字。TXT迁移全局偏移再更新章节索引。

编辑输入不触发整包保存；提交时旧页稳定展示，新版本当前位置READY后交接。保留现有手势、预热、导航与generation防过期。首版允许按书保守失效，再以测量决定按资源hash细化；未改章节复用必须有内容相等证据，不承诺零开销。旧音频不能继续冒充新正文。

### 保存后同步

本地保存和云端成功分开。提交时持久登记目标revision待办，按已有用户配置入队；未开启同步不擅自开开关。离线可继续阅读/编辑，失败重试，不回滚本地保存。

上传持有固定版本快照；上传中再次编辑只能确认已上传revision，不能把新修改标成已同步。可合并尚未上传的中间版本。复用现有归档/分片/manifest最后发布，不把分片误称差量同步。

增加共同baseRevision、remoteRevision和ETag条件提交来防跨设备覆盖；不支持条件写时使用受支持锁或保留分支/冲突处理，不承诺无条件PUT安全。双端离线各改时仅有共同基线且改动不相交才自动合并；重叠改动保留两份供选择，不以时间较晚直接胜出。

先保证另一设备下载得到同一修改版本；已开书自动热更新及实时协同是额外范围。

## 实施顺序与验收

1. 确立原文映射、内容revision、持久事务恢复合同，先验证真实复杂EPUB映射。
2. TXT真实源补丁、草稿/撤销、原件/私有版本写回、位置迁移。
3. EPUB选区/段落编辑和无白屏交接，再加搜索单处/选中结果批量/整书替换预览。搜索有结果上限，不能把当前截断列表称为全书全部。
4. revision同步队列、并发控制、断网重试和冲突处理。
5. MOBI专门评估：当前阅读是libmobi派生EPUB，不能把派生文件覆盖成原MOBI。PDF/扫描图不属于首阶段正文编辑。

验收：重复句子、跨节点/实体/注音、简繁显示、图片脚注保留；长短替换后的阅读位置/批注；改标题后的目录一致；未改资源hash；连续二次编辑；GBK/UTF-8/BOM/CRLF；外部及内部独立重开；各提交阶段杀进程恢复；权限撤销/磁盘不足/外部变更；上传中再次修改与双设备离线冲突；冷/热开书、进度条、跨章与三种翻页回归。时延/帧率需设备测量。

后续需确认：首批格式建议TXT+reflowable EPUB；本研究把“原文件”按包含导入前外部那份处理；同步先按保存后云端备份及跨设备恢复设计，已打开设备自动更新需另定合同。

## 性能、重载选择与可验证体验补充

用户追加要求：性能、读者体验、无感替换、自动重载选择，以及相对上游的实际改善。

新增源码事实：ReaderScreen.kt:148–154对hasTextEdits调用discardRecent，并仅让!hasTextEdits的EPUB/MOBI进入EngineReaderScreen。旧编辑路径一旦套用，会让编辑后的书退出现代Foliate入口。这比按钮缺失更关键，后续必须消除“编辑即改换阅读链路”的耦合，不能用开放旧编辑功能交付。

ReaderSessionHost以content identity持有session，identity变化重建状态、关闭旧session并显示placeholder；EngineReaderScreen.identity包含contentVersion。因此单纯contentVersion++会重开会话，不能据此承诺无闪烁。需在宿主明确增加候选版本READY后交接，且禁止旧revision回调保存覆盖新版本。

性能设计约束：输入仅更新草稿，合并短时变更并异步保存草稿，不每键压包/分页/同步；小编辑只映射目标资源与受影响记录，批量扫描可取消、进度非阻塞；保存是流式容器重建及验证，仍有文件大小相关成本；旧稳定页继续展示不能冒充完成落盘。候选只预备当前页及必要相邻资源，最多一个候选，重复保存取消/合并过时工作，防双整本/双WebView无限驻留。首版优先可靠按书失效，按资源缓存复用必须测量和验证后再加。

无感的目标是“不白闪、不跳错位置、不丢输入与手势”，不等于物理保存0ms。修改不在当前页时尽量让当前视图保持；修改当前页可见文字时重排与文字变化不可完全不可见，应保留编辑位置并一次稳定切换，必要时在当前手势/选区/朗读安全边界交接，不能截断用户操作。整书替换/目录重建显示真实进度和取消准备操作，进入不可中断提交阶段后不能谎称取消。

自动重载分场景：自己的“保存并返回阅读”直接应用已保存版本，不再弹重载确认；外部文件/云端的新版本提供“询问后更新”（建议默认）、“空闲时自动更新”、“仅手动更新”。自动模式也不得覆盖未保存草稿、活动选区/手势或冲突；默认询问不夺走当前页。离开阅读器/下次打开时校验更新，提供手动重试，不用逐帧哈希或频繁全书轮询。当前本地没有查到现成autoReloadSources设置，不声称已具备；上游有相关源变化处理，不能把“可重载”当独有改进。

事实与目标区分：上游已经有草稿预览、校验写回、保留HTML、双副本与云备份，这些不是我们新增优势。我们可争取的差异是保持Foliate阅读体验、候选就绪交接、源格式保真、持久草稿/崩溃恢复、现代CFI迁移与明确同步版本；目前只是设计方向，未实测优于上游。验证应对同书/同设备比较输入响应、保存耗时、交接空白帧、锚点误差、峰值内存、未改资源hash、离线恢复/双端冲突，不提前给提速/FPS承诺。
