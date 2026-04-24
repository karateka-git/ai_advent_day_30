@echo off
setlocal

set "APP_MODE=%~1"

if /I "%APP_MODE%"=="cli" goto run
if /I "%APP_MODE%"=="server" goto run

echo Выберите режим запуска:
echo 1. cli    - интерактивный чат в консоли
echo 2. server - будущий HTTP API режим
set /p MODE_CHOICE=Введите 1 или 2: 

if "%MODE_CHOICE%"=="1" set "APP_MODE=cli"
if "%MODE_CHOICE%"=="2" set "APP_MODE=server"

if not defined APP_MODE (
    echo Некорректный выбор. Будет использован cli-режим.
    set "APP_MODE=cli"
)

:run
call .\gradlew.bat installDist
if errorlevel 1 exit /b %errorlevel%

call .\build\install\ai_advent_day_30\bin\ai_advent_day_30.bat --mode=%APP_MODE%
