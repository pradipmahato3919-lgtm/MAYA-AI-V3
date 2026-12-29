package com.maya.ai

import android.content.Context
import android.content.SharedPreferences

class MayaMemory(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("maya_memory_prefs", Context.MODE_PRIVATE)

    // User ka naam save aur read karna
    fun saveUserName(name: String) {
        prefs.edit().putString("user_name", name).apply()
    }

    fun getUserName(): String {
        return prefs.getString("user_name", "Pradip") ?: "Pradip"
    }

    // Important yaadein / facts save karna (jaise pasand, kaam, mood)
    fun rememberFact(fact: String) {
        val existing = getAllMemories().toMutableList()
        if (fact.isNotBlank() && !existing.contains(fact)) {
            existing.add(fact.trim())
            // Latest 30 important yaadein rakhenge taaki prompt zyada lamba na ho
            val trimmed = if (existing.size > 30) existing.takeLast(30) else existing
            prefs.edit().putString("facts", trimmed.joinToString("||")).apply()
        }
    }

    fun getAllMemories(): List<String> {
        val raw = prefs.getString("facts", "") ?: ""
        return if (raw.isBlank()) emptyList() else raw.split("||")
    }

    // AI ko bhejne ke liye memory text banana
    fun buildMemoryPrompt(): String {
        val memories = getAllMemories()
        if (memories.isEmpty()) return ""
        return "\n\n${getUserName()} ke baare mein jo tumhe yaad hai:\n- " + memories.joinToString("\n- ")
    }

    fun clearMemories() {
        prefs.edit().remove("facts").apply()
    }
}
