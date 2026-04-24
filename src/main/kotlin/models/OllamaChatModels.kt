package models

import kotlinx.serialization.Serializable

@Serializable
data class OllamaChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val stream: Boolean = false,
    val think: Boolean = false
)

@Serializable
data class OllamaChatResponse(
    val message: ChatMessage? = null,
    val error: String? = null
)

@Serializable
data class ChatMessage(
    val role: String,
    val content: String
)
