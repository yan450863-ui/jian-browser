# 简浏览器 · OpenHarmony

- 项目版本：0.1.0/code1（本地调试原型）
- 最近实质修改日期：2026-12-27

本轮验证原生 ArkTS 界面能否通过 ArkWeb 在 OpenHarmony 中浏览网页。已经完成编译、调试签名、验签、覆盖安装和启动。Android 工程继续使用 GeckoView。

## 在本机试用

在简模拟器启动「鸿蒙功能验证」（`ohos-ede905e1`，OpenHarmony 7.0.0.39，800 × 500），双击 [启动.cmd](启动.cmd)，也可直接点设备桌面的「简浏览器」。从首页点「去看灯塔」能在断网时试读两篇图文。联网后可在底栏输入网址。

- 本机调试包位于 `../本地安装包/jian-browser-openharmony-0.1.0-code1-debug.hap`，共 623,189 字节。调试描述文件只登记了这台测试机。
- 包名为 `cn.jianbrowser.openharmony`，启动入口为 `EntryAbility`。设备包管理器报告版本 0.1.0、版本码 1、签名类型 debug。
- 本机交付包和传至测试机的 HAP 的 SHA-256 均为 `86cf0d9dd933befefc018b26f9068d5fac0ae16d30ff4b5274abafc921d1eb1a`。

## 2026-12-27 验证记录

| 操作 | 观察结果 |
| --- | --- |
| 从[首页](docs/screenshots/home.png)打开[去看灯塔](docs/screenshots/coast.png)，点下一篇 | 显示《林间泛舟》的图片、正文和上一篇链接 |
| 点底栏返回，再按系统返回 | 先回到《去看灯塔》，再回到首页。底栏状态随页面切换，未出现空白页 |
| 从首页点前进 | 恢复《去看灯塔》 |
| 新建标签，在地址栏输入 `www.baidu.com`，点前往 | 显示 [百度首页](docs/screenshots/web.png)，地址为 `https://www.baidu.com/` |
| 在[标签页面板](docs/screenshots/tabs.png)点选第一个标签 | 恢复原来的离线文章，底栏显示两个标签 |

原型已实现书签读写、搜索、刷新及最多六个标签。本轮未专项验证书签重启恢复、搜索结果、弱网或满六个标签时的行为。尚未在华为 HarmonyOS 真机安装，也未移植 Android 版的 GeckoView 扩展、下载管理器和独立播放器。未发布 HAP。

工程导航和构建方法见 [README.md](README.md)。
