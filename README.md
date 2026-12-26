<p align="center">
  <img src="docs/brand/jian-browser-mark.svg" width="84" alt="简浏览器轨道图标">
</p>
<h1 align="center">简浏览器 · Jian Browser</h1>
<p align="center"><strong>在网页里查词，独立播放视频，把想读的页面留到离线时。</strong></p>
<p align="center">
  <a href="https://github.com/yan450863-ui/jian-browser/releases/latest"><img alt="最新正式版" src="https://img.shields.io/github/v/release/yan450863-ui/jian-browser?label=Release&color=6483A5&style=flat-square"></a>
  <img alt="Android 8.0 及以上" src="https://img.shields.io/badge/Android-8.0%2B-6483A5?style=flat-square">
  <a href="https://mozilla.github.io/geckoview/"><img alt="Mozilla GeckoView" src="https://img.shields.io/static/v1?label=Mozilla&amp;message=GeckoView&amp;color=6483A5&amp;style=flat-square"></a>
</p>
<p align="center">
  <a href="https://github.com/yan450863-ui/jian-browser/releases/latest"><strong>下载正式版 APK</strong></a>　·　<a href="#快速上手">快速上手</a>　·　<a href="#安装与更新">安装与更新</a>　·　<a href="https://github.com/yan450863-ui/jian-browser/issues">反馈问题</a>　·　<a href="#english">English</a>
</p>

简浏览器是一款独立维护的 Android 浏览器，使用 Mozilla GeckoView 渲染网页。地址栏、标签和网页工具都在屏幕底部，单手就能切换。安装后可独立使用，无需另装简应用。

> **2.53 正式版**　包含 Redmi K Pad 平板布局适配，保留原页选词翻译、横屏七档倍速和离线资料搜索。[查看更新说明](RELEASE_NOTES_BROWSER_2.53.md)
>
> **2.56 本地候选版**　旋转屏幕后保留下载筛选和排序，恢复书签和设置前检查备份，在离开离线网页时保存阅读进度。尚未发布。[查看 2.56 更新说明](RELEASE_NOTES_BROWSER_2.56.md) · [2.55 更新说明](RELEASE_NOTES_BROWSER_2.55.md) · [2.54 界面改进](RELEASE_NOTES_BROWSER_2.54.md)

## 从一篇游记到一段短片

| 选词翻译 | 网页工具 | 视频资源 |
| :---: | :---: | :---: |
| <a href="docs/screenshots/2.51-preview/translation.jpg"><img src="docs/screenshots/2.51-preview/translation.jpg" width="270" alt="在游记上方的翻译小窗中，Bing 将 Ridgeline 译为山脊，可切换到 Google"></a> | <a href="docs/screenshots/2.51-preview/web-tools.jpg"><img src="docs/screenshots/2.51-preview/web-tools.jpg" width="270" alt="网页工具显示一个可独立播放的视频，并提供离线收集入口"></a> | <a href="docs/screenshots/2.51-preview/video-resource.jpg"><img src="docs/screenshots/2.51-preview/video-resource.jpg" width="270" alt="资源面板列出山脊之上，MP4、720p、20 秒，可下载或播放"></a> |
| 长按 Ridgeline，在原页查到「山脊」 | 开启视频嗅探，发现一段短片 | 看清画质和时长，选择播放或下载 |

<p align="center">
  <a href="docs/screenshots/2.51-preview/player.jpg"><img src="docs/screenshots/2.51-preview/player.jpg" width="890" alt="山脊之上播放到第 6 秒，横屏菜单完整显示 0.5 到 3 倍速的七个选项"></a><br>
  <strong>横屏播放</strong>　点击右下角的倍速，七档速度同时可见。
</p>

<sub>以上截图来自 2.52 正式版发布前的 Android 模拟器实测。游记《山脊之上》和短片为演示制作。点击图片可查看大图。</sub>

## 快速上手

| 操作 | 方法 |
| --- | --- |
| 搜索或换引擎 | 点底部地址栏，展开后点左侧的搜索引擎图标。 |
| 切换或新建标签 | 点底栏数字查看双列预览，长按数字新建标签。 |
| 翻译选中文字 | 长按选词，点「翻译」。可在小窗切换 Google 或 Bing，也可直接复制译文。 |
| 打开网页工具 | 长按底栏左起第二个图标。图标随页面变化，可用的工具包括阅读模式、视频嗅探和离线收集。 |
| 找回保存的内容 | 点右下角菜单，在「下载」找文件，在「离线资料」找网页和站点。 |
| 整理菜单 | 左右滑动翻页，长按图标并拖动排序。部分图标可长按进入设置。 |
| 学习手势 | 进入「设置 → 关于 → 新手教程」，按关键词找练习，跟着箭头分步操作。教程可离线重播。 |

## 功能一览

### 浏览与阅读

- 长按链接可在新标签或后台打开。书签支持文件夹、网页预览、网站图标和 HTML 导入导出。[了解标签导航规则](docs/tab-navigation.md)
- 在支持的网页上开启阅读模式，自选字号、字体和主题。浏览器支持日间、夜间和跟随系统。
- 选词翻译需要联网，所选文字会发送给翻译服务。首次请求 Google 失败或超时时，会尝试 Bing。

### 视频与下载

- 完整视频嗅探默认关闭。开启后，可查看站点提供的画质、时长和大小。受 DRM 或访问权限保护的视频仍需按网站提供的方式播放。
- 从视频资源或下载列表打开独立播放器。双击中间暂停或继续，横滑定位，长按左侧快退、右侧临时加速，双指缩放画面。
- 下载列表支持搜索、筛选、排序和长按多选。移除记录会保留文件。Android 10 及以上可在普通模式下更改新任务的保存目录。

### 离线资料与隐私

- 可以只保存当前网页，也可以边浏览边收集多个页面。打开资料包后，按路径查目录，或在访问历史中搜索。[查看离线资料指南](docs/offline-web-packs.md)
- 支持广告拦截、跟踪保护和外部应用唤起控制。无痕与普通标签分开管理，网站和网络服务仍可看到连接信息。
- 在支持的 HTTPS 登录页，选择账号并通过设备验证后才会填写同源凭据，提交由你确认。无痕和隔离页面禁用填充。

## 安装与更新

1. 在 [GitHub Releases](https://github.com/yan450863-ui/jian-browser/releases/latest) 下载适用于 **Android 8.0 及以上 ARM64 手机** 的 APK。可用同页的 SHA-256 文件核对下载内容。
2. 安装后，可在「设置 → 关于 → 检查更新」查看新版本。应用读取[正式版更新清单](updates/browser.json)，由你确认安装。
3. 覆盖安装需要相同签名。自行构建的调试包签名不同，无法直接覆盖正式版。

[提交问题](https://github.com/yan450863-ui/jian-browser/issues)时，请附上浏览器版本、设备型号、Android 版本和复现步骤。分享截图前请遮盖账号和私人浏览记录。

## 开发与构建

<details>
<summary><strong>构建调试包与查找源码</strong></summary>

准备 JDK 17 或更高版本、Android SDK 37.2 和 Build-Tools 37.0.0。项目自带 Gradle Wrapper 9.6.0，媒体源码和依赖已包含在仓库中。

```sh
./gradlew :app:assembleDebug
```

Windows 使用 `gradlew.bat :app:assembleDebug`。发布签名材料请保存在仓库外。

| 目录 | 内容 |
| --- | --- |
| [app/](app/) | Android 应用、网页扩展、界面和离线教程 |
| [browser-core/](browser-core/) | GeckoView 宿主、会话恢复和浏览策略 |
| [media/](media/) | 播放手势、HLS 处理和媒体依赖 |
| [docs/](docs/) | 截图、使用指南和[底座集成说明](docs/browser-core-integration.md) |
| [tools/](tools/) | 本地检查和维护工具 |
| [updates/](updates/) | 正式版更新清单 |

[依赖与源码](DEPENDENCIES.md) · [APK 体积审计](docs/apk-size-audit.md) · [开发记录](PROJECT.md)

</details>

## 开源许可

项目基于 [SmartCookieWeb Preview](https://github.com/CookieJarApps/SmartCookieWeb-Preview) 开发，使用 [Mozilla GeckoView](https://mozilla.github.io/geckoview/)。上游文件及其修改沿用 [MPL-2.0](LICENSE)，独立编写的简浏览器代码使用 [Apache-2.0](LICENSE-APACHE-2.0.txt)。[第三方组件](THIRD_PARTY.md)保留各自许可。

## English

**Jian Browser** is an independently maintained Android browser built on Mozilla GeckoView. Translate selected text in place, open web videos in a dedicated player, and save pages for offline reading. [Download the signed release for Android 8.0+ (ARM64)](https://github.com/yan450863-ui/jian-browser/releases/latest).

