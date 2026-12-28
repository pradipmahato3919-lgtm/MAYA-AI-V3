
package com.maya.ai

object NetworkConfig {

    const val APP_NAME = "MAYA AI 3"

    const val APP_VERSION = "3.0"

    const val DEFAULT_PROVIDER = "Gemini"

    const val CONNECT_TIMEOUT = 30L

    const val READ_TIMEOUT = 60L

    const val PROVIDERS = listOf(
        "Gemini",
        "OpenAI",
        "DeepSeek",
        "Groq"
    )

    fun isInternetAvailable(): Boolean {
        return true
    }
}
