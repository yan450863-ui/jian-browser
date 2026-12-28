# 简浏览器 OpenHarmony

**[下载 0.15.3 预览版 HAP](https://github.com/yan450863-ui/jian-browser/releases/download/openharmony-v0.15.3/jian-browser-openharmony-0.15.3.hap)**　[GitHub 发布说明](https://github.com/yan450863-ui/jian-browser/releases/tag/openharmony-v0.15.3) · [更新清单](../updates/openharmony.json)

适用于 OpenHarmony API 23 及以上且接受 SDK 测试签名的环境。0.15.2 已在 OpenHarmony 7.0 模拟器覆盖安装，0.15.3 沿用同一签名。华为 HarmonyOS 手机尚未验证。仅建议用作功能体验，请勿使用真实账号或敏感资料。

## 安装与检查更新

连接测试设备后，在 HAP 所在目录执行以下命令。请先确认 `hdc list targets` 列出的是目标设备。

```sh
hdc install -r jian-browser-openharmony-0.15.3.hap
hdc shell aa start -b cn.jianbrowser.openharmony -a EntryAbility
```

在普通标签打开「菜单 → 设置 → 关于与使用指南」，点「检查更新」或关闭「每天自动检查更新」。首次启动和上次成功检查满 24 小时后，浏览器在前台从 GitHub 查询鸿蒙版。无痕标签和安全模式暂停自动检查。发现新版时，点「菜单 → 有更新 → 查看新版 HAP」打开对应的发布页，自行下载和安装。应用不会静默替换安装包。

本机简模拟器的「鸿蒙功能验证」启动后，双击 [启动.cmd](启动.cmd) 可打开已安装的应用。脚本通过 HDC 连接本机端口 `16560`。版本和验证范围见 [PROJECT.md](PROJECT.md)。

| 首页 | 离线试读 |
| --- | --- |
| ![简浏览器首页](docs/screenshots/home.png) | ![去看灯塔](docs/screenshots/coast.png) |

## 工程入口

| 路径 | 用途 |
| --- | --- |
| [AppScope](AppScope/) | 包名、版本、应用名称和图标 |
| [entry](entry/src/main/) | 模块清单、入口、页面及资源 |
| [EntryAbility.ets](entry/src/main/ets/entryability/EntryAbility.ets) | 创建窗口，载入首页 |
| [Index.ets](entry/src/main/ets/pages/Index.ets) | 浏览器界面、标签、网页导航和书签 |
| [Downloads.ets](entry/src/main/ets/model/Downloads.ets)、[Hls.ets](entry/src/main/ets/model/Hls.ets) | 下载记录、断点续传、MPEG-TS 和分段 MP4 点播 |
| [Mp4Worker.ets](entry/src/main/ets/model/Mp4Worker.ets)、[原生模块](entry/src/main/cpp/) | 后台调用系统解封装和封装接口，从已完成的 TS 点播生成 MP4 副本 |
| [NativePlayer.ets](entry/src/main/ets/pages/NativePlayer.ets)、[Captions.ts](entry/src/main/ets/model/Captions.ts) | 独立播放器、画中画、音轨、画质和本地字幕 |
| [SiteScripts.ts](entry/src/main/ets/model/SiteScripts.ts)、[Personal.ts](entry/src/main/ets/model/Personal.ts) | 本地脚本、站点权限与自动填充例外 |
| [Address.ts](entry/src/main/ets/model/Address.ts) | 地址识别、地址建议去重、搜索和离线页名称 |
| [UpdateFeed.ts](entry/src/main/ets/model/UpdateFeed.ts)、[UpdateCheck.ets](entry/src/main/ets/model/UpdateCheck.ets) | 校验鸿蒙更新清单、读取 GitHub、管理检查间隔 |
| [update-feed.mjs](tools/update-feed.mjs) | 根据签名后的 HAP 生成并核对 GitHub 更新清单 |
| [check-interop.mjs](tools/check-interop.mjs) | 在本目录运行 `node tools/check-interop.mjs`，检查地址、历史、书签、设置和下载筛选等逻辑 |
| [rawfile](entry/src/main/resources/rawfile/) | 两篇离线图文、图片和排版样式 |
| [hvigor](hvigor/) | 构建配置，依赖版本见 [package.json](package.json) |
| [docs/screenshots](docs/screenshots/) | OpenHarmony 模拟器原始截图 |

本机的 `build/deps/sdk/23` 存放 SDK，`build/signing` 存放调试签名材料。两者均未纳入 Git。清理构建缓存时保留这两个目录。临时日志和过期中间文件放在 `废弃文件/`。

## 构建

本机使用 Node.js 24、JDK 21、Hvigor 6.23.7、OpenHarmony SDK 6.1.0.31（API 23）。[构建配置](build-profile.json5)中的最低兼容版本和目标版本均为 API 23。SDK 需包含 `native` 组件。Hvigor 按[模块配置](entry/build-profile.json5)调用 CMake 构建 MP4 封装模块。进入本目录，初次安装依赖时运行 `npm ci`。本机依赖已就绪。

```powershell
$env:OHOS_BASE_SDK_HOME = (Resolve-Path -LiteralPath 'build/deps/sdk').Path
$env:PATH = (Join-Path $env:OHOS_BASE_SDK_HOME '23/toolchains') + ';' + $env:PATH
node node_modules/@ohos/hvigor/bin/hvigor.js --mode module -p product=default -p module=entry@default assembleHap --no-daemon
```

如已配置 npm，也可用 `npm run build` 代替最后一行。构建产物为 `entry/build/default/outputs/default/entry-default-unsigned.hap`。本机 `local.properties` 的 `sdk.dir` 指向包含 `23` 子目录的 SDK 根目录。其他环境需按实际位置配置该路径。

## 发布新的预览版

1. 同步提高 [app.json5](AppScope/app.json5) 的 `versionCode`、`versionName` 和各包的版本号。在构建命令的 `assembleHap` 前加 `-p buildMode=release`。使用 SDK 的 `hap-sign-tool.jar` 签名并验签。公开包使用不含设备 ID 的描述文件，调试描述文件只留在本地。
2. 在本目录执行 `node tools/update-feed.mjs --write ../本地安装包/jian-browser-openharmony-0.15.3.hap`，将示例中的版本换成本次发布版本。用 `--check` 替换 `--write` 可核对文件大小、SHA-256、版本、地址和检查逻辑。
3. 将签名后的 HAP 上传到本仓库的 `openharmony-v<版本号>` 预发布页，保留 Android 的 Latest 标记。确认附件可下载后，将[鸿蒙清单](../updates/openharmony.json)同步到 `main`。应用先读 [GitHub Raw](https://raw.githubusercontent.com/yan450863-ui/jian-browser/main/updates/openharmony.json)，若失败则请求同一文件的 GitHub Contents API。每次只读取版本清单，依据 `versionCode` 判断是否有新版。

这台测试机的 HDC 常规文件传输曾超时。本机部署脚本通过 HDC shell 将调试包按 12,000 字节分块传至 `/data/local/tmp/`，核对两端 SHA-256 一致后用 `bm install -r -p` 覆盖安装。后续如遇超时，先查 `bm dump -n cn.jianbrowser.openharmony` 的安装状态与更新时间，避免重复提交。
