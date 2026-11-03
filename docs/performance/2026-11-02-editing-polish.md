# 编辑交互第二轮打磨

用户实机反馈：系统浮动菜单远离选区且编辑藏在二级；短文本编辑占满整屏、原件权限阻断即时反馈；关键词替换流程不清；MOBI导入在publication EPUB发布阶段IO错误。develop基线2fc1f91，沿用原文映射、恢复journal、SHA/CFI防过期及同步保护。本轮不自动发布。2026-11-03用户明确授权Mac安卓模拟器验证，后续设备证据单独追加。

## 设计计划与核对

采用现有洛书阅读纸色体系：纸白#F8F9FF、面板#FFFFFF、正文#24334A、操作蓝#4D68B4、次级字#758196、边界#E3E8F1；夜间从当前阅读palette派生，不移植ERead的橄榄色覆盖读者纸张。正文书内字体保持；操作条使用系统UI字体14sp，编辑正文18sp/28sp。布局为贴近选区的单排文字操作，首行直接提供编辑；编辑面板只给短文本需要的高度，正文左对齐，底部清楚区分应用与保存。记忆点是“操作跟着字走”，不用图卡/装饰动画。

对照用户截图复核：保留WebView原生选择柄及Callback2的文字rect，避免自己推测跨iframe/缩放/系统状态栏坐标；将编辑放首行，保留复制与批注。编辑结束先生成本地持久预览，阅读页保留待保存状态；显式保存才申请外部写权限和同步，不让权限失败抹掉已经应用的修改。搜索关键词替换直接应用精确命中，不二次打开整章编辑器。纯UI术语用“应用修改”“保存”，不向读者堆砌事务/缓存术语。

## 实施步骤

- [x] ReaderWebView Callback2位置转发及首行编辑/批注操作，原生句柄不变。
- [x] 紧凑编辑面板、焦点/键盘和保存状态，应用后返回阅读。
- [x] EPUB持久预览与原件保存拆分，现代BookDraft仍用Foliate、位置/批注归属正确。
- [x] 关键词替换输入/范围合同与单步应用。
- [x] MOBI发布路径兼容修复与临时probe。
- [x] 增量对抗审查、规定构建、APK核验与记录；设备仍需用户验收。

## MOBI 导入发布 IO

**根因判断：** 失败发生在 libmobi 已重建资源、EPUB ZIP 已写完并同步之后，发布阶段调用 `Files.createLink(target, temporary)` 将同目录临时 EPUB 硬链接到 `publication-libmobi-0.12.epub`。Android 文件系统/provider 不支持该硬链接操作时会抛 IO 错误。最初窄搜 `Documents`、`Downloads` 未找到样书；主 Agent 随后提供了真实 MOBI，因此本节补记 host 完整转换证据。macOS 对临时文件的 `Files.createLink` 探针成功，故 host 不能复现 Android 硬链接失败；触发链仍由用户错误路径与源码发布调用相互印证。

**修复：** `EpubPackager` 改用无选项的 `Files.move(temporary, target)`，不传 `REPLACE_EXISTING` 或 `ATOMIC_MOVE`。同目录 staging、ZIP 完成后的 `FileDescriptor.sync()`、发布前取消检查及失败时临时文件清理由原路径保留。发布临界区用类级同步锁串行本进程内的 MOBI 转换，并在锁内重查目标；该锁仅约束本进程调用此 MOBI 发布器的写入者。

**Android provider 依据与验证边界：** 本机 Android SDK 36 源码 `sources/android-36/sun/nio/fs/UnixCopyFile.java` 的非原子 move 实现先读取目标属性并在未请求替换时拒绝已存在目标（约 412–435 行），随后单独执行 `rename`（约 450 行）；目标属性检查与重命名之间仍存在竞态，所以应用侧锁用于串行本模块的并发发布。这里核查的是 SDK 附带的 Android 36 provider 源码，未在设备上运行 provider。另用 Android Studio JBR 执行 Java 临时探针，结果通过：既有目标内容不变且 staging 保留；发布前取消时目标不存在；成功移动后的 ZIP 可读。该探针实际使用 `sun.nio.fs.MacOSXFileSystemProvider`，只验证 Java 运行时的一般 `Files.move` 行为，不能当作 Android provider 或真机验证。设备导入与验收仍待用户执行。

**真实样书 host 完整链路：** 对 `/Users/lanwenxing/Desktop/龙族全套共七册龙族前传.mobi` 记录的 SHA-256 为 `202abfc82510484f665351df46eaba9422b404614ae61b47e53049b2b3f551a5`，文件 9,383,542 bytes；`file` 识别为 Mobipocket version 6、codepage 65001。用 AppleClang 21 在 macOS host 编译仓库 libmobi 0.12 与生产 JNI，再以 JBR 21.0.6 编译并运行生产 `MobiConverter.convert`。转换成功，抽取 42 个资源文件，生成 5,783,361-byte EPUB：45 个 ZIP entry，目录为 `META-INF/`、`OEBPS/`，OPF manifest 42 项、spine 1 项、39 张图片、1 个正文 XHTML、导航 XHTML、NCX、OPF、container 与 mimetype；manifest 目标全部存在，mimetype 为首项且未压缩，整包 `unzip -t` 无错误。正文解析出 2,240,812 个文本字符，但没有语义标题元素，整本书位于一个 spine 项；导航按单个 spine 生成。原 MOBI 转换前后 SHA-256 相同。host 链路证明该样书可完成当前生产转换流程，但 macOS 硬链接能力、host C/JNI 与 Android NIO/provider 均不同，不能替代 Android 导入复现或设备验收；host dylib、类文件和 EPUB 候选均在探针结束后删除。

## EPUB 本地预览与显式保存后端

`ReaderViewModel.previewPublicationDraft(bookId, draftId)` 是单资源入口，委托 `previewPublicationBatch(bookId, draftIds)`。应用修改时读取当前预览（首次为书架持久原件），验证草稿记录的 SHA、contentVersion、资源正文和资源路径；最多接收500个不同资源草稿，expected/target 的严格 UTF-8 合计上限64 MiB，每个 EPUB 资源仍受 `EpubTextEditor` 的4 MiB限制。`ReaderEditDraftStore.saveBatch` 先验证完整批次再用一次 `AtomicFile` 替换，草稿文件的总JSON大小上限32 MiB；达到单书总量上限时整批失败，不会保存部分资源。批量使用 `EpubTextEditor.prepareMany` 一次重写到独立 UUID revision，不写外部 URI；每个资源只计算一次 diff 与指纹，再按 href 映射阅读位置和批注。未改资源上的有效 publication anchor 更新到候选 SHA；无法精确迁移的批注保留原锚点。`BookDraft.baseBook` 始终是最初的持久书籍，后续预览以最新 `previewBook` 继续叠加；旧候选目录留到显式保存或放弃，不能因 Reader session 重建而删除。

`PublicationPreviewStore` 以 `AtomicFile` 保存 base/preview Book、批注、版本目录和候选 SHA。启动恢复只接受仍匹配书架基线且候选文件 SHA 验证通过的记录；版本冲突或文件异常时不自动应用、不删记录和预览版本。原件库提交尾沿再存该书/批注的base与target指纹：当前库等于target只清理；等于base才补入最新预览位置/批注；更旧格式只清理不猜测，已被后续数据取代时保留记录待核对。删除预览记录失败时保留它引用的版本目录。位置/批注快照复用本进程中候选不可变文件的有界 hash 缓存，重启时仍重新校验文件。读者进度及注释变更只写入预览快照，不改书架 base 或触发云同步。

`ReaderViewModel.savePublicationPreview(bookId, sourceOverride)` 只由显式保存动作触发。它验证候选和原私有基线，再由 `SourceRevisionTransaction` 写回原件并提交新书架记录；写权限失败时 BookDraft 与本地预览保留，之后可重新授权后保存。提交成功才清除预览/编辑草稿并回收旧 revision；失败或磁盘状态不确定时保留预览和事务恢复信息。旧 `saveBookDraft` 的现代 EPUB 分支转入该保存 API，TXT 仍走独立保真保存路径。当前该后端尚未经过整合构建和设备验收。

## 搜索关键词替换接口

搜索结果的「替换」入口现在区分整段编辑与关键词替换：编辑保留完整摘录输入；关键词替换输入框只接收替换文本，预览显示命中词及上下文。`onReplaceKeyword(match, replacement)` 的 replacement 是纯替换词，不是重建后的段落。临时 JBR probe 直接编译新 helper，验证原始 UTF-16 绝对偏移、临近搜索多 span 的间隙保留、重叠 span 合并和跨代理项边界拒绝均通过。

`readerKeywordReplacementPlan` 输出原摘录、预览摘录和 `TextReplacement` 区间；主流程应按 `match.anchor` 映射书内章节，并在单次书籍编辑事务里合并同章节所有匹配，避免逐条提交让后续坐标过期。`ReaderSearchReplaceAllRequest` 保留 request scope、query、limit、结果数、完整/截断/停止状态和匹配列表；UI 只对完整未截断且区间不重叠的批次显示“全书/本章替换 N 处”，上限 500 的截断结果不能作为完整全书替换。全书 callback 可由主流程接到一次性批量编辑 API；本轮未修改 VM/Engine 接线，不假装已经完成全书提交。临时 probe 使用 JBR 21、Kotlin 2.1.10 和最小 ReaderSearchMatch/TextReplacement stubs，未覆盖 Compose/Android UI，也未运行 Gradle 或设备。


## 2026-11-03 整合、模拟器与额外缺陷修正

独立临时API36 arm64 Google Play AVD，1080×2400 / 420dpi / 2 vCPU / 2048MiB / SwiftShader；从现有系统镜像只复制配置初始化新userdata，不启动或改写用户原有AVD。测试使用同源码Debug APK，Release另行构建/资源签名核验。系统UI自动化曾出现自身UiAutomation Bad file descriptor崩溃（非com.luoshu.reader进程）；相关步骤以新鲜截图/CDP/数据断言复核，不用旧XML冒充成功。

- 原生长按实操选中“华”，浮动条在选区上方而非页面顶部，“编辑”直接可见。Callback2 rect原样转发、双overload不重复包装、复制回调保留，临时stubs probe通过。菜单外观及系统智能建议取决于Android/WebView，未伪称与ERead像素一致。
- 点击编辑得到紧凑面板；正常字号输入框bounds[106,650]至[974,881]，高度231物理px，不再整屏留白。选中文字初值全选，可直接输入替代词。200%系统字体下返回/还原/应用按钮均可见，面板不被键盘遮住；EPUB非交互HUD按阅读字号体系处理，动作和编辑控件仍响应系统字体。
- UI输入BETA后应用，只将第1章第7段选中的“华”换为BETA，其余正文不变。持久library仍是基线SHA，Download原件仍为原SHA；新内容只在持久预览和阅读DOM中。随后点击顶部保存，没有二次编辑器或权限阻断，原件与持久Book/source SHA一致。导入额外保留系统已授予的可持久读/写权限（支持TXT/EPUB），不申请/绕过未给出的写权限；只读来源仍允许预览，显式保存时重新授权。
- 全书搜索KEY得到完整24处，UI批量替换TERM一次完成两资源：逐段验证24个关键词改变、间隙/标点/其他全部文字保持，早先BETA修改保留。原件在预览阶段仍不变；强制停止应用再启动，预览TERM24/BETA1恢复。搜索单条TERM→ONLY只改第一处，得到ONLY1/TERM23/BETA1；直接回阅读，没有第二个整段编辑器。确认按钮统一“应用修改/应用替换”，原件保存只在阅读顶栏。
- **模拟器额外抓到并修复P1误删：** 进程恢复后的sidecar目录序列化为/data/data，Book.sourcePath为/data/user/0。旧绝对字符串prefix GC将仍被引用的当前版本删除，直到复开才报源文件不存在。修复引入RevisionPathOwnership，规范化路径并用Files.isSameFile比对祖先目录身份（bind mount下canonical字符串也可不同），应用到Publication/Native保存GC、completed恢复GC、startup scratch GC及旧scratch退出清理。真实Android app_process加载生产helper验证：旧prefix=false、canonicalPrefix=false，但新身份保护=true。合成测试损坏文件从完全相同SHA的外部副本恢复仅为续测，没有改library状态；修复后重新完成修改→强制停止→恢复→保存→再次强制停止→复开，当前candidate仍存在，两端SHA一致，DOM为ONLY1/TERM23/BETA1。
- 最近本快速重选更新presentation generation并复用当前会话，不反复vm.open。末次双击重选实际截图显示阅读页，CDP内容正确，未卡在书库遮罩。

两张未修饰的实际模拟器界面截图保留在[evidence/2026-11-03-editing-polish/selection-toolbar.png](evidence/2026-11-03-editing-polish/selection-toolbar.png)和[紧凑编辑面板](evidence/2026-11-03-editing-polish/edit-compact.png)。临时探针/AVD和其余无用截图收尾删除。

## 桌面真实MOBI的Android验证

用户提供桌面《龙族全套共七册龙族前传.mobi》后，在上述AVD通过系统文件选择器导入相同字节的副本成功，书架显示《龙族全套 共七册（龙族Ⅰ-龙族Ⅳ+龙族前传）》/江南及封面。Book原件SHA为202abfc82510484f665351df46eaba9422b404614ae61b47e53049b2b3f551a5，与9383542字节桌面原书相同；Android派生EPUB实际5783326字节，可打开到丛书目录。AndroidRuntime未见本应用崩溃，已区分测试工具自身失败。桌面原文件SHA前后保持，未写原书。

**未关闭的独立性能项：** 该原书转换后是单spine、约224万字符的超长正文资源。此低配软件GPU AVD冷开trace为约15.2s（主要document load/layout），不能作为手机耗时/FPS结论，也不能声称所有MOBI秒开。未在本轮贸然按文本硬拆章或改现有Foliate手势/滚动布局；需要专门设计原文导航/链接不丢失的资源分段再优化。原Android硬链接失败没有在macOS复现，实际Android新路径导入成功才是本轮发布IO修复的设备证据。

## 最终构建

源码冻结后从app执行compileDebugKotlin/lintVitalRelease/assembleRelease/assembleDebug成功（1m12s，221任务/32执行），git diff空白检查通过。Release APK为31962557字节，SHA256 23fabe2446d61ca62266dc80cc2a973cb68e1d7b372f9664b04859c54be1b031；包名com.luoshu.reader / 3.0.0 / code46；本地Android Debug证书SHA256 0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038（不是远端正式包）。APK host.js与源码相同，DEX中应用修改/应用替换/关键词/预览/Callback2标记已核验。

多轮对抗性审查修复了菜单准备返回值、窄屏主次动作、预览owner变化导致位置/批注丢失、已保存sidecar旧尾沿覆盖新库，以及实际Android路径别名误删。保存tail用base/target书籍+notes指纹门控；不确定数据保留待核对，不能凭旧CFI自动升级身份。现阶段未覆盖所有手机供应商、云服务并发/断电/任意复杂HTML；跨节点结构不确定的修改仍拒绝并保留草稿。仅本地提交，不自动推送发布。

## 发布授权（2026-11-03）

用户随后明确要求“提交并发布”，撤销本轮不推送限制。核心修复4b54544；发布前合回main自动生成的build74更新清单97a5d10，仅update.json/release/update.json变化，无新增远端业务源码。推送develop/main触发既有Android Release：自动递增版本、正式签名并同步7Mrlan/luoshu-release公开镜像。只确认工作流已接收，不持续监听或把触发当成安装包已发布。超长单资源MOBI冷开限制保持原记录，不因发布标成已解决。
