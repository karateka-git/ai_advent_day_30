package server

import client.OllamaHealthResult
import config.AppConfig
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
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
            configureRoutes(config, chatService, rateLimiter, requestSemaphore)
        }.start(wait = wait)
}

private fun Application.configureSerialization(json: Json) {
    install(ContentNegotiation) {
        json(json)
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
                    call.respond(
                        HealthResponse(
                            status = "доступен",
                            backend = "доступен",
                            backendUrl = health.url
                        )
                    )
                }

                is OllamaHealthResult.Unreachable -> {
                    call.respond(
                        HttpStatusCode.ServiceUnavailable,
                        HealthResponse(
                            status = "ограниченно доступен",
                            backend = "недоступен",
                            backendUrl = config.ollamaApiUrl
                        )
                    )
                }
            }
        }

        get("/api/limits") {
            call.respond(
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
                call.respond(
                    HttpStatusCode.TooManyRequests,
                    ErrorResponse("Превышен лимит запросов. Попробуйте позже.")
                )
                return@post
            }

            val request = try {
                call.receive<ChatRequest>()
            } catch (_: BadRequestException) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("Не удалось разобрать JSON запроса.")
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
                call.respond(statusCode, ErrorResponse(validationError.message))
                return@post
            }

            if (!requestSemaphore.tryAcquire()) {
                call.respond(
                    HttpStatusCode.ServiceUnavailable,
                    ErrorResponse("Сервис временно занят. Попробуйте повторить запрос позже.")
                )
                return@post
            }

            try {
                val prompt = request.messages.last().content
                val conversation = request.messages.dropLast(1)
                val model = request.model ?: config.model

                when (
                    val result = chatService.completeChat(
                        apiUrl = config.ollamaApiUrl,
                        model = model,
                        conversation = conversation,
                        prompt = prompt
                    )
                ) {
                    is ChatServiceResult.Success -> {
                        call.respond(
                            ChatResponse(
                                message = ChatMessage(
                                    role = "assistant",
                                    content = result.assistantMessage
                                )
                            )
                        )
                    }

                    is ChatServiceResult.TimeoutError -> {
                        call.respond(
                            HttpStatusCode.GatewayTimeout,
                            ErrorResponse("Ollama не успел ответить за отведённое время.")
                        )
                    }

                    is ChatServiceResult.TransportError -> {
                        call.respond(
                            HttpStatusCode.ServiceUnavailable,
                            ErrorResponse("Не удалось подключиться к Ollama.")
                        )
                    }

                    is ChatServiceResult.HttpError -> {
                        call.respond(
                            HttpStatusCode.BadGateway,
                            ErrorResponse(
                                "Ollama вернул ошибку ${result.statusCode}: ${result.responseBody}"
                            )
                        )
                    }

                    is ChatServiceResult.InvalidResponse -> {
                        call.respond(
                            HttpStatusCode.BadGateway,
                            ErrorResponse("Не удалось разобрать ответ Ollama.")
                        )
                    }

                    is ChatServiceResult.ModelError -> {
                        call.respond(
                            HttpStatusCode.BadGateway,
                            ErrorResponse("Ollama сообщил об ошибке: ${result.message}")
                        )
                    }

                    ChatServiceResult.EmptyMessage -> {
                        call.respond(
                            HttpStatusCode.BadGateway,
                            ErrorResponse("Ollama не вернул текст ответа.")
                        )
                    }
                }
            } finally {
                requestSemaphore.release()
            }
        }
    }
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
