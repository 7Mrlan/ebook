# 内置阅读字体

四套开源字体均取自作者官方发布的原始 TrueType 文件，未修改字体轮廓、字重或内部名称；仅将 Android 资源文件命名为 reader_*.ttf。均为 SIL OFL 1.1，允许随应用嵌入分发，完整许可及版权声明随包保留。

## 选择依据

2026-10-23 核对 GitHub 关注度、作者说明、简体覆盖与同文预览。星数只是社区关注信号，不代表手机安装量。默认采用笔画饱满的霞鹜臻楷，其余三套分别提供屏幕楷体、圆润手写、自然随笔风格。参考图无法唯一识别原字体，因此不声称同款。

## 霞鹜臻楷（默认）

- 官方项目：https://github.com/lxgw/LxgwZhenKai
- 观察星数：922；版本：v0.827；发布：https://github.com/lxgw/LxgwZhenKai/releases/tag/v0.827
- 固定版本提交：`c576bb1fbf557b4c7bce13c6fc808cbae8e50efa`。
- 官方原文件：`LXGWZhenKaiSlabGB-Regular.ttf`；下载：https://github.com/lxgw/LxgwZhenKai/releases/download/v0.827/LXGWZhenKaiSlabGB-Regular.ttf
- 应用资源：`R.font.reader_zhenkai`；17,453,376 bytes。
- SHA256：`bf4ea8c39b51784469020120125715d3075137233fe337b5d0a7327f9dfc03bd`。
- 完整许可：[LICENSE-zhenkai-OFL.txt](LICENSE-zhenkai-OFL.txt)；[上游原文](https://github.com/lxgw/LxgwZhenKai/blob/c576bb1fbf557b4c7bce13c6fc808cbae8e50efa/OFL.txt)。

## 霞鹜文楷屏幕版

- 官方项目：https://github.com/lxgw/LxgwWenKai-Screen
- 观察星数：2207；版本：v1.530；发布：https://github.com/lxgw/LxgwWenKai-Screen/releases/tag/v1.530
- 固定版本提交：`34f2c5602eb51d7455a0032c56ea9b0029edab53`。
- 官方原文件：`LXGWWenKaiGBScreen.ttf`；下载：https://github.com/lxgw/LxgwWenKai-Screen/releases/download/v1.530/LXGWWenKaiGBScreen.ttf
- 应用资源：`R.font.reader_wenkai`；26,456,786 bytes。
- SHA256：`0df4009ac9dce6eb3b8cb4c4e90de67bb9745e8992a255c03a58dd5fe3f1e503`。
- 完整许可：[LICENSE-wenkai-OFL.txt](LICENSE-wenkai-OFL.txt)；[上游原文](https://github.com/lxgw/LxgwWenKai-Screen/blob/34f2c5602eb51d7455a0032c56ea9b0029edab53/OFL.txt)。

## 小赖

- 官方项目：https://github.com/lxgw/kose-font
- 观察星数：2342；版本：v3.126；发布：https://github.com/lxgw/kose-font/releases/tag/v3.126
- 固定版本提交：`58beef8eceeab3ed51d5da173e016842dd5681fd`。
- 官方原文件：`Xiaolai-Regular.ttf`；下载：https://github.com/lxgw/kose-font/releases/download/v3.126/Xiaolai-Regular.ttf
- 应用资源：`R.font.reader_xiaolai`；22,220,806 bytes。
- SHA256：`e2f68daf0e72777a8cf58bc83de1b98634b251e537ddbfca24b0ae50d1802da2`。
- 完整许可：[LICENSE-xiaolai-OFL.txt](LICENSE-xiaolai-OFL.txt)；[上游原文](https://github.com/lxgw/kose-font/blob/58beef8eceeab3ed51d5da173e016842dd5681fd/OFL.txt)。

## 悠哉

- 官方项目：https://github.com/lxgw/yozai-font
- 观察星数：1276；版本：v0.868；发布：https://github.com/lxgw/yozai-font/releases/tag/v0.868
- 固定版本提交：`90a91ca019faad7b7dae885a4f70a44359021333`。
- 官方原文件：`Yozai-Medium.ttf`；下载：https://github.com/lxgw/yozai-font/releases/download/v0.868/Yozai-Medium.ttf
- 应用资源：`R.font.reader_yozai`；15,238,394 bytes。
- SHA256：`05f50f252b45197d0d6148a4abc3e37c7cd4cfdf03c955b57c25d53d924f835f`。
- 完整许可：[LICENSE-yozai-OFL.txt](LICENSE-yozai-OFL.txt)；[上游原文](https://github.com/lxgw/yozai-font/blob/90a91ca019faad7b7dae885a4f70a44359021333/OFL.txt)。

臻楷采用官方 LXGWZhenKaiSlabGB-Regular，是作者以文楷为基础调整、后续使用 zi2zi 辅助补字的较粗字形版本。文楷采用完整 GB Screen 版本，而非上一版 Lite Medium。小赖和悠哉采用各自官方 Regular / Medium 版本。四套都通过字体表读取及 GB2312 全部 6763 汉字覆盖检查；其他未覆盖字符继续由 Android 系统回退。

字体文件合计 81369362 bytes。更新字体必须同步更新 catalogue revision，避免复用旧字形的分页度量。宋体、黑体、Droid 原内置二进制及其许可资源已移除。
