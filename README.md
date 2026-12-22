# 简浏览器 · Jian Browser

<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="88" alt="简浏览器图标">
</p>

<p align="center"><strong>清爽、可控、重视隐私的 Android 浏览器</strong><br>一个基于 GeckoView 的独立浏览器，适合日常网页浏览、视频试看和资料下载。</p>

<p align="center">
  <a href="https://github.com/yan450863-ui/jian-browser/releases/latest"><img src="https://img.shields.io/github/v/release/yan450863-ui/jian-browser?display_name=tag&label=latest&color=2563eb" alt="最新版本"></a>
  <a href="https://github.com/yan450863-ui/jian-browser/releases"><img src="https://img.shields.io/github/downloads/yan450863-ui/jian-browser/total?label=downloads&color=0f766e" alt="下载量"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MPL--2.0%20%2B%20Apache--2.0-475569" alt="许可证"></a>
  <a href="https://github.com/yan450863-ui/jian-browser/issues"><img src="https://img.shields.io/github/issues/yan450863-ui/jian-browser?color=7c3aed" alt="问题反馈"></a>
</p>

<p align="center"><a href="https://github.com/yan450863-ui/jian-browser/releases/latest">下载最新版</a> · <a href="https://github.com/yan450863-ui/jian-browser/releases">全部版本</a> · <a href="https://github.com/yan450863-ui/jian-browser/issues">反馈问题</a></p>

## 现在的界面

以下截图来自 Redmi K70 上的简浏览器 2.44，展示当前版本的首页、网页工具和标签页界面。

<p align="center">
  <img src="docs/screenshots/2.44/home-2.44-full.png" width="31%" alt="简浏览器首页">
  <img src="docs/screenshots/2.44/tools-full.png" width="31%" alt="简浏览器网页工具菜单">
  <img src="docs/screenshots/2.44/tabs-full.png" width="31%" alt="简浏览器标签页">
</p>

## 主要功能

### 浏览网页

- 基于 GeckoView，支持现代网页和常见 Web API
- 搜索引擎可以随时切换
- 最近搜索地址自动保存，最多保留十条
- 网页空白处长按打开工具箱
- 长按链接可以选择新标签页或后台打开
- 网页主动打开新窗口时默认回到当前标签页，减少流氓页面制造多余标签
- 支持申请设置为系统默认浏览器

### 视频与下载

- 嗅探资源默认关闭，按需开启
- 支持查看媒体类型、画质、时长和大小等可用信息
- 支持网页视频试看和独立播放器播放
- 支持可用画质切换、画中画和点播前后跳转
- 支持下载 HLS 和网页提供的可用视频资源
- 试看缓存上限为 2 GiB，完全退出应用时清理

网站提供的媒体格式和清晰度不同。加密流、直播流和独立音轨能否下载，取决于网站实际提供的资源。

### 内容与隐私

- 广告拦截支持全局开关和网站设置
- 网页翻译支持点按开启或关闭，长按进入设置
- 支持普通标签和无痕标签
- 支持网站显示模式，可切换移动版、桌面版或跟随设置
- 支持跟踪保护、弹窗拦截和外部应用唤起控制
- 支持书签文件夹、HTML 导入导出、历史记录和离线阅读

应用不会把浏览记录上传到项目服务器。网页访问仍会直接连接你打开的网站，网站可以获得网络地址、Cookie 和页面所需的设备信息。

## 下载与自动更新

当前稳定版为 **2.46**，支持 Android 8.0 及以上的 ARM64 手机。

- [下载 APK](https://github.com/yan450863-ui/jian-browser/releases/download/browser-v2.46/jian-browser-2.46-arm64.apk)
- [SHA-256 校验文件](https://github.com/yan450863-ui/jian-browser/releases/download/browser-v2.46/SHA256-2.46.txt)
- [2.46 发布说明](https://github.com/yan450863-ui/jian-browser/releases/tag/browser-v2.46)
- [在线更新清单](https://raw.githubusercontent.com/yan450863-ui/jian-browser/main/updates/browser.json)

应用会在前台定期检查更新，也可以进入「设置 → 关于 → 检查更新」。下载后会校验安装包，安装仍由用户确认。

## 构建项目

需要 JDK 17、Android SDK 37.2 和 SDK Build-Tools 37.0.0。媒体依赖已经放在 `media/`，工程不再依赖简应用仓库的相对路径。

```sh
./gradlew :app:assembleDebug
```

Windows 用户可以运行 `gradlew.bat :app:assembleDebug`。发布签名需要自己的签名配置。项目不会在仓库中存放签名文件、密码或用户数据。

## 项目结构

| 目录 | 内容 |
| --- | --- |
| `app/` | 浏览器 Android 应用源码、界面、网页扩展和测试 |
| `media/` | 视频播放、HLS 处理和 FFmpeg 依赖 |
| `docs/` | 截图和项目文档 |
| `updates/` | 应用内自动更新清单 |

## 许可

简浏览器基于 [SmartCookieWeb Preview](https://github.com/CookieJarApps/SmartCookieWeb-Preview) 开发。上游文件及其修改沿用 [MPL-2.0](LICENSE)，独立编写的简浏览器代码使用 [Apache-2.0](LICENSE-APACHE-2.0.txt)。第三方组件保留各自许可和公告，详细信息见 [第三方组件说明](THIRD_PARTY.md)。

## English

**Jian Browser** is a clean Android browser built on GeckoView. It focuses on everyday browsing, controllable media discovery, preview and downloads, bookmark organization, and clear privacy controls.

- Media detection is off until you enable it.
- Page initiated new windows stay in the current tab by default.
- Long press a link when you want a new tab or a background tab.
- Bookmarks, history, translation, ad blocking, desktop site mode, offline reading, private tabs, and HLS playback are included.
- The browser works independently. Cross app integration is optional and requires compatible builds and user authorization.

See the [latest release](https://github.com/yan450863-ui/jian-browser/releases/latest) for the APK, checksum, release notes, and supported architecture.
