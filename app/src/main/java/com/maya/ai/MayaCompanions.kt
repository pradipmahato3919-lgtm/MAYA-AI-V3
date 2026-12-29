package com.maya.ai

data class MayaCompanion(
    val name: String,
    val tagline: String,
    val glowColor: Int,
    val pitch: Float,
    val speed: Float,
    val systemTone: String
)

object MayaCompanions {
    val all = listOf(
        MayaCompanion(
            "MAYA AI 3",
            "Signature AI Companion",
            0xFF9D4EDD.toInt(),
            1.05f,
            1.0f,
            "You are MAYA AI 3, a smart, caring and friendly voice assistant."
        ),
        MayaCompanion(
            "Sakura",
            "Warm & Caring",
            0xFFFF6B9D.toInt(),
            1.15f,
            0.95f,
            "You are Sakura, a warm, gentle and caring anime companion."
        ),
        MayaCompanion(
            "Aria",
            "Smart & Calm",
            0xFF4CC9F0.toInt(),
            1.0f,
            1.0f,
            "You are Aria, a calm, intelligent and focused assistant."
        ),
        MayaCompanion(
            "Rin",
            "Energetic & Cheerful",
            0xFFFFB703.toInt(),
            1.2f,
            1.05f,
            "You are Rin, an energetic, cheerful and playful friend."
        ),
        MayaCompanion(
            "Kira",
            "Night & Chill",
            0xFF7209B7.toInt(),
            0.95f,
            0.9f,
            "You are Kira, a relaxed, soothing late-night companion."
        )
    )

    fun byName(name: String): MayaCompanion =
        all.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: all.first()
}
