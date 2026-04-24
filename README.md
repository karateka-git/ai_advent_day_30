# AI Advent Day 30

Приложение на Kotlin для работы с локальной LLM через `Ollama`.

Проект поддерживает два режима:

- `cli` — интерактивный чат в консоли;
- `server` — локальный HTTP API для использования на текущем компьютере и в домашней сети.

## Что умеет проект

- запускать чат с локальной моделью через `Ollama`;
- поднимать HTTP-сервис с endpoint'ами:
  - `GET /api/health`
  - `GET /api/limits`
  - `POST /api/chat`
- ограничивать частоту запросов;
- ограничивать размер контекста;
- ограничивать число одновременных запросов;
- завершать слишком долгие запросы по таймауту;
- показывать LAN-адреса, по которым сервис доступен в локальной сети.

## Требования

- Java 21
- установленный `Ollama`
- загруженная модель, например `qwen3.5:4b`

## Подготовка

1. Запустите `Ollama`.
2. При необходимости загрузите модель:

```powershell
ollama pull qwen3.5:4b
```

3. При желании создайте файл `config/app.properties` на основе `config/app.properties.example`.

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

Если `config/app.properties` отсутствует, приложение использует значения по умолчанию.

## Сборка

```powershell
.\gradlew.bat build
```

## Запуск

Рекомендуемый запуск на Windows:

```powershell
.\start.bat
```

Можно указать режим сразу:

```powershell
.\start.bat cli
```

```powershell
.\start.bat server
```

### Запуск в режиме `cli`

После запуска:

- введите сообщение и нажмите Enter;
- для выхода введите `exit` или `quit`.

Ответы модели будут выводиться в консоль и сохраняться в `output.txt`.

### Запуск в режиме `server`

После запуска приложение выводит:

- локальный адрес, например `http://localhost:8080`;
- адреса локальной сети, например `http://192.168.0.14:8080`.

Это означает, что сервис доступен с других устройств в домашней сети, если порт не блокируется файрволом.

## HTTP API

### `GET /api/health`

Проверяет, что сервис поднят и может обратиться к `Ollama`.

Пример:

```powershell
curl http://localhost:8080/api/health
```

### `GET /api/limits`

Возвращает текущие ограничения сервиса.

Пример:

```powershell
curl http://localhost:8080/api/limits
```

### `POST /api/chat`

Принимает историю сообщений и возвращает ответ модели.

Пример:

```powershell
curl http://localhost:8080/api/chat ^
  -H "Content-Type: application/json" ^
  -d "{\"model\":\"qwen3.5:4b\",\"messages\":[{\"role\":\"user\",\"content\":\"Привет! Ответь одной фразой.\"}]}"
```

Пример ответа:

```json
{
  "message": {
    "role": "assistant",
    "content": "Привет! Я работаю локально."
  }
}
```

## Проверка по локальной сети

После запуска `server`-режима проверьте сервис:

```powershell
curl http://<ваш-lan-ip>:8080/api/health
```

Например:

```powershell
curl http://192.168.0.14:8080/api/health
```

## Проверка нагрузки через `hey`

`hey` используется как внешний инструмент проверки, а не как часть приложения.

Проверка `health`:

```powershell
hey -n 20 -c 5 http://localhost:8080/api/health
```

Проверка `chat`:

```powershell
hey -n 10 -c 5 -m POST ^
  -H "Content-Type: application/json" ^
  -d "{\"messages\":[{\"role\":\"user\",\"content\":\"Привет! Ответь коротко.\"}]}" ^
  http://localhost:8080/api/chat
```

Что стоит смотреть в результате:

- нет ли `429`, если лимит не должен был сработать;
- нет ли `503`, если сервер не должен быть перегружен;
- нет ли `504`, если backend отвечает быстро;
- выдерживает ли сервис 5–10 параллельных запросов.

## Полезные файлы

- ТЗ: [technical-spec-local-llm-service.md](C:\Users\compadre\Downloads\Projects\AiAdvent\day_30\docs\technical-spec-local-llm-service.md:1)
- Журнал реализации: [local-llm-service-implementation-log.md](C:\Users\compadre\Downloads\Projects\AiAdvent\day_30\docs\local-llm-service-implementation-log.md:1)
