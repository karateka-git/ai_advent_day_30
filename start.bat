@echo off
setlocal

set "APP_MODE=%~1"
set "APP_ARGS="

if /I "%APP_MODE%"=="cli" goto run
if /I "%APP_MODE%"=="server" goto configure_server

echo Выберите режим запуска:
echo 1. cli    - интерактивный чат в консоли
echo 2. server - локальный HTTP API
set /p MODE_CHOICE=Введите 1 или 2: 

if "%MODE_CHOICE%"=="1" set "APP_MODE=cli"
if "%MODE_CHOICE%"=="2" set "APP_MODE=server"

if not defined APP_MODE (
    echo Некорректный выбор. Будет использован cli-режим.
    set "APP_MODE=cli"
)

:configure_server
if /I not "%APP_MODE%"=="server" goto run

echo.
echo Настройка server-режима.
echo Оставьте поле пустым, чтобы взять значение из config/app.properties или значение по умолчанию.

call :read_arg SERVER_HOST "--server-host" "Хост сервера"
call :read_arg SERVER_PORT "--server-port" "Порт сервера"
call :read_arg MODEL "--model" "Название модели"
call :read_arg OLLAMA_API_URL "--ollama-api-url" "URL Ollama API"
call :read_arg RATE_LIMIT_PER_MINUTE "--rate-limit-per-minute" "Лимит запросов в минуту"
call :read_arg MAX_CONTEXT_CHARS "--max-context-chars" "Максимальный размер контекста"
call :read_arg MAX_CONCURRENT_REQUESTS "--max-concurrent-requests" "Максимум параллельных запросов"
call :read_arg REQUEST_TIMEOUT_SECONDS "--request-timeout-seconds" "Таймаут запроса в секундах"

:run
call .\gradlew.bat installDist
if errorlevel 1 exit /b %errorlevel%

call .\build\install\ai_advent_day_30\bin\ai_advent_day_30.bat --mode=%APP_MODE% %APP_ARGS%
exit /b %errorlevel%

:read_arg
set "INPUT_VALUE="
set /p INPUT_VALUE=%~3: 
if defined INPUT_VALUE set "APP_ARGS=%APP_ARGS% %~2=\"%INPUT_VALUE%\""
exit /b 0
