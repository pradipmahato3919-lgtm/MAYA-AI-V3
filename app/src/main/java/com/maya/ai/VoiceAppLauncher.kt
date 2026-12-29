package com.maya.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings

object VoiceAppLauncher {

    /**
     * बोलने के बाद मिले टेक्स्ट को चेक करता है और अगर ऐप खोलने का कमांड है तो खोल देता है।
     * Return: जवाब जो MAYA बोलेगी, या null अगर यह ऐप खोलने का कमांड नहीं था।
     */
    fun tryOpenApp(context: Context, spokenText: String): String? {
        val text = spokenText.lowercase().trim()

        // पहले चेक करें कि यूज़र कुछ खोलने को बोल रहा है या नहीं
        val isOpenCommand = text.contains("खोलो") ||
            text.contains("खोल") ||
            text.contains("open") ||
            text.contains("चालू करो") ||
            text.contains("start") ||
            text.contains("launch")

        if (!isOpenCommand) return null

        return when {
            text.contains("youtube") || text.contains("यूट्यूब") -> {
                openPackage(context, "com.google.android.youtube", "https://www.youtube.com")
                "YouTube खोल रही हूँ।"
            }
            text.contains("whatsapp") || text.contains("व्हाट्सएप") || text.contains("वॉट्सऐप") -> {
                openPackage(context, "com.whatsapp", null)
                "WhatsApp खोल रही हूँ।"
            }
            text.contains("chrome") || text.contains("क्रोम") -> {
                openPackage(context, "com.android.chrome", "https://www.google.com")
                "Chrome खोल रही हूँ।"
            }
            text.contains("instagram") || text.contains("इंस्टाग्राम") -> {
                openPackage(context, "com.instagram.android", "https://www.instagram.com")
                "Instagram खोल रही हूँ।"
            }
            text.contains("camera") || text.contains("कैमरा") -> {
                val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "कैमरा खोल रही हूँ।"
            }
            text.contains("setting") || text.contains("सेटिंग") -> {
                val intent = Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "सेटिंग्स खोल रही हूँ।"
            }
            text.contains("play store") || text.contains("प्ले स्टोर") -> {
                openPackage(context, "com.android.vending", null)
                "Play Store खोल रही हूँ।"
            }
            text.contains("maps") || text.contains("मैप") -> {
                openPackage(context, "com.google.android.apps.maps", "https://maps.google.com")
                "Google Maps खोल रही हूँ।"
            }
            text.contains("calculator") || text.contains("कैलकुलेटर") -> {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_CALCULATOR)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {
                }
                "कैलकुलेटर खोल रही हूँ।"
            }
            else -> null
        }
    }

    private fun openPackage(context: Context, packageName: String, fallbackUrl: String?) {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
        } else if (fallbackUrl != null) {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(webIntent)
        }
    }
}
