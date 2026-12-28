package com.maya.ai

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object MayaBackup {
    data class Data(val history: List<ChatMessage>, val memories: List<MayaMemory>)

    private val magic = "MAYA3BK2".toByteArray(Charsets.US_ASCII)
    private val legacyMagic = "MAYA3BK1".toByteArray(Charsets.US_ASCII)
    private const val ITERATIONS = 180_000
    private const val MAX_BYTES = 1_000_000

    fun export(
        context: Context,
        uri: Uri,
        history: List<ChatMessage>,
        memories: List<MayaMemory>,
        passphrase: CharArray
    ) {
        require(passphrase.size >= 8) { "Passphrase must be at least 8 characters." }
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, derive(passphrase, salt), GCMParameterSpec(128, iv))
        val historyJson = JSONArray().apply {
            history.takeLast(100).forEach {
                put(JSONObject().put("role", it.role).put("text", it.text))
            }
        }
        val memoriesJson = JSONArray().apply {
            memories.takeLast(MayaPreferences.MAX_MEMORIES).forEach {
                put(JSONObject().put("id", it.id).put("text", it.text).put("updatedAt", it.updatedAt))
            }
        }
        val content = JSONObject()
            .put("history", historyJson)
            .put("memories", memoriesJson)
            .toString()
            .toByteArray(Charsets.UTF_8)
        val encrypted = cipher.doFinal(content)
        require(encrypted.size <= MAX_BYTES - magic.size - 28) { "Backup content is too large." }
        context.contentResolver.openOutputStream(uri, "w")?.use {
            it.write(magic + salt + iv + encrypted)
        } ?: throw IllegalStateException("Could not open the backup destination.")
    }

    fun import(context: Context, uri: Uri, passphrase: CharArray): Data {
        require(passphrase.size >= 8) { "Passphrase must be at least 8 characters." }
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                require(output.size() + count <= MAX_BYTES) { "Backup file is too large." }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: throw IllegalStateException("Could not open the backup file.")
        val versionMagic = when {
            bytes.size > magic.size + 28 && bytes.copyOfRange(0, magic.size).contentEquals(magic) -> magic
            bytes.size > legacyMagic.size + 28 && bytes.copyOfRange(0, legacyMagic.size).contentEquals(legacyMagic) -> legacyMagic
            else -> null
        }
        require(versionMagic != null) {
            "This is not a supported MAYA backup file."
        }
        val saltStart = versionMagic.size
        val ivStart = saltStart + 16
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            derive(passphrase, bytes.copyOfRange(saltStart, ivStart)),
            GCMParameterSpec(128, bytes.copyOfRange(ivStart, ivStart + 12))
        )
        val plain = cipher.doFinal(bytes.copyOfRange(ivStart + 12, bytes.size)).toString(Charsets.UTF_8)
        if (versionMagic.contentEquals(legacyMagic)) return Data(parseHistory(JSONArray(plain)), emptyList())
        val root = JSONObject(plain)
        val memories = root.optJSONArray("memories") ?: JSONArray()
        val decodedMemories = (0 until memories.length()).map { index ->
            val row = memories.getJSONObject(index)
            val text = row.getString("text")
            require(text.isNotBlank() && text.length <= MayaPreferences.MAX_MEMORY_LENGTH) {
                "Backup contains an invalid memory."
            }
            MayaMemory(
                row.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                text,
                row.optLong("updatedAt", System.currentTimeMillis())
            )
        }.takeLast(MayaPreferences.MAX_MEMORIES)
        return Data(parseHistory(root.optJSONArray("history") ?: JSONArray()), decodedMemories)
    }

    private fun parseHistory(array: JSONArray) = (0 until array.length()).map { index ->
        val row = array.getJSONObject(index)
        val role = row.getString("role")
        require(role == "user" || role == "assistant") { "Backup contains an invalid message." }
        ChatMessage(role, row.getString("text"))
    }.takeLast(100)

    private fun derive(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, ITERATIONS, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
