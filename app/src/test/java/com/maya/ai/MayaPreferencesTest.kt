package com.maya.ai

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MayaPreferencesTest {
    @Test
    fun saveMemoryAccepts1000CharactersAndRejectsOversizedInput() {
        val preferences = newPreferences()
        val text = "x".repeat(MayaPreferences.MAX_MEMORY_LENGTH)

        assertEquals(text, preferences.saveMemory(text).text)
        assertThrows(IllegalArgumentException::class.java) {
            preferences.saveMemory("x".repeat(MayaPreferences.MAX_MEMORY_LENGTH + 1))
        }
        assertEquals(listOf(text), preferences.memories().map { it.text })
    }

    @Test
    fun saveMemoryKeepsOnlyTheLatest100Memories() {
        val preferences = newPreferences()

        repeat(MayaPreferences.MAX_MEMORIES + 1) { index ->
            preferences.saveMemory("memory $index", id = index.toString())
        }

        val memories = preferences.memories()
        assertEquals(MayaPreferences.MAX_MEMORIES, memories.size)
        assertEquals("memory 1", memories.first().text)
        assertEquals("memory 100", memories.last().text)
    }

    @Test
    fun replaceMemoriesRejectsOversizedEntries() {
        val preferences = newPreferences()
        val oversized = MayaMemory(
            "oversized",
            "x".repeat(MayaPreferences.MAX_MEMORY_LENGTH + 1),
            0
        )

        assertThrows(IllegalArgumentException::class.java) {
            preferences.replaceMemories(listOf(oversized))
        }
        assertEquals(emptyList<MayaMemory>(), preferences.memories())
    }

    @Test
    fun corruptSavedJsonIsNotOverwrittenBySaveOrReplace() {
        val stored = FakeSharedPreferences().apply {
            edit().putString("memories", "{invalid json").apply()
        }
        val preferences = newPreferences(stored)

        assertThrows(IllegalStateException::class.java) {
            preferences.saveMemory("new memory")
        }
        assertThrows(IllegalStateException::class.java) {
            preferences.replaceMemories(listOf(MayaMemory("replacement", "replacement", 0)))
        }

        assertEquals("{invalid json", stored.getString("memories", null))
    }

    private fun newPreferences(
        sharedPreferences: FakeSharedPreferences = FakeSharedPreferences()
    ) = MayaPreferences(
        sharedPreferences,
        encryptMemory = { it },
        decryptMemory = { it }
    )

    private class FakeSharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any>()

        override fun getAll(): Map<String, *> = values.toMap()
        override fun getString(key: String, defValue: String?) = values[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: Set<String>?) =
            (values[key] as? Set<*>)?.filterIsInstance<String>()?.toSet() ?: defValues
        override fun getInt(key: String, defValue: Int) = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long) = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float) = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = values[key] as? Boolean ?: defValue
        override fun contains(key: String) = key in values
        override fun edit(): SharedPreferences.Editor = FakeEditor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener
        ) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val updates = mutableMapOf<String, Any?>()
            private var clear = false

            override fun putString(key: String, value: String?) = apply { updates[key] = value }
            override fun putStringSet(key: String, values: Set<String>?) = apply { updates[key] = values }
            override fun putInt(key: String, value: Int) = apply { updates[key] = value }
            override fun putLong(key: String, value: Long) = apply { updates[key] = value }
            override fun putFloat(key: String, value: Float) = apply { updates[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { updates[key] = value }
            override fun remove(key: String) = apply { updates[key] = null }
            override fun clear() = apply { clear = true }

            override fun commit(): Boolean {
                applyChanges()
                return true
            }

            override fun apply() = applyChanges()

            private fun applyChanges() {
                if (clear) values.clear()
                updates.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
            }
        }
    }
}
