# Android 发布产物

本目录汇总 Android 安装包（APK／AAB）及对应版本的源码压缩包。Android 工程位于 [`../../app/`](../../app/)，构建脚本将 APK 汇总到本目录，发布用源码压缩包也统一存放于此。

下载入口和软件说明见 [`../README.md`](../README.md)。正式下载以发布页面或网盘中实际提供的文件为准，本地文件不会因放入本目录而自动发布。

发布时核对安装包的版本名、版本码与对应源码版本，再同步 [`../update.json`](../update.json) 和供旧 Android 客户端读取的 [仓库根 `update.json`](../../update.json)。两个清单的 Android 版本和下载信息应保持一致。

安装包和源码压缩包只在本地保留，不纳入 Git；本目录仅提交此 `README.md`。

## 本地正式构建

1.9.9 / versionCode 38 开始可使用独立正式签名。配置通过 `EREAD_SIGNING_PROPERTIES` 指定的私有 properties 文件读取，包含 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`；密钥与配置必须留在仓库外并备份。默认位置为 `~/.config/eread/signing/release.properties`。

运行 `app/scripts/build-release.sh` 默认仅构建签名 Release APK，不自动运行完整测试。明确需要验证时设置 `EREAD_VERIFY_RELEASE=1`，才附带单元测试及 Release lint。输出 `ERead-版本-release.apk` 与对应 SHA256 文件。未配置签名时脚本直接停止，不生成或替换签名身份。

新的正式签名不同于此前调试签名，不能直接覆盖旧调试版；迁移前先备份书籍和阅读记录。构建不会自动上传、发布或修改远程下载清单。
