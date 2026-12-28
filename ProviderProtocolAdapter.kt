package com.maya.ai.assistant

import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

internal interface ProviderProtocolAdapter {
    val provider: ProviderId

    fun endpoint(configuration: ProviderConfiguration): String
    fun applyAuthentication(connection: HttpsURLConnection, apiKey: String)
    fun requestBody(configuration: ProviderConfiguration, conversation: List<ConversationMessage>): ByteArray
    fun responseText(responseBody: String): String
}

internal object ProviderProtocolAdapters {
    private val adapters = listOf(
        GeminiProtocolAdapter,
        OpenAiChatCompletionsAdapter(ProviderId.OPENAI),
        OpenAiChatCompletionsAdapter(ProviderId.DEEPSEEK),
        OpenAiChatCompletionsAdapter(ProviderId.GROQ),
    ).associateBy(ProviderProtocolAdapter::provider)

    fun forProvider(provider: ProviderId): ProviderProtocolAdapter? = adapters[provider]
}

private object GeminiProtocolAdapter : ProviderProtocolAdapter {
    override val provider = ProviderId.GEMINI

    override fun endpoint(configuration: ProviderConfiguration): String =
        configuration.customEndpoint
            .ifBlank { provider.defaultEndpoint }
            .replace(MODEL_PLACEHOLDER, configuration.model)

    override fun applyAuthentication(connection: HttpsURLConnection, apiKey: String) {
        connection.setRequestProperty("x-goog-api-key", apiKey)
    }

    override fun requestBody(
        configuration: ProviderConfiguration,
        conversation: List<ConversationMessage>,
    ): ByteArray {
        val contents = JSONArray()
        conversation.takeLast(MAX_TURNS).forEach { turn ->
            val parts = JSONArray().put(JSONObject().put("text", turn.content))
            contents.put(
                JSONObject()
                    .put("role", if (turn.role == ConversationRole.USER) "user" else "model")
                    .put("parts", parts),
            )
        }
        return JSONObject().put("contents", contents).toString().toByteArray(Charsets.UTF_8)
    }

    override fun responseText(responseBody: String): String {
        val parts = JSONObject(responseBody)
            .getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
        return buildString {
            for (index in 0 until parts.length()) {
                val part = parts.getJSONObject(index)
                if (part.has("text")) append(part.getString("text"))
            }
        }
    }

    private companion object {
        const val MODEL_PLACEHOLDER = "{model}"
        const val MAX_TURNS = 40
    }
}

private class OpenAiChatCompletionsAdapter(
    override val provider: ProviderId,
) : ProviderProtocolAdapter {
    override fun endpoint(configuration: ProviderConfiguration): String =
        configuration.customEndpoint.ifBlank { provider.defaultEndpoint }

    override fun applyAuthentication(connection: HttpsURLConnection, apiKey: String) {
        connection.setRequestProperty("Authorization", "Bearer $apiKey")
    }

    override fun requestBody(
        configuration: ProviderConfiguration,
        conversation: List<ConversationMessage>,
    ): ByteArray {
        val messages = JSONArray()
        conversation.takeLast(MAX_TURNS).forEach { turn ->
            messages.put(
                JSONObject()
                    .put("role", if (turn.role == ConversationRole.USER) "user" else "assistant")
                    .put("content", turn.content),
            )
        }
        return JSONObject()
            .put("model", configuration.model)
            .put("messages", messages)
            .put("stream", false)
            .toString()
            .toByteArray(Charsets.UTF_8)
    }

    override fun responseText(responseBody: String): String =
        JSONObject(responseBody)
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")

    private companion object {
        const val MAX_TURNS = 40
    }
}
