# Redmi K Pad 平板适配记录

## 完成项

- 为平板标签条增加资源尺寸 jian_tablet_tab_strip_height。
- 竖屏平板使用 56dp 标签条和 60dp 浏览器工具栏。
- 横屏平板使用 56dp 标签条、64dp 浏览器工具栏，主页内容最大宽度调整为 720dp。
- TabletTabStrip 改用资源尺寸，标签列表、新建标签和书签按钮保持同高，网页内容顶部偏移与标签条一致。
- 创建独立平板验收机，参数为 3008×1880、403dpi、4 核、6144MB。

## 修改文件

- app/src/main/java/com/cookiejarapps/android/smartcookieweb/browser/tabs/TabletTabStrip.kt
- app/src/main/res/values/dimens.xml
- app/src/main/res/values-w600dp/dimens.xml
- app/src/main/res/values-w600dp-h480dp/dimens.xml
- PROJECT.md

## 验证

- 当前 2.52/code77 APK 已安装到 Redmi K Pad 参数模拟器并成功启动。
- 已确认模拟器显示尺寸为 1880×3008，设备运行稳定。
- 尝试执行 gradlew.bat :app:assembleEcosystem -PjianEcosystemSigning=true。
- 签名入口已加载，构建因本机缺少 Android SDK 路径而停止。项目没有 local.properties，环境没有 ANDROID_HOME 或 ANDROID_SDK_ROOT。

## 限制

- 本轮修改后的 APK 尚未生成，因此新尺寸尚未在模拟器上做最终视觉复核。
- 当前平板机保留的是上一版已构建包，未替换项目数据。
