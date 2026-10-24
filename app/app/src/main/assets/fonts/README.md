# 内置阅读字体

五套开源字体均取自作者官方发布的原始 TrueType 文件，保留字体轮廓、字重与内部名称；自 2026-10-24 起按 GBK 字表做子集化后嵌入（见下文「GBK 子集化」），被裁掉的字符继续由 Android 系统回退。均为 SIL OFL 1.1，允许随应用嵌入分发，完整许可及版权声明随包保留。

## GBK 子集化

- 字表：GBK 双字节全部可解码字符（20,902 个基本区汉字 + GBK 符号区、假名、希腊、西里尔、序号等）+ ASCII。字表由 `app/scripts/subset-reader-fonts.py` 确定性生成，不手工挑选。
- 验收：五套子集对「原始 cmap ∩ GBK 字表」的覆盖缺失为 0；被裁掉的只有 GBK 之外的 CJK 扩展 A/B、兼容区等生僻字形。
- 效果：五个文件合计 81,369,362 → 63,078,400 bytes，APK 内压缩后约 54.1 → 39.6 MB；首次开书向 `filesDir` 投影的写入同步等比下降。
- 保留字形的轮廓与排版表（GSUB/GPOS/vmtx）未修改；TrueType hinting 指令随子集去除（仅小赖原本带微量 hinting，文楷屏幕版本就不带）；`悠哉` 的 AAT `morx/feat/prop` 因 fontTools 无法子集而随之丢弃，Android 不读取这些表。
- 分页缓存：catalogue revision 必须随字节更新（见文末），换字后首次开书会重排一次。

## 选择依据

2026-10-23 核对 GitHub 关注度、作者说明、简体覆盖与同文预览。星数只是社区关注信号，不代表手机安装量。默认采用霞鹜文楷屏幕版，沿用原配置2的稍宽排版；另有臻楷、小赖、悠哉和恢复的朱雀仿宋。参考图无法唯一识别原字体，因此不声称同款。

## 霞鹜臻楷

- 官方项目：https://github.com/lxgw/LxgwZhenKai
- 观察星数：922；版本：v0.827；发布：https://github.com/lxgw/LxgwZhenKai/releases/tag/v0.827
- 固定版本提交：`c576bb1fbf557b4c7bce13c6fc808cbae8e50efa`。
- 官方原文件：`LXGWZhenKaiSlabGB-Regular.ttf`；下载：https://github.com/lxgw/LxgwZhenKai/releases/download/v0.827/LXGWZhenKaiSlabGB-Regular.ttf
- 应用资源：`R.font.reader_zhenkai`；16,765,136 bytes（原始 17,453,376 bytes，GBK 子集）。
- SHA256：`76efad289fe4dbd84509619122900327b3884329cbc0efe9379a437627201a9b`（原始文件 `bf4ea8c39b51784469020120125715d3075137233fe337b5d0a7327f9dfc03bd`）。
- 完整许可：[LICENSE-zhenkai-OFL.txt](LICENSE-zhenkai-OFL.txt)；[上游原文](https://github.com/lxgw/LxgwZhenKai/blob/c576bb1fbf557b4c7bce13c6fc808cbae8e50efa/OFL.txt)。

## 霞鹜文楷屏幕版（默认）

- 官方项目：https://github.com/lxgw/LxgwWenKai-Screen
- 观察星数：2207；版本：v1.530；发布：https://github.com/lxgw/LxgwWenKai-Screen/releases/tag/v1.530
- 固定版本提交：`34f2c5602eb51d7455a0032c56ea9b0029edab53`。
- 官方原文件：`LXGWWenKaiGBScreen.ttf`；下载：https://github.com/lxgw/LxgwWenKai-Screen/releases/download/v1.530/LXGWWenKaiGBScreen.ttf
- 应用资源：`R.font.reader_wenkai`；13,277,464 bytes（原始 26,456,786 bytes，GBK 子集）。
- SHA256：`2b65beeb43c44c2ee5a11225a19223e58fb5bfceb04e5b11847546cb4fba3d24`（原始文件 `0df4009ac9dce6eb3b8cb4c4e90de67bb9745e8992a255c03a58dd5fe3f1e503`）。
- 完整许可：[LICENSE-wenkai-OFL.txt](LICENSE-wenkai-OFL.txt)；[上游原文](https://github.com/lxgw/LxgwWenKai-Screen/blob/34f2c5602eb51d7455a0032c56ea9b0029edab53/OFL.txt)。

## 小赖

- 官方项目：https://github.com/lxgw/kose-font
- 观察星数：2342；版本：v3.126；发布：https://github.com/lxgw/kose-font/releases/tag/v3.126
- 固定版本提交：`58beef8eceeab3ed51d5da173e016842dd5681fd`。
- 官方原文件：`Xiaolai-Regular.ttf`；下载：https://github.com/lxgw/kose-font/releases/download/v3.126/Xiaolai-Regular.ttf
- 应用资源：`R.font.reader_xiaolai`；11,185,652 bytes（原始 22,220,806 bytes，GBK 子集）。
- SHA256：`9ef679e5d6d80c81c453339bd1459ad27cdb966c0af213b3edf5b14d999bcf69`（原始文件 `e2f68daf0e72777a8cf58bc83de1b98634b251e537ddbfca24b0ae50d1802da2`）。
- 完整许可：[LICENSE-xiaolai-OFL.txt](LICENSE-xiaolai-OFL.txt)；[上游原文](https://github.com/lxgw/kose-font/blob/58beef8eceeab3ed51d5da173e016842dd5681fd/OFL.txt)。

## 悠哉

- 官方项目：https://github.com/lxgw/yozai-font
- 观察星数：1276；版本：v0.868；发布：https://github.com/lxgw/yozai-font/releases/tag/v0.868
- 固定版本提交：`90a91ca019faad7b7dae885a4f70a44359021333`。
- 官方原文件：`Yozai-Medium.ttf`；下载：https://github.com/lxgw/yozai-font/releases/download/v0.868/Yozai-Medium.ttf
- 应用资源：`R.font.reader_yozai`；13,485,848 bytes（原始 15,238,394 bytes，GBK 子集）。
- SHA256：`e8e47d111d2ec6910851b4ef36a8c4a2822e952c208940af4647b68e7195ad29`（原始文件 `05f50f252b45197d0d6148a4abc3e37c7cd4cfdf03c955b57c25d53d924f835f`）。
- 完整许可：[LICENSE-yozai-OFL.txt](LICENSE-yozai-OFL.txt)；[上游原文](https://github.com/lxgw/yozai-font/blob/90a91ca019faad7b7dae885a4f70a44359021333/OFL.txt)。

臻楷采用官方 LXGWZhenKaiSlabGB-Regular，是作者以文楷为基础调整、后续使用 zi2zi 辅助补字的较粗字形版本。文楷采用完整 GB Screen 版本，而非上一版 Lite Medium。小赖和悠哉采用各自官方 Regular / Medium 版本。四套与朱雀仿宋均通过字体表读取及「原始 cmap ∩ GBK 字表」零缺失覆盖检查；GBK 之外的生僻字继续由 Android 系统回退。

字体文件合计 63078400 bytes（子集前 81369362 bytes）。更新字体必须同步更新 catalogue revision，避免复用旧字形的分页度量；重新生成子集用 `app/scripts/subset-reader-fonts.py`。宋体、黑体、Droid 原内置二进制及其许可资源已移除。

## 朱雀仿宋（恢复）

- 用户要求恢复1.9.9已有字体，使用历史已核验的同一原始文件，未重新选字体或改轮廓。
- 官方项目：https://github.com/TrionesType/zhuque ，版本v0.212（作者预览测试版）。
- 固定提交：`803217b9663d1c6e1402e91acc94e4f572713d73`。
- 原始发布：https://github.com/TrionesType/zhuque/releases/download/v0.212/ZhuqueFangsong-v0.212.zip ，文件`ZhuqueFangsong-Regular.ttf`。
- 应用资源：`R.font.reader_serif`；8,354,056 bytes（原始 8,824,084 bytes，GBK 子集）。
- SHA256：`aecf2c21d139195906b8d0804a1614b391864c75deb51ecad5b86a717de16524`；原始文件 `558c62730844fe54ba220146ed62f859d4e2880188d92d985f8921c6e3743bc4`，与已核验提交`4c5ee73`逐字节一致。
- 完整许可：[LICENSE-zhuque-OFL.txt](LICENSE-zhuque-OFL.txt)；原文：https://github.com/TrionesType/zhuque/blob/803217b9663d1c6e1402e91acc94e4f572713d73/LICENSE.txt 。
- 历史全字库核对见`docs/performance/2026-10-23-reading-release.md`及该批验证材料；本轮恢复相同字形后按同一 GBK 字表子集化，并保留实际FontFamily与分页缓存身份增量检查。
