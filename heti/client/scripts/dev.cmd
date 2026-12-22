@echo off
rem ============================================================
rem  HeTi client - Windows dev launcher
rem  usage: scripts\dev.cmd          start tauri dev
rem         scripts\dev.cmd --env    check toolchain visibility
rem  Injects node/cargo/MSVC/SDK into the current process only.
rem  No system settings are modified.
rem ============================================================
setlocal enabledelayedexpansion

set "NODE_DIR=C:\nvm4w\nodejs"
set "CARGO_DIR=%USERPROFILE%\.cargo\bin"
set "BT_ROOT=D:\BuildTools2022"
set "SDK_ROOT=D:\Windows Kits\10"

set "MSVC="
for /d %%D in ("%BT_ROOT%\VC\Tools\MSVC\*") do set "MSVC=%%~fD"
if not defined MSVC (
  echo [dev] ERROR: MSVC toolset not found under %BT_ROOT%\VC\Tools\MSVC
  exit /b 1
)

set "SDKVER="
for /d %%D in ("%SDK_ROOT%\Include\10.*") do set "SDKVER=%%~nxD"
if not defined SDKVER (
  echo [dev] ERROR: Windows SDK not found under "%SDK_ROOT%\Include"
  exit /b 1
)

set "PATH=%NODE_DIR%;%CARGO_DIR%;%MSVC%\bin\Hostx64\x64;%SDK_ROOT%\bin\%SDKVER%\x64;%PATH%"
set "INCLUDE=%MSVC%\include;%SDK_ROOT%\Include\%SDKVER%\ucrt;%SDK_ROOT%\Include\%SDKVER%\um;%SDK_ROOT%\Include\%SDKVER%\shared;%SDK_ROOT%\Include\%SDKVER%\winrt;%SDK_ROOT%\Include\%SDKVER%\cppwinrt"
set "LIB=%MSVC%\lib\x64;%SDK_ROOT%\Lib\%SDKVER%\ucrt\x64;%SDK_ROOT%\Lib\%SDKVER%\um\x64"

if /i "%~1"=="--env" (
  echo MSVC = %MSVC%
  echo SDK  = %SDKVER%
  for %%T in (node npm cargo rustc cl link) do (
    where %%T >nul 2>&1 && echo   %%T OK || echo   %%T MISSING
  )
  exit /b 0
)

cd /d "%~dp0.."

if not exist "node_modules" (
  echo [dev] node_modules missing, running npm install ...
  call npm install
  if errorlevel 1 goto :err
)

echo [dev] starting tauri dev ...
call npm run tauri:dev
if errorlevel 1 goto :err
exit /b 0

:err
echo [dev] FAILED
exit /b 1