package config

import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

internal data class AppConfig(
    val appMode: String,
    val model: String,
    val ollamaApiUrl: String,
    val serverHost: String,
    val serverPort: Int
) {
    companion object {
        private const val CONFIG_FILE = "config/app.properties"
        private const val DEFAULT_APP_MODE = "cli"
        private const val DEFAULT_MODEL = "qwen3.5:4b"
        private const val DEFAULT_OLLAMA_API_URL = "http://localhost:11434/api/chat"
        private const val DEFAULT_SERVER_HOST = "0.0.0.0"
        private const val DEFAULT_SERVER_PORT = 8080

        fun load(args: Array<String>): AppConfig {
            val properties = loadProperties()
            val appMode = resolveAppMode(args, properties)

            return AppConfig(
                appMode = appMode,
                model = properties.getOptional("MODEL") ?: DEFAULT_MODEL,
                ollamaApiUrl = properties.getOptional("OLLAMA_API_URL") ?: DEFAULT_OLLAMA_API_URL,
                serverHost = properties.getOptional("SERVER_HOST") ?: DEFAULT_SERVER_HOST,
                serverPort = properties.getOptional("SERVER_PORT")?.toIntOrNull() ?: DEFAULT_SERVER_PORT
            )
        }

        private fun resolveAppMode(args: Array<String>, properties: Properties): String {
            val cliMode = args
                .firstOrNull { argument -> argument.startsWith("--mode=") }
                ?.substringAfter('=')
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

            return Properties().apply {
                Files.newInputStream(configPath).use(::load)
            }
        }

        private fun Properties.getOptional(key: String): String? =
            getProperty(key)?.takeIf { it.isNotBlank() }
    }
}
