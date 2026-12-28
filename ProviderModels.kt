package com.maya.ai.assistant

enum class ProviderId(
    val displayName: String,
    val defaultModel: String,
    val defaultEndpoint: String,
) {
    OFFLINE("Offline", "", ""),
    GEMINI(
        "Gemini",
        "gemini-2.5-flash",
        "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
    ),
    OPENAI("OpenAI ChatGPT", "gpt-4o-mini", "https://api.openai.com/v1/chat/completions"),
    DEEPSEEK("DeepSeek", "deepseek-chat", "https://api.deepseek.com/chat/completions"),
    GROQ("Groq", "llama-3.3-70b-versatile", "https://api.groq.com/openai/v1/chat/completions"),
}

data class ProviderConfiguration(
    val provider: ProviderId,
    val model: String,
    val customEndpoint: String,
    val hasApiKey: Boolean,
)

sealed interface ProviderConfigSaveResult {
    data object Saved : ProviderConfigSaveResult
    data class Failed(val message: String) : ProviderConfigSaveResult
}

sealed interface ProviderResult {
    data class Success(val provider: ProviderId, val text: String) : ProviderResult
    data class Failure(val message: String) : ProviderResult
}
