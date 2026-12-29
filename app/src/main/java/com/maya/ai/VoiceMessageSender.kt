package com.maya.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import java.net.URLEncoder

object VoiceMessageSender {

    /**
     * उदाहरण कमांड:
     * - "Rahul ko WhatsApp message bhejo hello kaise ho"
     * - "मम्मी को मैसेज भेजो मैं घर आ रहा हूँ"
     * - "send message to Amit hi"
     */
    fun trySendMessage(context: Context, spokenText: String): String? {
        val lower = spokenText.lowercase().trim()

        val isMessageCommand = lower.contains("message") ||
            lower.contains("मैसेज") ||
            lower.contains("msg") ||
            lower.contains("whatsapp") ||
            lower.contains("व्हाट्सएप") ||
            lower.contains("वॉट्सऐप")

        if (!isMessageCommand) return null

        val useWhatsApp = lower.contains("whatsapp") ||
            lower.contains("व्हाट्सएप") ||
            lower.contains("वॉट्सऐप")

        val parsed = parseRecipientAndMessage(spokenText)
            ?: return "कृपया बताएं कि किसे और क्या मैसेज भेजना है। जैसे: राहुल को व्हाट्सएप मैसेज भेजो हेलो।"

        val (recipientName, messageText) = parsed
        val phoneNumber = findPhoneNumberByName(context, recipientName)

        return if (phoneNumber != null) {
            if (useWhatsApp) {
                openWhatsAppChat(context, phoneNumber, messageText)
                "$recipientName के लिए WhatsApp मैसेज तैयार कर दिया है।"
            } else {
                openSmsApp(context, phoneNumber, messageText)
                "$recipientName के लिए SMS मैसेज तैयार कर दिया है।"
            }
        } else {
            // अगर कॉन्टैक्ट न मिले या नंबर न हो तो सीधा ऐप में टेक्स्ट भरकर खोल देगा
            if (useWhatsApp) {
                openWhatsAppShare(context, messageText)
                "$recipientName का नंबर नहीं मिला, इसलिए WhatsApp में मैसेज लिखकर खोल दिया है।"
            } else {
                openSmsApp(context, "", messageText)
                "$recipientName का नंबर नहीं मिला, इसलिए मैसेज ऐप खोल दिया है।"
            }
        }
    }

    private fun parseRecipientAndMessage(input: String): Pair<String, String>? {
        val text = input.trim()

        // हिंदी/हिंग्लिश पैटर्न: "<नाम> को ... भेजो <मैसेज>"
        val hindiRegex = Regex(
            pattern = """(.+?)\s*(?:को|ko)\s+.*?(?:भेजो|भेज दो|bhejo|send)\s+(.+)""",
            option = RegexOption.IGNORE_CASE
        )
        hindiRegex.find(text)?.let {
            val name = it.groupValues[1].trim()
            val msg = it.groupValues[2].trim()
            if (name.isNotEmpty() && msg.isNotEmpty()) return Pair(name, msg)
        }

        // इंग्लिश पैटर्न: "send (whatsapp) message to <नाम> <मैसेज>"
        val englishRegex = Regex(
            pattern = """(?:send|message|msg)\s+(?:whatsapp\s+)?(?:message\s+|msg\s+)?to\s+(\S+)\s+(.+)""",
            option = RegexOption.IGNORE_CASE
        )
        englishRegex.find(text)?.let {
            val name = it.groupValues[1].trim()
            val msg = it.groupValues[2].trim()
            if (name.isNotEmpty() && msg.isNotEmpty()) return Pair(name, msg)
        }

        return null
    }

    private fun findPhoneNumberByName(context: Context, name: String): String? {
        return try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            val selectionArgs = arrayOf("%$name%")

            context.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    if (numberIdx >= 0) return cursor.getString(numberIdx)
                }
            }
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun openWhatsAppChat(context: Context, rawPhone: String, message: String) {
        val cleanPhone = rawPhone.replace(Regex("[^0-9+]"), "")
        val encodedMsg = URLEncoder.encode(message, "UTF-8")
        val url = "https://api.whatsapp.com/send?phone=$cleanPhone&text=$encodedMsg"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage("com.whatsapp")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            openWhatsAppShare(context, message)
        }
    }

    private fun openWhatsAppShare(context: Context, message: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            setPackage("com.whatsapp")
            putExtra(Intent.EXTRA_TEXT, message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun openSmsApp(context: Context, phone: String, message: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}
