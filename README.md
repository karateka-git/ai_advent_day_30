# AI Advent Day 30

CLI-приложение на Kotlin для работы с локальной LLM через `Ollama`.

Сейчас проект поддерживает выбор режима запуска через `APP_MODE`:

- `cli` — интерактивный чат в консоли;
- `server` — заготовка под будущий HTTP API режим.

## Что делает приложение

- запускает интерактивный чат в консоли;
- отправляет историю сообщений в локальную модель через `Ollama API`;
- показывает ответы модели в терминале;
- сохраняет текущий диалог в `output.txt`;
- работает полностью локально, без облачных моделей.

## Технологии

- Kotlin
- Gradle
- kotlinx.serialization
- Java `HttpClient`
- Ollama

## Требования

- Java 21
- установленный `Ollama`
- загруженная локальная модель, например `qwen3.5:4b`

## Подготовка

1. Убедитесь, что `Ollama` запущен локально.
2. При необходимости загрузите модель:

```powershell
ollama pull qwen3.5:4b
```

3. При желании создайте файл `config/app.properties` на основе `config/app.properties.example`.

Пример:

```properties
APP_MODE=cli
MODEL=qwen3.5:4b
OLLAMA_API_URL=http://localhost:11434/api/chat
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

`start.bat`:

- предлагает выбрать `APP_MODE` при запуске;
- собирает install-скрипты через Gradle;
- запускает приложение с выбранным режимом.

Можно указать режим сразу:

```powershell
.\start.bat cli
```

или

```powershell
.\start.bat server
```

Сейчас полностью реализован только `cli`-режим. При выборе `server` приложение сообщает, что этот режим будет добавлен следующим этапом.

После запуска `cli`-режима:

- введите сообщение и нажмите Enter;
- для выхода введите `exit` или `quit`.

## Альтернативный прямой запуск

```powershell
.\gradlew.bat installDist
.\build\install\ai_advent_day_30\bin\ai_advent_day_30.bat --mode=cli
```

## Проверка локальной модели

Перед запуском приложения можно проверить `Ollama` отдельно:

```powershell
curl http://localhost:11434/api/chat -d "{\"model\":\"qwen3.5:4b\",\"messages\":[{\"role\":\"user\",\"content\":\"Привет! Ответь одной фразой.\"}],\"stream\":false}"
```

## Примеры запросов

1. `Привет! Напиши одно короткое предложение о том, что ты работаешь локально.`
2. `Объясни простыми словами, что такое локальная LLM и чем она отличается от облачной.`
3. `Составь план из 5 шагов, как проверить локальную модель через CLI и HTTP API.`

## Где смотреть результат

- ответы модели выводятся в консоль;
- полный текущий диалог сохраняется в `output.txt`.

## ТЗ

Рабочее ТЗ по приватному локальному AI-сервису лежит в [docs/technical-spec-local-llm-service.md](C:\Users\compadre\Downloads\Projects\AiAdvent\day_30\docs\technical-spec-local-llm-service.md:1).
