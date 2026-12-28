package com.maya.ai

import java.net.URI

internal object ProviderDefaults {
    val providers = listOf("Gemini", "OpenAI", "DeepSeek", "Groq")

    fun defaultModel(provider: String) = when (provider) {
        "OpenAI" -> "gpt-4o-mini"
        "DeepSeek" -> "deepseek-chat"
        "Groq" -> "llama-3.3-70b-versatile"
        else -> "gemini-2.0-flash"
    }

    fun defaultEndpoint(provider: String) = when (provider) {
        "OpenAI" -> "https://api.openai.com/v1/chat/completions"
        "DeepSeek" -> "https://api.deepseek.com/chat/completions"
        "Groq" -> "https://api.groq.com/openai/v1/chat/completions"
        else -> ""
    }

    fun validateEndpoint(value: String) {
        val uri = runCatching { URI(value) }.getOrNull()
        require(
            uri != null && uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                uri.userInfo == null && uri.query == null && uri.fragment == null
        ) { "Endpoint must be an HTTPS URL without credentials, query, or fragment." }
    }
}
