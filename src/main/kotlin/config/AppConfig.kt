package config

import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

internal data class AppConfig(
    val appMode: String,
    val model: String,
    val ollamaApiUrl: String,
    val serverHost: String,
    val serverPort: Int,
    val rateLimitPerMinute: Int,
    val maxContextChars: Int,
    val maxConcurrentRequests: Int,
    val requestTimeoutSeconds: Long
) {
    companion object {
        private const val CONFIG_FILE = "config/app.properties"
        private const val DEFAULT_APP_MODE = "cli"
        private const val DEFAULT_MODEL = "qwen3.5:4b"
        private const val DEFAULT_OLLAMA_API_URL = "http://localhost:11434/api/chat"
        private const val DEFAULT_SERVER_HOST = "0.0.0.0"
        private const val DEFAULT_SERVER_PORT = 8080
        private const val DEFAULT_RATE_LIMIT_PER_MINUTE = 20
        private const val DEFAULT_MAX_CONTEXT_CHARS = 12000
        private const val DEFAULT_MAX_CONCURRENT_REQUESTS = 4
        private const val DEFAULT_REQUEST_TIMEOUT_SECONDS = 120L

        fun load(args: Array<String>): AppConfig {
            val properties = loadProperties()
            val cliArguments = parseCliArguments(args)
            val appMode = resolveAppMode(cliArguments, properties)

            return AppConfig(
                appMode = appMode,
                model = cliArguments["model"]
                    ?: properties.getOptional("MODEL")
                    ?: DEFAULT_MODEL,
                ollamaApiUrl = cliArguments["ollama-api-url"]
                    ?: properties.getOptional("OLLAMA_API_URL")
                    ?: DEFAULT_OLLAMA_API_URL,
                serverHost = cliArguments["server-host"]
                    ?: properties.getOptional("SERVER_HOST")
                    ?: DEFAULT_SERVER_HOST,
                serverPort = cliArguments["server-port"]?.toIntOrNull()
                    ?: properties.getOptional("SERVER_PORT")?.toIntOrNull()
                    ?: DEFAULT_SERVER_PORT,
                rateLimitPerMinute = cliArguments["rate-limit-per-minute"]?.toIntOrNull()
                    ?: properties.getOptional("RATE_LIMIT_PER_MINUTE")?.toIntOrNull()
                    ?: DEFAULT_RATE_LIMIT_PER_MINUTE,
                maxContextChars = cliArguments["max-context-chars"]?.toIntOrNull()
                    ?: properties.getOptional("MAX_CONTEXT_CHARS")?.toIntOrNull()
                    ?: DEFAULT_MAX_CONTEXT_CHARS,
                maxConcurrentRequests = cliArguments["max-concurrent-requests"]?.toIntOrNull()
                    ?: properties.getOptional("MAX_CONCURRENT_REQUESTS")?.toIntOrNull()
                    ?: DEFAULT_MAX_CONCURRENT_REQUESTS,
                requestTimeoutSeconds = cliArguments["request-timeout-seconds"]?.toLongOrNull()
                    ?: properties.getOptional("REQUEST_TIMEOUT_SECONDS")?.toLongOrNull()
                    ?: DEFAULT_REQUEST_TIMEOUT_SECONDS
            )
        }

        private fun resolveAppMode(
            cliArguments: Map<String, String>,
            properties: Properties
        ): String {
            val cliMode = cliArguments["mode"]
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            val envMode = System.getenv("APP_MODE")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            val configMode = properties.getOptional("APP_MODE")

            return listOfNotNull(cliMode, envMode, configMode)
                .firstOrNull()
                ?.lowercase()
                ?: DEFAULT_APP_MODE
        }

        private fun loadProperties(): Properties {
            val configPath = Path.of(CONFIG_FILE)
            if (!Files.exists(configPath)) {
                return Properties()
            }

            val content = Files.readString(configPath, StandardCharsets.UTF_8)
                .removePrefix("\uFEFF")

            return Properties().apply {
                StringReader(content).use(::load)
            }
        }

        private fun parseCliArguments(args: Array<String>): Map<String, String> =
            args.mapNotNull { argument ->
                if (!argument.startsWith("--") || !argument.contains('=')) {
                    return@mapNotNull null
                }

                val key = argument.substringAfter("--").substringBefore('=').trim()
                val value = argument.substringAfter('=').trim().trim('"')

                if (key.isEmpty() || value.isEmpty()) {
                    null
                } else {
                    key.lowercase() to value
                }
            }.toMap()

        private fun Properties.getOptional(key: String): String? =
            getProperty(key)?.takeIf { it.isNotBlank() }
    }
}
