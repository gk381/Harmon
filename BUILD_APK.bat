@echo off
setlocal EnableExtensions DisableDelayedExpansion
title Harmon APK Builder
pushd "%~dp0" || (echo Cannot open project folder. & pause & exit /b 1)
set "LOG=%CD%\BUILD_LOG.txt"
>"%LOG%" echo Harmon build started %DATE% %TIME%
echo ==========================================
echo Harmon APK Builder - local debug APK
echo ==========================================
if not exist "gradlew.bat" goto missing
if not exist "gradle\wrapper\gradle-wrapper.jar" goto missing
if not exist "settings.gradle.kts" goto missing
if not exist "app\build.gradle.kts" goto missing
rem Find a JDK without changing system settings.
if defined JAVA_HOME if not exist "%JAVA_HOME%\bin\javac.exe" set "JAVA_HOME="
if not defined JAVA_HOME if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\javac.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
if not defined JAVA_HOME if exist "%LOCALAPPDATA%\Programs\Android Studio\jbr\bin\javac.exe" set "JAVA_HOME=%LOCALAPPDATA%\Programs\Android Studio\jbr"
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
where javac.exe >>"%LOG%" 2>&1
if errorlevel 1 goto nojava
java -version >>"%LOG%" 2>&1
if errorlevel 1 goto nojava
javac -version >>"%LOG%" 2>&1
if errorlevel 1 goto nojava
rem Respect Android Studio local.properties if present.
if exist "local.properties" goto sdkready
if not defined ANDROID_HOME if defined ANDROID_SDK_ROOT set "ANDROID_HOME=%ANDROID_SDK_ROOT%"
if not defined ANDROID_HOME if exist "%LOCALAPPDATA%\Android\Sdk\platforms" set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
if not defined ANDROID_HOME goto nosdk
if not exist "%ANDROID_HOME%" goto nosdk
set "ANDROID_SDK_ROOT=%ANDROID_HOME%"
:sdkready
echo Checking Gradle and downloading dependencies if needed...
echo Full output will be saved to BUILD_LOG.txt.
call gradlew.bat --version >>"%LOG%" 2>&1
if errorlevel 1 goto failed
echo Building APK. The first build requires internet access.
echo To see progress, open BUILD_LOG.txt in a text editor.
call gradlew.bat :app:assembleWebDebug --no-daemon --max-workers=2 --console=plain --stacktrace >>"%LOG%" 2>&1
if errorlevel 1 goto failed
set "APK=app\build\outputs\apk\web\debug\app-web-debug.apk"
if not exist "%APK%" goto noapk
echo BUILD SUCCESSFUL.>>"%LOG%"
echo.
echo BUILD SUCCESSFUL
echo APK: "%CD%\%APK%"
explorer.exe /select,"%CD%\%APK%"
set "RESULT=0"
goto finish
:missing
echo ERROR: Extract the entire source ZIP. Run this BAT inside the project folder.>>"%LOG%"
goto failed
:nojava
echo ERROR: JDK not found. Install JDK 17 or 21, or Android Studio, then set JAVA_HOME.>>"%LOG%"
goto failed
:nosdk
echo ERROR: Android SDK not found. Install it through Android Studio SDK Manager.>>"%LOG%"
echo Set ANDROID_HOME or open the project once in Android Studio.>>"%LOG%"
goto failed
:noapk
echo ERROR: Gradle returned success but expected APK was not found.>>"%LOG%"
:failed
set "RESULT=1"
echo.
echo BUILD FAILED. See the full error below:
type "%LOG%"
echo.
echo Send BUILD_LOG.txt for diagnosis. Do not share passwords or signing keys.
:finish
echo.
echo Log: "%LOG%"
pause
popd
exit /b %RESULT%
