# 全屏正文搜索：实现、对抗性审查与验收边界

日期：2026-10-28。分支：`develop`。初次实现阶段未提交／发布；后续用户授权的更名与发布交付见末节。未启动模拟器／实机。

## 最终需求与来源

用户明确撤销“当前章向两侧扫描”的提议。本轮采用 liseur 的实际流程：显式提交并 trim 查询，取消上一请求，从 reading order 第 0 个资源开始顺序搜索，逐资源追加结果，界面最多显示 500 条；点击命中后提供返回**本次跳转前阅读位置**的标签。再次选择另一个命中时，标签按 liseur 的 last-jump 语义记录新的出发位置。另可从标签回到保留查询、结果和滚动位置的搜索列表。

已读取的一手源码：

- [liseur ReaderViewModel 搜索循环](https://github.com/chmouel/liseur/blob/main/app/src/main/kotlin/com/chmouel/liseur/reader/ReaderViewModel.kt)：`publication.search`、逐资源 iterator、500 条限制与 finally close。
- [liseur ReaderScreen 跳转与 way-back](https://github.com/chmouel/liseur/blob/main/app/src/main/kotlin/com/chmouel/liseur/reader/ReaderScreen.kt)：命中高亮、onJump、返回标签。
- [Readium StringSearchService](https://github.com/readium/kotlin-toolkit/blob/develop/readium/shared/src/main/java/org/readium/r2/shared/publication/services/search/StringSearchService.kt)：Android ICU `StringSearch`、Collator strength、whole-word BreakIterator。

应用继续使用现有 Foliate／原生 TXT／AndroidX PDF 适配器，没有为搜索重新引入第二个阅读引擎。这里复用搜索语义与交互流程，而非声称本应用正在调用 liseur 的 Readium publication。

## 已实现

`ReaderSearchScreen` 为原生全屏搜索，使用紧凑完整输入框、剑形返回与快门选项、14 个双色矢量图标的日夜版本。浅色 jade、夜色 ink-blue 卡片使用渐变和自然色阶操作区，无卡片外框、双描边或顶端装饰线；章节标题小号加粗，卡片路径与摘要分层，匹配词只着玫红前景。无书名作者、重复“搜索正文”标题、附近标签或章节星轨。

搜索选项实际接入：整书／当前章节，包含／整词／正则／临近词语，大小写与变音符号，临近间隔 0–80 Unicode code point。普通与整词采用与 Readium 相同的 ICU locale collation；开启大小写时同时要求变音敏感，菜单显示这个关系。正则使用 RE2/J 1.8，拒绝不支持的 lookaround/backreference；敏感模式直接使用原始表达式与原文，不敏感模式按 atom 去重音并保留原始 UTF-16 映射。独立组合音符、会改变端点含义的去重音字符范围等不能安全转换时明确提示开启变音敏感。临近模式支持最多 8 个不同空格分隔词语，以有界状态处理无序词语间隔。

每个已完成资源发送一批结果，列表按章节顺序追加；稳定章节和命中键、章节折叠、结果计数、停止／继续、失败重试均已接入。关闭、重新提交、来源变化和退后台取消 collector；generation 拒绝过期回调。重新打开未完成搜索从头扫描并去重，保留已有结果与列表位置；不宣称断点续扫。达到上限立即停止，界面明确显示上限，不把当前数量称为全书精确总量。

加载动画的逐帧状态只在 Canvas 绘制阶段读取，关闭动画／墨水屏／后台使用静态态或停止读取。搜索完成立即交接，不等待动画周期。

## 定位与修改的所有权

EPUB 搜索定位保留原文 quote、前后上下文、UTF-16 偏移，以及去空白后的偏移和完整章节的长度／两个整数签名。DOM 侧与原提取侧排除 head/title/script/style；只有完整 compact 源签名一致才使用 exact offset，否则要求上下文唯一，拒绝同分重复猜测。简繁显示使用保存的原节点文本还原搜索空间，最终 Range 映射回相同的 live nodes。已有 CFI 仍优先。仅命中空白的 EPUB 正则结果明确报错，不把它伪称为可见正文的精确定位。

PDF 只在 selection 原文与索引完全一致时保留精确框；否则保留真实页面 anchor。SDK 的 stop 是 exclusive，保持 endExclusive。扫描 PDF／图片没有识别文字时，不能凭空提供文本结果。

TXT／已有原生文本格式的卡片修改先校验来源与完整 expected excerpt，再把最小变化或临近词的 disjoint spans 交给现有事务。EReadApp 回调检查当前书 ID、内容版本、来源及章节身份；VM 在已有书籍锁内再次校验原文、变化范围及重建结果。未修改 AtomicFile、云端锁、取消和草稿保存边界。TXT 编辑同时迁移一致且已识别的 Text anchor；未知／外来／不一致 anchor 原样保护。

**现代 EPUB/MOBI 与 PDF 卡片禁用编辑／替换并显示原因。** 现代章节按 reading-order resource、Jsoup wholeText 建立；旧 source writeback 按 TOC section 和另一套规范化正文建立，章节数与偏移并不通用。没有完整的新 DOM/source round-trip mapper 前，不能安全开放覆盖原文件。本轮没有实现这个 mapper，不声称这些格式支持搜索结果编辑。所有搜索下拉项和定位仍然可用。

## 对抗性审查与修复

独立审查实际复现并修复：

1. NFC 改写正则字符类、量词绑定，以及整 grapheme 映射吞掉 emoji 内部合法 code point 匹配。敏感 regex 改为原串；不敏感按原子转换，保守拒绝不能保持语义的输入。
2. SVG title 在 DOM 与归档文本提取中的差异可能使重复 quote 定位到隐藏标题。统一排除集合、空白集合并要求完整 compact 签名一致后才信任偏移。
3. 过期 reader 的修改回调可能操作另一活动书。增加书籍／版本／来源／章节校验，保留 VM 锁内原文校验。
4. 整段 excerpt 替换导致未改上下文的批注、位置与样式被错误迁移。改为精确变化计划，保留临近词之间的原文。
5. TXT 新草稿仍持有旧 Text anchor，重开会优先回到旧偏移。同步迁移已验证 Text anchor，并保护未知记录。
6. 原生返回标签关闭后残留命中高亮。关闭时同时清除精确 match。

现代出版物编辑不兼容的问题通过明确禁用该未实现能力收敛，未留一个“预览成功、保存才失败”的入口。最后一次独立引擎与界面复审未发现新的阻断问题；这不代替设备验收。

## 验证证据

- 临时共享 matcher 主机探针 16 项：顺序、逐章批次、上限、取消、源失败、ICU 大小写／重音／整词、UTF-16 等。
- 修复后的正则探针 1,005 项：真实 RE2/J 1.8 与 ICU4J 77.1，直接编译当前 matcher，仅替换 Android ICU 包名及外围 DTO；含字符类、组合量词、emoji、Hangul、literal escapes、近千种 ASCII class 差分与取消。
- TXT 编辑探针 37 条断言：直接编译生产 TxtEdit/TextReplacement/TextParser/ReaderAnchor，外围模型 stub；覆盖重复章节、重分区、多段变化、批注与未知 anchor 保护。
- host 原函数 Node 探针 12 条断言：节点模型覆盖重复 quote、隐藏 title、生成节点、简繁原文、跨节点／emoji／空白差异与签名不符。它不是完整 WebView DOM／布局测量。
- 所有临时探针均已删除；未重建项目已移除的测试基础设施。
- `node --input-type=module --check < host.js` 与 `git diff --check` 通过。
- 规定命令从 `app/` 执行：`./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain`，最终 **BUILD SUCCESSFUL，2m 46s，160 tasks（139 executed、21 up-to-date）**。使用 Android Studio JBR 与本机 SDK 37；输出仍有既有弃用／空值提示，本轮新增搜索文件无编译错误。
- 实物 APK：`app/app/build/outputs/apk/release/app-release.apk`，31,624,934 bytes，SHA-256 `8abf8e6770e4a5f6cc55f4504465486b31832dce268224a7604b72b70aa50841`；aapt 核实包名 `com.eyue.reader`、`2.0.5 / 46`、minSDK 28、targetSDK 37。本轮未递增发布版本。
- apksigner 验证通过，但当前本机构建配置回退至 **Android Debug 证书**（SHA-256 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`）。该 APK 是本地构建验证产物，不是正式签名发布；未声称可覆盖既有正式签名安装。
- APK 内 `assets/foliate/host.js` 与最终源码逐字节一致；aapt resources 核对 28 个 `reader_search_*` 日夜 drawable key 全保留。资源经优化改名，不能用 ZIP 文件名未含 reader_search 来判断丢失。

## 设备验收仍待完成

由设计者按项目约定执行：图二所选布局与最新图标的真实尺寸、浅／深色、输入法与返回键、长书滚动位置、取消／前后台／改选项竞态、命中及返回准确位置、墨水屏静态态、阅读字体与简繁切换。没有本轮手机帧时间、堆峰值、首结果时延或提速百分比证据，不作性能承诺。

## 洛书更名与发布交付（2026-10-28）

用户随后授权提交所有待提交代码、推送远端并发布，且明确不监听 Actions。桌面 label 改为 `@string/app_name` 的「洛书」；欢迎、关于、朗读通知、错误报告、权限提示、内置示例和应用自身法律文档中的名称同步修改，保留上游版权归属。包名 `com.eyue.reader`、数据目录和正式签名身份不变。

源码基础版本升为 2.0.6；发布脚本沿用对历史正式版与失败草稿预留号取最大值再递增的规则。发布前读取远端最新正式版与全部预留号均为60，因此本地验证目标为 `2.0.6+build.61 / versionCode 61`。发布附件名使用 `Luoshu-<version>-release.apk`，update.json URL 与工作流使用同一名称；正式 Release 标题改为「洛书」。工作流新增实际 APK label 校验。

本轮从仓库外现有 `release.properties` 使用原正式签名构建，不将密钥或口令加入仓库。交付采用推送 develop 与 main 后由既有 Android Release 工作流打包／发布；不重复手动 dispatch，不轮询 Actions，也不将“已触发”记录成“云端发布成功”。最终规定检查通过：正式签名首轮构建 2m 18s；同步全部名称资源后的末轮检查 **BUILD SUCCESSFUL，23s，160 tasks（16 executed、144 up-to-date）**。实物 APK 核验 label「洛书」、`2.0.6+build.61 / 61`、包名 `com.eyue.reader`、非 debuggable。apksigner 验证原正式证书 SHA-256 `d725d104abff746179b854f5c4ab44427d141771e89f5eac799cf1b8f8aedee2`；包内 host.js 与隐私政策资源均与最终源码相同。

本地成品 `app/app/build/outputs/apk/release/Luoshu-2.0.6+build.61-release.apk`，31,624,998 bytes，SHA-256 `7cc7d2f70a1a6998ec41ec33930c93ceee28b34e888dd2f5c332a4b530fc644a`，旁附校验文件。APK 与外部签名配置不提交。发布源代码与全部此前待提交改动一并交付；云端最终结果由用户查看 Releases，本轮不监听 Actions。

## 搜索首屏占位与输入法收起修复（2026-10-28）

用户实测反馈两点：提交查询后输入框与键盘没有收起，结果区被压到键盘之上；同时列表里一直挂着一张大幅加载卡，看不到已经命中的内容，观感等同无限加载。用户同时明确加载提示应只出现在列表末端，首屏不应出现。

源码证据：占位项是 LazyColumn 的最后一个 item，条件为 `state.loading || (!sourceCurrent && 查询非空)`，因此整本扫描期间始终存在；其高度 233dp，在尚无命中时占据整个结果区，视觉上就是「只有动画」。`book::searchDisplayMatch` 在 `Flow.map` 中逐条命中解析章节标题，而该 `map` 位于 `collect` 所在的主线程；EPUB/MOBI 的 `Book.searchChapter` 对每条命中都全量扫描 reading order，批次之间持续占用主线程，进一步推迟结果上屏。这两点共同解释了「有数据但看不到」。

改动：占位改为 `ReaderSearchTailLoading`（52dp 单行虚线 + 珊瑚珠子，一个周期完成一次扫描，末端前淡出），只作为列表最后一项追加，且在 `loading` 持续 360ms 后才出现；首屏不再有占位块。提交动作统一走 `focus.clearFocus(force = true)` 与 `keyboard?.hide()`，不再额外用 `LaunchedEffect(submittedQuery)` 收起输入法——该写法会把「重开面板时空白自动聚焦」当作提交事件清掉焦点。两处 `searchDisplayMatch` 映射改为 `flowOn(Dispatchers.IO)`（EngineReaderScreen 与 ReaderScreen 的 native session 分支），主线程只负责提交状态。

验证边界：`./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease` 通过（BUILD SUCCESSFUL，2m 15s，160 tasks/21 executed）。本地正式签名 APK 为 `2.0.6+build.62 / 62`，31,624,998 bytes，SHA-256 `e5de14ffacc345c31c31aa3d2e9a4164e967afc833c294897a527e379867b9f8`，apksigner 证书 SHA-256 仍为 `d725d104…aedee2`，aapt 核实 label 洛书、包名 `com.eyue.reader`、非 debuggable。**本轮未启动设备**：输入法收起、尾行出现时机、滚动与取消竞态仍需用户实机验收；搜索本身的扫描耗时没有测量，不承诺首结果时延。`flowOn` 默认缓冲 64 批，取消后可能多读少量章节，属既有 `buffer` 语义，不在本轮改动范围。
