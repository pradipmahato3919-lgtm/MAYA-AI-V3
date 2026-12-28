package com.maya.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class ChatMessage(val role: String, val text: String)

internal data class ProviderConfig(
    val provider: String,
    val model: String,
    val apiKey: String,
    val endpoint: String
)

internal class MayaPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("maya_private", Context.MODE_PRIVATE)

    var provider: String
        get() = prefs.getString("provider", "Gemini") ?: "Gemini"
        set(value) { prefs.edit().putString("provider", value).apply() }
    var offline: Boolean
        get() = prefs.getBoolean("offline", true)
        set(value) { prefs.edit().putBoolean("offline", value).apply() }
    var remember: Boolean
        get() = prefs.getBoolean("remember", false)
        set(value) { prefs.edit().putBoolean("remember", value).apply() }
    var voiceEnabled: Boolean
        get() = prefs.getBoolean("voice", false)
        set(value) { prefs.edit().putBoolean("voice", value).apply() }

    fun model(provider: String) =
        prefs.getString("model_$provider", ProviderDefaults.defaultModel(provider))
            ?: ProviderDefaults.defaultModel(provider)

    fun endpoint(provider: String) = prefs.getString("endpoint_$provider", "") ?: ""

    fun apiKey(provider: String): String {
        val encrypted = prefs.getString("key_$provider", null) ?: return ""
        return SecureStore.decrypt(encrypted)
    }

    fun saveProvider(provider: String, model: String, apiKey: String, endpoint: String) {
        require(model.isNotBlank()) { "Model name cannot be empty." }
        val edit = prefs.edit()
            .putString("model_$provider", model)
            .putString("endpoint_$provider", endpoint)
        if (apiKey.isNotBlank()) edit.putString("key_$provider", SecureStore.encrypt(apiKey))
        else edit.remove("key_$provider")
        edit.apply()
    }

    fun config(provider: String = this.provider, allowOffline: Boolean = false): ProviderConfig? {
        if (offline && !allowOffline) return null
        val key = apiKey(provider)
        require(key.isNotBlank()) { "Add an API key for $provider in Settings, or use offline mode." }
        val customEndpoint = endpoint(provider)
        val endpoint = customEndpoint
        if (endpoint.isNotBlank()) ProviderDefaults.validateEndpoint(endpoint)
        return ProviderConfig(provider, model(provider), key, endpoint)
    }

    fun history(): List<ChatMessage> {
        if (!remember) return emptyList()
        val saved = prefs.getString("history", null) ?: return emptyList()
        return try {
            val array = JSONArray(SecureStore.decrypt(saved))
            (0 until array.length()).map { index ->
                val row = array.getJSONObject(index)
                ChatMessage(row.getString("role"), row.getString("text"))
            }.takeLast(100)
        } catch (exception: Exception) {
            throw IllegalStateException("Saved conversation could not be decrypted.", exception)
        }
    }

    fun append(message: ChatMessage) {
        if (!remember) return
        val values = (history() + message).takeLast(100)
        val array = JSONArray()
        values.forEach { array.put(JSONObject().put("role", it.role).put("text", it.text)) }
        prefs.edit().putString("history", SecureStore.encrypt(array.toString())).apply()
    }

    fun clearHistory() {
        prefs.edit().remove("history").apply()
    }

    fun replaceHistory(messages: List<ChatMessage>) {
        val array = JSONArray()
        messages.takeLast(100).forEach {
            array.put(JSONObject().put("role", it.role).put("text", it.text))
        }
        prefs.edit().putString("history", SecureStore.encrypt(array.toString())).apply()
    }
}
