package com.maya.ai

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class MayaActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var preferences: MayaPreferences
    private lateinit var messages: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var connectionStatus: TextView
    private lateinit var mayaAvatar: MayaAvatarView
    private lateinit var tts: TextToSpeech
    private val mainHandler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var ttsReady = false
    private var attachedImage: String? = null
    private var pendingUpdate: File? = null
    private var captureImageFile: File? = null
    private var memoryDialog: AlertDialog? = null
    private var voiceDialog: Dialog? = null
    private var voiceAvatar: MayaAvatarView? = null
    private var voiceStatus: TextView? = null
    private var voiceRecognizer: SpeechRecognizer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = MayaPreferences(this)
        tts = TextToSpeech(this, this)
        buildScreen()
        restoreHistory()
        handleWakeCommand(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeCommand(intent)
    }

    private fun handleWakeCommand(intent: Intent?) {
        val wakeIntent = intent ?: return
        val command = wakeIntent.getStringExtra(WakeWordService.EXTRA_WAKE_COMMAND) ?: return
        if (command.isNotBlank()) {
            input.setText(command)
            input.setSelection(command.length)
            toast("Review the recognized request before sending.")
        } else {
            toast("Maya is ready. You can type a request.")
        }
        wakeIntent.removeExtra(WakeWordService.EXTRA_WAKE_COMMAND)
    }

    private fun readImageFile(file: File) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 1600) sampleSize *= 2
            val bitmap = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sampleSize }
            ) ?: throw IllegalStateException("Could not decode the captured image.")
            attachImage(bitmap)
        } catch (exception: Exception) {
            showError(exception.message ?: "Could not read the captured image.")
        } finally {
            file.delete()
        }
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
        mayaAvatar = MayaAvatarView(this).apply { pose = MayaPose.WAVING }
        header.addView(mayaAvatar, LinearLayout.LayoutParams(dp(72), dp(72)))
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
        tools.addView(button("▦", "Open app") { showAppPicker() })
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tools)
        })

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
        mainHandler.postDelayed({
            if (::mayaAvatar.isInitialized && mayaAvatar.pose == MayaPose.WAVING) {
                mayaAvatar.pose = MayaPose.IDLE
            }
        }, WELCOME_POSE_DURATION_MS)
    }

    private fun sendMessage() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        setVoiceState(MayaPose.THINKING, "Maya is thinking…")
        input.text.clear()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)

        val image = if (featureEnabled(MayaFeature.VISION)) attachedImage else null
        if (attachedImage != null && image == null) toast("Vision is disabled in Settings; the attached image was not sent.")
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
        val rememberRequest = REMEMBER_PATTERN.find(text)
        if (rememberRequest != null) {
            if (!preferences.personalMemoryEnabled) {
                reply("Personal memory is turned off. Enable it in Settings before asking me to save a detail, Pradip.")
                return
            }
            val detail = rememberRequest.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            AlertDialog.Builder(this)
                .setTitle("Save this memory?")
                .setMessage("Maya will keep this detail encrypted on this device and use it as context in future chats:\n\n$detail")
                .setNegativeButton("Don't save") { _, _ -> reply("I won’t save that detail, Pradip. 💜") }
                .setPositiveButton("Save") { _, _ ->
                    try {
                        preferences.saveMemory(detail)
                        reply("I’ve saved that for you, Pradip. You can review or delete it in Settings → Manage personal memories.")
                    } catch (exception: Exception) {
                        showError(exception.message ?: "Could not save that memory.")
                    }
                }
                .show()
            return
        }
        if (MEMORY_QUESTION_PATTERN.containsMatchIn(text)) {
            val savedMemories = try {
                if (preferences.personalMemoryEnabled) preferences.memories() else emptyList()
            } catch (exception: Exception) {
                showError(exception.message ?: "Could not read saved memories.")
                return
            }
            reply(
                if (!preferences.personalMemoryEnabled) "Personal memory is off, Pradip. I’m not using saved personal details."
                else if (savedMemories.isEmpty()) "I don’t have any saved personal details yet, Pradip."
                else "Here’s what you asked me to remember:\n" + savedMemories.joinToString("\n") { "• ${it.text}" }
            )
            return
        }
        val action = MayaActions.resolve(this, text)
        if (action != null) {
            if (!featureEnabled(MayaFeature.PHONE_ACTIONS)) {
                reply("App launching and reminders are disabled in Settings, Pradip.")
            } else {
                AlertDialog.Builder(this)
                    .setTitle(action.title)
                    .setMessage(action.confirmation)
                    .setNegativeButton("Cancel") { _, _ -> reply("Of course, I cancelled that. 💜") }
                    .setPositiveButton("Continue") { _, _ -> action.run() }
                    .show()
            }
            return
        }
        val config = try {
            if (featureEnabled(MayaFeature.AI_PROVIDERS)) preferences.config() else null
        } catch (exception: Exception) {
            showError(exception.message ?: "Provider settings are invalid.")
            return
        }
        if (config == null) {
            reply(
                if (image != null) {
                    "I can’t analyze images while offline, Pradip. Enable an AI provider in Settings and try again."
                } else {
                    OfflineAssistant.reply(text)
                }
            )
            return
        }
        connectionStatus.text = "Connecting to ${config.provider}…"
        val approvedMemories = try {
            if (preferences.personalMemoryEnabled) preferences.memories() else emptyList()
        } catch (exception: Exception) {
            showError(exception.message ?: "Could not read saved memories.")
            return
        }
        AiProviderClient.send(config, context, text, image, approvedMemories) { result ->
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
        setVoiceState(MayaPose.HAPPY, "Maya is ready for another request.")
        addMessage(text, fromMaya = true)
        if (preferences.remember) preferences.append(ChatMessage("assistant", text))
        connectionStatus.text = if (preferences.offline) "Offline mode · ready to chat" else "Ready · ${preferences.provider}"
        if (preferences.voiceEnabled && ttsReady && featureEnabled(MayaFeature.VOICE)) {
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
                setVoiceState(MayaPose.SPEAKING, "Maya is speaking.")
                if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "maya-reply") == TextToSpeech.ERROR) {
                    setVoiceState(MayaPose.HAPPY, "Maya is ready for another request.")
                }
            }
        }
    }

    private fun setVoiceState(pose: MayaPose, status: String) {
        if (::mayaAvatar.isInitialized) mayaAvatar.pose = pose
        voiceAvatar?.pose = pose
        voiceStatus?.text = status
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
        val featureToggles = linkedMapOf<String, CheckBox>()
        fun addFeature(feature: String, title: String, defaultEnabled: Boolean = true) {
            val checkbox = toggle(title, preferences.featureEnabled(feature, defaultEnabled))
            featureToggles[feature] = checkbox
            content.addView(checkbox)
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
        content.addView(toggle("Offline basic assistant", preferences.offline).also { offlineToggle = it })
        content.addView(toggle("Save chat history on this device", preferences.remember).also { historyToggle = it })
        content.addView(toggle("Speak replies using on-device text-to-speech", preferences.voiceEnabled).also { ttsToggle = it })
        content.addView(label("Speech recognition language", 14f, MayaColors.text, true))
        val languageSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MayaActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Auto detect", "Hindi", "English (India)", "Hinglish")
            )
            setSelection(listOf("auto", "hi-IN", "en-IN", "hinglish").indexOf(preferences.speechLanguage).coerceAtLeast(0))
        }
        content.addView(languageSpinner)
        content.addView(label("Optional modules", 14f, MayaColors.text, true))
        addFeature(MayaFeature.AI_PROVIDERS, "Online AI providers", true)
        addFeature(MayaFeature.VOICE, "Voice input and local speech output", true)
        addFeature(MayaFeature.VISION, "Camera and image understanding", true)
        addFeature(MayaFeature.PHONE_ACTIONS, "App launching and reminders", true)
        addFeature(MayaFeature.CLOUD_BACKUP, "Encrypted backup and restore", true)
        addFeature(MayaFeature.UPDATES, "Version and APK update checks", true)
        addFeature(MayaFeature.PERSONAL_MEMORY, "Use approved personal memories in chat", false)
        addFeature(MayaFeature.WAKE_WORD, "Hey Maya on-device wake phrase (higher battery use)", false)
        content.addView(Button(this).apply {
            text = "Wake phrase privacy and battery details"
            setOnClickListener {
                AlertDialog.Builder(this@MayaActivity)
                    .setTitle("Optional foreground listening")
                    .setMessage("When enabled, MAYA keeps the microphone active and uses Android's on-device speech recognizer on Android 12 or newer. This is not a low-power hardware detector and can use more battery. A persistent notification provides a Stop control. Audio is not sent to MAYA's AI providers. After “Hey Maya” or “हे माया”, MAYA stops listening and places the recognized words in the chat for you to review; nothing is sent automatically. Android must provide an on-device recognizer, and microphone and notification permissions are required.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        })
        content.addView(Button(this).apply {
            text = "API key, model, and endpoint…"
            setOnClickListener {
                if (featureToggles[MayaFeature.AI_PROVIDERS]?.isChecked == true) {
                    showProviderSettings(ProviderDefaults.providers[provider.selectedItemPosition])
                } else showError("Enable Online AI providers first.")
            }
        })
        content.addView(Button(this).apply {
            text = "Test provider connection"
            setOnClickListener {
                if (offlineToggle.isChecked || featureToggles[MayaFeature.AI_PROVIDERS]?.isChecked != true) {
                    showError("Turn off offline mode to test the selected provider.")
                } else {
                    testProvider(ProviderDefaults.providers[provider.selectedItemPosition])
                }
            }
        })
        content.addView(Button(this).apply {
            text = "Manage personal memories"
            setOnClickListener { showMemoryManager() }
        })
        content.addView(Button(this).apply {
            text = "View saved chat history"
            setOnClickListener { showSavedHistory() }
        })
        content.addView(Button(this).apply {
            text = "Export encrypted history and memories"
            setOnClickListener {
                if (featureToggles[MayaFeature.CLOUD_BACKUP]?.isChecked == true) promptBackupPassphrase(export = true)
                else showError("Enable encrypted backup and restore first.")
            }
        })
        content.addView(Button(this).apply {
            text = "Import encrypted history and memories"
            setOnClickListener {
                if (featureToggles[MayaFeature.CLOUD_BACKUP]?.isChecked == true) promptBackupPassphrase(export = false)
                else showError("Enable encrypted backup and restore first.")
            }
        })
        content.addView(Button(this).apply {
            text = "Check for updates"
            setOnClickListener {
                if (featureToggles[MayaFeature.UPDATES]?.isChecked == true) checkUpdates()
                else showError("Enable version and APK update checks first.")
            }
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
        val scrollableContent = ScrollView(this).apply { addView(content) }
        AlertDialog.Builder(this)
            .setTitle("Maya settings")
            .setView(scrollableContent)
            .setNegativeButton("Close", null)
            .setPositiveButton("Save") { _, _ ->
                preferences.provider = ProviderDefaults.providers[provider.selectedItemPosition]
                preferences.offline = offlineToggle.isChecked
                if (preferences.remember && !historyToggle.isChecked) preferences.clearHistory()
                preferences.remember = historyToggle.isChecked
                preferences.voiceEnabled = ttsToggle.isChecked
                preferences.speechLanguage = listOf("auto", "hi-IN", "en-IN", "hinglish")[languageSpinner.selectedItemPosition]
                featureToggles.forEach { (feature, checkbox) ->
                    if (feature != MayaFeature.WAKE_WORD) {
                        preferences.setFeatureEnabled(feature, checkbox.isChecked)
                    }
                }
                val wantsWakeWord = featureToggles[MayaFeature.WAKE_WORD]?.isChecked == true
                val wakeWordEnabled = preferences.featureEnabled(MayaFeature.WAKE_WORD, false)
                if (wantsWakeWord && !wakeWordEnabled) beginWakeWordSetup()
                else if (!wantsWakeWord && wakeWordEnabled) stopWakeWordService()
                connectionStatus.text = if (preferences.offline) "Offline mode · ready to chat" else "Ready · configure a provider to chat"
            }
            .show()
    }

    private fun beginWakeWordSetup() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            showError("Hey Maya requires Android 12 or newer with an on-device speech recognizer.")
            return
        }
        if (!android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            showError("This device does not provide an on-device speech recognizer. Wake phrase listening was not enabled.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_WAKE_AUDIO)
            return
        }
        requestWakeNotificationPermission()
    }

    private fun requestWakeNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_WAKE_NOTIFICATIONS)
            return
        }
        confirmWakeWordDisclosure()
    }

    private fun confirmWakeWordDisclosure() {
        AlertDialog.Builder(this)
            .setTitle("Enable Hey Maya?")
            .setMessage("MAYA will continuously use the microphone while this foreground service is active. On-device speech recognition listens for the wake phrase; battery use may increase. A persistent notification includes a Stop button. Detected words stay on this device until you review and choose whether to send them. Enable listening now?")
            .setNegativeButton("Not now") { _, _ ->
                preferences.setFeatureEnabled(MayaFeature.WAKE_WORD, false)
            }
            .setPositiveButton("Enable listening") { _, _ ->
                preferences.setFeatureEnabled(MayaFeature.WAKE_WORD, true)
                startWakeWordService()
            }
            .show()
    }

    private fun startWakeWordService() {
        val serviceIntent = Intent(this, WakeWordService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
            else startService(serviceIntent)
        } catch (_: SecurityException) {
            preferences.setFeatureEnabled(MayaFeature.WAKE_WORD, false)
            showError("Android did not allow the microphone service to start. Check microphone and notification permissions.")
        } catch (_: IllegalStateException) {
            preferences.setFeatureEnabled(MayaFeature.WAKE_WORD, false)
            showError("Android could not start the foreground listening service.")
        }
    }

    private fun stopWakeWordService() {
        preferences.setFeatureEnabled(MayaFeature.WAKE_WORD, false)
        try {
            startService(Intent(this, WakeWordService::class.java).setAction(WakeWordService.ACTION_STOP))
        } catch (_: IllegalStateException) {
            showError("MAYA could not stop the listening service. Use its persistent notification to stop listening.")
        }
    }

    private lateinit var offlineToggle: CheckBox
    private lateinit var historyToggle: CheckBox
    private lateinit var ttsToggle: CheckBox

    private fun showMemoryManager() {
        val saved = try {
            preferences.memories()
        } catch (exception: Exception) {
            showError(exception.message ?: "Could not read saved memories.")
            return
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(label(
                if (preferences.personalMemoryEnabled) {
                    "Only details you approve are used as chat context. Stored encrypted on this device."
                } else {
                    "Personal memory is off. Saved items are not included in chats."
                },
                13f,
                MayaColors.muted
            ))
            if (saved.isEmpty()) addView(label("No saved memories.", 14f, MayaColors.text))
            saved.asReversed().forEach { memory ->
                val row = LinearLayout(this@MayaActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(6), 0, dp(6))
                }
                row.addView(label(memory.text, 14f, MayaColors.text),
                    LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(Button(this@MayaActivity).apply {
                    text = "Edit"
                    setOnClickListener { editMemory(memory) }
                })
                row.addView(Button(this@MayaActivity).apply {
                    text = "Delete"
                    setOnClickListener {
                        AlertDialog.Builder(this@MayaActivity)
                            .setMessage("Delete this saved memory?")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete") { _, _ ->
                                try {
                                    preferences.deleteMemory(memory.id)
                                    showMemoryManager()
                                } catch (exception: Exception) {
                                    showError(exception.message ?: "Could not delete the memory.")
                                }
                            }
                            .show()
                    }
                })
                addView(row)
            }
        }
        memoryDialog?.dismiss()
        memoryDialog = AlertDialog.Builder(this)
            .setTitle("Personal memories")
            .setView(ScrollView(this).apply { addView(list) })
            .setNegativeButton("Done", null)
            .setPositiveButton("Add memory") { _, _ -> editMemory(null) }
            .show()
        memoryDialog?.setOnDismissListener { memoryDialog = null }
    }

    private fun editMemory(memory: MayaMemory?) {
        val editor = EditText(this).apply {
            hint = "Example: I prefer concise answers"
            minLines = 2
            maxLines = 5
            setText(memory?.text.orEmpty())
        }
        AlertDialog.Builder(this)
            .setTitle(if (memory == null) "Add a memory" else "Edit memory")
            .setMessage("Only save details you are comfortable having Maya use in future chats. Maximum ${MayaPreferences.MAX_MEMORY_LENGTH} characters.")
            .setView(editor)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                try {
                    preferences.saveMemory(editor.text.toString(), memory?.id)
                    showMemoryManager()
                } catch (exception: Exception) {
                    showError(exception.message ?: "Could not save the memory.")
                }
            }
            .show()
    }

    private fun showSavedHistory() {
        val history = try {
            preferences.history().takeLast(40)
        } catch (exception: Exception) {
            showError(exception.message ?: "Could not read saved chat history.")
            return
        }
        val content = if (history.isEmpty()) {
            "No saved chat history. Turn on “Save chat history on this device” in Settings to keep future conversations."
        } else {
            history.joinToString("\n\n") {
                "${if (it.role == "assistant") "MAYA" else "PRADIP"}: ${it.text}"
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Saved chat history")
            .setMessage(content)
            .setPositiveButton("Done", null)
            .show()
    }

    private fun showAppPicker() {
        if (!featureEnabled(MayaFeature.PHONE_ACTIONS)) {
            showError("App launching and reminders are disabled in Settings.")
            return
        }
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(query, 0)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase(Locale.getDefault()) }
        if (apps.isEmpty()) {
            showError("No launchable apps were found.")
            return
        }
        val names = apps.map { it.loadLabel(packageManager).toString() }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Choose an app")
            .setItems(names) { _, index ->
                val info = apps[index].activityInfo
                val launch = packageManager.getLaunchIntentForPackage(info.packageName)
                if (launch == null || launch.resolveActivity(packageManager) == null) {
                    showError("${names[index]} is no longer available.")
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("Confirm app launch")
                        .setMessage("Open ${names[index]}?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Open") { _, _ ->
                            try {
                                startActivity(launch)
                            } catch (_: ActivityNotFoundException) {
                                showError("${names[index]} is no longer available.")
                            }
                        }
                        .show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun featureEnabled(feature: String) =
        preferences.featureEnabled(
            feature,
            defaultValue = feature != MayaFeature.PERSONAL_MEMORY && feature != MayaFeature.WAKE_WORD
        )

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
        if (!featureEnabled(MayaFeature.AI_PROVIDERS)) {
            showError("Online AI providers are disabled in Settings.")
            return
        }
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
        if (!featureEnabled(MayaFeature.VOICE)) {
            showError("Voice input is disabled in Settings.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            return
        }
        showVoiceScreen()
        startInAppVoiceRecognition()
    }

    private fun showVoiceScreen() {
        if (voiceDialog?.isShowing == true) return
        val dialog = Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(32), dp(24), dp(24))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(MayaColors.background, 0xFF17123F.toInt())
            )
        }
        val avatar = MayaAvatarView(this).apply { pose = MayaPose.IDLE }
        voiceAvatar = avatar
        val statusLabel = label("Tap the microphone to speak.", 17f, MayaColors.text, true).apply {
            gravity = Gravity.CENTER
            setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE)
        }
        voiceStatus = statusLabel

        screen.addView(label("MAYA VOICE", 24f, MayaColors.accent, true))
        screen.addView(avatar, LinearLayout.LayoutParams(dp(240), dp(300)).apply {
            topMargin = dp(20)
            bottomMargin = dp(12)
        })
        screen.addView(statusLabel)
        screen.addView(
            label("Speak naturally. Maya will listen and reply aloud when voice replies are enabled.",
                14f, MayaColors.muted).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply {
                topMargin = dp(10)
                bottomMargin = dp(24)
            }
        )

        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(button("🎙", "Start listening") { startInAppVoiceRecognition() })
            addView(button("⌕", "Use system speech recognition") { startSystemVoiceFallback() })
            addView(button("✕", "Close voice screen") { dialog.dismiss() })
        }
        screen.addView(controls)

        dialog.setContentView(screen)
        dialog.setCancelable(true)
        dialog.setOnDismissListener { onVoiceScreenDismissed() }
        voiceDialog = dialog
        mayaAvatar.visibility = View.INVISIBLE
        dialog.show()
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    private fun startInAppVoiceRecognition() {
        if (voiceDialog?.isShowing != true) return
        if (!featureEnabled(MayaFeature.VOICE)) {
            setVoiceState(MayaPose.IDLE, "Voice input is disabled in Settings.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setVoiceState(MayaPose.IDLE, "Microphone permission is required.")
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            return
        }
        releaseVoiceRecognizer(cancel = true)
        if (::tts.isInitialized) tts.stop()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            startSystemVoiceFallback()
            return
        }

        val recognizer = try {
            SpeechRecognizer.createSpeechRecognizer(this)
        } catch (_: IllegalStateException) {
            startSystemVoiceFallback()
            return
        } catch (_: SecurityException) {
            setVoiceState(MayaPose.IDLE, "Microphone access is unavailable.")
            showError("Microphone access is needed for voice input.")
            return
        }
        voiceRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                mainHandler.post {
                    if (voiceRecognizer === recognizer) {
                        setVoiceState(MayaPose.LISTENING, "Listening…")
                    }
                }
            }

            override fun onBeginningOfSpeech() {
                mainHandler.post { setVoiceState(MayaPose.LISTENING, "I’m listening.") }
            }

            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                mainHandler.post { setVoiceState(MayaPose.THINKING, "Processing what you said…") }
            }

            override fun onError(error: Int) {
                mainHandler.post {
                    if (voiceRecognizer !== recognizer) return@post
                    releaseVoiceRecognizer(cancel = false)
                    if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ) {
                        setVoiceState(MayaPose.IDLE, "No speech detected. Tap the microphone to try again.")
                    } else {
                        startSystemVoiceFallback()
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                val recognized = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                mainHandler.post {
                    if (voiceRecognizer !== recognizer) return@post
                    releaseVoiceRecognizer(cancel = false)
                    handleVoiceTranscript(recognized)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                if (!partial.isNullOrBlank()) {
                    mainHandler.post {
                        if (voiceRecognizer === recognizer) {
                            setVoiceState(MayaPose.LISTENING, "I heard: $partial")
                        }
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        setVoiceState(MayaPose.LISTENING, "Starting microphone…")
        try {
            recognizer.startListening(voiceRecognitionIntent())
        } catch (_: IllegalStateException) {
            releaseVoiceRecognizer(cancel = true)
            startSystemVoiceFallback()
        } catch (_: SecurityException) {
            releaseVoiceRecognizer(cancel = true)
            setVoiceState(MayaPose.IDLE, "Microphone permission is unavailable.")
            showError("Microphone access is needed for voice input.")
        }
    }

    private fun voiceRecognitionIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Maya")
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        when (preferences.speechLanguage) {
            "hi-IN" -> putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            "en-IN" -> putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            "hinglish" -> {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra("android.speech.extra.LANGUAGE_SWITCH_ALLOWED", true)
            }
            else -> {
                if (Build.VERSION.SDK_INT >= 34) {
                    putExtra("android.speech.extra.LANGUAGE_DETECTION_ALLOWED", true)
                    putExtra("android.speech.extra.LANGUAGE_SWITCH_ALLOWED", true)
                }
            }
        }
    }

    private fun startSystemVoiceFallback() {
        if (voiceDialog?.isShowing != true) return
        releaseVoiceRecognizer(cancel = true)
        setVoiceState(MayaPose.LISTENING, "Opening Android speech recognition…")
        try {
            startActivityForResult(voiceRecognitionIntent(), REQUEST_SPEECH)
        } catch (_: ActivityNotFoundException) {
            setVoiceState(MayaPose.IDLE, "No speech recognition service is available.")
            showError("No speech recognition service is available.")
        }
    }

    private fun handleVoiceTranscript(transcript: String?) {
        if (transcript.isNullOrBlank()) {
            setVoiceState(MayaPose.IDLE, "No speech detected. Tap the microphone to try again.")
            return
        }
        input.setText(transcript)
        setVoiceState(MayaPose.THINKING, "Maya is thinking…")
        sendMessage()
    }

    private fun releaseVoiceRecognizer(cancel: Boolean) {
        val recognizer = voiceRecognizer ?: return
        voiceRecognizer = null
        if (cancel) recognizer.cancel()
        recognizer.destroy()
    }

    private fun onVoiceScreenDismissed() {
        releaseVoiceRecognizer(cancel = true)
        voiceDialog = null
        voiceAvatar = null
        voiceStatus = null
        if (::mayaAvatar.isInitialized) mayaAvatar.visibility = View.VISIBLE
        val stillSpeaking = ::tts.isInitialized && tts.isSpeaking
        setVoiceState(
            if (stillSpeaking) MayaPose.SPEAKING else MayaPose.IDLE,
            if (stillSpeaking) "Maya is speaking." else "Voice screen closed."
        )
    }

    private fun captureImage() {
        if (!featureEnabled(MayaFeature.VISION)) {
            showError("Camera and image understanding are disabled in Settings.")
            return
        }
        val folder = File(cacheDir, "images")
        if (!folder.isDirectory && !folder.mkdirs()) {
            showError("Could not prepare temporary camera storage.")
            return
        }
        val output = File(folder, MayaUpdateProvider.CAPTURE_NAME)
        if (output.exists() && !output.delete()) {
            showError("Could not clear the previous temporary image.")
            return
        }
        val uri = Uri.parse("content://$packageName.updates/${MayaUpdateProvider.CAPTURE_NAME}")
        val intent = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
            clipData = ClipData.newRawUri("MAYA photo", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        if (intent.resolveActivity(packageManager) == null) {
            showError("No camera app is available on this device.")
        } else {
            captureImageFile = output
            try {
                startActivityForResult(intent, REQUEST_CAMERA)
            } catch (_: ActivityNotFoundException) {
                captureImageFile = null
                showError("Could not open the camera app.")
            }
        }
    }

    private fun chooseImage() {
        if (!featureEnabled(MayaFeature.VISION)) {
            showError("Camera and image understanding are disabled in Settings.")
            return
        }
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
        if (!featureEnabled(MayaFeature.PHONE_ACTIONS)) {
            showError("App launching and reminders are disabled in Settings.")
            return
        }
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
        if (!featureEnabled(MayaFeature.CLOUD_BACKUP)) {
            showError("Encrypted backup and restore are disabled in Settings.")
            return
        }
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
        if (!featureEnabled(MayaFeature.UPDATES)) {
            showError("Version and APK update checks are disabled in Settings.")
            return
        }
        connectionStatus.text = "Checking for updates…"
        io.execute {
            val result = UpdateChecker.latest()
            mainHandler.post {
                result.fold(
                    { release ->
                        connectionStatus.text = "Ready · ${BuildConfig.VERSION_NAME}"
                        val newer = UpdateChecker.isNewer(release.version, BuildConfig.VERSION_NAME)
                        val hasApk = newer && release.apkUrl != null
                        AlertDialog.Builder(this)
                            .setTitle(if (newer) "MAYA ${release.version} is available" else "MAYA is up to date")
                            .setMessage(
                                if (hasApk) {
                                    "Download the APK from the official GitHub release. Android will verify its signature and ask you to confirm installation."
                                } else {
                                    "Latest release: ${release.version}. Open the official GitHub release page for details."
                                }
                            )
                            .setNegativeButton("Close", null)
                            .setPositiveButton(if (hasApk) "Download update" else "View release") { _, _ ->
                                if (hasApk) downloadUpdate(release)
                                else openReleasePage(release.url)
                            }.show()
                    },
                    { showError(it.message ?: "Could not check for updates."); connectionStatus.text = "Ready" }
                )
            }
        }
    }

        private fun downloadUpdate(release: UpdateChecker.Release) {
            connectionStatus.text = "Downloading update…"
            io.execute {
                val result = runCatching {
                    val apk = UpdateChecker.download(this, release)
                    val archive = UpdateChecker.archivePackage(this, apk)
                        ?: throw IllegalStateException("The downloaded file is not a valid Android package.")
                    require(archive.packageName == packageName) {
                        "The APK package does not match this MAYA installation."
                    }
                    val archiveVersion = archive.versionName
                        ?: throw IllegalStateException("The APK has no version name.")
                    require(
                        !UpdateChecker.isNewer(release.version, archiveVersion) &&
                            !UpdateChecker.isNewer(archiveVersion, release.version)
                    ) { "The APK version does not match the published GitHub release." }
                    require(UpdateChecker.isNewer(archiveVersion, BuildConfig.VERSION_NAME)) {
                        "The downloaded APK is not newer than this installation."
                    }
                    apk
                }
                mainHandler.post {
                    result.fold(
                        { apk ->
                            connectionStatus.text = "Update downloaded · awaiting confirmation"
                            pendingUpdate = apk
                            AlertDialog.Builder(this)
                                .setTitle("Install MAYA ${release.version}?")
                                .setMessage("Android's package installer will verify the APK signature and show its own final confirmation. No installation happens until you approve it there.")
                                .setNegativeButton("Not now") { _, _ -> clearPendingUpdate() }
                                .setPositiveButton("Continue") { _, _ -> installUpdate(apk) }
                                .show()
                        },
                        {
                            connectionStatus.text = "Ready"
                            showError("Update download failed: ${it.message ?: "invalid update"}")
                        }
                    )
                }
            }
        }

        private fun installUpdate(apk: File) {
            try {
                require(apk.isFile && apk.parentFile?.canonicalFile == File(cacheDir, "updates").canonicalFile) {
                    "The downloaded update is no longer available."
                }
            } catch (exception: Exception) {
                clearPendingUpdate()
                showError(exception.message ?: "The downloaded update is no longer available.")
                return
            }
            pendingUpdate = apk
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                AlertDialog.Builder(this)
                    .setTitle("Allow this update")
                    .setMessage("Android requires you to allow installs from MAYA before showing its package installer.")
                    .setNegativeButton("Cancel") { _, _ -> clearPendingUpdate() }
                    .setPositiveButton("Open settings") { _, _ ->
                        try {
                            startActivityForResult(
                                Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:$packageName")),
                                REQUEST_INSTALL_PERMISSION
                            )
                        } catch (_: ActivityNotFoundException) {
                            clearPendingUpdate()
                            showError("Android install-source settings are unavailable.")
                        }
                    }
                    .show()
                return
            }
            launchPackageInstaller(apk)
        }

        private fun launchPackageInstaller(apk: File) {
            val uri = Uri.parse("content://$packageName.updates/${MayaUpdateProvider.APK_NAME}")
            val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(uri, MayaUpdateProvider.APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            }
            try {
                startActivityForResult(intent, REQUEST_INSTALL)
            } catch (_: ActivityNotFoundException) {
                clearPendingUpdate()
                showError("Android's package installer is unavailable.")
            }
        }

        private fun clearPendingUpdate() {
            pendingUpdate?.delete()
            pendingUpdate = null
        }

        private fun openReleasePage(url: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: ActivityNotFoundException) {
                showError("No browser is available to open the release page.")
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
        if (ttsReady) {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post {
                        setVoiceState(MayaPose.SPEAKING, "Maya is speaking.")
                    }
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        setVoiceState(MayaPose.HAPPY, "Maya is ready for another request.")
                    }
                }

                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        setVoiceState(MayaPose.IDLE, "Maya’s voice reply could not finish.")
                    }
                }
            })
        }
    }

    @Deprecated("Uses platform intents for API 23 compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_INSTALL_PERMISSION) {
            val apk = pendingUpdate
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && packageManager.canRequestPackageInstalls() && apk != null) {
                launchPackageInstaller(apk)
            } else {
                clearPendingUpdate()
                toast("Update installation was not allowed.")
            }
            return
        }
        if (requestCode == REQUEST_INSTALL) {
            clearPendingUpdate()
            connectionStatus.text = "Ready"
            if (resultCode == RESULT_OK) toast("Android accepted the update installation.")
            else toast("Update installation was cancelled or did not complete.")
            return
        }
        if (requestCode == REQUEST_CAMERA) {
            val file = captureImageFile
            captureImageFile = null
            if (resultCode != RESULT_OK) {
                file?.delete()
                return
            }
            if (file?.isFile == true && file.length() > 0L) {
                readImageFile(file)
            } else {
                file?.delete()
                cameraBitmap(data ?: return)?.let(::attachImage)
                    ?: showError("The camera did not return an image.")
            }
            return
        }
        if (resultCode != RESULT_OK || data == null) {
            if (requestCode == REQUEST_SPEECH) {
                setVoiceState(MayaPose.IDLE, "No speech detected. Tap the microphone to try again.")
            }
            if (requestCode == REQUEST_EXPORT || requestCode == REQUEST_IMPORT) {
                backupPassphrase?.fill('\u0000')
                backupPassphrase = null
            }
            return
        }
        when (requestCode) {
            REQUEST_SPEECH -> if (voiceDialog?.isShowing == true) {
                handleVoiceTranscript(data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull())
            }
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
                    MayaBackup.export(this, uri, preferences.history(), preferences.memories(), passphrase)
                    null
                } else MayaBackup.import(this, uri, passphrase)
            }
            passphrase.fill('\u0000')
            mainHandler.post {
                result.fold(
                    { history ->
                        if (requestCode == REQUEST_IMPORT && history != null) {
                            preferences.replaceHistory(history.history)
                            preferences.replaceMemories(history.memories)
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
        when (requestCode) {
            REQUEST_AUDIO -> {
                if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startVoiceInput()
                else showError("Microphone access is needed for voice input.")
            }
            REQUEST_WAKE_AUDIO -> {
                if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) requestWakeNotificationPermission()
                else showError("Microphone access is required for Hey Maya. Listening was not enabled.")
            }
            REQUEST_WAKE_NOTIFICATIONS -> {
                if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) confirmWakeWordDisclosure()
                else showError("Notifications are required to show the listening status and Stop control.")
            }
        }
    }

    override fun onPause() {
        if (::tts.isInitialized) tts.stop()
        super.onPause()
    }

    override fun onDestroy() {
        voiceDialog?.dismiss()
        releaseVoiceRecognizer(cancel = true)
        mainHandler.removeCallbacksAndMessages(null)
        if (::tts.isInitialized) tts.shutdown()
        io.shutdown()
        super.onDestroy()
    }

    companion object {
        private val REMEMBER_PATTERN =
            Regex(
                "^(?:please\\s+)?remember(?: that)?\\s+(.+)$|^याद रखना\\s+(.+)$",
                RegexOption.IGNORE_CASE
            )
        private val MEMORY_QUESTION_PATTERN = Regex(
            "\\b(what do you remember|what have you remembered|show my memories|what do you know about me)\\b|तुम्हें मेरे बारे में क्या याद है|मेरी यादें",
            RegexOption.IGNORE_CASE
        )
        private const val REQUEST_AUDIO = 20
        private const val REQUEST_SPEECH = 21
        private const val REQUEST_WAKE_AUDIO = 28
        private const val REQUEST_WAKE_NOTIFICATIONS = 29
        private const val REQUEST_CAMERA = 22
        private const val REQUEST_IMAGE = 23
        private const val REQUEST_EXPORT = 24
        private const val REQUEST_IMPORT = 25
        private const val REQUEST_INSTALL_PERMISSION = 26
        private const val REQUEST_INSTALL = 27
        private const val WELCOME_POSE_DURATION_MS = 1_800L
    }
}
