# E阅

<img src="assets/E阅图标.png" width="88" alt="E阅图标" />

当前设计验收版为 **2.0.0-rc.1 / Android 9.0+**，未完成稳定验收；[已知限制与设计者验收](../docs/performance/2026-10-23-modern-engines.md)。以下完整功能介绍包含旧版链路能力，新引擎的迁移范围以该文档为准。

一款面向 Android 9.0 及以上设备的本地小说与漫画阅读器，支持看书、听书、阅读标注和个人网盘备份。

开发目录与入口见 [仓库导航](../README.md)，版本变化见 [更新记录](CHANGELOG.md)。Android 安装包存放于 [android/](android/)，Windows 安装包目录为 [windows/](windows/)。

## 下载方式

先在浏览器登录自己的 GitHub 账号，再从 [GitHub Releases](https://github.com/7Mrlan/ebook/releases/latest) 下载最新正式签名 APK。软件内「关于 → 检查更新」和「更新日志」连接同一仓库。

下载 APK 后安装即可使用。

## 软件预览

<table>
  <tr>
    <td width="33%"><img src="docs/images/promo/01_导入.png" width="280" alt="导入书籍" /></td>
    <td width="33%"><img src="docs/images/promo/02_阅读.png" width="280" alt="阅读与听书" /></td>
    <td width="33%"><img src="docs/images/promo/03_界面管理.png" width="280" alt="界面管理" /></td>
  </tr>
  <tr>
    <td width="33%"><img src="docs/images/promo/04_笔记.png" width="280" alt="笔记与标注" /></td>
    <td width="33%"><img src="docs/images/promo/05_云端.png" width="280" alt="云端备份" /></td>
    <td width="33%"><img src="docs/images/promo/06_结尾总结.png" width="280" alt="软件功能总结" /></td>
  </tr>
</table>

## 软件特点

- **本地优先**：无需注册独立账号，阅读记录保存在自己的设备中。
- **小说与漫画双模式**：分别管理书架分组和阅读偏好。
- **自由定制**：字体、背景、间距、四边边距、主题配置和翻页效果按自己的习惯调整。
- **看书与听书结合**：系统语音与自配 AI 语音可切换，AI 音频按书缓存。

## 功能

| 类别 | 主要功能 |
| --- | --- |
| 文件导入 | EPUB、TXT、未加密 MOBI、PDF、图片及多层漫画文件夹。 |
| 阅读体验 | 滚动、左右／上下翻页；左右翻页支持覆盖、滑动、仿真效果；本章页码及分页缓存、四边边距、可选原书 CSS、二级折叠目录、原文注释、字体导入、背景图片、多主题、简繁转换及浅色／深色／跟随系统。 |
| 书架管理 | 阅读历史、自定义分组、书名与作者搜索、封面和阅读进度；批量删除、上传或下载。 |
| 标注与编辑 | 书签、笔记、彩色标记、直线／波浪划线；TXT、EPUB、MOBI 支持全文搜索与替换、文本预览编辑及手动保存。 |
| 有声阅读 | 系统 TTS、自配在线 AI（OpenAI 兼容／MiMo）；段落高亮、页面同步、耳机控制及 AI 整书／选章后台语音缓存。 |
| 云端备份 | 自配 WebDAV，按书或批量备份、分块续传、多本并行上传、可选自动备份与手动还原。 |
| 设备适配 | 墨水屏模式、平板横屏双页阅读。 |

更多功能请自行体验。

## 项目与反馈

- [GitHub 仓库](https://github.com/7Mrlan/ebook)
- [问题反馈](https://github.com/7Mrlan/ebook/issues)
- [自动发布与签名配置](docs/github-publish.md)

上游来源和版权声明见仓库许可证及软件内「开源相关」。
