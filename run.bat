@echo off
rem Builds and starts Code Search at http://localhost:8080. Ctrl+C stops it.
setlocal
set PORT=8080
title Code Search
cd /d "%~dp0"

where mvn >nul 2>nul
if errorlevel 1 (
    echo Maven was not found. Install it, or add its bin folder to the PATH.
    goto failed
)

rem A window that was open before Bun was installed doesn't know where it is, so look in the usual places too
where bun >nul 2>nul
if not errorlevel 1 goto bunfound
set "BUN_DIR="
if exist "%USERPROFILE%\.bun\bin\bun.exe" set "BUN_DIR=%USERPROFILE%\.bun\bin"
for /d %%P in ("%LOCALAPPDATA%\Microsoft\WinGet\Packages\Oven-sh.Bun_*") do (
    for /d %%B in ("%%P\bun-windows-*") do if exist "%%B\bun.exe" set "BUN_DIR=%%B"
)
if not defined BUN_DIR (
    echo Bun was not found. Install it with: winget install Oven-sh.Bun
    goto failed
)
set "PATH=%PATH%;%BUN_DIR%"
:bunfound

netstat -ano -p TCP | findstr /r /c:":%PORT% .*:0 " >nul
if not errorlevel 1 (
    echo Port %PORT% is already in use. Code Search may be running already: http://localhost:%PORT%
    goto failed
)

echo Starting Code Search. When it says "Started CodeSearchApplication", open http://localhost:%PORT%
echo Press Ctrl+C to stop it.
echo.
call mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=%PORT%"
if errorlevel 1 (
    echo.
    echo Code Search has stopped. If you didn't stop it yourself, the reason is above.
    goto failed
)
exit /b 0

:failed
pause
exit /b 1
