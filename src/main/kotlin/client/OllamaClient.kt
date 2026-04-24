package client

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.charset.StandardCharsets
import java.time.Duration
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import models.ChatMessage
import models.OllamaChatRequest
import models.OllamaChatResponse

internal class OllamaClient(
    private val httpClient: HttpClient,
    private val json: Json,
    private val requestTimeout: Duration = Duration.ofMinutes(2)
) {
    fun checkHealth(apiUrl: String): OllamaHealthResult {
        val healthUrl = buildHealthUrl(apiUrl)
        val request = HttpRequest.newBuilder()
            .uri(URI.create(healthUrl))
            .timeout(requestTimeout)
            .GET()
            .build()

        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.discarding())
        } catch (exception: Exception) {
            return OllamaHealthResult.Unreachable(exception)
        }

        return if (response.statusCode() < 500) {
            OllamaHealthResult.Reachable(healthUrl, response.statusCode())
        } else {
            OllamaHealthResult.Unreachable(
                IllegalStateException("Неожиданный статус backend: ${response.statusCode()}")
            )
        }
    }

    fun chat(apiUrl: String, model: String, messages: List<ChatMessage>): OllamaClientResult {
        val requestBody = json.encodeToString(
            OllamaChatRequest(
                model = model,
                messages = messages
            )
        )

        val request = HttpRequest.newBuilder()
            .uri(URI.create(apiUrl))
            .header("Content-Type", "application/json; charset=UTF-8")
            .timeout(requestTimeout)
            .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
            .build()

        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (exception: HttpTimeoutException) {
            return OllamaClientResult.TimeoutError(exception)
        } catch (exception: Exception) {
            return OllamaClientResult.TransportError(exception)
        }

        if (response.statusCode() !in 200..299) {
            return OllamaClientResult.HttpError(response.statusCode(), response.body())
        }

        val completion = try {
            json.decodeFromString<OllamaChatResponse>(response.body())
        } catch (exception: SerializationException) {
            return OllamaClientResult.InvalidResponse(exception)
        }

        if (!completion.error.isNullOrBlank()) {
            return OllamaClientResult.ModelError(completion.error)
        }

        val content = completion.message?.content?.takeIf { it.isNotBlank() }
            ?: return OllamaClientResult.EmptyMessage

        return OllamaClientResult.Success(content)
    }

    private fun buildHealthUrl(apiUrl: String): String =
        if (apiUrl.endsWith("/api/chat")) {
            apiUrl.removeSuffix("/api/chat") + "/api/version"
        } else {
            apiUrl
        }
}

internal sealed interface OllamaClientResult {
    data class Success(val content: String) : OllamaClientResult

    data class TimeoutError(val exception: HttpTimeoutException) : OllamaClientResult

    data class TransportError(val exception: Exception) : OllamaClientResult

    data class HttpError(val statusCode: Int, val responseBody: String) : OllamaClientResult

    data class InvalidResponse(val exception: SerializationException) : OllamaClientResult

    data class ModelError(val message: String) : OllamaClientResult

    data object EmptyMessage : OllamaClientResult
}

internal sealed interface OllamaHealthResult {
    data class Reachable(val url: String, val statusCode: Int) : OllamaHealthResult

    data class Unreachable(val exception: Exception) : OllamaHealthResult
}
