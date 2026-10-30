# EPUB 正文字距、行距与段距覆盖

2026-10-29 开始，2026-10-30 按用户补充检查行距/段距并将默认字号改为19。分支 develop。原始样书为 `/Users/lanwenxing/Documents/易中天中华史.epub` 与此前保留的《诡秘之主》解包副本；原书、附件、design 均不修改。不扩展为引擎替换或开书/手势重做。

## 确定的根因

《易中天中华史》为 reflowable。stylesheet.css 约30处 letter-spacing，.calibre21/.calibre24 正文显式0，部分行内节点 normal。body 的 !important 只是继承候选，不能覆盖子节点自己的声明。实际 text/part0007.html 在旧路径0→1→3→−0.2px时正文计算字距始终normal，正文extent4441不变。

《诡秘之主》源CSS没有 letter-spacing，但正文 justify 通过分配空隙贴齐行末，字距增加会被这部分空隙抵消。实际 Chapter_0002.xhtml 的旧路径0→1px首字符advance22.328→22.25，extent7313不变，因此部分字看似没有移动。

行距存在同类问题：19px字号时，两书正文各自声明 line-height:1.2/1.3，旧路径请求1.65→2.4→1.2，正文计算值分别一直22.8/24.7px。段距的旧全局 p/blockquote/li 规则在两书普通CSS上能生效，但更强的行内!important或物理/逻辑margin顺序仍可阻止它；这项边界由专项Chrome反例证实，不能描述成两书段距原本全部失效。

## 实施路径与所有权

- [x] 新增 `reader-prose.js`：每个有限存活Document用WeakMap共享一次正文快照，保存本功能持有的原始inline声明、优先级、margin家族顺序。只读现有文本节点，不拆分/新增正文节点，不改CFI结构，不扫整本spine。默认行距/段距会初始化该快照；字距0不增加独立扫描。数值变化使用CSS变量，不逐次重写全部节点。
- [x] `FoliateEngine.kt` 将UI归一化em还原为阅读px根变量，正文/粗体/不同字号inline使用相同固定字距。移除全局body字距，避免题签继承污染。非零字距才将原justify正文改为start、justify末行改auto；归零恢复原inline字距/对齐与优先级。
- [x] 行距对正文块和实际文本拥有者（包括inline）同时应用单位倍率变量，防止仅修改块、整段span仍以原行高撑开。保留原body行距与段落规则作为既有非正文回退，避免无关标题/出版页变化。数值防NaN与范围限制保留。
- [x] 段距只控制 p/li/blockquote 的逻辑上下边，在原物理!important之后追加，保留水平缩进。释放控制时恢复原margin家族cssText，保留var/calc、物理/逻辑顺序及其他功能当前的颜色/字体声明；不用计算px覆盖原CSS表达式。
- [x] 标题、整页插图、媒体/表格/注音、语义脚注/题签、定位/浮动、局部背景图、居中/行末对齐等不作为普通正文强推。只有被实际修改正文包住的特殊子树才添加继承边界，head首个零特异性普通样式隔离新增继承；作者class/inline/响应式em/calc/var仍优先。不使用inline!important冻结装饰字距。
- [x] `host.js` 已加载/新load/retired旧字体转换文档/回滚沿现有样式所有权应用字距；`surface-utils.js` 与 `paginator.js` 在新CSS注入后、尺寸计算前应用行距/段距，延续原布局和位置恢复流程。
- [x] `ReaderFonts.kt` 工厂默认字号21→19。新建、未设置与重置走共同默认源；已有保存配置不批量覆盖。仿宋/1.65行高/0.7段距/0字距/四向边距其余默认不变。

## 增量对抗性审查

复审范围仅本轮diff。审查并修正了装饰继承边界用inline强制px会阻断em字号联动、清理空style需先触发CSSOM序列化、margin shorthand var无法逐长属性正确快照等问题。补查实际生产代码其他边距写入点，正文p的margin家族不与body/host/overlayer边距所有权交叉。字号/字体、tracking归零、leading/gap互相切换不删除对方属性。

额外实测发现quirks文档中整段包inline时，将inline line-height设normal仍留下原基线；现正文块与实际inline文本拥有者使用同一倍率，Range逐行基线断言验证生效。XML/XHTML边界style使用XHTML命名空间创建，避免HTML-only辅助节点在真实EPUB失效。

## 桌面Chrome验证（2026-10-30）

临时探针通过本地服务加载生产 ScrollFrame、Paginator 与 reader-prose.js，以及真实两书原HTML/CSS/字体资源，不篡改生产模块或源文本。探针和临时解包副本收尾删除，不加入仓库测试夹具。

- 两书0→1→3→−0.2→0px负/正对照。新路径普通正文计算值为1/3/−0.2px，归零恢复原justify与原extent。诡秘首字符advance随1/3/−0.2px变化为22/24/20.796875；文本签名未变。
- 实际生产Paginator以原文本Range恢复位置，三档字距下两书的原锚点都在400×700视口内，共6次定位核对；补充19px字号同时改变行距/段距/字距的6次重排定位也全部保持原锚点可见。不以DOM几何代替手机CFI实测。
- 两书各5档行距/段距负正对照。新路径19px字号时，行距1.65/2.4/1.2得到31.35/45.6/22.8px；段距0.7/2/0得到6.65/19/0px。普通正文颜色、文本签名保持。旧路径行距仍固定为22.8/24.7px，段距在这两书普通段落原本有效。
- 131项字距边界断言：inline!important、不同字号inline、归零、原优先级、justify-last、ruby/sup/SVG、局部色块、装饰.1em在21→28字号时2.1→2.8px、无残留空style、其他当前颜色声明保留。
- 15项行距/段距断言：正文块与全包span实际基线31.343px（目标31.35px）、physical/logical!important顺序、var shorthand、零段距、独立标题/定位题签、tracking归零不撤行距、关闭布局后恢复原line-height及margin表达式/顺序，其他功能当前blue!important仍保留。
- application/xhtml+xml文档验证：开启后31.35px行高/6.65px段边，命名空间style.sheet有效；关闭后恢复原22.8px行高、12px逻辑段边和原var表达式。

## 构建与交付

最终源码执行 `:app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain` 通过，BUILD SUCCESSFUL in 1m31s。JS四个变动模块语法与git diff空白检查通过，增量只读复审未发现确证阻断。UPSTREAM.md全部登记摘要与实际字节相符。

实物APK为 `app/app/build/outputs/apk/release/app-release.apk`，31,682,953 bytes，SHA-256 `c8918890e7fd307fd3530e8d3219f52b118e3d70ec35df378f10a22ea448070e`。Manifest为com.luoshu.reader / 3.0.0 / code46；本地签名为Android Debug（SHA-256 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`），不能称为远端正式签名包。APK中的reader-prose.js/host.js/paginator.js/surface-utils.js与最终源码逐字节一致，无过渡reader-tracking.js残留；DEX含三项正文变量标记。

本轮不自动推送/发布，未启动模拟器或真机。桌面Chrome结果只证明这些样书与反例的样式/几何机制，不代表手机视觉/耗时/FPS已经通过。普通正文主动设置字距时改为行首对齐，是避免justify抵消的明确取舍；字距归零恢复书内对齐。特殊出版排版保持保守边界，不承诺任意EPUB所有元素都被强制统一。

## 发布授权（2026-10-30）

用户明确要求“推送并且发布”，撤销本轮仅本地提交限制。源码修复e7e7c3a；发布前合回远端main的build70自动版本清单提交f37cbee，没有其他远端源码差异。将develop已验证内容推送main触发现有Android Release，自动递增版本并通过正式证书门禁。不重复dispatch、不持续监听，不把工作流触发说成APK已发布。
