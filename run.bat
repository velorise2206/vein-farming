@echo off
setlocal
cd /d "%~dp0"

set "CHOICE=%~1"
if not "%CHOICE%"=="" goto :HANDLE_CHOICE

:MENU
cls
echo =====================================================================
echo                VEIN FARMING - CLIENT LAUNCHER (STONECUTTER)
echo =====================================================================
echo   1) Forge 1.20.1     (1.20.1-forge)
echo   2) Fabric 1.20.1    (1.20.1)
echo   3) Forge 1.21.1     (1.21.1-forge)
echo   4) NeoForge 1.21.1  (1.21.1-neoforge)
echo   5) Fabric 1.21.1    (1.21.1)
echo   6) Forge 1.21.11    (1.21.11-forge)
echo   7) NeoForge 1.21.11 (1.21.11-neoforge)
echo   8) Fabric 1.21.11   (1.21.11)
echo   9) Forge 26.1.2     (26.1-forge)
echo  10) NeoForge 26.1.2  (26.1-neoforge)
echo  11) Fabric 26.1.2    (26.1)
echo  12) Forge 26.2       (26.2-forge)
echo  13) NeoForge 26.2    (26.2-neoforge)
echo  14) Fabric 26.2      (26.2)
echo  15) Forge 26.3       (26.3-forge)
echo  16) NeoForge 26.3    (26.3-neoforge)
echo  17) Fabric 26.3      (26.3)
echo  18) Forge 26.4       (26.4-forge)
echo  19) NeoForge 26.4    (26.4-neoforge)
echo  20) Fabric 26.4      (26.4)
echo.
echo   0) Exit
echo ---------------------------------------------------------------------
set /p "CHOICE=Select a loader/version [1-20 or target name]: "

:HANDLE_CHOICE
set "TARGET_PROJ="

if "%CHOICE%"=="1"  set "TARGET_PROJ=1.20.1-forge"
if "%CHOICE%"=="2"  set "TARGET_PROJ=1.20.1"
if "%CHOICE%"=="3"  set "TARGET_PROJ=1.21.1-forge"
if "%CHOICE%"=="4"  set "TARGET_PROJ=1.21.1-neoforge"
if "%CHOICE%"=="5"  set "TARGET_PROJ=1.21.1"
if "%CHOICE%"=="6"  set "TARGET_PROJ=1.21.11-forge"
if "%CHOICE%"=="7"  set "TARGET_PROJ=1.21.11-neoforge"
if "%CHOICE%"=="8"  set "TARGET_PROJ=1.21.11"
if "%CHOICE%"=="9"  set "TARGET_PROJ=26.1-forge"
if "%CHOICE%"=="10" set "TARGET_PROJ=26.1-neoforge"
if "%CHOICE%"=="11" set "TARGET_PROJ=26.1"
if "%CHOICE%"=="12" set "TARGET_PROJ=26.2-forge"
if "%CHOICE%"=="13" set "TARGET_PROJ=26.2-neoforge"
if "%CHOICE%"=="14" set "TARGET_PROJ=26.2"
if "%CHOICE%"=="15" set "TARGET_PROJ=26.3-forge"
if "%CHOICE%"=="16" set "TARGET_PROJ=26.3-neoforge"
if "%CHOICE%"=="17" set "TARGET_PROJ=26.3"
if "%CHOICE%"=="18" set "TARGET_PROJ=26.4-forge"
if "%CHOICE%"=="19" set "TARGET_PROJ=26.4-neoforge"
if "%CHOICE%"=="20" set "TARGET_PROJ=26.4"

if "%CHOICE%"=="0" exit /b 0

if not defined TARGET_PROJ set "TARGET_PROJ=%CHOICE%"

if not exist "%~dp0versions\%TARGET_PROJ%\gradle.properties" (
    echo Invalid selection or unknown Stonecutter target: "%CHOICE%"
    timeout /t 2 >nul
    goto :MENU
)

call "%~dp0scripts\find-jdk.bat" 25
if errorlevel 1 (
    pause
    exit /b 1
)
call "%~dp0scripts\find-jdk.bat" 8 >nul 2>&1

echo [Launcher] Running Vein Farming client for Stonecutter target: %TARGET_PROJ%
call "%~dp0gradlew.bat" ":%TARGET_PROJ%:runClient"
exit /b %ERRORLEVEL%
