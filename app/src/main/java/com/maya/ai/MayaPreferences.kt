package com.maya.ai

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class ChatMessage(val role: String, val text: String)
internal data class MayaMemory(val id: String, val text: String, val updatedAt: Long)

internal data class ProviderConfig(
    val provider: String,
    val model: String,
    val apiKey: String,
    val endpoint: String
)

internal class MayaPreferences(
    private val prefs: SharedPreferences,
    private val encryptMemory: (String) -> String = SecureStore::encrypt,
    private val decryptMemory: (String) -> String = SecureStore::decrypt
) {
    constructor(context: Context) : this(
        context.getSharedPreferences("maya_private", Context.MODE_PRIVATE)
    )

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
    var speechLanguage: String
        get() = prefs.getString("speech_language", "auto") ?: "auto"
        set(value) {
            require(value in setOf("auto", "hi-IN", "en-IN", "hinglish"))
            prefs.edit().putString("speech_language", value).apply()
        }
    var personalMemoryEnabled: Boolean
        get() = featureEnabled(MayaFeature.PERSONAL_MEMORY, false)
        set(value) = setFeatureEnabled(MayaFeature.PERSONAL_MEMORY, value)

    fun featureEnabled(feature: String, defaultValue: Boolean = true) =
        prefs.getBoolean("feature_$feature", defaultValue)

    fun setFeatureEnabled(feature: String, enabled: Boolean) {
        prefs.edit().putBoolean("feature_$feature", enabled).apply()
    }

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

    fun memories(): List<MayaMemory> {
        val saved = prefs.getString("memories", null) ?: return emptyList()
        return try {
            val array = JSONArray(decryptMemory(saved))
            (0 until array.length()).map { index ->
                val row = array.getJSONObject(index)
                val text = row.getString("text")
                require(text.length <= MAX_MEMORY_LENGTH) {
                    "Saved personal memories contain an oversized entry."
                }
                MayaMemory(row.getString("id"), text, row.getLong("updatedAt"))
            }.takeLast(MAX_MEMORIES)
        } catch (exception: Exception) {
            throw IllegalStateException("Saved personal memories could not be read.", exception)
        }
    }

    fun saveMemory(text: String, id: String? = null): MayaMemory {
        require(text.length <= MAX_MEMORY_LENGTH) {
            "Memories must be $MAX_MEMORY_LENGTH characters or less."
        }
        val value = text.trim()
        require(value.isNotEmpty()) { "A memory cannot be empty." }
        val current = memories().toMutableList()
        val memory = MayaMemory(id ?: UUID.randomUUID().toString(), value, System.currentTimeMillis())
        val index = current.indexOfFirst { it.id == memory.id }
        if (index >= 0) current[index] = memory else current.add(memory)
        storeMemories(current.takeLast(MAX_MEMORIES))
        return memory
    }

    fun deleteMemory(id: String) {
        storeMemories(memories().filterNot { it.id == id })
    }

    fun replaceMemories(memories: List<MayaMemory>) {
        require(memories.all { it.text.isNotBlank() && it.text.length <= MAX_MEMORY_LENGTH }) {
            "Replacement contains an invalid memory."
        }
        this.memories()
        storeMemories(memories.takeLast(MAX_MEMORIES))
    }

    private fun storeMemories(memories: List<MayaMemory>) {
        val array = JSONArray()
        memories.forEach {
            array.put(JSONObject()
                .put("id", it.id)
                .put("text", it.text)
                .put("updatedAt", it.updatedAt))
        }
        prefs.edit().putString("memories", encryptMemory(array.toString())).apply()
    }

    companion object {
        const val MAX_MEMORIES = 100
        const val MAX_MEMORY_LENGTH = 1000
    }
}

internal object MayaFeature {
    const val VOICE = "voice"
    const val PERSONAL_MEMORY = "personal_memory"
    const val VISION = "vision"
    const val PHONE_ACTIONS = "phone_actions"
    const val CLOUD_BACKUP = "cloud_backup"
    const val UPDATES = "updates"
    const val AI_PROVIDERS = "ai_providers"
    const val WAKE_WORD = "wake_word"
}
