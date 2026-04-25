@echo off
setlocal

set "APP_MODE=%~1"
if not defined APP_MODE goto default_mode

shift
set "APP_ARGS=%*"
goto validate_mode

:default_mode
set "APP_MODE=cli"
set "APP_ARGS="
goto run

:validate_mode
if /I "%APP_MODE%"=="cli" goto run
if /I "%APP_MODE%"=="server" goto run
echo Неизвестный режим "%APP_MODE%". Будет использован cli-режим.
set "APP_MODE=cli"

:run
call .\gradlew.bat installDist
if errorlevel 1 exit /b %errorlevel%

call .\build\install\ai_advent_day_30\bin\ai_advent_day_30.bat --mode=%APP_MODE% %APP_ARGS%
exit /b %errorlevel%
