package server

import client.OllamaHealthResult
import config.AppConfig
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.Semaphore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import models.ChatMessage
import service.ChatService
import service.ChatServiceResult

internal class LocalLlmServer(
    private val config: AppConfig,
    private val chatService: ChatService,
    private val json: Json
) {
    private val rateLimiter = RateLimiter(config.rateLimitPerMinute)
    private val requestSemaphore = Semaphore(config.maxConcurrentRequests)

    fun start(wait: Boolean = true): ApplicationEngine =
        embeddedServer(
            factory = Netty,
            host = config.serverHost,
            port = config.serverPort
        ) {
            configureSerialization(json)
            configureRequestLogging()
            configureRoutes(config, chatService, rateLimiter, requestSemaphore)
        }.start(wait = wait)
}

private fun Application.configureSerialization(json: Json) {
    install(ContentNegotiation) {
        json(json)
    }
}

private fun Application.configureRequestLogging() {
    intercept(ApplicationCallPipeline.Monitoring) {
        val requestId = RequestLogPrinter.nextRequestId()
        val startedAt = System.nanoTime()
        val method = call.request.httpMethod.value
        val path = call.request.path()
        val clientId = call.request.headers["X-Forwarded-For"]
            ?.substringBefore(',')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: call.request.local.remoteHost

        RequestLogPrinter.print(
            "[$requestId] ${RequestLogPrinter.timestamp()} -> $method $path от $clientId"
        )

        try {
            proceed()
        } finally {
            val durationMs = (System.nanoTime() - startedAt) / 1_000_000
            val statusCode = call.response.status()?.value ?: 200
            RequestLogPrinter.print(
                "[$requestId] ${RequestLogPrinter.timestamp()} <- $statusCode $method $path за ${durationMs} мс"
            )
        }
    }
}

private fun Application.configureRoutes(
    config: AppConfig,
    chatService: ChatService,
    rateLimiter: RateLimiter,
    requestSemaphore: Semaphore
) {
    routing {
        get("/api/health") {
            when (val health = chatService.checkHealth(config.ollamaApiUrl)) {
                is OllamaHealthResult.Reachable -> {
                    call.respondJson(
                        HealthResponse(
                            status = "доступен",
                            backend = "доступен",
                            backendUrl = health.url
                        )
                    )
                }

                is OllamaHealthResult.Unreachable -> {
                    call.respondJson(
                        HealthResponse(
                            status = "ограниченно доступен",
                            backend = "недоступен",
                            backendUrl = config.ollamaApiUrl
                        ),
                        HttpStatusCode.ServiceUnavailable
                    )
                }
            }
        }

        get("/api/limits") {
            call.respondJson(
                LimitsResponse(
                    rateLimitPerMinute = config.rateLimitPerMinute,
                    maxContextChars = config.maxContextChars,
                    maxConcurrentRequests = config.maxConcurrentRequests,
                    requestTimeoutSeconds = config.requestTimeoutSeconds
                )
            )
        }

        post("/api/chat") {
            val clientId = call.request.headers["X-Forwarded-For"]
                ?.substringBefore(',')
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: call.request.local.remoteHost

            if (!rateLimiter.tryAcquire(clientId)) {
                call.respondJson(
                    ErrorResponse("Превышен лимит запросов. Попробуйте позже."),
                    HttpStatusCode.TooManyRequests
                )
                return@post
            }

            val request = try {
                call.receive<ChatRequest>()
            } catch (_: BadRequestException) {
                call.respondJson(
                    ErrorResponse("Не удалось разобрать JSON запроса."),
                    HttpStatusCode.BadRequest
                )
                return@post
            }

            val validationError = validateChatRequest(request, config)
            if (validationError != null) {
                val statusCode = if (validationError.isContextLimitError) {
                    HttpStatusCode.PayloadTooLarge
                } else {
                    HttpStatusCode.BadRequest
                }
                call.respondJson(ErrorResponse(validationError.message), statusCode)
                return@post
            }

            if (!requestSemaphore.tryAcquire()) {
                call.respondJson(
                    ErrorResponse("Сервис временно занят. Попробуйте повторить запрос позже."),
                    HttpStatusCode.ServiceUnavailable
                )
                return@post
            }

            try {
                val prompt = request.messages.last().content
                val conversation = request.messages.dropLast(1)
                val model = request.model ?: config.model
                val requestId = RequestLogPrinter.nextRequestId()

                RequestLogPrinter.printBlock(
                    buildList {
                        add("[$requestId] ${RequestLogPrinter.timestamp()} -> Новый chat-запрос")
                        add("[$requestId] Клиент: $clientId")
                        add("[$requestId] Модель: $model")
                        add("[$requestId] Сообщение: ${prompt.toLogSnippet()}")
                    }
                )

                when (
                    val result = chatService.completeChat(
                        apiUrl = config.ollamaApiUrl,
                        model = model,
                        conversation = conversation,
                        prompt = prompt
                    )
                ) {
                    is ChatServiceResult.Success -> {
                        RequestLogPrinter.printBlock(
                            listOf(
                                "[$requestId] Ответ: ${result.assistantMessage.toLogSnippet()}",
                                "[$requestId] Статус: 200 OK"
                            )
                        )
                        call.respondJson(
                            ChatResponse(
                                message = ChatMessage(
                                    role = "assistant",
                                    content = result.assistantMessage
                                )
                            )
                        )
                    }

                    is ChatServiceResult.TimeoutError -> {
                        RequestLogPrinter.printBlock(
                            listOf(
                                "[$requestId] Ошибка: Ollama не успел ответить за отведённое время.",
                                "[$requestId] Статус: 504 Gateway Timeout"
                            )
                        )
                        call.respondJson(
                            ErrorResponse("Ollama не успел ответить за отведённое время."),
                            HttpStatusCode.GatewayTimeout
                        )
                    }

                    is ChatServiceResult.TransportError -> {
                        RequestLogPrinter.printBlock(
                            listOf(
                                "[$requestId] Ошибка: не удалось подключиться к Ollama.",
                                "[$requestId] Статус: 503 Service Unavailable"
                            )
                        )
                        call.respondJson(
                            ErrorResponse("Не удалось подключиться к Ollama."),
                            HttpStatusCode.ServiceUnavailable
                        )
                    }

                    is ChatServiceResult.HttpError -> {
                        RequestLogPrinter.printBlock(
                            listOf(
                                "[$requestId] Ошибка Ollama: ${result.statusCode}",
                                "[$requestId] Детали: ${result.responseBody.toLogSnippet()}",
                                "[$requestId] Статус: 502 Bad Gateway"
                            )
                        )
                        call.respondJson(
                            ErrorResponse(
                                "Ollama вернул ошибку ${result.statusCode}: ${result.responseBody}"
                            ),
                            HttpStatusCode.BadGateway
                        )
                    }

                    is ChatServiceResult.InvalidResponse -> {
                        RequestLogPrinter.printBlock(
                            listOf(
                                "[$requestId] Ошибка: не удалось разобрать ответ Ollama.",
                                "[$requestId] Статус: 502 Bad Gateway"
                            )
                        )
                        call.respondJson(
                            ErrorResponse("Не удалось разобрать ответ Ollama."),
                            HttpStatusCode.BadGateway
                        )
                    }

                    is ChatServiceResult.ModelError -> {
                        RequestLogPrinter.printBlock(
                            listOf(
                                "[$requestId] Ошибка модели: ${result.message.toLogSnippet()}",
                                "[$requestId] Статус: 502 Bad Gateway"
                            )
                        )
                        call.respondJson(
                            ErrorResponse("Ollama сообщил об ошибке: ${result.message}"),
                            HttpStatusCode.BadGateway
                        )
                    }

                    ChatServiceResult.EmptyMessage -> {
                        RequestLogPrinter.printBlock(
                            listOf(
                                "[$requestId] Ошибка: Ollama не вернул текст ответа.",
                                "[$requestId] Статус: 502 Bad Gateway"
                            )
                        )
                        call.respondJson(
                            ErrorResponse("Ollama не вернул текст ответа."),
                            HttpStatusCode.BadGateway
                        )
                    }
                }
            } finally {
                requestSemaphore.release()
            }
        }
    }
}

private suspend inline fun <reified T> io.ktor.server.application.ApplicationCall.respondJson(
    payload: T,
    statusCode: HttpStatusCode = HttpStatusCode.OK
) {
    respondText(
        text = Json.encodeToString(payload),
        contentType = io.ktor.http.ContentType.Application.Json.withCharset(StandardCharsets.UTF_8),
        status = statusCode
    )
}

private fun validateChatRequest(request: ChatRequest, config: AppConfig): ValidationError? {
    if (request.messages.isEmpty()) {
        return ValidationError("Нужно передать хотя бы одно сообщение.")
    }

    val totalContextChars = request.messages.sumOf { message -> message.content.length }
    if (totalContextChars > config.maxContextChars) {
        return ValidationError(
            message = "Размер контекста превышает допустимый лимит.",
            isContextLimitError = true
        )
    }

    val lastMessage = request.messages.last()
    if (lastMessage.role != "user") {
        return ValidationError("Последнее сообщение должно быть от пользователя.")
    }

    if (lastMessage.content.isBlank()) {
        return ValidationError("Последнее сообщение пользователя не должно быть пустым.")
    }

    return null
}

private data class ValidationError(
    val message: String,
    val isContextLimitError: Boolean = false
)

private fun String.toLogSnippet(maxLength: Int = 120): String {
    val normalized = replace(Regex("\\s+"), " ").trim()
    return if (normalized.length <= maxLength) {
        normalized
    } else {
        normalized.take(maxLength - 1) + "…"
    }
}

@Serializable
internal data class HealthResponse(
    val status: String,
    val backend: String,
    val backendUrl: String
)

@Serializable
internal data class LimitsResponse(
    val rateLimitPerMinute: Int,
    val maxContextChars: Int,
    val maxConcurrentRequests: Int,
    val requestTimeoutSeconds: Long
)

private object RequestLogPrinter {
    private val lock = Any()
    private val sequence = AtomicLong(0)
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun nextRequestId(): Long = sequence.incrementAndGet()

    fun timestamp(): String = LocalDateTime.now().format(formatter)

    fun print(message: String) {
        synchronized(lock) {
            println(message)
        }
    }

    fun printBlock(lines: List<String>) {
        synchronized(lock) {
            lines.forEach(::println)
        }
    }
}
