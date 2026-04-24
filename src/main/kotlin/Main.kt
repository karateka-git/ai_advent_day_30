import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URI
import java.net.ConnectException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Duration
import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import models.ChatMessage
import models.OllamaChatRequest
import models.OllamaChatResponse

private const val CONFIG_FILE = "config/app.properties"
private const val OUTPUT_FILE = "output.txt"
private const val DEFAULT_APP_MODE = "cli"
private const val DEFAULT_MODEL = "qwen3.5:4b"
private const val DEFAULT_OLLAMA_API_URL = "http://localhost:11434/api/chat"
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
    val config = loadConfig()
    val appMode = resolveAppMode(args, config)
    if (appMode == "server") {
        println(
            "\u0420\u0435\u0436\u0438\u043c server \u0435\u0449\u0451 \u043d\u0435 \u0440\u0435\u0430\u043b\u0438\u0437\u043e\u0432\u0430\u043d. " +
                "\u041d\u0430 \u044d\u0442\u043e\u043c \u044d\u0442\u0430\u043f\u0435 \u0434\u043e\u0441\u0442\u0443\u043f\u0435\u043d \u0442\u043e\u043b\u044c\u043a\u043e cli-\u0440\u0435\u0436\u0438\u043c."
        )
        return
    }
    val model = config.getOptional("MODEL") ?: DEFAULT_MODEL
    val apiUrl = config.getOptional("OLLAMA_API_URL") ?: DEFAULT_OLLAMA_API_URL
    val conversation = mutableListOf<ChatMessage>()
    val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    println("\u041b\u043e\u043a\u0430\u043b\u044c\u043d\u044b\u0439 \u0447\u0430\u0442 \u0441 Ollama \u0437\u0430\u043f\u0443\u0449\u0435\u043d.")
    println("\u041c\u043e\u0434\u0435\u043b\u044c: $model")
    println("\u0410\u0434\u0440\u0435\u0441 API: $apiUrl")
    println("\u0412\u0432\u0435\u0434\u0438\u0442\u0435 \u0441\u043e\u043e\u0431\u0449\u0435\u043d\u0438\u0435 \u0438 \u043d\u0430\u0436\u043c\u0438\u0442\u0435 Enter.")
    println("\u0412\u0432\u0435\u0434\u0438\u0442\u0435 'exit' \u0438\u043b\u0438 'quit' \u0434\u043b\u044f \u0432\u044b\u0445\u043e\u0434\u0430.")

    while (true) {
        print("\u0412\u044b: ")
        val prompt = readConsoleLine()?.trim()
            ?: break

        if (prompt.isEmpty()) {
            continue
        }

        if (prompt.equals("exit", ignoreCase = true) || prompt.equals("quit", ignoreCase = true)) {
            println("\u0427\u0430\u0442 \u0437\u0430\u0432\u0435\u0440\u0448\u0451\u043d.")
            break
        }

        val pendingConversation = conversation + ChatMessage(role = USER_ROLE, content = prompt)
        val requestBody = json.encodeToString(
            OllamaChatRequest(
                model = model,
                messages = pendingConversation
            )
        )

        val request = HttpRequest.newBuilder()
            .uri(URI.create(apiUrl))
            .header("Content-Type", "application/json; charset=UTF-8")
            .timeout(Duration.ofMinutes(2))
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    requestBody,
                    StandardCharsets.UTF_8
                )
            )
            .build()

        val loading = LoadingIndicator()
        loading.start()

        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (exception: Exception) {
            loading.stop()
            println(formatConnectionError(apiUrl, exception))
            continue
        } finally {
            loading.stop()
        }

        if (response.statusCode() !in 200..299) {
            println(formatHttpError(response.statusCode(), response.body(), model))
            continue
        }

        val completion = try {
            json.decodeFromString<OllamaChatResponse>(response.body())
        } catch (exception: SerializationException) {
            println(
                "\u041d\u0435 \u0443\u0434\u0430\u043b\u043e\u0441\u044c \u0440\u0430\u0437\u043e\u0431\u0440\u0430\u0442\u044c \u043e\u0442\u0432\u0435\u0442 Ollama. " +
                    "\u041f\u0440\u043e\u0432\u0435\u0440\u044c\u0442\u0435 \u043b\u043e\u0433\u0438 \u0441\u0435\u0440\u0432\u0435\u0440\u0430. " +
                    "\u0418\u0441\u0445\u043e\u0434\u043d\u0430\u044f \u043e\u0448\u0438\u0431\u043a\u0430: ${exception.message}"
            )
            continue
        }
        if (!completion.error.isNullOrBlank()) {
            println("\u041e\u0448\u0438\u0431\u043a\u0430 Ollama: ${completion.error}")
            continue
        }
        val content = completion.message?.content?.takeIf { it.isNotBlank() }
        if (content == null) {
            println("\u041e\u0442\u0432\u0435\u0442 Ollama \u043d\u0435 \u0441\u043e\u0434\u0435\u0440\u0436\u0438\u0442 \u0442\u0435\u043a\u0441\u0442\u0430 \u0432 message.content.")
            continue
        }

        conversation += ChatMessage(role = USER_ROLE, content = prompt)
        conversation += ChatMessage(role = ASSISTANT_ROLE, content = content)
        writeOutputFile(conversation)
        println("\u0410\u0441\u0441\u0438\u0441\u0442\u0435\u043d\u0442: $content")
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

private fun resolveAppMode(args: Array<String>, config: Properties): String {
    val cliMode = args
        .firstOrNull { argument -> argument.startsWith("--mode=") }
        ?.substringAfter('=')
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    val envMode = System.getenv("APP_MODE")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    val configMode = config.getOptional("APP_MODE")

    return listOfNotNull(cliMode, envMode, configMode)
        .firstOrNull()
        ?.lowercase()
        ?: DEFAULT_APP_MODE
}

private fun loadConfig(): Properties {
    val configPath = Path.of(CONFIG_FILE)
    if (!Files.exists(configPath)) {
        return Properties()
    }

    return Properties().apply {
        Files.newInputStream(configPath).use(::load)
    }
}

private fun Properties.getOptional(key: String): String? =
    getProperty(key)?.takeIf { it.isNotBlank() }

private fun formatConnectionError(apiUrl: String, exception: Exception): String {
    val cause = exception.cause
    val connectionUnavailable = exception is ConnectException || cause is ConnectException

    val baseMessage = if (connectionUnavailable) {
        "\u041d\u0435\u0442 \u043f\u043e\u0434\u043a\u043b\u044e\u0447\u0435\u043d\u0438\u044f \u043a Ollama. " +
            "\u041f\u043e\u0445\u043e\u0436\u0435, \u0441\u0435\u0440\u0432\u0435\u0440 \u043d\u0435 \u0437\u0430\u043f\u0443\u0449\u0435\u043d \u0438\u043b\u0438 \u043d\u0435 \u0441\u043b\u0443\u0448\u0430\u0435\u0442 $apiUrl."
    } else {
        "\u041d\u0435 \u0443\u0434\u0430\u043b\u043e\u0441\u044c \u043e\u0431\u0440\u0430\u0442\u0438\u0442\u044c\u0441\u044f \u043a Ollama \u043f\u043e \u0430\u0434\u0440\u0435\u0441\u0443 $apiUrl."
    }

    return "$baseMessage \u041f\u0440\u043e\u0432\u0435\u0440\u044c\u0442\u0435, \u0447\u0442\u043e `ollama serve` \u0437\u0430\u043f\u0443\u0449\u0435\u043d. " +
        "\u0414\u0435\u0442\u0430\u043b\u0438: ${exception.message ?: cause?.message ?: "\u043d\u0435\u0442 \u043e\u043f\u0438\u0441\u0430\u043d\u0438\u044f"}"
}

private fun formatHttpError(statusCode: Int, responseBody: String, model: String): String {
    val normalizedBody = responseBody.lowercase()
    return when {
        statusCode == 404 && normalizedBody.contains("model") && normalizedBody.contains("not found") ->
            "\u041c\u043e\u0434\u0435\u043b\u044c `$model` \u043d\u0435 \u043d\u0430\u0439\u0434\u0435\u043d\u0430 \u0432 Ollama. " +
                "\u0421\u043d\u0430\u0447\u0430\u043b\u0430 \u0437\u0430\u0433\u0440\u0443\u0437\u0438\u0442\u0435 \u0435\u0451 \u043a\u043e\u043c\u0430\u043d\u0434\u043e\u0439 `ollama pull $model`."
        statusCode == 404 ->
            "\u041e\u0448\u0438\u0431\u043a\u0430 404 \u043e\u0442 Ollama. \u041f\u0440\u043e\u0432\u0435\u0440\u044c\u0442\u0435, \u0447\u0442\u043e \u0430\u0434\u0440\u0435\u0441 API \u0443\u043a\u0430\u0437\u0430\u043d \u0432\u0435\u0440\u043d\u043e."
        statusCode >= 500 ->
            "\u041e\u0448\u0438\u0431\u043a\u0430 Ollama \u043d\u0430 \u0441\u0442\u043e\u0440\u043e\u043d\u0435 \u0441\u0435\u0440\u0432\u0435\u0440\u0430 ($statusCode). " +
                "\u041c\u043e\u0436\u043d\u043e \u043f\u043e\u043f\u0440\u043e\u0431\u043e\u0432\u0430\u0442\u044c \u043f\u0435\u0440\u0435\u0437\u0430\u043f\u0443\u0441\u0442\u0438\u0442\u044c `ollama serve`."
        else ->
            "\u041e\u0448\u0438\u0431\u043a\u0430 \u0437\u0430\u043f\u0440\u043e\u0441\u0430 \u043a Ollama API. " +
                "\u0421\u0442\u0430\u0442\u0443\u0441 $statusCode. \u0422\u0435\u043b\u043e \u043e\u0442\u0432\u0435\u0442\u0430: $responseBody"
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
    USER_ROLE -> "\u041f\u043e\u043b\u044c\u0437\u043e\u0432\u0430\u0442\u0435\u043b\u044c"
    ASSISTANT_ROLE -> "\u0410\u0441\u0441\u0438\u0441\u0442\u0435\u043d\u0442"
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
                print("\r\u0410\u0441\u0441\u0438\u0441\u0442\u0435\u043d\u0442 \u0434\u0443\u043c\u0430\u0435\u0442$dots$padding")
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
