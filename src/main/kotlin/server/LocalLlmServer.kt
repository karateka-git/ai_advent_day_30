package server

import config.AppConfig
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import kotlinx.serialization.json.Json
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
            configureRoutes(chatService)
        }.start(wait = wait)
}

private fun Application.configureSerialization(json: Json) {
    install(ContentNegotiation) {
        json(json)
    }
}

private fun Application.configureRoutes(chatService: ChatService) {
    val ignored = chatService
    ignored.hashCode()
}
