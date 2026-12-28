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
    private val magic = "MAYA3BK1".toByteArray(Charsets.US_ASCII)
    private const val ITERATIONS = 180_000
    private const val MAX_BYTES = 1_000_000

    fun export(context: Context, uri: Uri, history: List<ChatMessage>, passphrase: CharArray) {
        require(passphrase.size >= 8) { "Passphrase must be at least 8 characters." }
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, derive(passphrase, salt), GCMParameterSpec(128, iv))
        val content = JSONArray().apply {
            history.takeLast(100).forEach {
                put(JSONObject().put("role", it.role).put("text", it.text))
            }
        }.toString().toByteArray(Charsets.UTF_8)
        val encrypted = cipher.doFinal(content)
        context.contentResolver.openOutputStream(uri, "w")?.use {
            it.write(magic + salt + iv + encrypted)
        } ?: throw IllegalStateException("Could not open the backup destination.")
    }

    fun import(context: Context, uri: Uri, passphrase: CharArray): List<ChatMessage> {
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
        require(bytes.size > magic.size + 28 && bytes.copyOfRange(0, magic.size).contentEquals(magic)) {
            "This is not a supported MAYA backup file."
        }
        val saltStart = magic.size
        val ivStart = saltStart + 16
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            derive(passphrase, bytes.copyOfRange(saltStart, ivStart)),
            GCMParameterSpec(128, bytes.copyOfRange(ivStart, ivStart + 12))
        )
        val plain = cipher.doFinal(bytes.copyOfRange(ivStart + 12, bytes.size)).toString(Charsets.UTF_8)
        val array = JSONArray(plain)
        return (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            val role = row.getString("role")
            require(role == "user" || role == "assistant") { "Backup contains an invalid message." }
            ChatMessage(role, row.getString("text"))
        }.takeLast(100)
    }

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
