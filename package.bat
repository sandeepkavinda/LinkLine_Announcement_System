
@echo off
rem Builds FAM and packages it using jpackage (JDK 17+ and Maven).
rem
rem package.bat            -> dist\FAM  (portable application)
rem package.bat installer  -> dist\FAM-1.0.0.exe (Windows installer)

setlocal

echo =====================================
echo       FAM BUILD AND PACKAGING
echo =====================================

rem Build application
call mvn -q clean package
if errorlevel 1 (
    echo ERROR: Maven build failed.
    pause
    exit /b 1
)

rem Application JAR
set "JAR_NAME=FAM-1.0.0-app.jar"

rem Check application JAR
if not exist "target\%JAR_NAME%" (
    echo ERROR: Application JAR not found: target\%JAR_NAME%
    pause
    exit /b 1
)

rem Check application icon
if not exist "installer\FAM.ico" (
    echo ERROR: Application icon not found: installer\FAM.ico
    pause
    exit /b 1
)

rem Clean previous packaging files
if exist dist rmdir /s /q dist
if exist target\jpackage-input rmdir /s /q target\jpackage-input

mkdir target\jpackage-input

copy /y "target\%JAR_NAME%" "target\jpackage-input\" >nul

rem Default: portable application
set "TYPE=app-image"
set "EXTRA="

rem Windows installer option
if /i "%1"=="installer" (
    set "TYPE=exe"
    set EXTRA=--win-menu --win-menu-group "Link Lanka Embroidery" --win-shortcut --win-dir-chooser --win-upgrade-uuid 15B0A8C0-088B-4659-B2A6-630306D94771
)

echo.
echo Packaging FAM...
echo JAR: %JAR_NAME%
echo Type: %TYPE%
echo.

jpackage --type %TYPE% --name "Factory Announcement Manager" --app-version 1.0.0 ^
  --description "Link Lanka Embroidery Factory Announcement Manager" ^
  --vendor "Link Lanka Embroidery" ^
  --input target\jpackage-input ^
  --main-jar "%JAR_NAME%" ^
  --main-class com.linkline.fam.FAM ^
  --icon installer\FAM.ico ^
  --java-options "-Dfile.encoding=UTF-8" ^
  --dest dist %EXTRA%

if errorlevel 1 (
    echo.
    echo ERROR: Packaging failed.
    pause
    exit /b 1
)

echo.
echo =====================================
echo       PACKAGING SUCCESSFUL
echo =====================================
echo.
echo Output folder: dist
pause
