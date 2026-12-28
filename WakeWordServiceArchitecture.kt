package com.maya.ai.voice

enum class WakeWordReadiness {
    NOT_IMPLEMENTED,
}

interface WakeWordForegroundServiceController {
    fun startAfterExplicitOptIn(): WakeWordReadiness
    fun stop()
}

object WakeWordServiceArchitecture {
    const val AUTOMATIC_START_ENABLED = false
    const val WAKE_WORD_DETECTION_IMPLEMENTED = false
    const val REQUIRE_EXPLICIT_OPT_IN = true
    const val REQUIRE_VISIBLE_NOTIFICATION = true
    const val STOP_ON_PERMISSION_REVOCATION = true
    const val REQUIRE_ON_DEVICE_LOW_POWER_DETECTOR = true
}
