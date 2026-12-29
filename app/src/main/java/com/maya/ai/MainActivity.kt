package com.maya.ai // ⚠️ Ise apni MayaActivity.kt ki package line se match kar lena

import android.content.Context

object MayaUserPrefs {
    private const val PREF_NAME = "maya_prefs"
    private const val KEY_USER_ADDRESS = "user_address"

    fun saveUserAddress(context: Context, name: String) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_USER_ADDRESS, name.trim()).apply()
    }

    fun getUserAddress(context: Context): String {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_USER_ADDRESS, "Boss") ?: "Boss"
        return if (saved.isBlank()) "Boss" else saved
    }

    fun buildSystemPrompt(context: Context): String {
        val userTitle = getUserAddress(context)
        return """
            You are MAYA, a helpful and friendly AI voice assistant.
            Always address the user as "$userTitle".
            Reply concisely in natural Hinglish, Hindi, or English matching the user's language.
        """.trimIndent()
    }
}
