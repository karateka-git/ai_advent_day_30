package service

import client.OllamaClient
import client.OllamaClientResult
import client.OllamaHealthResult
import models.ChatMessage

internal class ChatService(
    private val ollamaClient: OllamaClient
) {
    fun checkHealth(apiUrl: String): OllamaHealthResult = ollamaClient.checkHealth(apiUrl)

    fun completeChat(
        apiUrl: String,
        model: String,
        conversation: List<ChatMessage>,
        prompt: String
    ): ChatServiceResult {
        val pendingConversation = conversation + ChatMessage(role = USER_ROLE, content = prompt)
        return when (val result = ollamaClient.chat(apiUrl, model, pendingConversation)) {
            is OllamaClientResult.Success -> {
                ChatServiceResult.Success(
                    updatedConversation = pendingConversation + ChatMessage(
                        role = ASSISTANT_ROLE,
                        content = result.content
                    ),
                    assistantMessage = result.content
                )
            }

            is OllamaClientResult.TimeoutError -> ChatServiceResult.TimeoutError(result.exception)
            is OllamaClientResult.TransportError -> ChatServiceResult.TransportError(result.exception)
            is OllamaClientResult.HttpError -> ChatServiceResult.HttpError(
                result.statusCode,
                result.responseBody
            )

            is OllamaClientResult.InvalidResponse -> {
                ChatServiceResult.InvalidResponse(result.exception)
            }

            is OllamaClientResult.ModelError -> ChatServiceResult.ModelError(result.message)
            OllamaClientResult.EmptyMessage -> ChatServiceResult.EmptyMessage
        }
    }

    private companion object {
        const val USER_ROLE = "user"
        const val ASSISTANT_ROLE = "assistant"
    }
}

internal sealed interface ChatServiceResult {
    data class Success(
        val updatedConversation: List<ChatMessage>,
        val assistantMessage: String
    ) : ChatServiceResult

    data class TimeoutError(val exception: Exception) : ChatServiceResult

    data class TransportError(val exception: Exception) : ChatServiceResult

    data class HttpError(val statusCode: Int, val responseBody: String) : ChatServiceResult

    data class InvalidResponse(val exception: Exception) : ChatServiceResult

    data class ModelError(val message: String) : ChatServiceResult

    data object EmptyMessage : ChatServiceResult
}
