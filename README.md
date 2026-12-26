<p align="center">
  <img src="docs/brand/github-social-preview.png" width="100%" alt="简浏览器 Jian Browser · 原页查词、独立播放、离线阅读">
</p>

<p align="center">
  <a href="https://github.com/yan450863-ui/jian-browser/releases/latest"><strong>下载正式版 APK</strong></a>　·　<a href="#快速上手">快速上手</a>　·　<a href="docs/offline-web-packs.md">离线指南</a>　·　<a href="https://github.com/yan450863-ui/jian-browser/issues">反馈问题</a>　·　<a href="#english">English</a>
</p>

**简浏览器** 是一款适合单手操作的 Android 浏览器。地址栏、标签和常用工具都在屏幕底部。读到生词，长按就能看译文。遇到好文章，可以把正文和相关页面一起存进资料包，留到路上慢慢读。

**[下载 2.53 正式版](https://github.com/yan450863-ui/jian-browser/releases/latest)**　适用于 Android 8.0 及以上的 ARM64 手机和平板，支持 Redmi K Pad 横竖屏布局。[更新说明](RELEASE_NOTES_BROWSER_2.53.md)

**[下载 OpenHarmony 0.15.2 预览版 HAP](https://github.com/yan450863-ui/jian-browser/releases/tag/openharmony-v0.15.2)**　适用于接受 OpenHarmony SDK 测试签名的 API 23 及以上环境。已在 OpenHarmony 7.0 模拟器验证，华为 HarmonyOS 手机尚未验证。[安装与自动更新](openharmony/README.md)

## 在网页上就能做的事

<p align="center">
  <a href="docs/screenshots/2.57/tools.jpg"><img width="32%" src="docs/screenshots/2.57/tools.jpg" alt="在《去看灯塔》上长按底栏，网页工具中可开启视频嗅探或离线收集"></a>
  <a href="docs/screenshots/2.57/translate.jpg"><img width="32%" src="docs/screenshots/2.57/translate.jpg" alt="在《林间泛舟》中选中 A quiet lake，小窗显示译文“宁静的湖泊”"></a>
  <a href="docs/screenshots/2.57/video.jpg"><img width="32%" src="docs/screenshots/2.57/video.jpg" alt="《暮色入山》的视频资源，显示 720p、20 秒和播放、下载两个入口"></a>
</p>

**离线收集**　长按底栏左起第二个图标，点「开始收集」。继续浏览时，把相关页面加进同一个资料包。下次打开「离线资料」，可以按目录或访问历史找回原文。

**选词翻译**　长按选中文字，点「翻译」。在原页查看译文，也能切换 Google 或 Bing，或直接复制结果。翻译需要联网，所选文字会发送给翻译服务。

**独立播放**　在网页工具中开启完整嗅探，点「查看视频资源」。先看画质和时长，再选播放或下载。受保护的内容仍需按网站提供的方式观看。

<p align="center">
  <a href="docs/screenshots/2.57/player.jpg"><img width="100%" src="docs/screenshots/2.57/player.jpg" alt="横屏播放《暮色入山》，倍速菜单提供 0.5× 到 3× 七档速度"></a>
</p>

横屏时点右下角的倍速切换播放速度。双击画面中间暂停或继续，横滑调整进度，长按左侧快退，长按右侧临时加速。

<sub>截图取自 Android 15 模拟器上的 2.57 候选版。图文和短片为演示内容，点击图片可查看大图。</sub>

## 快速上手

| 操作 | 入口 |
| --- | --- |
| 换搜索引擎 | 点底部地址栏，再点左侧的搜索引擎图标。 |
| 切换或新建标签 | 点底栏数字看预览，长按数字新建标签。[标签导航规则](docs/tab-navigation.md) |
| 调整阅读样式 | 在支持的页面打开阅读模式，选择字号、字体和主题。 |
| 整理书签 | 按文件夹归类，支持导入和导出 HTML 书签。 |
| 找下载的文件 | 打开「菜单 → 下载」，搜索、筛选或排序，长按可多选。移除记录会保留已完成的文件。 |
| 更改下载位置 | Android 10 及以上，在普通模式的下载页点文件夹图标，为新任务选择目录。 |
| 整理菜单 | 左右滑动翻页，长按图标拖动排序。 |
| 练习手势 | 打开「设置 → 关于 → 新手教程」，可以搜索，也可以离线重播。 |

## 隐私与更新

- 无痕标签与普通标签分开管理。可在设置中调整广告拦截、跟踪保护和外部应用唤起。无痕浏览时，网站和网络服务仍可看到连接信息。
- 在支持的 HTTPS 登录页，选中账号并通过设备验证后才会填写，提交由你确认。无痕和隔离页面禁用填充。
- 在「设置 → 关于 → 检查更新」查看[正式版更新清单](updates/browser.json)。覆盖安装需要相同签名，调试包通常无法直接覆盖正式版。
- [反馈问题](https://github.com/yan450863-ui/jian-browser/issues)时，请附上浏览器版本、设备型号、Android 版本和复现步骤。分享截图前请遮盖账号和私人浏览记录。

## 开发进度

**[2.57 候选版](RELEASE_NOTES_BROWSER_2.57.md)** 已将下载列表的筛选和排序移到后台，调整了断点续传重试，并减少了打开离线文章时的重复读取。此版本尚未发布，应用内更新仍指向 2.53。

[2.56 数据保护](RELEASE_NOTES_BROWSER_2.56.md) · [2.55 书签与设置](RELEASE_NOTES_BROWSER_2.55.md) · [2.54 界面改进](RELEASE_NOTES_BROWSER_2.54.md) · [开发记录](PROJECT.md)

<details>
<summary><strong>构建调试包与查找源码</strong></summary>

准备 JDK 21、Android SDK 37.2 和 Build-Tools 37.0.0。项目自带 Gradle Wrapper 9.6.0，网页渲染使用 [Mozilla GeckoView](https://mozilla.github.io/geckoview/)。

```sh
./gradlew :app:assembleDebug
```

Windows 使用 `gradlew.bat :app:assembleDebug`。发布签名材料请保存在仓库外。

| 目录 | 内容 |
| --- | --- |
| [app/](app/) | Android 应用、网页扩展、界面和离线教程 |
| [browser-core/](browser-core/) | GeckoView 宿主、会话恢复和浏览策略 |
| [media/](media/) | 播放手势、HLS 处理和媒体依赖 |
| [docs/](docs/) | [界面截图](docs/screenshots/2.57/)、使用指南和[集成说明](docs/browser-core-integration.md) |
| [tools/](tools/) | 本地检查和维护工具 |
| [openharmony/](openharmony/) | OpenHarmony 预览版、ArkWeb 界面和打包说明 |
| [updates/](updates/) | [Android 正式版](updates/browser.json)和 [OpenHarmony 预览版](updates/openharmony.json)的独立更新清单 |

[依赖与源码](DEPENDENCIES.md) · [APK 体积审计](docs/apk-size-audit.md)

</details>

## 开源许可

简浏览器的自有代码采用 [Apache-2.0](LICENSE-APACHE-2.0.txt)。受 [MPL-2.0](LICENSE) 约束的文件及其修改沿用该许可。组件来源、版权声明和对应许可见[第三方组件与源码](THIRD_PARTY.md)。

## English

**Jian Browser** is an Android browser with a bottom address bar and tab controls designed for one-handed use. Translate a phrase without leaving the page, watch videos in a dedicated player, or save related pages together for offline reading. [Download the signed APK for Android 8.0+ on ARM64](https://github.com/yan450863-ui/jian-browser/releases/latest).
