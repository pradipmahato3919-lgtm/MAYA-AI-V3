package com.maya.ai

internal object OfflineAssistant {
    fun reply(input: String): String {
        val text = input.trim().lowercase()
        return when {
            text.matches(Regex("^(hi|hello|hey|namaste|नमस्ते)[.!\\s]*$")) ->
                "Hello Pradip! 💜 Kaise ho? I’m here for you."
            "your name" in text || "who are you" in text || "तुम कौन" in text ->
                "Main Maya hoon, Pradip — your friendly personal assistant. 💜"
            "time" in text || "समय" in text ->
                "Pradip, your device’s current time is ${java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date())}."
            "date" in text || "तारीख" in text ->
                "Aaj ${java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale.getDefault()).format(java.util.Date())} hai, Pradip."
            "thank" in text || "धन्यवाद" in text || "shukriya" in text ->
                "You’re very welcome, Pradip! 💜"
            else ->
                "I’m here with you, Pradip. I’m in offline mode right now, so I can help with simple greetings, the time, and the date. Enable a provider in Settings for broader conversations."
        }
    }
}
