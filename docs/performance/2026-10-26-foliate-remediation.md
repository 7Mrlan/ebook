# Foliate 修复目标与持续执行记录

日期：2026-10-26。唯一执行记录：本文件。每批代码修改后立即补充状态、增量对抗性审查、验证、剩余问题和下一步；恢复任务先读本文和 `git status`，不得用聊天记忆替代。

**当前状态：B1–B4 代码阶段完成，逐批增量复审与最终规定构建通过；真机、Mac 模拟器及 U-FOLIATE-01 均未验收。** 下方逐批记录保留失败/修正的真实过程，最终交付检查是本轮最新证据。当前本地 APK 为 Android Debug 证书签名，未作为正式更新发布。

## Goal（已开启）

在 `develop` 修复 Foliate 接入审查 F1–F10，并完成已确定的开书、进度跳转、字体和简繁链路优化，使异步操作只提交有效结果、缓存按内容与转换版本失效、初始目标一次加载，且损坏资源与失败操作有可退出终态。消除不必要的整包 JS ZIP 读取、重复结构解析与错误字体准备，不承诺未经设备测量的提速数字。

用户授权：开始全部修复；每批只做新增差异的代码对抗性审查；每次改完都更新本文；真机由用户集中验收，Mac 模拟器等待用户另行安排。

范围：`app/reader-engine/` 的 EPUB archive、资源服务、Foliate 宿主/必要上游补丁，`app/app/` 的阅读状态/位置/字体接入，以及本性能台账。单一源码 writer 为主 Agent；独立 reviewer 只读增量差异。保留取消、generation、原文件身份、旧定位与原子持久化边界。`design/`、云备份协议、无关书架 UI 不在范围。

完成条件：F1–F10 的源码缺陷有实现与增量审查结论；目标初始化/导航/字形/字体有完成与失败协议；资源驻留有界、关闭后不提交；规范化路径保留 fragment 和旧数据；通过项目指定编译/lint/Release 构建，设备项目明确标待用户验收。不得为了通过而屏蔽错误、放宽断言或改写验收标准。

执行边界：仅本地修改和构建，不推送、不发布、不启动设备、不重建历史测试。低风险局部实现自主决定；如需删除用户数据、改变云端契约或不可逆生产动作，先停在具体可审查结果。回退仅处理本轮自己的改动。

## 基线与恢复入口

- 仓库 `/Users/lanwenxing/Documents/code/ebook`；起点 `test@b526b75`，先前未提交 UI 已被其所属任务提交；本轮启动 `git status --short` 为空。
- 已 `git switch develop` 并 `git merge --ff-only test`，从 `8dbf4dc` 快进至 `b526b75`，完整保留引擎和 UI 提交，未改写历史。
- 上游 Foliate 基线 `78914aef4466eb960965702401634c2cb348e9b1`；当前八个核心文件已与固定提交逐字节核对。
- 原交接 `2026-10-25-foliate-engine-perf.md` 保留历史测量；其完成口径不作为本轮验收。
- 初始本机探针：默认 PATH 没有可用 Java，`app/local.properties` 不存在；构建前定位现有 JDK/SDK，不安装或下载不必要运行时。

## 问题映射

### 用户实机反馈 U-FOLIATE-01（2026-10-26，待验证）

用户原始反馈：最开始选择滚动，实际却是翻页效果，而且很卡、不流畅；即使切换翻页模式，翻页逻辑也很奇怪。用户本次只要求记录，没有授权现在启动设备测试。

证据类别：用户实机观察。未给出受测 APK 版本、具体书籍、完整操作序列与录屏；本轮不据此推断根因，也不要求用户现在补充。可能与 F2/F3 的初始 flow/重建 flow 有关；分页手势与滚动状态是否还有其他冲突，需后续针对实际代码与用户统一设备验收确认。不得用已修某处 flow 等同于该反馈已解决。

验收保持开放：初次开书为滚动模式时必须连续滚动；滚动↔分页切换后的实际输入行为与设置一致；分页前后方向、单次手势页数和跨章行为正常；流畅度由用户统一真机验收。Mac 模拟器仍等后续指令。

- F1：section 预取引用无释放、旧字形 Blob、无在途去重。
- F2：简繁异步过期、flow 丢失、转换监听累积。
- F3：先书首后恢复/设置，临时位置过早显示和保存。
- F4：导航只有命令发送，固定延时/任意 relocate 撤罩，字体同位置可能等 12 秒。
- F5：两端 href 基准不同、目录 fragment/嵌套/相对路径丢失。
- F6：linear=no 权重不同、章内/全书比例混用、CFI 失败回退不可靠。
- F7：ReaderMetadata 缓存未消除结构重复解析。
- F8：Compose 预加载阻塞 Web Font；字体 URL 无字节身份。
- F9：JS 打开失败没有终态。
- F10：缺少 EPUB 脚本阻断与桥隔离前置条件。

## 修改路径与批次

- [x] B1 / 源码与增量验证完成：重做 `EpubArchive.kt` 的不可变结构、canonical 路径、目录/fragment、linear 权重与兼容定位；独立 ZipFile 生命周期；`FoliateEngine.kt` 复用结构，UI 按可靠 index/href 定位。覆盖 F5/F6/F7。先验证路径/fragment/linear 反例，再做增量审查。
- [x] B2 / 源码与增量验证完成：Kotlin 按条目资源端点 + `EPUB(loader)`，字体内容身份 URL、OpenCC single-flight；JS Loader 预取/在途引用保护；章节转换按版本清缓存且监听只装一次；脚本阻断。覆盖 F1/F2/F8/F10，绕开 Range 与整包 Blob。
- [x] B3 / 源码与增量验证完成：`host.js` / `FoliateEngine.kt` 请求序号、generation、串行合并、完成/失败；初始 anchor/style/conversion 一次提交；指定 Web Font 与布局完成；UI Loading/Ready/Failed 与导航遮罩按状态撤下。覆盖 F3/F4/F9。
- [x] B4 / 源码、增量复审与最终构建完成：EPUB 字体选择准备器、定位兼容和邻近交互收口；校正交接过时结论；记录维护补丁；增量复审、最终构建与用户验收清单。

每个批次的实现只改上述直接相关文件；具体增量文件和实证在下节追加。WOFF2、按章字形子集、扩大预排版窗口等依赖设备成本数据的方案不盲目加入；保留为下一轮测量后决策，不影响已发现缺陷的完成条件。

## 验证方式

每次修改运行对应 JS 语法/必要纯逻辑探针、`git diff --check`，不引入持久测试夹具或恢复历史测试体系。reviewer 仅审查当批差异和必要调用上下文；修复 reviewer 的重要问题后更新本文。

源码集成后从 `app/` 执行：

```sh
./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain
```

构建通过仅说明编译/静态/打包结果。真机视觉、交互、耗时、帧率和内存均待用户；Mac 模拟器等待用户后续指令。日志不得含凭据或正文隐私；临时验证文件用完删除。

## 逐批记录

### 启动

已开启 Goal、读取 leader 与项目规则、固定基线、完成 develop 快进整合。未开始设备验收。下一步 B1：不可变 EPUB 结构与统一位置契约。

### B1 / 第一轮修改，待编译与增量复审

已修改 `EpubArchive.kt`：缓存只保存不可变结构，以路径和中央目录 CRC/size 指纹失效，每会话独立 ZipFile；生成 canonical href、保留 fragment、多级 nav/NCX 与 span 分组；读取 linear 权重并提供前缀二分。`FoliateEngine.kt` 删除 ReaderMetadata 缓存与同次 open 的第二份 archive，构造失败关闭句柄；`EngineReaderLocations.kt` 在旧 href 不匹配时使用受范围约束的章节 index。F6 的 JS 比例/回退仍待 B3，不能标全部完成。

已定位现有 Android Studio JBR 21.0.6 与 SDK/NDK/CMake；SDK platform 的实际目录需进一步确认。下一步：编译、路径逻辑验证和仅 B1 差异的对抗性审查。

第一次 `:app:compileDebugKotlin --console=plain` 已通过（JBR 21.0.6，SDK platform 为 `android-37.0`）；不代表后续增量已编译。B1 增量 reviewer 指出取消可能丢弃 IO 返回的 archive、URI 二次解码会破坏百分号文件名；已修为在分派块内登记资源所有权、精确 ZIP 路径不二次解码。朗读 XHTML 的纯文本读取使用 HTML parser，避免 XML 模式缺失 body 容器导致空文。等待 reviewer 完整结论与反例验证。

B1 第二轮修正：旧 OPF-relative 路径恰好等于另一章新 canonical 路径时，以旧记录有效 index 消歧；canonical 路径不重复 URI 解码，输入中的字面百分号容错编码。reviewer 关于空白正则的候选发现正在核对，未经确认不计入缺陷。下一步完成 B1 反例验证及复审，然后固定该批提交作为后续增量基线。

B1 reviewer 已撤回空白正则候选（工具转义误读，实际源码正确）。另采纳增量建议：metadata/全目录锚点仍在 IO 构造，目录按 href→index Map 查询，避免本批引入主线程分配及 O(n²) 查询。后续只需验证本轮收口增量，不重新全量审查。

B1 第三轮：将已 canonical 的 OPF/nav base 按 URI 路径组件重新编码后解析新的 raw href，防止 `OPS%20/`、`OPS[1]/` 目录被二次解释或拒绝；这与对 raw href 的首次 decode 分离。准备对编译后的真实 JVM 类验证这些边界，临时样章与探针用完删除。

B1 实际 JVM 探针首轮：四个路径/fragment 断言与 archive canonical 断言通过；嵌套 span 分组的章节标题断言失败，原因是父组标题先占用同章标题。已改为子目录标题优先，正在重编译并重跑剩余断言。临时样章与 Java 源已由临时目录上下文清理。reviewer 对取消、UI/index、canonical/base 四处收口复查已无新增重要发现。

B1 收口验证：最终源码 `:app:compileDebugKotlin --console=plain` 通过；对编译后真实 EpubArchive JVM 类执行 11 项断言全部通过，覆盖特殊字符 base、百分号文件名、relative fragment、嵌套 span/nav、多 token properties、linear 权重、旧 index、canonical 往返、结构复用与独立 ZIP 关闭。临时 Java/EPUB 已清理。reviewer 指出的重要问题均收口；仅最终子标题优先的一行修正由主 Agent 检查并由真实类探针验证。B1 设备验收仍待用户，F6 剩余 JS 比例/失败回退并入 B3。下一步 B2。

### B2 / 第一轮修改，待语法、编译与增量复审

B1 基线提交 `5c6ad6a`。新增 `native-loader.js`，通过会话专属 ordinary-200 条目端点读取资源，保留 EPUB parser；预取改成最多两章且单章不超过 512KiB 的原文字节，不再调用 section.load 增引用。Kotlin 端拒绝跨 origin/过期会话资源，并将 ZIP 错误转为响应；字体 URL 使用内置 revision 或导入字体 SHA-256，导入摘要在 IO 计算并检查取消。OpenCC 编译改进程复用并 single-flight，预热归属会话 scope。

上游维护补丁：EPUB 缓存可显式清空、manifest href Map、去除书内可执行节点/属性；Paginator CSS 处理器可解绑，字体异步回调检查当前文档归属。宿主加 CSP、转换器按 book 只装一次、转换重开清旧缓存并重放 flow。简繁 generation 与完整导航协议仍留 B3；当前中间状态不代表整条切换链路完成。

下一步先检查 native 预取取消/在途去重边界，跑 JS 语法与 Kotlin 编译，然后仅审 B2 差异。

B2 第二轮：原文预取淘汰/清理/关闭会取消无正式消费者的请求，正式加载接管在途请求后不被预取淘汰误杀。四个 JS 文件语法与 diff 检查通过；Kotlin 编译通过（随后又补字体 InputStream 的延迟读取 JNI 屏障，须后续重编译）。Node 临时探针已验证 raw-prefetch single-flight、消费者所有权、淘汰取消、512KiB 限制、缺失资源与 dispose。reviewer 正在只审 B2 差异。

B2 reviewer 反馈收口：取消的 speculative pending 在 abort 前同步移出索引，防正式加载误接已取消 Promise；CSP 显式允许包内 blob 音视频。撤销开书时全目录字体 SHA 读取（它会读取未选字体并让无关坏文件阻断开书）；当前导入字体先按会话隔离 URL，B3 仅在准备当前选中字体时解析实际内容身份。下一步复查这几处增量并重新编译。

B2 关闭补充：宿主 close/pagehide 释放 renderer、原文预取与 book Blob；原生销毁前发 best-effort close，再卸页/销毁，不再写“立刻回收”的未经测量注释。B3 还需让在途异步工作在关闭后不能重建或发布。

B2 收口：最终 Kotlin 编译通过，JS 语法与 diff 检查通过；独立 reviewer 对预取取消、CSP媒体、字体准备回归的修正复查无新增 P1/P2，附加纯逻辑反例也通过。B2 只完成资源/生命周期基础；选中字体身份、异步 generation、真实完成状态在 B3，设备验收均未执行。用户 U-FOLIATE-01 原始反馈已单独记录，未标解决。下一步 B3。

### B3 / 正在修改，尚未集成

B2 基线 `9ea12b2`。已新增 ReaderRenderState 契约；JS 宿主开始改为单在途/最新请求队列，词表局部加载后核对 ID 才提交，初始 target/style/flow 一次执行，目标 FontFace 与重排后才 complete。SectionProgress 加章内/页首全书比例与前缀二分，排除 non-linear 的首尾边界。此时 Kotlin 桥仍在接线，不能构建为用户使用版。下一步完成 native request/deferred/失败态和 UI 接线，再增量审查。

B3 第二轮接线：Kotlin Bridge 事件收回 Main，按 request ID 持有 deferred；只有最新 complete 可发布正式位置/Ready，失败/超时/关闭有明确终态。初始目标与样式放入 open operation，不再书首先出位置；仅按选中字体计算导入字体摘要，按会话缓存该不可变字体身份。新位置分别持久化 section/total 比例并写版本，旧 Foliate 双写比例在 CFI 失败时按 total 回退。尚未完成 UI 与逻辑探针，下一步移除固定延时完成条件并编译。

B3 第三轮：UI 对 Foliate 只依据 rendering 阶段决定加载/导航层，同位置字体完成不依赖 location 变化；失败提供重试、系统字体重试与返回。保留 PDF 原有完成路径。EPUB 字体选择不再阻塞等待 Compose preload，原生排版默认仍保留该准备。宿主避免每次操作重复设置相同 flow/CSS；初始词表在首次 renderer 创建前提交。下一步编译并验证请求失效/字体失败/close race。

B3 首次编译通过。两位 reviewer 仅审 B3 差异，发现并收口：① 调用方（如停止朗读）取消等待会丢失 ACK 所有者，改为会话 scope 持有准备/ACK/期限，调用方可取消等待，session 关闭仍取消全部；② 请求被合并只作为正常业务完成返回，不再向常驻朗读跟随 worker 抛协程取消；③ 普通 next/previous 在 renderState 标明原因，不额外盖导航遮罩；④ 固定版式同 spread 直接定位需更新 side 并发 relocate，已维护最小上游补丁。正在为这些增量及 JS 调度做逻辑探针与收口复查。

B3 取消边界补充：会话 worker 在 Main 分派块内与请求登记一起启动，避免调用方在 withContext 返回边界被取消时留下无人处理的请求；等待方取消不回滚已经接收的导航，但不再触发后续朗读目标，真正 session 关闭仍取消全部。初始化失败后不接受迟到 hostReady 重启，用户需显式重试新会话。

B3 Node 宿主探针通过：初次只进入保存目标，flow/CSS 在首次定位前应用；没有临时 relocate 向原生发布；旧词表返回不会重建/提交，坏 CFI 确实回退，目标 FontFace 失败进入 failed，词表在途关闭不会复活。另真实 SectionProgress 探针通过 non-linear 首尾、二分边界、section/start/next 比例和零权重。均为内存替身/纯逻辑证据，不是 WebView/设备验收。取消与普通翻页遮罩的 Kotlin/UI 收口、FXL 同 spread 修正正由两位 reviewer 只复查对应差异。

B3 收口复审：两位 reviewer 确认所报问题均关闭，无新增 P1/P2。真实 fixed-layout.js 替身探针由 reviewer 重跑，同 spread 左右页依次报告 `[0,1]`。另采纳过期任务异常也按 superseded 正常完成的建议，避免过期字体失败影响旧消费者。最后增量需编译后固定提交；U-FOLIATE-01 的实机流畅度仍保持开放。

B3 最终增量编译通过，JS 语法与 diff 检查通过，原生/JS 两位 reviewer 的限定收口复查无新增 P1/P2。初始与操作完成协议、字形 generation、目标字体、失败态、位置版本均已接通；下一步 B4 收口业务层旧 href/index 映射、上游补丁与历史文档校正，然后执行项目完整构建命令。

### B4 / 正在收口

B3 基线 `ba39f8e`。统一阅读页与朗读的章节解析规则，未知目标在朗读侧仍明确失败；兼容位置/目录朗读选择允许在阅读顺序数量相同时用 index 跨接旧 OPF-relative 路径。新 anchor 带 readingOrderSize，旧批注回退保留原章节 index。没有重写历史书库与批注。原交接顶部追加历史限定说明，保留原测量事实。下一步仅审 B4 差异，生成上游维护说明并运行规定编译/lint/Release 构建。

B4 规范化补充：UI 对 epubPathVersion=2 的 href 不再经 Android Uri 二次解码，避免字面 `%20` 文件名与空格文件名在章名/朗读解析中碰撞；旧格式仍保留单次 Uri 解码兼容。

B4 reviewer 指出共享 helper 的 index 兜底会让未知 href/不匹配章节数在朗读侧被误认。已收紧：显式章节数不匹配返回未知；v2 必须 canonical href 精确匹配；旧记录的 index 仅能在 canonical 或 metadata 保存的真实 manifest-relative alias 匹配时消歧，不能单凭数字跳章。EpubArchive 的阅读顺序锚点增加 legacyHref 作为此兼容证据；业务旧坐标的 index 桥接也不再把缺失数量字段直接当作相等。正在对这项收口差异复查。

B4 再收口：新正式位置/选区携带 archive 实际 legacyHref，业务坐标仅在同数量且 href/真实别名匹配时采用 index；相同 href 多次出现在 spine 时，v2 使用已验证 href 的 index 消歧。不存在可证明匹配的目标继续保持未知，不落到另一章。

首次完整规定命令已通过（`compileDebugKotlin + lintVitalRelease + assembleRelease`，2m20s），但它开始于 B4 最终 alias/index 修正之前，只作中间构建证据。待本轮收口复查后需再执行最终命令，不能用中间 APK 声称最后源码已验证。

B4 限定收口复查：reviewer 确认数量不符/未知路径误认问题关闭，无新增 P1/P2；未重新审查 B1–B3。最终完整命令已重新启动，结果待回填。

## 交付口径与后续验收

源码修复映射：F1→B2 原文预取/缓存所有权；F2→B2 失效/监听与 B3 request ID；F3→B3 单次目标初始化；F4→B3 ACK/状态/同位置完成；F5→B1+B4 路径、fragment、真实 alias；F6→B1+B3 权重/比例与版本；F7→B1 不可变结构；F8→B2+B3 Web Font/资源身份；F9→B3 Failed/重试；F10→B2 CSP/书内脚本屏障。映射不代表设备验收通过。

当前不盲目实施的性能假设：WOFF2/按章字体子集、资源重写并发扩大和额外预排版 WebView。先看统一设备分段测量，不能用历史 Readium 或桌面探针数字承诺收益。预热 WebView 保留，其收益/驻留成本也没有本轮 A/B 设备数据。

用户统一设备验收清单（当前均待验收）：

- 初始滚动必须实际连续滚动；滚动↔分页切换后方向与单次手势页数正常，重点覆盖 U-FOLIATE-01 的卡顿/奇怪翻页原始反馈。
- 保存到中段后重开，直接进入正确目标、字体和字形；快速退出/强杀后不被临时书首覆盖。
- 连续远跳/反向拖进度条、脚注 non-linear 项、同章 fragment 和多级目录，预览章名与落点一致。
- 原文→简体→繁体→原文快速选择、切换中退出重开、跨章与回跳，不残留旧字形或丢失滚动模式。
- 字体同位置切换、快速选择、导入字体不可读/缺失时的错误与系统字体重试，不等待位置必须变化。
- 朗读跟随过程中切字体/字号、停止/结束朗读，不留下永久遮罩，后续跟随不因请求合并退出。
- 固定版式同 spread 两页的目录/进度定位，损坏章节/脚本样章、包内图片及音视频、批注保持。

真机耗时/帧时间/内存由用户测；Mac 模拟器测试等待后续明确指令。未发布、未推送、未运行设备测试。临时逻辑探针没有加入仓库测试体系。

## 最终交付检查（2026-10-26）

- B4 最终 alias/index 修正后的完整命令通过：`:app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain`，1m56s，159 tasks；环境为 Android Studio JBR 21.0.6、SDK 37.0、现有 NDK/CMake。
- 六个相关 JS 模块语法检查、`git diff --check` 通过；逐批 reviewer 仅审新增差异，重要发现已修正并限定复查。没有重建历史单测/设备测试。
- APK 实物为 `app/app/build/outputs/apk/release/app-release.apk`，30,848,358 bytes；实际包信息 `com.eyue.reader` / `2.0.5` / versionCode `46` / MainActivity，未修改版本号或发布。
- APK SHA-256：`8669f5ad213c109e623b4fe70f25165867e0bff7bc7795df2e26ac37a21c561b`。
- `apksigner verify --print-certs` 通过；当前本地构建使用 **Android Debug 证书**，不是正式更新发布签名。证书 SHA-256 为 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`。不将其宣称为正式签名发布包。
- 实际 APK 内 host/HTML CSP/native-loader/四个核心补丁/UPSTREAM.md 与最终工作区逐字节一致。首次 SHA 计算因本机 Python 3.9 不支持 hashlib.file_digest 失败，改为兼容流式 SHA-256 计算；不影响此前成功的包内比对。
- 临时 Java/EPUB/Node 验证均无仓库测试文件残留；构建产物和 mapping 保留供后续用户验收。
- 开书/拖进度/字体/简繁的设备耗时、帧率、内存均未测；U-FOLIATE-01 与上述设备清单全部保持待用户统一验收；Mac 模拟器未启动。

代码阶段已完成。恢复或进入设备验收时先读本文件、Git 提交与实际 APK 哈希，不用历史模拟器数字作为本轮通过证据。
