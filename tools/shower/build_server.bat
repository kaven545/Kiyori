@echo off
setlocal ENABLEDELAYEDEXPANSION

rem === 1. 切换到当前 Shower 工程并编译 release 包 ===
set SCRIPT_DIR=%~dp0
cd /d "%SCRIPT_DIR%"

echo [1/3] Building Shower (assembleRelease)...
rem 输出属于父仓库，沿用根 wrapper 的固定 Gradle 和 JDK 选择，避免另建工具链 owner。
call "%SCRIPT_DIR%..\..\gradlew.bat" -p "%SCRIPT_DIR%." assembleRelease %*
rem 负数退出码也代表失败，不能在构建中断后继续复制旧 APK。
if not "%errorlevel%"=="0" (
    echo [ERROR] Gradle build failed.
    exit /b 1
)

rem === 2. 查找生成的 release APK ===
set APK_DIR=app\build\outputs\apk\release
set APK_PATH=
for /f "delims=" %%F in ('dir /b "%APK_DIR%\*.apk" 2^>nul') do (
    set APK_PATH=%APK_DIR%\%%F
    goto :apk_found
)

echo [ERROR] 未在 %APK_DIR% 下找到 APK 文件，请检查构建输出。
exit /b 1

:apk_found
echo [INFO] 使用 APK: %APK_PATH%

rem === 3. 复制到 libraries/shower/src/main/assets 目录作为 shower-server.jar ===
set TARGET_ASSETS_DIR=%SCRIPT_DIR%..\..\libraries\shower\src\main\assets
if not exist "%TARGET_ASSETS_DIR%" (
    mkdir "%TARGET_ASSETS_DIR%"
)
set TARGET_JAR=%TARGET_ASSETS_DIR%\shower-server.jar
echo [2/3] Copying APK to %TARGET_JAR% ...
copy /Y "%APK_PATH%" "%TARGET_JAR%" >nul
if errorlevel 1 (
    echo [ERROR] 无法复制 APK 到 %TARGET_JAR%。
    exit /b 1
)

echo [3/3] Done. Generated %TARGET_JAR%

endlocal
