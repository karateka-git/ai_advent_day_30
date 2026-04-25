# AI Advent Day 30

Локальный приватный AI-сервис на Kotlin поверх `Ollama`.

Проект поддерживает два режима:

- `cli` — интерактивный чат в консоли;
- `server` — локальный HTTP API для текущего компьютера и устройств в домашней сети.

## Возможности

- чат с локальной LLM через `Ollama`;
- HTTP API:
  - `GET /api/health`
  - `GET /api/limits`
  - `POST /api/chat`
- базовые ограничения:
  - `rate limit`
  - `max context`
  - `max concurrent requests`
  - `request timeout`
- вывод LAN-адресов при старте сервера;
- журнал запросов и краткий вывод сообщений в консоль server-режима.

## Требования

- Java 21
- установленный `Ollama`
- загруженная модель, например `qwen3.5:4b`
- Windows PowerShell для команд из примеров

## Подготовка

Запустите `Ollama`:

```powershell
ollama serve
```

При необходимости загрузите модель:

```powershell
ollama pull qwen3.5:4b
```

Проверка, что `Ollama` доступен:

```powershell
curl.exe http://localhost:11434/api/version
```

## Конфигурация

Приложение читает настройки в таком порядке:

1. CLI-аргументы запуска
2. `config/app.properties`
3. встроенные значения по умолчанию

Можно создать `config/app.properties` на основе [app.properties.example](C:\Users\compadre\Downloads\Projects\AiAdvent\day_30\config\app.properties.example:1).

Пример:

```properties
APP_MODE=server
MODEL=qwen3.5:4b
OLLAMA_API_URL=http://localhost:11434/api/chat
SERVER_HOST=0.0.0.0
SERVER_PORT=8080
RATE_LIMIT_PER_MINUTE=20
MAX_CONTEXT_CHARS=12000
MAX_CONCURRENT_REQUESTS=4
REQUEST_TIMEOUT_SECONDS=120
```

Если `config/app.properties` отсутствует, используются значения по умолчанию.

## Сборка

```powershell
cd C:\Users\compadre\Downloads\Projects\AiAdvent\day_30
.\gradlew.bat build
```

## Запуск

### CLI-режим

Запуск с настройками по умолчанию:

```powershell
cd C:\Users\compadre\Downloads\Projects\AiAdvent\day_30
.\start.bat
```

Явный запуск `cli`:

```powershell
cd C:\Users\compadre\Downloads\Projects\AiAdvent\day_30
.\start.bat cli
```

После запуска:

- введите сообщение и нажмите Enter;
- для выхода введите `exit` или `quit`.

Ответы модели выводятся в консоль и сохраняются в `output.txt`.

### Server-режим

Запуск с дефолтными настройками:

```powershell
cd C:\Users\compadre\Downloads\Projects\AiAdvent\day_30
.\start.bat server
```

Запуск с переопределением параметров:

```powershell
cd C:\Users\compadre\Downloads\Projects\AiAdvent\day_30
.\start.bat server --server-port=9090 --rate-limit-per-minute=5 --max-context-chars=500 --max-concurrent-requests=1 --request-timeout-seconds=10
```

Можно запускать и напрямую:

```powershell
C:\Users\compadre\Downloads\Projects\AiAdvent\day_30\build\install\ai_advent_day_30\bin\ai_advent_day_30.bat --mode=server --server-port=9090
```

После запуска сервер выводит:

- локальный адрес, например `http://localhost:8080`;
- LAN-адреса, например `http://192.168.0.14:8080`;
- журнал HTTP-запросов;
- краткий вывод текста запроса и ответа модели для `POST /api/chat`.

## HTTP API

### `GET /api/health`

Проверяет, что сервис поднят и может обратиться к `Ollama`.

```powershell
curl.exe http://localhost:8080/api/health
```

### `GET /api/limits`

Возвращает текущие лимиты сервиса.

```powershell
curl.exe http://localhost:8080/api/limits
```

### `POST /api/chat`

Принимает историю сообщений и возвращает ответ модели.

Рекомендуемая проверка в PowerShell:

```powershell
Invoke-RestMethod -Uri "http://localhost:8080/api/chat" -Method Post -ContentType "application/json; charset=utf-8" -Body '{"messages":[{"role":"user","content":"Привет! Ответь коротко."}]}'
```

Вывести только текст ответа:

```powershell
(Invoke-RestMethod -Uri "http://localhost:8080/api/chat" -Method Post -ContentType "application/json; charset=utf-8" -Body '{"messages":[{"role":"user","content":"Привет! Ответь коротко."}]}').message.content
```

Пример ответа:

```json
{
  "message": {
    "role": "assistant",
    "content": "Привет! Чем могу помочь?"
  }
}
```

## Проверка по сети

Сервис доступен по локальной сети, если:

- сервер запущен на `0.0.0.0`;
- порт не блокируется Windows Firewall;
- второе устройство находится в той же сети.

Проверка с другого устройства:

```text
http://192.168.0.14:8080/api/health
```

Или:

```powershell
curl.exe http://192.168.0.14:8080/api/health
```

Подтверждение, что `health` открывается по локальному IP с другого устройства:

![Проверка доступа по локальной сети](docs/images/local-network-access-proof.jpg)

Из браузера удобно проверять:

- `/api/health`
- `/api/limits`

Для `/api/chat` нужен `POST`, поэтому используйте `Invoke-RestMethod`, `curl.exe`, Postman или DevTools `fetch(...)`.

## Проверка нагрузки через `hey`

`hey` используется как внешний инструмент проверки, а не как часть приложения.

Проверка `health`:

```powershell
hey -n 10 -c 5 http://localhost:8080/api/health
```

Проверка `chat`:

```powershell
hey -n 10 -c 5 -m POST -H "Content-Type: application/json; charset=utf-8" -d "{\"messages\":[{\"role\":\"user\",\"content\":\"test\"}]}" http://localhost:8080/api/chat
```

Что смотреть в результате:

- `Status code distribution`
- `Requests/sec`
- `Average`
- отсутствие неожиданных `429`, `503`, `504`

## Сценарий проверки

### Основной сценарий

1. Поднять `Ollama`.
2. Поднять сервер проекта с дефолтными настройками.
3. Проверить `health`.
4. Проверить `limits`.
5. Отправить `POST /api/chat`.
6. Проверить доступ с другого устройства по LAN.
7. Выполнить быструю нагрузочную проверку через `hey`.

### Корнер-кейсы

Для корнер-кейсов удобно временно перезапускать server-режим с CLI-переопределениями.

`429 Too Many Requests`:

```powershell
.\start.bat server --rate-limit-per-minute=2
```

Проверка:

```powershell
1..3 | ForEach-Object { try { (Invoke-RestMethod -Uri "http://localhost:8080/api/chat" -Method Post -ContentType "application/json; charset=utf-8" -Body '{"messages":[{"role":"user","content":"test"}]}') | ConvertTo-Json -Depth 5 } catch { $_.Exception.Response.StatusCode.value__ } }
```

`413 Payload Too Large`:

```powershell
.\start.bat server --max-context-chars=5
```

Проверка:

```powershell
try { Invoke-RestMethod -Uri "http://localhost:8080/api/chat" -Method Post -ContentType "application/json; charset=utf-8" -Body '{"messages":[{"role":"user","content":"Это слишком длинное сообщение"}]}' } catch { $_.Exception.Response.StatusCode.value__ }
```

`503 Service Unavailable`:

```powershell
.\start.bat server --max-concurrent-requests=1 --request-timeout-seconds=30
```

Проверка:

```powershell
1..2 | ForEach-Object { Start-Job { try { Invoke-RestMethod -Uri "http://localhost:8080/api/chat" -Method Post -ContentType "application/json; charset=utf-8" -Body '{"messages":[{"role":"user","content":"Напиши длинный подробный ответ на 50 пунктов"}]}' } catch { $_.Exception.Response.StatusCode.value__ } } } | Wait-Job | Receive-Job
```

`504 Gateway Timeout`:

```powershell
.\start.bat server --request-timeout-seconds=1
```

Проверка:

```powershell
try { Invoke-RestMethod -Uri "http://localhost:8080/api/chat" -Method Post -ContentType "application/json; charset=utf-8" -Body '{"messages":[{"role":"user","content":"Подробно распиши 100 идей для стартапа с пояснениями"}]}' } catch { $_.Exception.Response.StatusCode.value__ }
```

После корнер-кейсов вернитесь к обычному запуску:

```powershell
.\start.bat server
```

## Полезные файлы

- ТЗ: [technical-spec-local-llm-service.md](C:\Users\compadre\Downloads\Projects\AiAdvent\day_30\docs\technical-spec-local-llm-service.md:1)
- Журнал реализации: [local-llm-service-implementation-log.md](C:\Users\compadre\Downloads\Projects\AiAdvent\day_30\docs\local-llm-service-implementation-log.md:1)
