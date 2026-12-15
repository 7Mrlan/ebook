# 参与贡献

感谢你愿意为洛书出一份力！无论是报告问题、提出建议，还是改进文档和代码，都欢迎。

## 开始之前

- 阅读 [README](../README.md) 了解项目。
- 参与社区即表示你同意遵守 [行为准则](CODE_OF_CONDUCT.md)。
- 修改代码前请先阅读 [项目开发约定](../AGENTS.md) 与 [修复台账](../docs/performance/README.md)。
- 安全漏洞请勿公开提交 Issue，请按 [安全策略](SECURITY.md) 私密报告。

## 报告问题与提出建议

- 先搜索现有 Issue，避免重复。
- 使用 [Issue 模板](https://github.com/7Mrlan/ebook/issues/new/choose) 提交 Bug 或功能建议。
- 反馈问题时请附上：洛书版本（「关于」页可查看，如 `4.2.0+build.97`）、设备型号与 Android 版本、复现步骤、期望结果和实际结果；如有截图或日志更好。
- 请勿在 Issue 中公开密码、WebDAV 凭据、AI API Key 或私密书籍内容。

## 提交代码

1. Fork 本仓库，并从 `main` 创建你的分支：
   `git checkout -b fix/reader-page-turn`
2. 完成改动并本地验证。
3. 使用清晰的提交信息（推荐 Conventional Commits，例如 `fix(reader): ...`、`feat(ui): ...`、`docs: ...`）。
4. 向 `main` 提交 Pull Request，说明改动目的、关联 Issue 和验证方式；界面改动请附截图。

> 仓库内部的开发与分支约定见 [项目开发约定](../AGENTS.md)。`main` 是默认分支和发布分支。

## 本地构建

环境要求：

- JDK 21
- Android SDK 37（platform 37.0）
- NDK 27.1.12297006、CMake 3.22.1

从仓库根目录（Windows PowerShell）：

```powershell
.\app\scripts\build.ps1
```

或从 `app/` 目录直接使用 Gradle：

```bash
./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain
```

`app/scripts/setup-android.ps1` 可在 Windows 上把 JDK、Android SDK 等工具准备到项目 `.tools/` 目录。Android 模块与构建细节见 [app/README.md](../app/README.md)。

## 代码与文档约定

- 遵循 [AGENTS.md](../AGENTS.md)：性能结论需区分源码证据、自动化验证与设备实测；不要提交未经验证的性能承诺。
- 界面连续性动画遵循 [界面连续性规范](../docs/interface-continuity-spec.md)。
- 性能、交互与质量问题的记录在 [docs/performance/README.md](../docs/performance/README.md) 更新。
- 请勿提交 `local.properties`、签名文件（`*.jks` / `*.keystore`）、`.env`、构建产物或私人书籍。
- 提交的代码默认以 [GPL-3.0](../LICENSE) 许可发布；请确保你有权提交相关代码，并保留第三方组件的许可证与署名。

## 审查与合并

维护者会尽快查看 PR。审查可能要求补充文档或调整实现。合并后你的贡献会出现在仓库历史中。
