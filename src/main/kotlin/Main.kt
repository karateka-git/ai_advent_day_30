import client.OllamaClient
import config.AppConfig
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.http.HttpClient
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.json.Json
import models.ChatMessage
import network.LocalNetworkAddresses
import server.LocalLlmServer
import service.ChatService
import service.ChatServiceResult

private const val OUTPUT_FILE = "output.txt"
private const val USER_ROLE = "user"
private const val ASSISTANT_ROLE = "assistant"

private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val consoleReader = BufferedReader(
    InputStreamReader(System.`in`, detectConsoleCharset())
)

private val systemConsole = System.console()

fun main(args: Array<String>) {
    val config = AppConfig.load(args)
    val chatService = createChatService(config)

    if (config.appMode == "server") {
        println("Запуск HTTP-сервера на ${config.serverHost}:${config.serverPort}")
        val engine = LocalLlmServer(
            config = config,
            chatService = chatService,
            json = json
        ).start(wait = false)
        printServerAccessInfo(config)
        Runtime.getRuntime().addShutdownHook(
            Thread {
                engine.stop(1_000, 5_000)
            }
        )
        Thread.currentThread().join()
        return
    }

    runCliChat(config, chatService)
}

private fun createChatService(config: AppConfig): ChatService {
    val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    return ChatService(
        ollamaClient = OllamaClient(
            httpClient = httpClient,
            json = json,
            requestTimeout = Duration.ofSeconds(config.requestTimeoutSeconds)
        )
    )
}

private fun printServerAccessInfo(config: AppConfig) {
    println("Локальный адрес: http://localhost:${config.serverPort}")

    val networkAddresses = LocalNetworkAddresses.detect()
    if (networkAddresses.isEmpty()) {
        println("Сетевые IPv4-адреса не найдены.")
        return
    }

    println("Доступ из локальной сети:")
    networkAddresses.forEach { address ->
        println("http://$address:${config.serverPort}")
    }
}

private fun runCliChat(config: AppConfig, chatService: ChatService) {
    val conversation = mutableListOf<ChatMessage>()

    println("Локальный чат с Ollama запущен.")
    println("Модель: ${config.model}")
    println("Адрес API: ${config.ollamaApiUrl}")
    println("Введите сообщение и нажмите Enter.")
    println("Введите 'exit' или 'quit' для выхода.")

    while (true) {
        print("Вы: ")
        val prompt = readConsoleLine()?.trim()
            ?: break

        if (prompt.isEmpty()) {
            continue
        }

        if (prompt.equals("exit", ignoreCase = true) || prompt.equals("quit", ignoreCase = true)) {
            println("Чат завершён.")
            break
        }

        val loading = LoadingIndicator()
        loading.start()

        val result = chatService.completeChat(
            apiUrl = config.ollamaApiUrl,
            model = config.model,
            conversation = conversation,
            prompt = prompt
        )
        loading.stop()

        when (result) {
            is ChatServiceResult.Success -> {
                conversation.clear()
                conversation += result.updatedConversation
                writeOutputFile(conversation)
                println("Ассистент: ${result.assistantMessage}")
            }

            is ChatServiceResult.TimeoutError -> {
                println("Ollama не успел ответить за отведённое время.")
            }

            is ChatServiceResult.TransportError -> {
                println(formatConnectionError(config.ollamaApiUrl, result.exception))
            }

            is ChatServiceResult.HttpError -> {
                println(formatHttpError(result.statusCode, result.responseBody, config.model))
            }

            is ChatServiceResult.InvalidResponse -> {
                println(
                    "Не удалось разобрать ответ Ollama. " +
                        "Проверьте логи сервера. " +
                        "Исходная ошибка: ${result.exception.message}"
                )
            }

            is ChatServiceResult.ModelError -> {
                println("Ошибка Ollama: ${result.message}")
            }

            ChatServiceResult.EmptyMessage -> {
                println("Ответ Ollama не содержит текста в message.content.")
            }
        }
    }
}

private fun detectConsoleCharset(): Charset {
    val nativeEncoding = System.getProperty("native.encoding")
    return if (nativeEncoding.isNullOrBlank()) {
        Charset.defaultCharset()
    } else {
        Charset.forName(nativeEncoding)
    }
}

private fun readConsoleLine(): String? = systemConsole?.readLine() ?: consoleReader.readLine()

private fun formatConnectionError(apiUrl: String, exception: Exception): String {
    val cause = exception.cause
    val connectionUnavailable = exception is ConnectException || cause is ConnectException

    val baseMessage = if (connectionUnavailable) {
        "Нет подключения к Ollama. " +
            "Похоже, сервер не запущен или не слушает $apiUrl."
    } else {
        "Не удалось обратиться к Ollama по адресу $apiUrl."
    }

    return "$baseMessage Проверьте, что `ollama serve` запущен. " +
        "Детали: ${exception.message ?: cause?.message ?: "нет описания"}"
}

private fun formatHttpError(statusCode: Int, responseBody: String, model: String): String {
    val normalizedBody = responseBody.lowercase()
    return when {
        statusCode == 404 && normalizedBody.contains("model") && normalizedBody.contains("not found") ->
            "Модель `$model` не найдена в Ollama. " +
                "Сначала загрузите её командой `ollama pull $model`."

        statusCode == 404 ->
            "Ошибка 404 от Ollama. Проверьте, что адрес API указан верно."

        statusCode >= 500 ->
            "Ошибка Ollama на стороне сервера ($statusCode). " +
                "Можно попробовать перезапустить `ollama serve`."

        else ->
            "Ошибка запроса к Ollama API. " +
                "Статус $statusCode. Тело ответа: $responseBody"
    }
}

private fun writeOutputFile(conversation: List<ChatMessage>) {
    val transcript = conversation.joinToString(
        separator = System.lineSeparator() + System.lineSeparator()
    ) { message ->
        "${message.role.toRussianRole()}: ${message.content}"
    }

    Files.writeString(
        Path.of(OUTPUT_FILE),
        transcript,
        StandardCharsets.UTF_8,
        StandardOpenOption.CREATE,
        StandardOpenOption.TRUNCATE_EXISTING,
        StandardOpenOption.WRITE
    )
}

private fun String.toRussianRole(): String = when (this) {
    USER_ROLE -> "Пользователь"
    ASSISTANT_ROLE -> "Ассистент"
    else -> replaceFirstChar(Char::uppercase)
}

private class LoadingIndicator {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    fun start() {
        running.set(true)
        thread = Thread {
            var step = 0
            while (running.get()) {
                val dots = ".".repeat(step % 4)
                val padding = " ".repeat(3 - dots.length)
                print("\rАссистент думает$dots$padding")
                Thread.sleep(350)
                step++
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        thread?.join(500)
        print("\r${" ".repeat(40)}\r")
    }
}
