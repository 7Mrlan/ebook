# MOBI → 内部 EPUB Adapter

公共入口：`com.eyue.reader.mobi.MobiConverter.convert(source, destination, checkActive): File`。

```kotlin
withContext(Dispatchers.IO) {
    val context = currentCoroutineContext()
    MobiConverter.convert(originalMobi, privateEpubCache) { context.ensureActive() }
}
```

`source` 永久保留；`destination` 必须不存在，且位于应用内部缓存/导入事务目录。转换同步执行，原生记录解析与重建之间、每个资源和 ZIP 复制块都会检查取消。libmobi 单次 `mobi_load_file` / `mobi_parse_rawml` 调用没有中途取消 API，因此取消延迟受当前原生阶段耗时影响。调用方仍负责文件身份、SHA-256、数据库事务和孤立缓存恢复。

边界与数据约束：

- libmobi 固定 `v0.12`，NDK `27.1.12297006`、CMake `3.22.1`，构建 `arm64-v8a` / `armeabi-v7a` / `x86_64` / `x86`。`libmobi.so` 与 `libeyue_mobi.so` 分离，未编入解密代码。来源、许可证、归档和逐文件 SHA-256 位于 `src/main/cpp/vendor/libmobi/`；许可证也随 AAR assets 分发。
- 优先解析 hybrid 中 KF8 部分。保留原始资源名称、OPF metadata/manifest/spine/NCX；补 EPUB 3 `nav.xhtml`，规范化 MOBI7 HTML、旧布局属性和页面分隔语义。原生资源无法识别、manifest 不完整或引用缺失时拒绝发布 EPUB。
- JNI 仅传路径和取消回调，不跨 JNI 复制整本书、不暴露指针。检查普通文件、路径 UTF-16、嵌入 NUL、符号链接、重复资源名与输入预算。512 MiB 原文件、256 MiB 最大解压文本、1 GiB 总资源是当前明确限制。
- EPUB 写到临时文件，完成 ZIP、`fsync` 和最后取消检查后，用同目录硬链接原子发布，避免覆盖已有文件；失败清理临时输出。应用内部 Android 文件系统支持该机制，外部不支持硬链接的目录会明确返回 I/O 失败。
- `MobiConversionException.reason` 区分 `ENCRYPTED` / `CORRUPT` / `UNSUPPORTED` / `IO` / `RESOURCE_MISSING` / `LIMIT_EXCEEDED`。取消异常原样传播。

验证：`scripts/test-host.sh` 在宿主 JVM 上编译并调用同一套 JNI + Java EPUB packager。脚本下载并校验固定 upstream 归档，从其中读取作者的测试书；下载的测试书不进入 APK。设置 `EPUBCHECK_JAR=/absolute/path/epubcheck.jar` 可额外验证全部输出。`MOBI_UPSTREAM_ARCHIVE`、`MOBI_JSOUP_JAR` 可以指定已有下载（仍验证 SHA）；`MOBI_TEST_ARTIFACTS_DIR` 可保留测试 EPUB。脚本退出自动清理临时目录。

目前明确限制：加密书、Print Replica、仍带未知/编码资源的书拒绝转换。上游 `sample-textread.mobi` 的复杂 PalmDOC 样本在 libmobi 0.12 重建后引用 `resource00000.dat`，实际导出 `resource00025.bmp`；Adapter 返回 `RESOURCE_MISSING`，不猜测映射或丢图。无 MOBI 头的纯 PalmDOC 已以自建 CC0 样本验证。词典交互、复杂脚本、特殊命名空间与外部资源不承诺完整支持。真机阅读、性能峰值与各 ABI 运行测试单独验收。
