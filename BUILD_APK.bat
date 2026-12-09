@echo off
cd /d "%~dp0"
call gradlew.bat :app:assembleWebDebug
if errorlevel 1 exit /b 1
echo APK: app\build\outputs\apk\web\debug\app-web-debug.apk
