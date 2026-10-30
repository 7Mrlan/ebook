# GitHub 自动发布与更新

开发与下载仓库：[7Mrlan/ebook](https://github.com/7Mrlan/ebook)。上游来源保留在 LICENSE 和开源声明。

## 日常发布

将 Android 代码推送到 `main`，或在 Actions 中手动运行 **Android Release**。工作流见 `.github/workflows/android-release.yml`。`app/**`、`scripts/**`、工作流本身和 `release/CHANGELOG.md` 的推送会触发发布；单纯修改其他说明文件不会重新打包。

工作流执行发布脚本定向测试和更新/设置导航相关 Android 单测，构建非 debuggable 的正式签名 APK，核验包名、版本与正式签名证书，生成 APK SHA256。附件先上传至草稿 Release，全部完成后公开并标记 Latest，再同步根目录及 `release/` 的 `update.json`。同步提交使用 GITHUB_TOKEN，不会递归启动新工作流；两份清单也不在推送触发路径中。

版本号由 `scripts/prepare-release.py` 统一生成：取源码默认 versionCode、最近已发布清单 versionCode 与失败草稿预留编号的最大值加一，versionName 为源码默认版本名加 `+build.<versionCode>`。例如源码 1.9.11/code40，首次自动版为 `1.9.11+build.41`，下一版为 `1.9.11+build.42`。Gradle 通过 `-PreleaseVersionCode`、`-PreleaseVersionName` 使用同一版本；APK 与清单不一致时停止发布。最近发布清单直接取 Release 附件，即使先前主分支清单同步失败，也不会重复使用已发布的版本编号。不要删除最新发布的 update.json 附件。构建开始与公开 Release 前都会核验 main：若应用或发布逻辑已前进，旧构建停止；仅文档或自动清单同步前进则允许继续。失败草稿预留版本号，不能被另一份源码复用。

## 一次性签名配置

仓库 Actions Secrets：

- `EREAD_KEYSTORE_BASE64`：原正式签名文件的 Base64。
- `EREAD_SIGNING_PROPERTIES_BASE64`：现有 Java Properties 签名配置的 Base64，含 storeFile、storePassword、keyAlias、keyPassword。CI 仅替换 storeFile 为 runner 临时路径，保留原密码转义。

沿用正式证书 SHA256：`d725d104abff746179b854f5c4ab44427d141771e89f5eac799cf1b8f8aedee2`。工作流会校验证书，缺少 Secrets 或证书不一致时失败，不生成临时密钥。签名临时文件在结束时删除；密钥与 Properties 不提交到 Git、不打印到日志。备份本机 `~/.config/eread/signing/`，它是以后覆盖升级的签名身份。

GitHub Actions 使用 `contents: write` 权限创建 Release、标签并同步清单。若 main 的分支规则不允许 Actions 直接写入，需要为清单同步配置相应规则；Release 步骤成功而清单步骤失败时，Actions 会明确报错，不误报完整成功。

## 软件内更新

主仓库保持私有，仅供仓库所有者使用。应用读取公开镜像仓库 `7Mrlan/luoshu-release` 默认分支的 `update.json` 比较版本，安装包是同一镜像仓库对应 tag 的 Release 附件。镜像仓库只承载发布产物，不放源码；它是唯一匿名可读的更新通道，因此不需要也不得在 APK 中嵌入 GitHub Token。

「关于 → 检查更新」发现新版本后，可在应用内下载：下载过程边写边算 SHA-256，完成后比对清单中的 `sha256` 与 `sizeBytes`，再核对包名、versionCode 和签名证书是否与本机一致；任一项不符即删除安装包并拒绝安装。

安装有两种方式。默认交给系统 PackageInstaller，由用户点击系统弹窗确认后完成。设备装有 Shizuku 并已授权时，应用改用 Shizuku 提供的 ADB shell 身份执行 `pm install -r`，APK 经 stdin 流式送入（shell 读不到应用私有缓存），装完由同一条 shell 命令拉起新版本，用户看到的是应用自行关闭再打开。Shizuku 不可用、未授权或调用失败时一律回退到系统确认，普通应用无法绕过系统确认。

发布工作流写入镜像需要 `LUOSHU_MIRROR_TOKEN`（对该仓库有写权限的细粒度令牌）；缺少时发布直接失败，以免更新通道停留在旧版本。更新清单同时保留在主仓库的 Release 附件与两份仓库文件中，由 Actions 使用自身 GITHUB_TOKEN 读取并生成下一版编号。百度和夸克更新渠道已移除，个人 WebDAV 备份功能不受影响。

相同正式签名可覆盖升级；早期 debug 签名与正式签名不同，debug 包无法覆盖安装正式包。软件在用户点击下载后才联网获取安装包，不在后台静默下载或安装。

## 本地验证

设置 JDK 17+、Android SDK 与 `EREAD_SIGNING_PROPERTIES` 后，从 `app/` 执行：

```bash
./gradlew :app:testDebugUnitTest --tests '*AppUpdateClientRobolectricTest' --tests '*SettingsNavigationRobolectricTest' :app:assembleRelease --console=plain
```

发布元数据回归：`python3 -m unittest discover -s scripts -p 'test_*.py'`。设备端浏览器下载与覆盖安装需单独验收。
