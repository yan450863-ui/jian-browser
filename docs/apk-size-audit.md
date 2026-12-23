# 简浏览器体积基线与受控精简

## 2.51 ARM64 发布包实测

公开发行页 `browser-v2.51` 的 `jian-browser-2.51-arm64.apk` 共 **140,658,668 B（134.14 MiB）**；SHA-256 为 `cd0368ceac97c9a4a769e5a37a64a53e2713fa49e25fc285afe1ab843e9d905c`。ZIP 条目大小实测（MiB）：

| 组成 | APK 压缩大小 | 条目解压大小 |
|---|---:|---:|
| 27 个 ARM64 原生库 | 88.60 | 209.06 |
| 6 个 DEX | 20.59 | 57.25 |
| assets | 15.75 | 17.59 |
| resources.arsc | 7.73 | 7.73 |
| res | 1.00 | 2.30 |

- Gecko：libxul.so 62.47 MiB、omni.ja 14.84 MiB，仅二者已占 APK 约 57.6%。其他 Gecko/安全原生库必须保留。
- Mozilla libmegazord.so 8.16 MiB，不为减包盲删存储/登录能力。
- FFmpeg AAR 对应九个 ARM64 原生库合计 6.90 MiB（解压 13.96 MiB），承担现有本地/网络媒体功能，不直接移除。
- APK 只有 ARM64 ABI，无可删除的 x86/其他 ABI。原生库目前采用 Legacy Packaging 压缩，安装时可能解包占存储；改为非压缩直接加载会显著增大下载 APK（原生部分压缩/解压差约 120.47 MiB）。不要在未测的情况下全局切换。
- 样本 DEX 的 class_def 表共 48,822 类；其中 RxJava2 1,805、Reactive Streams 13、Mozilla System Engine 115、AndroidX DrawerLayout 18、AndroidX Legacy 40。基线所有可读应用/媒体 Kotlin/Java/XML/ProGuard/Properties 中未发现这些候选 API 的直接使用，**不等于已证明无传递/运行时依赖**，类数也不能换算成确定的减包字节数。

直接减包的主要空间是 DEX、资源和无用依赖，而不是重新制作或裁切 Gecko。模块化本身不保证 RAM 或 APK 缩小；APK、安装后占用与运行 PSS 必须分别测量。

## 构建开关（仅测试，不是默认发布开关）

默认仅移除相同坐标的三处重复声明（Gradle 原本会合并，因此不声称可减包），原 release/生态签名、ABI、原生压缩方式保持不变。

在原 Windows 签名构建环境使用 Gradle wrapper，分别保存每次生成的 ARM64 APK，避免后一次构建覆盖前一次产物：

1. 原基线：现有发布构建命令，两个开关均不传。
2. 代码/资源精简：在原命令末尾追加 `-PjianShrinkForAudit=true`，启用 R8 minify + shrinkResources。现有 ProGuard 还缺专项运行验证，样本构建成功不能证明页面、JS 扩展、native/JNI、Room/Moshi、密码库正常。
3. 旧依赖试验：只追加 `-PjianPruneLegacyForAudit=true`（不启用 R8），暂去掉明确未见直接使用的 RxAndroid/RxJava2/RxKotlin、System Engine、DrawerLayout、Legacy Support 直接声明。所需上游传递依赖会由 Gradle 正常保留，不加全局 exclude。
4. 第 2/3 项各自通过后，可合并开关测试。**不得未经安装测试直接发布审计产物**；保留原签名和版本升级兼容，不以云端替代签名。

检查实际解析的依赖，例如普通 release：

```powershell
.\gradlew.bat :app:dependencies --configuration releaseRuntimeClasspath
.\gradlew.bat :app:dependencyInsight --configuration releaseRuntimeClasspath --dependency rxjava
.\gradlew.bat :app:dependencyInsight --configuration releaseRuntimeClasspath --dependency browser-engine-system
```

分别追加旧依赖试验开关再检查。生态构建使用相应的 `ecosystemRuntimeClasspath`。比对 merged manifest，尤其权限、组件、services/providers 和 WebExtensions；如有任何缺失或崩溃，撤销对应开关或补齐精确 keep 规则。

## 字节对比与设备验收

Python 标准库脚本只读 ZIP，不解压、不安装、不运行：

```powershell
python tools/apk_size_audit.py baseline-arm64.apk
python tools/apk_size_audit.py optimized-arm64.apk --baseline baseline-arm64.apk
python -m unittest discover -s tools -p "test_apk_size_audit.py"
```

记录同一设备、版本/签名、屏幕、测试网络和场景（冷启动、5 个普通页面、后台/恢复、视频播放、扩展/密码库、下载与 Agent 联动），用系统应用存储、`adb shell dumpsys meminfo cn.jianbrowser.smartcookielab` 以及 `adb shell am start -W ...` 对比安装占用、主进程/Gecko 子进程 PSS 和启动耗时；多次取中位数。注意缓存和现场数据不会反映在 APK ZIP 里。

回归必须覆盖现有签名覆盖升级、普通/无痕、跨站导航、书签/预览、会话恢复、下载及横竖屏视频、密码保存/查看、扩展、Android 8+ ARM64、糖点生态签名及联动。当前云端仅完成 APK ZIP 和依赖声明静态核对，**没有用 Android SDK 执行 R8 两种构建，也没有测量任何新包的大小或 RAM**。
