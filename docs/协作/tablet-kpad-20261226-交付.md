# Redmi K Pad 平板适配记录

## 完成项

- 为平板标签条增加资源尺寸 jian_tablet_tab_strip_height。
- 竖屏平板使用 56dp 标签条和 60dp 浏览器工具栏。
- 横屏平板使用 56dp 标签条、64dp 浏览器工具栏，主页内容最大宽度调整为 720dp。
- TabletTabStrip 改用资源尺寸，标签列表、新建标签和书签按钮保持同高，网页内容顶部偏移与标签条一致。
- 使用独立平板验收模拟器，显示尺寸为 1880×3008、403dpi。

## 修改文件

- app/src/main/java/com/cookiejarapps/android/smartcookieweb/browser/tabs/TabletTabStrip.kt
- app/src/main/res/values/dimens.xml
- app/src/main/res/values-w600dp/dimens.xml
- app/src/main/res/values-w600dp-h480dp/dimens.xml
- PROJECT.md

## 验证

- 使用主机 Android SDK 37.2 执行 2.53/code78 的 assembleDebug，生成 arm64-v8a 和 x86_64 APK。
- arm64-v8a 调试 APK 已安装到专用平板验收模拟器，应用启动成功。
- 安装调试包前已卸载该专用模拟器中签名不同的旧安装包。
- 2.53/code78 arm64 调试包已安装到平板验收模拟器，系统确认 BrowserActivity 正在前台。\n- 本轮完成正式签名包安装启动与横屏尺寸核对，竖屏资源切换沿用同一平板资源配置。

## 限制

- 当前只确认调试构建成功、安装成功和 BrowserActivity 启动，不能据此确认新尺寸在实际页面中的呈现。正式签名 APK 已生成，自动更新清单已切换为 2.53/code78。
- 模拟器保留的是正式签名包已覆盖安装验证。

