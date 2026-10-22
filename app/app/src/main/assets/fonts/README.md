# 内置阅读字体

这三套字体随 APK 离线分发。二进制只放在 `app/app/src/main/res/font/`，本目录保存许可全文、版权声明及可追溯信息。字体均直接取自作者或 Android 官方，未做子集化、轮廓修改、字重转换或内部名称修改；资源文件名仅用于 Android 资源引用。

## 霞鹜文楷（默认候选）

- Android 资源：`R.font.reader_wenkai`，文件 `app/app/src/main/res/font/reader_wenkai.ttf`。
- 原始文件：`LXGWWenKaiLite-Medium.ttf`；内部家族名称 `LXGW WenKai Lite Medium`。
- 版本：官方 `v1.530`，内部版本 `Version 1.530; October 18, 2026`。
- 固定提交：`b712c83d98acf977bacfb7fb010207802808bda9`。
- 作者仓库：[lxgw/LxgwWenKai-Lite](https://github.com/lxgw/LxgwWenKai-Lite)。
- 原始下载：[v1.530 / LXGWWenKaiLite-Medium.ttf](https://github.com/lxgw/LxgwWenKai-Lite/releases/download/v1.530/LXGWWenKaiLite-Medium.ttf)。
- 固定版本说明：[README](https://github.com/lxgw/LxgwWenKai-Lite/blob/b712c83d98acf977bacfb7fb010207802808bda9/README.md)。
- 许可：SIL Open Font License 1.1；完整许可和版权信息见 [LICENSE-wenkai-OFL.txt](LICENSE-wenkai-OFL.txt)，对应[上游原文](https://github.com/lxgw/LxgwWenKai-Lite/blob/b712c83d98acf977bacfb7fb010207802808bda9/OFL.txt)。
- 文件大小：13,801,408 bytes。
- SHA256：`9282063131640c9558a102560cf6d6f8ecc4bb441e74f2bcff032ce4786238d0`。

采用作者提供的 Lite Medium，以较粗的文楷笔画呈现手写楷书阅读感，同时控制安装包大小。它是官方轻便版的 Medium 字重，**不是霞鹜文楷屏幕阅读版**，也未修改成该版本。作为设计依据，作者在[屏幕版介绍](https://github.com/lxgw/LxgwWenKai-Screen/blob/34f2c5602eb51d7455a0032c56ea9b0029edab53/Readme.md)中解释，较粗的 Medium 更适合 PC 和 Android 屏幕。完整屏幕版 v1.530 单个文件为 26,095,590 bytes，本项目选择 Lite 版本避免仅默认字体就占用约 26 MB。

上游 Lite 明确保留 GB/T 2312 的 6763 个汉字和《通用规范汉字表》8105 字，减少部分生僻汉字及谚文。因此不把 Lite 宣称为 GB 18030-2022 实现级别 2 的完整字体；缺字仍交给 Android 系统回退。

## 朱雀仿宋

- Android 资源：`R.font.reader_serif`，文件 `app/app/src/main/res/font/reader_serif.ttf`。
- 原始文件：`ZhuqueFangsong-Regular.ttf`；内部家族名称 `Zhuque Fangsong (technical preview)`。
- 版本：官方 `v0.212`，内部版本 `Version 0.212`。该版本是作者发布的预览测试版。
- 固定提交：`803217b9663d1c6e1402e91acc94e4f572713d73`。
- 作者仓库：[TrionesType/zhuque](https://github.com/TrionesType/zhuque)。
- 原始下载：[v0.212 / ZhuqueFangsong-v0.212.zip](https://github.com/TrionesType/zhuque/releases/download/v0.212/ZhuqueFangsong-v0.212.zip)，取其中未修改的 `ZhuqueFangsong-Regular.ttf`。
- 固定版本说明：[README](https://github.com/TrionesType/zhuque/blob/803217b9663d1c6e1402e91acc94e4f572713d73/README.md)。
- 许可：SIL Open Font License 1.1；完整许可和版权信息见 [LICENSE-zhuque-OFL.txt](LICENSE-zhuque-OFL.txt)，对应[上游原文](https://github.com/TrionesType/zhuque/blob/803217b9663d1c6e1402e91acc94e4f572713d73/LICENSE.txt)。
- 文件大小：8,824,084 bytes。
- SHA256：`558c62730844fe54ba220146ed62f859d4e2880188d92d985f8921c6e3743bc4`。

作者以正文仿宋为目标设计该字体，提供与文楷不同的书卷排印风格。所选二进制完整覆盖 GB/T 2312 的 6763 个汉字及《通用规范汉字表》8105 字；其他未覆盖文字依赖系统回退。

## Droid 黑体

- Android 资源：`R.font.reader_sans`，文件 `app/app/src/main/res/font/reader_sans.ttf`。
- 原始文件：`DroidSansFallback.ttf`；内部家族名称 `Droid Sans Fallback`。
- 版本：`Version 2.55b`；取自 AOSP `android-4.4.4_r2` 的官方字体资源。
- 固定提交：`63ade05d76785975fc3292ca030abbaa1dda8891`（`platform/frameworks/base`）。
- 原始文件：[Android 官方 Gitiles 固定提交](https://android.googlesource.com/platform/frameworks/base/+/63ade05d76785975fc3292ca030abbaa1dda8891/data/fonts/DroidSansFallback.ttf)。使用 `?format=TEXT` 获取后解码 Base64，字节未修改。
- 许可：Apache License 2.0；完整许可及上游 NOTICE 见 [LICENSE-droid-Apache-2.0.txt](LICENSE-droid-Apache-2.0.txt)。另保留 [NOTICE-droid-AOSP.txt](NOTICE-droid-AOSP.txt) 和取自字体内部版权字段的 [NOTICE-droid-copyright.txt](NOTICE-droid-copyright.txt)。
- 官方许可证据：[字体目录 README](https://android.googlesource.com/platform/frameworks/base/+/63ade05d76785975fc3292ca030abbaa1dda8891/data/fonts/README.txt)、[字体目录 NOTICE](https://android.googlesource.com/platform/frameworks/base/+/63ade05d76785975fc3292ca030abbaa1dda8891/data/fonts/NOTICE)。
- 文件大小：3,939,852 bytes。
- SHA256：`05d71b179ef97b82cf1bb91cef290c600a510f77f39b4964359e3ef88378c79d`。

这是真实随包字体，提供简洁黑体，完整覆盖 GB/T 2312 的 6763 个汉字。该历史版本在《通用规范汉字表》8105 字中有 276 个较新或扩展区汉字未覆盖，需 Android 系统回退；不能宣称它单独完整覆盖 8105 字。

## 验证记录

2026-10-23 使用 FontTools 读取三套字体，开启 `checkChecksums=2`，逐一反序列化所有字体表，均成功，无校验和警告；资源文件与官方原始文件逐字节一致。

- `reader_wenkai.ttf`：26,115 glyphs，25,694 个 Unicode cmap 映射；GB/T 2312 汉字缺 0；8105 通规字缺 0。
- `reader_serif.ttf`：13,805 glyphs，12,882 个 Unicode cmap 映射；GB/T 2312 汉字缺 0；8105 通规字缺 0。
- `reader_sans.ttf`：51,064 glyphs，34,492 个 Unicode cmap 映射；GB/T 2312 汉字缺 0；8105 通规字缺 276。

GB/T 2312 汉字集合由 Python 标准 `gb2312` 编码的汉字区导出，计 6763 字。《通用规范汉字表》集合使用文楷官方 README 引用的 [cjktables 表](https://github.com/NightFurySL2001/cjktables/blob/master/china/standard/tongyong_guifan.txt)交叉核对，计 8105 字。

三套字体原始大小合计 **26,565,344 bytes（25.33 MiB）**。这只是字体资产大小，不代表 APK 最终增量、运行时内存、设备阅读效果或性能实测。Android 资源加载、文本绘制和缺字回退由应用的集成验证继续确认。

更换任何二进制时，须同步更新来源、许可、SHA256 及应用用于分页缓存失效的字体版本标识，避免用旧字体度量复用新字体的分页结果。
