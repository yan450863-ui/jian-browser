# 简浏览器本地集成分支

- 项目版本：2.51/code76 本地测试版，未发布
- 最近实质修改日期：2026-12-23

工作树基于 refactor/browser-core-base 的 8b38a42。接手基线提交 579e9eb，原暂存树为 50ffd16189fae693e9ecb16229e5be52ce2da3bc。继续使用本分支，勿用旧实验工程覆盖。

- 菜单 → 下载 → 文件与离线。下载可组合筛选状态与文件类型，另有离线网页和离线网站。无痕只显示私有下载。离线目录按路径分组，历史按访问顺序，均可搜索。
- 账号选择仅处理顶层 HTTPS 的同源 POST 登录表单。用户点选账号并通过设备验证后填写，不提交。设备无安全锁、跨站、无痕、隔离和不明确的表单不填充。
- 扩展确认按钮、权限详情和搜索建议使用应用配色。权限处理逻辑保持原样。

构建使用 Java 21 和 Gradle 9.6，执行 gradlew.bat :app:assembleEcosystem -PjianEcosystemSigning=true 前需由本机签名入口提供环境。安装包位于 app/build/outputs/apk/ecosystem/app-arm64-v8a-ecosystem.apk。运行 node tools/tests/password_fill.test.cjs 检查模拟表单。

已通过签名构建和 LintVital。K70 覆盖安装后验证下载、离线网页、离线网站切换，已有网站打开后系统返回恢复网站列表，离线目录无匹配提示正常。密码脚本六个模拟用例通过。设备解锁与多账号端到端、真实断网多页回归、扩展权限弹窗和大字体、登录跳转和媒体边界尚未验收。未推送。
