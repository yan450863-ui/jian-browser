# 简浏览器 · 可复用底座

## 架构约束

本次重构的目标是将现有浏览器的公共能力整合为 `:browser-core` Android Library，而不是替换或重新实现浏览器内核、Mozilla Android Components，也不是把产品功能复制到第二个工程。

```
:app (简浏览器产品界面、应用偏好、权限与生态服务)
    |
    v
:browser-core (可复用 runtime 宿主、会话生命周期、通用策略)
    |
    v
GeckoView / Mozilla Android Components (上游渲染、状态与功能组件)
```

- 宿主应用负责 Android 应用 ID、签名、Manifest、权限、资源、站点设置、产品 UI、媒体保存、扩展配置和生态桥接。底座不直接访问宿主 R / BuildConfig、账号、密钥或用户资料库。
- 每个宿主应用进程拥有一个共享的浏览器 runtime，不能为 Activity、标签或浏览空间另造引擎。独立浏览空间仍保留自己的 context/store 与数据隔离策略。
- 底座调用上游组件；不建立另一套标签状态、下载服务或网络内核。对宿主可显式注入的策略保留接口。版本约束由 Gradle 的统一 Mozilla Components 版本提供。
- 复用的是库代码和上游依赖；跨不同 Android 应用进程不会自动共享密码、登录状态、内存或磁盘数据。糖点在没有明确授权和安全设计前继续使用现有生态入口。
- 不改变 release / ecosystem 原签名、包名、升级路径、无痕策略、站点权限、登录安全默认值或已有用户数据格式。

## 实际接入入口

- `BrowserCoreRuntime`：宿主注入真实偏好和 AC delegates，集中创建并共享 GeckoRuntime、GeckoEngine 与 fetch Client；预览会话调用后由宿主关闭。
- `BrowserCoreStore`：统一普通浏览器的上游 BrowserStore、EngineMiddleware 与 Session/Tabs/CustomTabs UseCases；宿主注入初态、产品 middleware 和初始化回调。回调使用收到的 ready store，不要重入取 store。
- `BrowserSessionCoordinator`：仍使用 Mozilla SessionStorage/AutoSave 的原存储格式和应用级 scope；普通 store 的保存由同一锁读取最新 state。宿主的瞬时排除 API 接收实际捕获的 state，异步关闭的 Agent 标签不会因移除尚未落地而混入快照。
- `SiteConnection`、`SiteDataPolicy`、`TabSleepPolicy`、`TabKeepAlive`、`TabSleepStatus`：站点证据与标签休眠/保活通用策略，独立于产品 UI 和偏好存储。

目前简浏览器的 `Components.kt` 是这些接口的真实参考宿主；复制其产品代码前，应先选择新的宿主需要的 middleware 和数据隔离规则。模块在同一仓库中独立构建，待适配器与发布验收稳定后再独立发行 AAR/仓库。

## 验收清单

1. `:app` 对 `:browser-core` 单向依赖；底座不引用原应用 Java/Kotlin 包或资源；Manifest 无宿主权限、服务或 exported 入口。公共类型所需的 Mozilla 依赖在底座公开，其他实现依赖保持内部。
2. 在同一运行时内：普通与无痕标签、新开标签、恢复/选择标签、独立空间、临时 Agent 标签、私有预览会话、站点安全状态均保持原有行为；无痕/临时标签不得写入普通标签快照。
3. 冷启动、前后台切换、会话检查点、锁内读取最新状态和标签顺序、旧网页历史恢复，不能在迁移过程中重复注册、启动或覆盖更新状态。
4. 原生网页、下载、本地及在线视频、画中画、书签、历史、脚本扩展、翻译、登录与生态桥接需要真机交叉验收。除明确变更外，应与基线行为相同。

## 可重复构建验证

使用原 Windows/Android 构建机的 SDK、JDK 与正常签名流程：

```bash
./gradlew :browser-core:testDebugUnitTest :app:testDebugUnitTest
./gradlew :browser-core:assembleDebug :app:assembleDebug
```

源码层可先运行 `python tools/check_browser_core.py`，检查依赖方向、Manifest 和真实宿主调用；它不代替 Gradle。

先通过 debug 构建和原签名设备回归测试，再签发 release / ecosystem。单独的 AAR 不包含宿主产品或桌面图标，不是可直接安装的浏览器。

## 体积和资源占用验收

实际 APK 分析、瘦身开关和复现实验命令见 [APK 体积审计](apk-size-audit.md)。

模块独立本身并不自动缩小 GeckoView 的 native 二进制。必须用同样的 ABI、构建类型与签名比较 APK、安装体积和运行内存，不能把 Gradle 声明去重当作实际减包。

- 基线：当前正式 2.51 ARM64 APK 与对应源码，记录 APK 字节数、ZIP 中 native/DEX/assets 分布，并留存构建配置。
- 测试同一款 Android 设备、同一网络与网页：冷启动至可用页面；稳定 1/5/10 标签时的进程总 PSS；退到后台 30 秒、120 秒；打开视频及退出后的 PSS；重复刷新书签预览时的峰值与恢复。
- 用相同测试路径记录内存、首次渲染时间、错误率及视频/登录/Agent/无痕可用性。APK 和 PSS 降低值以真实构建和设备数据为准。
- 有默认行为变化风险的 R8/资源裁剪试验只在专门的验证配置中进行；没有实机回归前不作为默认发布配置。
