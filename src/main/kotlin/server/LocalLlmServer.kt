package server

import client.OllamaHealthResult
import config.AppConfig
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import kotlinx.serialization.Serializable
import service.ChatService

internal class LocalLlmServer(
    private val config: AppConfig,
    private val chatService: ChatService,
    private val json: Json
) {
    fun start(wait: Boolean = true): ApplicationEngine =
        embeddedServer(
            factory = Netty,
            host = config.serverHost,
            port = config.serverPort
        ) {
            configureSerialization(json)
            configureRoutes(config, chatService)
        }.start(wait = wait)
}

private fun Application.configureSerialization(json: Json) {
    install(ContentNegotiation) {
        json(json)
    }
}

private fun Application.configureRoutes(config: AppConfig, chatService: ChatService) {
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
