package server

import kotlinx.serialization.Serializable
import models.ChatMessage

@Serializable
internal data class ChatRequest(
    val model: String? = null,
    val messages: List<ChatMessage> = emptyList()
)

@Serializable
internal data class ChatResponse(
    val message: ChatMessage
)

@Serializable
internal data class ErrorResponse(
    val error: String
)
