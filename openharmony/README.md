# 简浏览器 OpenHarmony

在本机启动简模拟器里的「鸿蒙功能验证」后，双击 [启动.cmd](启动.cmd) 打开已安装的应用。脚本通过简模拟器自带的 HDC 连接本机端口 `16560`，只启动应用。版本、调试包路径和验收范围见 [PROJECT.md](PROJECT.md)。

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

本机通过 SDK 的 `toolchains/lib/hap-sign-tool.jar` 在构建后执行 `sign-app` 和 `verify-app`。调试签名使用本机的 `build/signing/application-release-chain-2.cer` 证书链及 `build/signing/jian-browser-debug-profile-v2.p7b`。其他设备需要匹配的签名和调试描述文件。

这台测试机的 HDC 常规文件传输曾超时。本机部署脚本通过 HDC shell 将调试包按 12,000 字节分块传至 `/data/local/tmp/`，核对两端 SHA-256 一致后用 `bm install -r -p` 覆盖安装。后续如遇超时，先查 `bm dump -n cn.jianbrowser.openharmony` 的安装状态与更新时间，避免重复提交。
