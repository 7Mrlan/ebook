# 洛书

<img src="release/assets/E阅图标.png" width="88" alt="洛书图标" />

**洛书**（原 E阅）是一款本地优先的 Android 小说与漫画阅读器，支持 EPUB、TXT、MOBI、PDF 与图片漫画，提供听书、阅读标注、个人 WebDAV 备份和丰富的阅读外观定制。

[下载与软件介绍](release/README.md) · [更新记录](release/CHANGELOG.md) · [GitHub Releases](https://github.com/7Mrlan/ebook/releases)

当前版本：**4.2.0**，支持 Android 9.0 及以上。

## 功能亮点

- **本地优先**：无需注册账号，书架、阅读进度和笔记保存在自己的设备中。
- **小说与漫画双模式**：分别管理书架分组和阅读偏好。
- **多格式导入**：EPUB、TXT、未加密 MOBI、PDF、图片及多层漫画文件夹。
- **阅读体验**：滚动、左右／上下翻页，覆盖、滑动、仿真翻页效果；自定义字体、背景、间距、边距、主题与简繁转换。
- **标注与编辑**：书签、笔记、彩色标记、划线；TXT、EPUB、MOBI 全文搜索与替换、文本预览编辑。
- **有声阅读**：系统 TTS 与自配在线 AI 语音（OpenAI 兼容 / MiMo），支持后台语音缓存。
- **云端备份**：自配 WebDAV，支持按书或批量备份、分块续传与手动还原。
- **设备适配**：墨水屏模式、平板横屏双页阅读。

完整功能、截图与下载方式见 [软件说明](release/README.md)。

## 下载

- [GitHub Releases](https://github.com/7Mrlan/ebook/releases)
- [百度网盘 / 夸克网盘](release/README.md#下载方式)

## 项目目录

| 目录 | 内容 |
| --- | --- |
| [app/](app/) | Android 工程，包含 Gradle 构建配置、脚本和 `app/app/` 应用模块。 |
| [windows/](windows/) | Windows 端开发目录，技术方案与首版范围尚待确定。 |
| [release/](release/) | 两端共用的安装包、说明文档、更新清单、图标和宣传素材。 |

Android 构建说明见 [app/README.md](app/README.md)；发布流程见 [GitHub 发布说明](release/docs/github-publish.md)；Windows 开发请先阅读 [Windows 端开发交接](release/docs/windows-handoff.md)。

## 参与贡献

欢迎提交 Issue 和 Pull Request！开始之前请阅读：

- [贡献指南](.github/CONTRIBUTING.md)
- [行为准则](.github/CODE_OF_CONDUCT.md)
- [项目开发约定](AGENTS.md)

- 报告问题或提出建议：[新建 Issue](https://github.com/7Mrlan/ebook/issues/new/choose)
- 报告安全漏洞：请按 [安全策略](.github/SECURITY.md) 私密报告，不要公开提交 Issue

## 开发记录

性能、交互与代码质量问题统一记录在 [修复台账](docs/performance/README.md)，包含原始审查证据、修复顺序、当前状态和验收限制。修改前请先阅读 [项目开发约定](AGENTS.md)，完成后更新对应记录。

## 许可证

本项目以 [GNU General Public License v3.0](LICENSE) 发布。第三方组件及其许可证见 [开源声明](app/app/src/main/assets/legal/open_source.md)。
