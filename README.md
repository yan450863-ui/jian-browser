# 简浏览器 · Jian Browser

<p align="center"><img src="docs/jian-orbit.svg" width="84" alt="简浏览器图标"></p>
<p align="center"><strong>面向日常使用、独立开发和维护的 Android 浏览器</strong></p>
<p align="center"><a href="https://github.com/yan450863-ui/jian-browser/releases/latest">下载正式版</a> · <a href="#快速上手">快速上手</a> · <a href="#真机截图">真机截图</a> · <a href="https://github.com/yan450863-ui/jian-browser/issues">反馈问题</a></p>

简浏览器有独立的 Android 应用、源代码仓库、发布记录和更新渠道。日常使用无需安装简应用。简浏览器团队维护界面、标签导航、下载管理、播放器、离线资料和交互教程，并使用 Mozilla GeckoView 渲染网页。部分代码源自 SmartCookieWeb Preview，可选的简应用联动需要兼容版本与用户授权。

> **版本说明**　[Releases](https://github.com/yan450863-ui/jian-browser/releases) 提供正式安装包。目前正式版为 **2.51**。本文截图和功能说明对应 `main` 上的 **2.51 开发源码**，包括网页工具、新播放器、下载管理和离线教程等签名测试包功能。公开安装包和自动更新清单尚未同步这些改动。

## 真机截图

以下截图在 Redmi K70 上用当前签名测试包拍摄。菜单和网页工具使用公开示例页，播放器使用本地测试片段。

| 底部菜单 | 网页工具 | 离线新手教程 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/2.51-dev/menu.jpg" width="260" alt="简浏览器底部菜单"> | <img src="docs/screenshots/2.51-dev/tools.jpg" width="260" alt="网页工具里的视频嗅探、阅读模式和离线收集"> | <img src="docs/screenshots/2.51-dev/guide.jpg" width="260" alt="教程用箭头和圆圈指向需要长按的网页翻译按钮"> |

<p align="center"><img src="docs/screenshots/2.51-dev/player.jpg" width="780" alt="独立播放器横屏，倍速列表从底栏按钮向上展开"><br><sub>独立播放器 · 横屏与倍速选择</sub></p>

[查看正常浏览界面](docs/screenshots/2.51-dev/browse.jpg)

## 快速上手

| 想做什么 | 在哪里操作 |
| --- | --- |
| 搜网页、换搜索引擎 | 轻点底部地址栏。搜索框展开后，点左侧引擎图标切换。 |
| 管理标签 | 轻点底栏右侧数字，打开双列标签预览。长按数字可直接新建标签。 |
| 打开网页工具 | 长按底栏左起第二个图标，查看视频嗅探、阅读模式和离线收集。图标会随当前网页变化。 |
| 找下载和离线资料 | 点右下角菜单。文件在「下载」，保存的网页和网站在「离线资料」。菜单可左右滑动翻页。 |
| 调整常用菜单 | 长按图标并拖动可调整位置。有独立设置的图标可长按进入设置，例如夜间模式、翻译和广告拦截。 |
| 练习轻点、长按和滑动 | 进入「设置 → 关于 → 新手教程」。18 项练习可搜索，点开后在原处展开，箭头和圆圈标出按钮。演示可重播，进度由用户控制。教程可离线使用。 |

网页能后退时，返回键照常后退。在浏览器根页面，第一次返回提示「再按一次返回退出」，两秒内再按一次退出到桌面。

## 功能详解

### 浏览、标签和阅读

- GeckoView 提供网页渲染。浏览器提供移动和桌面显示模式、默认浏览器设置以及页内查找。
- 网页请求新开窗口时，通常沿用当前标签，减少干扰。长按链接可以主动选择新标签或后台打开。详见[标签导航规则](docs/tab-navigation.md)。
- 书签支持文件夹、站点预览和 HTML 导入导出。历史按网站聚合，同一网站的连续访问可以展开查看。
- 支持日间、夜间和跟随系统。支持阅读模式的页面可在网页工具中进入阅读模式，并调整字号、字体和主题。

### 视频、播放器和下载

- 普通页面可轻量识别正在播放的视频，完整资源嗅探默认关闭。开启后可查看资源，以及网站或媒体清单提供的名称、画质、时长和大小。
- 独立播放器可从视频资源或下载列表打开。支持双击播放或暂停、左右双击跳转、横滑定位、长按快退及临时加速、左右竖滑调亮度和音量、双指缩放，以及滚动选择倍速。是否能切换画质和使用部分手势取决于资源类型及当前播放状态。
- 试看缓存与保存文件分开。试看缓存上限 2 GiB，通过菜单主动退出应用时清理。下载页可查找、筛选和排序，活动任务在数据可用时显示进度、速度和预估剩余时间。
- 下载任务支持长按多选。移除记录会保留文件，实际删除仅对可核实归属的下载文件提供。Android 10 及以上的普通模式可选择新任务的保存目录。
- HLS 有可用的分段时可显示资源进度。当前普通 HTTP 下载使用单流，HLS 按顺序获取分段。分段显示本身不会加速。受 DRM 或访问权限保护的资源仍需使用网站提供的播放方式。

### 离线、隐私和站点控制

- 「离线资料」集中管理已保存的网页和站点。资料包支持边浏览边收集，目录按路径分组，可搜索目录和历史，也可切换联网浏览。[查看离线资料操作说明](docs/offline-web-packs.md)。
- 提供广告拦截、手动标记广告、跟踪保护和外部应用唤起控制。地址栏盾牌显示连接状态。安全模式可限制脚本和唤起行为，开启后可能影响登录或视频。
- 无痕标签与普通标签分开管理。访问的网站仍能收到连接所需信息。无痕模式无法让用户对网站或网络服务匿名。
- 在支持的普通 HTTPS 登录页，手动选择账号并通过设备验证后，可以填入本机保存的同源凭据。填充不会自动提交表单。无痕和隔离页面禁用此功能。

## 安装与更新

- [获取正式版 APK 和校验文件](https://github.com/yan450863-ui/jian-browser/releases/latest)。当前正式安装包适用于 **Android 8.0 及以上的 ARM64 手机**。
- 应用内进入「设置 → 关于 → 检查更新」可手动检查。更新来源为[独立仓库的更新清单](updates/browser.json)，安装由用户确认。
- 如需覆盖安装，请使用同一签名的公开版本。自己构建的调试包签名不同，无法直接覆盖正式包。

## 构建与目录

使用 JDK 17 或更新版本、Android SDK 37.2 和 Build-Tools 37.0.0。Gradle Wrapper 使用 9.6.0。媒体源码和预置依赖放在 `media/`，无需另外检出简应用仓库。

```sh
./gradlew :app:assembleDebug
```

Windows 可用 `gradlew.bat :app:assembleDebug`。公开发布时请配置自己的签名材料，并将其保存在仓库之外。

| 目录 | 用途 |
| --- | --- |
| [`app/`](app/) | Android 应用、网页扩展、用户界面和离线教程 |
| [`browser-core/`](browser-core/) | GeckoView 宿主、会话恢复和通用浏览策略 |
| [`media/`](media/) | 播放手势、HLS 处理和媒体依赖 |
| [`docs/`](docs/) | 截图、离线资料、导航和[底座集成说明](docs/browser-core-integration.md) |
| [`tools/`](tools/) | 本地检查和工程维护工具 |
| [`updates/`](updates/) | 正式版的应用内更新清单 |

依赖版本与对应源码入口见[依赖说明](DEPENDENCIES.md)，安装包组成见 [APK 体积审计](docs/apk-size-audit.md)。反馈问题时可附上浏览器版本、设备与 Android 版本、复现步骤和公开复现网址。请先遮盖账号、浏览记录等私人信息。

## 开源许可

项目基于 [SmartCookieWeb Preview](https://github.com/CookieJarApps/SmartCookieWeb-Preview) 开发，网页引擎为 [Mozilla GeckoView](https://mozilla.github.io/geckoview/)。上游文件及其修改沿用 [MPL-2.0](LICENSE)，独立编写的简浏览器代码使用 [Apache-2.0](LICENSE-APACHE-2.0.txt)。第三方组件保留各自许可，见[第三方组件说明](THIRD_PARTY.md)。

## English

**Jian Browser** is an independently maintained Android browser built on Mozilla GeckoView and based on SmartCookieWeb Preview. It includes a configurable bottom menu, a standalone media player, download management, offline site collections and an interactive offline tutorial. It runs as a standalone app. See [Releases](https://github.com/yan450863-ui/jian-browser/releases) for signed APKs. The screenshots above show the current development build.
