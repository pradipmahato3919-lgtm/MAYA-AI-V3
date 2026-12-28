package com.maya.ai

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.AlarmClock
import android.widget.Toast

internal object MayaActions {
    data class AssistantAction(
        val title: String,
        val confirmation: String,
        val run: () -> Unit
    )

    private val safeApps = mapOf(
        "settings" to "com.android.settings",
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "calculator" to "com.google.android.calculator",
        "maps" to "com.google.android.apps.maps",
        "whatsapp" to "com.whatsapp"
    )

    fun resolve(activity: Activity, message: String): AssistantAction? {
        val match = Regex("^(?:please\\s+)?(?:open|launch)\\s+([a-z]+)\\s*$", RegexOption.IGNORE_CASE)
            .find(message.trim()) ?: return null
        val name = match.groupValues[1].lowercase()
        val packageName = safeApps[name] ?: return null
        val intent = activity.packageManager.getLaunchIntentForPackage(packageName)
            ?: return AssistantAction(
                "App not available",
                "$name is not installed or is not available to launch on this device.",
                {}
            )
        return AssistantAction(
            "Confirm app launch",
            "Open $name on this device?",
        ) {
            try {
                if (intent.resolveActivity(activity.packageManager) != null) activity.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(activity, "That app is no longer available.", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun alarmIntent(hour: Int, minute: Int, title: String) = Intent(AlarmClock.ACTION_SET_ALARM).apply {
        putExtra(AlarmClock.EXTRA_HOUR, hour)
        putExtra(AlarmClock.EXTRA_MINUTES, minute)
        putExtra(AlarmClock.EXTRA_MESSAGE, title)
        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
    }
}
