# EPUB 首屏字体与翻页就绪

状态：实现、Kotlin 编译与资源合并通过，Android CI 构建和设备验收待记录。基线 `07900db`，对应 2.0.3。开发分支 `develop`，设备验收跟踪 [#3](https://github.com/7Mrlan/ebook/issues/3)。

## 已确认的原因

旧方案先以系统字体排版，上报首个位置后调用 applyStyle 换装所选字体，触发第二次字体加载和排版；上一页位图虽然提前显示，但不能代表正文已经能够翻页。首次注册还会复制全部五款内置字体。

Readium 3.4.0 的 reflowable 脚本在 window.load 后才注册尺寸观察并报告 onDocumentLoadedAndSized，原生控制器据此就绪，因此当前章 eager 图片会进入交互就绪的等待条件。此结论只针对当前章节，不是全书图片解码。

## 方案依据

- [Google 字体优化](https://web.dev/articles/reduce-webfont-size)：unicode-range 按文档需要提供小字库。Readium 的 FontFamilyDeclarations 没有 unicode-range 字段，因此由出版物私有资源提供同步 head 脚本，安装互不重叠的子集与原字体字面。
- [HarfBuzz 子集 API](https://harfbuzz.github.io/harfbuzz-hb-subset.html)：支持 TrueType、CFF/CFF2、变量轮廓和 OpenType 排版闭包。固定 15.0.0 源码与 SHA-256；保留全部布局特性、名称与 hinting，检测不能安全处理的表和不允许子集的字体并保留原路径。
- [Readium 首屏脚本](https://github.com/readium/kotlin-toolkit/blob/3.4.0/readium/navigators/web/internals/scripts/src/index-reflowable-injectable.ts)：仅修改就绪触发，保留原尺寸观察、分页与位置控制；上游 bundle 摘要变化时构建明确失败，要求重新复核。
- [Readium CSS injector](https://github.com/readium/kotlin-toolkit/blob/3.4.0/readium/navigators/web/reflowable/src/main/kotlin/org/readium/navigator/web/reflowable/css/ReadiumCssInjector.kt)：直接插入 style 会改变无出版方样式书籍的默认排版判定，因此使用同步 head 脚本，正文节点结构保持不变。

不采用仅改内存字体资源：同一 Readium asInputStream 桥在 Windows JVM 的真实文件、缓冲和内存对照中，内存方案没有稳定优势，不能据此声称解决秒级开书成本。也不恢复为等待完整大字库后才展示的旧路径。

## 数据与生命周期

字集包含解码实体、大小写变体及全部受支持简繁变体；后者由四份 OpenCC 字典生成 66KB 的覆盖关系，SHA 标识参与资源身份，不预加载两套完整词典。URI 不随当前简繁选择返回不同字库；原字体字面覆盖其余码点。子集按原字体私有身份、算法版本、字符集失效，AtomicFile 发布，总文件预算 64MiB。跨会话写入串行，提交事务前检查关闭与取消。字符计划只保留最近 12 章，淘汰后可从不可变正文重建；字体脚本按请求生成，不累计保留全书 CSS。缓存不保留整套 CJK 字库在 JVM 堆中。

仅处理实际请求的正文；没有开书前全文排版或扫描全书图片。图片只读文件头，保留 EXIF 旋转后的固有几何；不修改正文节点、文本和原 EPUB。只给可靠新增尺寸的图片加可信标记，不能仅凭出版方的 width/height 提前放行，防止错误比例在图片载入后改变页数。

## 当前证据

本机 28,013,276 字节的 EPUB，选三个正文样本，连同简繁覆盖联合 2,144 个码点：文楷 13,277,464 → 1,129,856 字节；仿宋 8,354,056 → 1,411,600；小赖 11,185,652 → 908,844；臻楷 16,765,136 → 1,481,316。桌面原生生成约 8–37ms。逐码点轮廓、hmtx，以及 liga/kern/palt/halt/vert/ss01/smcp 七组特性的整段字形、cluster、advance 和 offset 均一致。悠哉包含 prop 表，保留原路径。

桌面 Chromium 加载实际 Readium bundle，插图人为延迟 1.4 秒：旧路径约 2.36 秒报告就绪；新路径约 100ms、所选字体已就绪且未请求整套字体，图片仍在加载。未知尺寸图片仍等到完成后报告就绪。此对照不是 Android 开书时间或帧率结论。

当前执行 `:app:compileDebugKotlin :app:prepareReadiumFirstLayout :app:mergeDebugAssets`，28 项任务成功。源码复核保留了取消、原子写入、原始文件身份与导航 generation 保护，并补齐基线旧阅读器漏传 pageTurnSensitivity 的编译问题。

用户随后明确清理全部旧测试：自有单测、设备测试、夹具、宿主脚本、JUnit/Robolectric/Compose 测试依赖及构建/CI 测试入口已移除，工作备份留在 Git 忽略的 `.tools/test-cleanup-before-prerelease/`。不把历史测试数字用于本版验收，不擅自重建测试。后续执行编译、Release lint、正式签名、实际 APK 字体脚本/JNI/16KiB 对齐核验与用户设备验收。加载界面按用户要求一并包含另一 AI 完成的风吹纸页骨架与单层生命周期动画。

## 验收与剩余限制

设备按 release/EPUB_FIRST_FRAME_PRERELEASE.md 验收首开、重开、冷启动、连续翻页、跨章、字体切换、目录、位置及批注；Agent 未启动设备。

含不支持的字体表、响应式或未知尺寸图片仍保留原边界；正文与简繁覆盖之外动态生成的额外字符可能需要原字体字面。出版物解析、冷 WebView 和设备字体解析成本仍需实测。不能把预发布或桌面对照写成所有书与字体已瞬开。

Windows E-SafeNet 导致 NDK clang++ 读到 C++ 密文，故本机原生构建不可验收。Git 正常读取的暂存源码为明文，可由用户授权的 GitHub Linux CI 正常构建，未修改安全软件策略。
