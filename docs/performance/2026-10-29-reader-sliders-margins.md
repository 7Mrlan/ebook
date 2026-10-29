# 外观滑块、默认新配置与四向边距

用户反馈所有滑块多次拖动后卡手、页边距无效；要求研究适合阅读的默认配置，新建从默认而非当前配置复制。develop；不改用户附件。Root负责滑块/配置，独立luna/high负责初步边距接线，Root复核并修正分页公式/解析问题，最终统一构建。

## 根因与方案

- ReaderAdjustableSlider的draft使用remember(value)，提交后重新分配状态对象；pointerInput仅以range/step为key，长寿命手势协程继续持有旧对象，第二次拖动写到已离开UI的草稿。同时每个move把thumb位置量化至step。改为稳定草稿对象，空闲时同步外部value；连续原始值绘制thumb，数字/语义和松手提交才吸附步长。无每像素持久化或阅读重排；±按当前草稿累计，取消回当前值。切active profile时重建外观控件，旧手势取消，不能提交到新配置。
- saveAppearanceProfile用于保存/迁移当前外观，本身不是工厂默认。新增独立createDefaultAppearanceProfile：先autosave旧配置，再创建ReaderAppearance默认快照并apply，ID唯一；保留阅读方式、夜间模式、朗读和章节规则等非外观设置。
- ReaderStyle虽然已有四向margin，Foliate既没输出布局CSS，也未接入renderer，仍使用7%间隙和48px框架。新增有限0..64px的四向根CSS变量；连续流读取物理padding及可用inline尺寸，保留长章block方向不封顶；分页用C=viewport/列数−轴向两侧边距、G=两侧边距，root物理padding对齐，保证C+G为一列步长。PageDeck surface-only去掉旧独立阅读器框架/头脚，仅保留新边距，背景层仍铺满。未提供变量的独立paginator保留旧逻辑，固定版式不改。
- setStyles显式重算分页几何并保留anchor；初始无layout时不提前render。CSS内容变化仍走原有有界预热失效、styleReady和CFI恢复。不新增第二份未消费的payload。
- 字距0/负数、段距0现在明确写CSS，不能回落到出版物原值而看似失效；不全局抹掉局部背景或标题样式。

## 默认配置的依据与选择

一手来源：[W3C中文排版需求](https://www.w3.org/TR/clreq/)，本轮读取的版本为2026-10-07草案：正文原则密排，额外疏排用于特定场合；行间留白通常为字高50%–100%，短行可取较小值；书籍行长参考17–40字，窄屏需按媒介调整且不宜过短。[Android Material 3正文类型](https://developer.android.com/develop/ui/compose/designsystems/material3)提供bodyLarge 16/24的1.5行高比例作平台参考，不能直接当成中文电子书唯一标准。

据此保留用户已选朱雀仿宋21sp，默认字距由1.2px改为0；1.65行高对应0.65em留白，段距0.7，左右24dp，上下18dp，纸白/系统亮度、非加粗。360–430dp窄屏扣左右边距后约15–18个全角字，保留可辨识字号而不硬套纸书行长。1.65、0.7、24dp是本软件面向中文长篇的设计取舍，不声称规范规定了这些精确数值或存在适合所有人的唯一最好配置。

ReaderTypographyDefaults成为新建/新安装/重置共同基线；不批量改写已有profile。legacyReaderTypography旧缺省仍为19/1.85/.8/系统字体/横24，不把旧JSON缺字段误认成新默认意图。夜间模式是独立全局偏好，新建外观不会强行切回白天。

## 修改与验证计划

- [x] 滑块稳定草稿、连续跟手、离散提交及TalkBack离散steps。
- [x] 工厂新配置、统一默认与旧配置保存/ID/nonappearance保护。
- [x] 边距CSS单一接线、滚动/分页布局与原位位置恢复。
- [x] 最终增量审查、临时生产函数/Chrome布局探针、规定构建与实物APK核验。
- [x] 本地提交，不自动推送发布。未启动模拟器/实机，拖动手感/FPS仍待用户验收。

## 增量审查与临时验证

UI只读审查指出TalkBack需声明真实离散步数，已补intervalCount−1；六类区间均为整数步长。配置切换额外加入同步input generation守卫：profile点击先于重组时，旧滑块松手不能用旧settings快照覆盖刚选的新profile，A→B→A也使旧手势失效。

临时Kotlin probe用明确JBR运行，编译生产ReaderThemeProfiles.kt及生产readerSliderValue函数，DTO/JSON外围替身；六种范围各20次连续提交、端点、越界与step对齐通过；任意字体路径/图片背景/亮度/边距/黑字/加粗的当前外观，新建后旧profile完整保存，新ID唯一且factory快照生效，夜间/阅读方式/朗读等非appearance字段保留。非Compose手势/真实TalkBack测试，临时文件已清理。

边距中间实现曾因同作用域margin重复声明造成Chrome模块解析错误，已改readMargin并在Root实际Chrome重新验证；未用私有字段兼容hack掩盖。初稿把gap加到错误轴向，Root重算C/G/padding并移除surface-only旧7%/48px框架；连续长章的block尺寸不设视口上限，独立scrolled路径仍保留maxInlineSize上限。

最终生产模块桌面Chrome探针：400×650的surface-only分页，横排LTR/RTL步长均400、竖排LTR步长650；两套不对称margin可应用，根padding由18/20/24/12变成36/8/12/48，重排后原text-node Range仍在当前视口内（横排x48/y37、RTL x103.4/y37、竖排x363/y36）。连续流宽400的长文，padding更新后extent57600→72048，正文max-height保持none，证明没有把长章裁成一屏。初次探针使用collapsed元素Range读到空rect，已改为实际文本节点Range，未把空rect误判为CFI回归。

竖排叠加RTL的特殊写作方向组合尚未在本轮验证通过；常规“上下翻页”是手势轴而非该排版组合，本文不冒称覆盖所有竖排书。没有手机拖动帧时间/FPS测量。

最终两项独立增量复审完成：input generation在外部onSettings前更新，A→B→A的旧控件仍被拒绝；分页列公式、surface-only单一边距来源、初始ready guard与anchor恢复、连续流尺寸和scrolled排宽上限均无未处理阻断。0/负字距与0段距明确写入，原有背景分层保留。

最后profile input generation合入后，规定compileDebugKotlin/lintVitalRelease/assembleRelease全部通过（2m18s，160任务/28执行）；git diff --check与两个JS module syntax check通过。实物APK31,679,029bytes，SHA256 `495bfe5877e762051c7bae85b5ba0e0c3ad56672c91e0ca291b23113422956e7`；surface-utils.js与paginator.js逐字节等于冻结源码，四向margin CSS构造串存在DEX，UPSTREAM八core加helper哈希均核对一致。版本3.0.0/code46、包名com.luoshu.reader、label洛书。apksigner验证通过，本地Android Debug签名SHA256 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`，仅作本地验证，未声称是正式签名发布包。

临时browser/probe与构建日志取证后清理，不新增永久测试基础设施；用户附件保留。源码静态/桌面布局/纯函数证据与手机体验分开，不把120次函数提交称为120次实机滑动。

## 发布授权

用户随后明确要求提交并发布，撤销本轮仅本地提交限制。源码修复079a617；仅合回远端main的build69发布清单（update.json、release/update.json），不引入其他源码改动。沿用com.luoshu.reader、3.0.0基线、CI自动递增和正式证书门禁；推送main触发Android Release，不重复dispatch、不持续监听Actions，不把触发说成APK已生成。
