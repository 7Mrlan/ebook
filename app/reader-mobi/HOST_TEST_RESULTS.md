# MOBI Adapter 主机验证 · 2026-10-23

环境：macOS / AppleClang 21.0.0 / Android Studio JBR 21 / CMake 3.22.1 / libmobi 0.12 / jsoup 1.18.3 / EPUBCheck 5.3.0。

执行入口：

```bash
EPUBCHECK_JAR=/absolute/path/to/epubcheck-5.3.0/epubcheck.jar \
  app/reader-mobi/scripts/test-host.sh
```

脚本自身验证源归档 SHA-256：`78826d161c02ce93ff1cd62838b4d749df754f52185474b82e4093badf4689c1`；jsoup JAR SHA-256：`5be1ccd3228ae5fd6eed1bd6d827bac2bc65b91c20e9957d16ea65f739f15302`。

实际运行：同一 JNI/C/Java 生产代码在主机编译成功；成功生成 7 个 EPUB，逐个通过 EPUBCheck（每个均为 0 fatal / 0 error / 0 warning / 0 info）：

- `sample-ncx.mobi`：多章节与 NCX。
- `sample-cp1252.mobi`：非 UTF-8 / MOBI7 / 旧 HTML 排版。
- `sample-unicode-huffdic.mobi`：Unicode 与 HUFF/CDIC。
- `sample-unicode-uncompressed.mobi`：Unicode 非压缩文本。
- `sample-obfuscated-fonts.mobi`：KF8 与嵌入字体重建。
- `sample-multimedia.mobi`：图片/音视频/CSS资源。
- 自建纯 PalmDOC（CC0）：无 MOBI 头、原始换行、中文和 emoji 路径。

以上 6 个 upstream 样本来自固定官方源归档的 `tests/samples/`，内容自述为 libmobi 项目的测试书、作者 Bartek Fabiszewski；来源及上游许可见 vendor `SOURCE.md`。自建纯 PalmDOC 数据在 `ConverterHostTest` 中生成，无第三方书籍版权内容。

实际通过的行为断言：源文件 SHA-256 不变、正文文本未丢失、mimetype 第一项且无压缩、manifest/资源一致、XHTML 与导航存在、重复 src 最后重建值优先、缺失/孤立资源拒绝提交、Java 与 JNI 阶段取消保持异常、嵌入 NUL 路径拒绝、DRM v1/v2 明确拒绝、截断文件明确拒绝。复杂上游 PalmDOC 样本资源映射不一致时明确拒绝；该限制记录在 README。

这些是主机转换与格式合规验证，不是 Android ABI 执行、设备阅读体验、帧时或堆峰值测量。没有旧引擎对照性能数据，不宣称提速比例。
