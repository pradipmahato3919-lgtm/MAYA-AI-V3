package com.maya.ai

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.Executors

class MayaActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var preferences: MayaPreferences
    private lateinit var messages: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var connectionStatus: TextView
    private lateinit var tts: TextToSpeech
    private val mainHandler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var ttsReady = false
    private var attachedImage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = MayaPreferences(this)
        tts = TextToSpeech(this, this)
        buildScreen()
        restoreHistory()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(MayaColors.background, 0xFF17123F.toInt())
            )
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(MayaAvatarView(this), LinearLayout.LayoutParams(dp(72), dp(72)))
        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        labels.addView(label("MAYA AI 3", 23f, MayaColors.accent, true))
        labels.addView(label("Your personal AI companion", 13f, MayaColors.muted))
        connectionStatus = label("Offline mode · ready to chat", 12f, MayaColors.success)
        labels.addView(connectionStatus)
        header.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(button("⚙", "Settings") { showSettings() })
        root.addView(header)

        scroll = ScrollView(this).apply { isFillViewport = true }
        messages = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(12))
        }
        scroll.addView(messages)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(8)
            }
        )

        val tools = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        tools.addView(button("📷", "Camera") { captureImage() })
        tools.addView(button("🖼", "Choose photo") { chooseImage() })
        tools.addView(button("🎙", "Voice input") { startVoiceInput() })
        tools.addView(button("⏰", "Set reminder") { showAlarmDialog() })
        root.addView(tools)

        val composer = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(MayaColors.surface, dp(22))
            setPadding(dp(10), dp(3), dp(5), dp(3))
        }
        input = EditText(this).apply {
            hint = "Message Maya…"
            setHintTextColor(MayaColors.muted)
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 4
            setPadding(dp(9), dp(10), dp(6), dp(10))
            setBackgroundColor(Color.TRANSPARENT)
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    sendMessage()
                    true
                } else false
            }
        }
        composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(button("➤", "Send") { sendMessage() })
        root.addView(composer)
        setContentView(root)
    }

    private fun sendMessage() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.text.clear()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)

        val image = attachedImage
        if (image != null) addMessage("Image attached", fromMaya = false)
        attachedImage = null
        addMessage(text, fromMaya = false)

        val context = try {
            preferences.history()
        } catch (exception: Exception) {
            showError(exception.message ?: "Could not read saved conversation history.")
            return
        }
        if (preferences.remember) preferences.append(ChatMessage("user", text))
        val action = MayaActions.resolve(this, text)
        if (action != null) {
            AlertDialog.Builder(this)
                .setTitle(action.title)
                .setMessage(action.confirmation)
                .setNegativeButton("Cancel") { _, _ -> reply("Of course, I cancelled that. 💜") }
                .setPositiveButton("Continue") { _, _ -> action.run() }
                .show()
            return
        }
        val config = try {
            preferences.config()
        } catch (exception: Exception) {
            showError(exception.message ?: "Provider settings are invalid.")
            return
        }
        if (config == null) {
            reply(OfflineAssistant.reply(text))
            return
        }
        connectionStatus.text = "Connecting to ${config.provider}…"
        AiProviderClient.send(config, context, text, image) { result ->
            mainHandler.post {
                result.fold(
                    onSuccess = ::reply,
                    onFailure = {
                        connectionStatus.text = "Offline assistant ready"
                        showError("${config.provider} connection failed: ${it.message ?: "try again"}")
                    }
                )
            }
        }
    }

    private fun reply(text: String) {
        addMessage(text, fromMaya = true)
        if (preferences.remember) preferences.append(ChatMessage("assistant", text))
        connectionStatus.text = if (preferences.offline) "Offline mode · ready to chat" else "Ready · ${preferences.provider}"
        if (preferences.voiceEnabled && ttsReady) {
            val locale = if (text.any { it in '\u0900'..'\u097F' }) Locale("hi", "IN") else Locale.US
            val localVoices = tts.voices.orEmpty().filter {
                !it.isNetworkConnectionRequired && it.locale.language == locale.language
            }
            val voice = localVoices.firstOrNull { it.name.contains("female", ignoreCase = true) }
                ?: localVoices.firstOrNull()
            if (voice == null) {
                toast("No on-device ${locale.displayLanguage} voice is installed.")
            } else {
                tts.voice = voice
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "maya-reply")
            }
        }
    }

    private fun addMessage(text: String, fromMaya: Boolean) {
        val bubble = TextView(this).apply {
            this.text = "${if (fromMaya) "MAYA" else "PRADIP"}  ·  $text"
            textSize = 15f
            setTextColor(if (fromMaya) MayaColors.text else Color.WHITE)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = rounded(if (fromMaya) MayaColors.mayaBubble else MayaColors.userBubble, dp(18))
        }
        val row = LinearLayout(this).apply {
            gravity = if (fromMaya) Gravity.START else Gravity.END
            setPadding(0, dp(5), 0, dp(5))
            addView(bubble, LinearLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.8f).toInt(), -2))
        }
        messages.addView(row)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun restoreHistory() {
        try {
            preferences.history().forEach { addMessage(it.text, it.role == "assistant") }
            if (messages.childCount == 0) {
                addMessage("Hello Pradip! 💜 I’m Maya, here whenever you need me. Chat in Hindi, English, or Hinglish.", true)
            }
        } catch (exception: Exception) {
            showError(exception.message ?: "Could not restore saved conversations.")
        }
    }

    private fun showSettings() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val provider = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MayaActivity,
                android.R.layout.simple_spinner_dropdown_item,
                ProviderDefaults.providers
            )
            setSelection(ProviderDefaults.providers.indexOf(preferences.provider).coerceAtLeast(0))
        }
        content.addView(label("AI provider", 14f, MayaColors.text, true))
        content.addView(provider)
        val offline = toggle("Offline basic assistant", preferences.offline)
        val remember = toggle("Remember conversations on this device", preferences.remember)
        val voice = toggle("Speak replies using on-device text-to-speech", preferences.voiceEnabled)
        content.addView(offline)
        content.addView(remember)
        content.addView(voice)
        content.addView(Button(this).apply {
            text = "API key, model, and endpoint…"
            setOnClickListener { showProviderSettings(ProviderDefaults.providers[provider.selectedItemPosition]) }
        })
        content.addView(Button(this).apply {
            text = "Test provider connection"
            setOnClickListener {
                if (offline.isChecked) {
                    showError("Turn off offline mode to test the selected provider.")
                } else {
                    testProvider(ProviderDefaults.providers[provider.selectedItemPosition])
                }
            }
        })
        content.addView(Button(this).apply {
            text = "Export encrypted conversation backup"
            setOnClickListener { promptBackupPassphrase(export = true) }
        })
        content.addView(Button(this).apply {
            text = "Import encrypted conversation backup"
            setOnClickListener { promptBackupPassphrase(export = false) }
        })
        content.addView(Button(this).apply {
            text = "Check for updates"
            setOnClickListener { checkUpdates() }
        })
        content.addView(Button(this).apply {
            text = "Clear saved conversations"
            setOnClickListener {
                AlertDialog.Builder(this@MayaActivity)
                    .setMessage("Delete saved conversation history from this device?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        preferences.clearHistory()
                        messages.removeAllViews()
                        addMessage("Your saved conversation has been cleared, Pradip.", true)
                    }.show()
            }
        })
        AlertDialog.Builder(this)
            .setTitle("Maya settings")
            .setView(content)
            .setNegativeButton("Close", null)
            .setPositiveButton("Save") { _, _ ->
                preferences.provider = ProviderDefaults.providers[provider.selectedItemPosition]
                preferences.offline = offline.isChecked
                if (preferences.remember && !remember.isChecked) preferences.clearHistory()
                preferences.remember = remember.isChecked
                preferences.voiceEnabled = voice.isChecked
                connectionStatus.text = if (preferences.offline) "Offline mode · ready to chat" else "Ready · configure a provider to chat"
            }
            .show()
    }

    private fun showProviderSettings(name: String) {
        val model = EditText(this).apply {
            hint = "Model"
            setSingleLine(true)
            setText(preferences.model(name))
        }
        val key = EditText(this).apply {
            hint = "API key (encrypted with Android Keystore)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setText(preferences.apiKey(name))
        }
        val endpoint = EditText(this).apply {
            hint = "Optional custom HTTPS endpoint"
            setSingleLine(true)
            setText(preferences.endpoint(name))
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, dp(20), 0)
            addView(model)
            addView(key)
            addView(endpoint)
        }
        AlertDialog.Builder(this)
            .setTitle("$name setup")
            .setMessage("Chat text and attached images are sent to the provider you select.")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                try {
                    val address = endpoint.text.toString().trim()
                    if (address.isNotEmpty()) ProviderDefaults.validateEndpoint(address)
                    preferences.saveProvider(name, model.text.toString().trim(), key.text.toString().trim(), address)
                    toast("Provider settings saved.")
                } catch (exception: Exception) {
                    showError(exception.message ?: "Could not save provider settings.")
                }
            }
            .show()
    }

    private fun testProvider(name: String) {
        val config = try {
            preferences.config(name, allowOffline = true)
        } catch (exception: Exception) {
            showError(exception.message ?: "Provider settings are invalid.")
            return
        }
        if (config == null) {
            showError("Add an API key for $name before testing the connection.")
            return
        }
        connectionStatus.text = "Testing $name…"
        AiProviderClient.send(config, emptyList(), "Reply only: connection successful", null) { result ->
            mainHandler.post {
                result.fold(
                    { toast("$name connection succeeded."); connectionStatus.text = "Connected · $name" },
                    { showError("$name connection failed: ${it.message}"); connectionStatus.text = "Ready" }
                )
            }
        }
    }

    private fun startVoiceInput() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Maya")
        }
        try {
            startActivityForResult(intent, REQUEST_SPEECH)
        } catch (_: ActivityNotFoundException) {
            showError("No speech recognition service is available.")
        }
    }

    private fun captureImage() {
        val intent = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
        if (intent.resolveActivity(packageManager) == null) {
            showError("No camera app is available on this device.")
        } else {
            startActivityForResult(intent, REQUEST_CAMERA)
        }
    }

    private fun chooseImage() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
        try {
            startActivityForResult(Intent.createChooser(intent, "Choose an image"), REQUEST_IMAGE)
        } catch (_: ActivityNotFoundException) {
            showError("No photo picker is available.")
        }
    }

    private fun attachImage(bitmap: Bitmap) {
        val maxDimension = maxOf(bitmap.width, bitmap.height)
        val scaled = if (maxDimension > 1024) {
            val factor = 1024f / maxDimension
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * factor).toInt(), (bitmap.height * factor).toInt(), true)
        } else bitmap
        val bytes = ByteArrayOutputStream().use {
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, it)
            it.toByteArray()
        }
        attachedImage = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        toast("Image attached. Ask Maya about it, then send.")
    }

    private fun readImage(uri: Uri) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                ?: throw IllegalStateException("Could not open the selected image.")
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 1600) sampleSize *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                ?: throw IllegalStateException("Could not decode the selected image.")
            attachImage(bitmap)
        } catch (exception: Exception) {
            showError(exception.message ?: "Could not read the selected image.")
        }
    }

    private fun showAlarmDialog() {
        val title = EditText(this).apply { hint = "Reminder title"; setSingleLine(true) }
        val hour = EditText(this).apply { hint = "Hour (0–23)"; inputType = InputType.TYPE_CLASS_NUMBER }
        val minute = EditText(this).apply { hint = "Minute (0–59)"; inputType = InputType.TYPE_CLASS_NUMBER }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, dp(20), 0)
            addView(title)
            addView(hour)
            addView(minute)
        }
        AlertDialog.Builder(this)
            .setTitle("Set reminder")
            .setMessage("Android Clock will open for you to review and confirm the alarm.")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                val h = hour.text.toString().toIntOrNull()
                val m = minute.text.toString().toIntOrNull()
                if (h == null || h !in 0..23 || m == null || m !in 0..59) {
                    showError("Enter a valid hour (0–23) and minute (0–59).")
                } else {
                    val intent = MayaActions.alarmIntent(h, m, title.text.toString().ifBlank { "Maya reminder" })
                    if (intent.resolveActivity(packageManager) == null) showError("No compatible Clock app is available.")
                    else AlertDialog.Builder(this)
                        .setTitle("Confirm alarm")
                        .setMessage("Open Clock to review and set this alarm?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Open") { _, _ ->
                            try {
                                startActivity(intent)
                            } catch (_: ActivityNotFoundException) {
                                showError("Could not open the Clock app.")
                            }
                        }.show()
                }
            }.show()
    }

    private fun promptBackupPassphrase(export: Boolean) {
        val field = EditText(this).apply {
            hint = "At least 8 characters"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Encrypted backup passphrase")
            .setMessage("The passphrase protects the backup. Keep it safe; Maya cannot recover it.")
            .setView(field)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                val passphrase = field.text.toString().toCharArray()
                if (passphrase.size < 8) {
                    showError("Use a passphrase of at least 8 characters.")
                    passphrase.fill('\u0000')
                } else {
                    backupPassphrase = passphrase
                    if (export) {
                        try {
                            startActivityForResult(
                                Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "application/octet-stream"
                                    putExtra(Intent.EXTRA_TITLE, "maya-ai-backup.maya")
                                },
                                REQUEST_EXPORT
                            )
                        } catch (_: ActivityNotFoundException) {
                            passphrase.fill('\u0000')
                            backupPassphrase = null
                            showError("No document provider is available to save a backup.")
                        }
                    } else {
                        try {
                            startActivityForResult(
                                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "application/octet-stream"
                                },
                                REQUEST_IMPORT
                            )
                        } catch (_: ActivityNotFoundException) {
                            passphrase.fill('\u0000')
                            backupPassphrase = null
                            showError("No document provider is available to open a backup.")
                        }
                    }
                }
            }.show()
    }

    private var backupPassphrase: CharArray? = null

    private fun checkUpdates() {
        connectionStatus.text = "Checking for updates…"
        io.execute {
            val result = UpdateChecker.latest()
            mainHandler.post {
                result.fold(
                    { release ->
                        connectionStatus.text = "Ready · ${BuildConfig.VERSION_NAME}"
                        AlertDialog.Builder(this)
                            .setTitle("Latest release: ${release.version}")
                            .setMessage("Open the MAYA AI 3 release page to view available downloads.")
                            .setNegativeButton("Close", null)
                            .setPositiveButton("View release") { _, _ ->
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.url)))
                            }.show()
                    },
                    { showError(it.message ?: "Could not check for updates."); connectionStatus.text = "Ready" }
                )
            }
        }
    }

    private fun toggle(caption: String, checked: Boolean) =
        CheckBox(this).apply {
            text = caption
            setTextColor(MayaColors.text)
            isChecked = checked
        }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun button(text: String, description: String, action: () -> Unit) =
        TextView(this).apply {
            this.text = text
            contentDescription = description
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(MayaColors.accent)
            background = rounded(MayaColors.surface, dp(18))
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(44)).apply { marginEnd = dp(7) }
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun showError(message: String) {
        AlertDialog.Builder(this).setTitle("MAYA").setMessage(message).setPositiveButton("OK", null).show()
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
    }

    @Deprecated("Uses platform intents for API 23 compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) {
            if (requestCode == REQUEST_EXPORT || requestCode == REQUEST_IMPORT) {
                backupPassphrase?.fill('\u0000')
                backupPassphrase = null
            }
            return
        }
        when (requestCode) {
            REQUEST_SPEECH -> data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()?.let { input.setText(it); sendMessage() }
            REQUEST_CAMERA -> cameraBitmap(data)?.let(::attachImage)
                ?: showError("The camera did not return an image.")
            REQUEST_IMAGE -> data.data?.let(::readImage)
            REQUEST_EXPORT, REQUEST_IMPORT -> handleBackup(requestCode, data.data)
        }
    }

    private fun handleBackup(requestCode: Int, uri: Uri?) {
        val passphrase = backupPassphrase
        backupPassphrase = null
        if (uri == null || passphrase == null) {
            passphrase?.fill('\u0000')
            return
        }
        io.execute {
            val result = runCatching {
                if (requestCode == REQUEST_EXPORT) {
                    MayaBackup.export(this, uri, preferences.history(), passphrase)
                    null
                } else MayaBackup.import(this, uri, passphrase)
            }
            passphrase.fill('\u0000')
            mainHandler.post {
                result.fold(
                    { history ->
                        if (requestCode == REQUEST_IMPORT && history != null) {
                            preferences.replaceHistory(history)
                            messages.removeAllViews()
                            restoreHistory()
                        }
                        toast(if (requestCode == REQUEST_EXPORT) "Encrypted backup saved." else "Backup imported.")
                    },
                    { showError("Backup failed: ${it.message ?: "invalid backup or passphrase"}") }
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun cameraBitmap(data: Intent): Bitmap? = data.extras?.get("data") as? Bitmap

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startVoiceInput()
        else if (requestCode == REQUEST_AUDIO) showError("Microphone access is needed for voice input.")
    }

    override fun onPause() {
        if (::tts.isInitialized) tts.stop()
        super.onPause()
    }

    override fun onDestroy() {
        if (::tts.isInitialized) tts.shutdown()
        io.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_AUDIO = 20
        private const val REQUEST_SPEECH = 21
        private const val REQUEST_CAMERA = 22
        private const val REQUEST_IMAGE = 23
        private const val REQUEST_EXPORT = 24
        private const val REQUEST_IMPORT = 25
    }
}
