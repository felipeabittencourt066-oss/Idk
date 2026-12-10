@echo off
setlocal
cd /d "%~dp0"
where gradle >nul 2>nul || (echo Gradle 8.9 nao encontrado. Leia README.md. & exit /b 1)
if not defined ANDROID_HOME if not defined ANDROID_SDK_ROOT if not exist local.properties (echo Configure o Android SDK 35. Leia README.md. & exit /b 1)
call gradle --no-daemon :app:assembleDebug
if errorlevel 1 exit /b 1
echo APK: app\build\outputs\apk\debug\app-debug.apk
