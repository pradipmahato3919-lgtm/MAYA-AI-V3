package com.maya.ai.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.ProviderException

sealed interface MemoryLoadResult {
    data class Loaded(val messages: List<ConversationMessage>) : MemoryLoadResult
    data class Failed(val reason: String) : MemoryLoadResult
}

sealed interface MemoryWriteResult {
    data object Saved : MemoryWriteResult
    data class Failed(val reason: String) : MemoryWriteResult
}

interface ConversationMemory {
    fun load(): MemoryLoadResult
    fun save(messages: List<ConversationMessage>): MemoryWriteResult
    fun clear(): MemoryWriteResult
}

class EncryptedConversationMemory(context: Context) : ConversationMemory {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )
    private val cipher = AndroidKeystoreAesGcm(KEY_ALIAS)

    override fun load(): MemoryLoadResult {
        val encoded = preferences.getString(CONVERSATION_KEY, null)
            ?: return MemoryLoadResult.Loaded(emptyList())

        return try {
            MemoryLoadResult.Loaded(decode(cipher.decrypt(encoded)))
        } catch (_: GeneralSecurityException) {
            MemoryLoadResult.Failed(READ_FAILURE)
        } catch (_: ProviderException) {
            MemoryLoadResult.Failed(READ_FAILURE)
        } catch (_: IOException) {
            MemoryLoadResult.Failed(READ_FAILURE)
        } catch (_: org.json.JSONException) {
            MemoryLoadResult.Failed(READ_FAILURE)
        } catch (_: IllegalArgumentException) {
            MemoryLoadResult.Failed(READ_FAILURE)
        } catch (_: IllegalStateException) {
            MemoryLoadResult.Failed(READ_FAILURE)
        }
    }

    override fun save(messages: List<ConversationMessage>): MemoryWriteResult {
        when (val current = load()) {
            is MemoryLoadResult.Failed -> return MemoryWriteResult.Failed(current.reason)
            is MemoryLoadResult.Loaded -> Unit
        }

        return try {
            val payload = encode(messages.takeLast(MAX_MESSAGES))
            val encrypted = cipher.encrypt(payload)
            if (preferences.edit().putString(CONVERSATION_KEY, encrypted).commit()) {
                MemoryWriteResult.Saved
            } else {
                MemoryWriteResult.Failed(WRITE_FAILURE)
            }
        } catch (_: GeneralSecurityException) {
            MemoryWriteResult.Failed(WRITE_FAILURE)
        } catch (_: ProviderException) {
            MemoryWriteResult.Failed(WRITE_FAILURE)
        } catch (_: IOException) {
            MemoryWriteResult.Failed(WRITE_FAILURE)
        } catch (_: IllegalStateException) {
            MemoryWriteResult.Failed(WRITE_FAILURE)
        }
    }

    override fun clear(): MemoryWriteResult {
        return if (preferences.edit().remove(CONVERSATION_KEY).commit()) {
            MemoryWriteResult.Saved
        } else {
            MemoryWriteResult.Failed(WRITE_FAILURE)
        }
    }

    private fun encode(messages: List<ConversationMessage>): ByteArray {
        val array = JSONArray()
        messages.forEach { message ->
            array.put(
                JSONObject()
                    .put("role", message.role.name)
                    .put("content", message.content),
            )
        }
        return array.toString().toByteArray(StandardCharsets.UTF_8)
    }

    private fun decode(bytes: ByteArray): List<ConversationMessage> {
        val array = JSONArray(String(bytes, StandardCharsets.UTF_8))
        return buildList(array.length()) {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(
                    ConversationMessage(
                        role = ConversationRole.valueOf(item.getString("role")),
                        content = item.getString("content"),
                    ),
                )
            }
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "maya_encrypted_memory"
        const val CONVERSATION_KEY = "conversation_v1"
        const val KEY_ALIAS = "com.maya.ai.memory.v1"
        const val MAX_MESSAGES = 100
        const val READ_FAILURE = "Saved conversation memory is unavailable or could not be decrypted."
        const val WRITE_FAILURE = "Conversation memory could not be saved. Check device storage and try again."
    }
}
