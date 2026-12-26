@echo off
setlocal
chcp 65001 >nul
set "HDC=%LOCALAPPDATA%\AiAndroid\openharmony-sdk\toolchains\hdc.exe"
set "DEVICE=127.0.0.1:16560"
if not exist "%HDC%" (
  echo 找不到简模拟器的 hdc.exe，请检查本机 OpenHarmony 工具安装位置。
  goto failed
)
"%HDC%" tconn %DEVICE% >nul 2>&1
"%HDC%" -t %DEVICE% shell aa start -a EntryAbility -b cn.jianbrowser.openharmony | "%SystemRoot%\System32\findstr.exe" /i /c:"start ability successfully" >nul
if not errorlevel 1 exit /b 0
echo 请先在简模拟器启动「鸿蒙功能验证」，确认已安装简浏览器后重试。
echo 当前连接端口为 %DEVICE%。详细说明见 "%~dp0README.md"。
:failed
pause
exit /b 1
