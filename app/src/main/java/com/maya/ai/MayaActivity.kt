package com.maya.ai

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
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
    private lateinit var greetingTitle: TextView
    private lateinit var connectionStatus: TextView
    private lateinit var companionTitle: TextView
    private lateinit var companionSubtitle: TextView
    private lateinit var switcherRow: LinearLayout
    private lateinit var tts: TextToSpeech
    private val mainHandler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var ttsReady = false
    private var attachedImage: String? = null
    private var pendingUpdate: File? = null
    private var captureImageFile: File? = null
    private var memoryDialog: AlertDialog? = null

    private data class CompanionProfile(val name: String, val role: String)
    private val companions = listOf(
        CompanionProfile("MAYA AI 3", "Signature AI companion · Ready"),
        CompanionProfile("Sakura", "Warm & caring companion"),
        CompanionProfile("Aria", "Smart & calm assistant"),
        CompanionProfile("Rin", "Energetic & cheerful friend"),
        CompanionProfile("Kira", "Night & chill companion")
    )
    private var activeCompanion = companions.first()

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

    private fun userName(): String = MayaUserPrefs.getUserAddress(this)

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
            setPadding(dp(16), dp(14), dp(16), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(MayaColors.background, 0xFF1A103D.toInt(), 0xFF0E0924.toInt())
            )
        }

        // Top Header Card with Neon Glow Border
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBorder(MayaColors.surface, MayaColors.neonGlow, dp(22), dp(1))
        }
        header.addView(MayaAvatarView(this), LinearLayout.LayoutParams(dp(64), dp(64)))
        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        greetingTitle = label("Hello, ${userName()} ✨", 12f, MayaColors.silver, true)
        labels.addView(greetingTitle)
        companionTitle = label(activeCompanion.name, 20f, MayaColors.accent, true)
        labels.addView(companionTitle)
        companionSubtitle = label(activeCompanion.role, 12f, MayaColors.muted)
        labels.addView(companionSubtitle)
        connectionStatus = label(
            if (preferences.offline) "Offline mode · ready" else "Ready · ${preferences.provider}",
            11f,
            MayaColors.success
        )
        labels.addView(connectionStatus)
        header.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(iconButton("⚙", "Settings") { showSettings() })
        root.addView(header)

        // Companion Switcher Row
        switcherRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(4))
        }
        renderCompanionSwitcher()
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(switcherRow)
        })

        // Chat Messages Area
        scroll = ScrollView(this).apply { isFillViewport = true }
        messages = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        scroll.addView(messages)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(4)
            }
        )

        // Quick Action Pills (Photo AI, Tap to Talk, Care, Good Night, Apps)
        val tools = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(8))
        }
        tools.addView(pillButton("🎙 Tap to Talk", highlight = true) { startVoiceInput() })
        tools.addView(pillButton("📷 Photo AI") { chooseImage() })
        tools.addView(pillButton("📸 Camera") { captureImage() })
        tools.addView(pillButton("⏰ Care") { showAlarmDialog() })
        tools.addView(pillButton("🌙 Good Night") {
            input.setText("Good night, ${activeCompanion.name}")
            sendMessage()
        })
        tools.addView(pillButton("▦ Apps") { showAppPicker() })
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tools)
        })

        // Neon Composer Bar
        val composer = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBorder(MayaColors.surface, MayaColors.neonGlow, dp(24), dp(1))
            setPadding(dp(12), dp(4), dp(6), dp(4))
        }
        input = EditText(this).apply {
            hint = "Message ${activeCompanion.name}…"
            setHintTextColor(MayaColors.muted)
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 4
            setPadding(dp(8), dp(9), dp(6), dp(9))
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
        composer.addView(iconButton("➤", "Send") { sendMessage() })
        root.addView(composer)
        setContentView(root)
    }

    private fun renderCompanionSwitcher() {
        switcherRow.removeAllViews()
        companions.forEach { companion ->
            val selected = companion.name == activeCompanion.name
            val chip = TextView(this).apply {
                text = companion.name
                textSize = 12f
                setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (selected) Color.WHITE else MayaColors.muted)
                background = if (selected) {
                    roundedBorder(MayaColors.userBubble, MayaColors.accent, dp(16), dp(1))
                } else {
                    roundedBorder(MayaColors.surface, MayaColors.surface, dp(16), dp(1))
                }
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setOnClickListener {
                    activeCompanion = companion
                    companionTitle.text = companion.name
                    companionSubtitle.text = companion.role
                    input.hint = "Message ${companion.name}…"
                    renderCompanionSwitcher()
                    toast("${companion.name} active 💜")
                }
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) }
            }
            switcherRow.addView(chip)
        }
    }

    private fun sendMessage() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.text.clear()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)

        val currentName = userName()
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
                reply("Personal memory is turned off. Enable it in Settings before asking me to save a detail, $currentName.")
                return
            }
            val detail = rememberRequest.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            darkDialog()
                .setTitle("Save this memory?")
                .setMessage("Maya will keep this detail encrypted on this device and use it as context in future chats:\n\n$detail")
                .setNegativeButton("Don't save") { _, _ -> reply("I won’t save that detail, $currentName. 💜") }
                .setPositiveButton("Save") { _, _ ->
                    try {
                        preferences.saveMemory(detail)
                        reply("I’ve saved that for you, $currentName. You can review or delete it in Settings → Manage personal memories.")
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
                if (!preferences.personalMemoryEnabled) "Personal memory is off, $currentName. I’m not using saved personal details."
                else if (savedMemories.isEmpty()) "I don’t have any saved personal details yet, $currentName."
                else "Here’s what you asked me to remember:\n" + savedMemories.joinToString("\n") { "• ${it.text}" }
            )
            return
        }
        val action = MayaActions.resolve(this, text)
        if (action != null) {
            if (!featureEnabled(MayaFeature.PHONE_ACTIONS)) {
                reply("App launching and reminders are disabled in Settings, $currentName.")
            } else {
                darkDialog()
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
                    "I can’t analyze images while offline, $currentName. Enable an AI provider in Settings and try again."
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
        AiProviderClient.send(config, context, text, image, approvedMemories, userAddress = currentName) { result ->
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
        connectionStatus.text = if (preferences.offline) "Offline mode · ready" else "Ready · ${preferences.provider}"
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
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "maya-reply")
            }
        }
    }

    private fun addMessage(text: String, fromMaya: Boolean) {
        val speaker = if (fromMaya) {
            activeCompanion.name.uppercase(Locale.getDefault())
        } else {
            userName().uppercase(Locale.getDefault())
        }
        val bubble = TextView(this).apply {
            this.text = "$speaker  ·  $text"
            textSize = 14.5f
            setTextColor(if (fromMaya) MayaColors.text else Color.WHITE)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = if (fromMaya) {
                roundedBorder(MayaColors.mayaBubble, 0x44D6A8FF, dp(18), dp(1))
            } else {
                roundedBorder(MayaColors.userBubble, MayaColors.accent, dp(18), dp(1))
            }
        }
        val row = LinearLayout(this).apply {
            gravity = if (fromMaya) Gravity.START else Gravity.END
            setPadding(0, dp(5), 0, dp(5))
            addView(bubble, LinearLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.82f).toInt(), -2))
        }
        messages.addView(row)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun restoreHistory() {
        try {
            preferences.history().forEach { addMessage(it.text, it.role == "assistant") }
            if (messages.childCount == 0) {
                addMessage("Hello ${userName()}! 💜 I’m ${activeCompanion.name}, ready whenever you need me. Chat in Hindi, English, or Hinglish.", true)
            }
        } catch (exception: Exception) {
            showError(exception.message ?: "Could not restore saved conversations.")
        }
    }

    private fun showSettings() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(10))
            setBackgroundColor(MayaColors.background)
        }
        val featureToggles = linkedMapOf<String, CheckBox>()
        fun addFeature(feature: String, title: String, defaultEnabled: Boolean = true) {
            val checkbox = toggle(title, preferences.featureEnabled(feature, defaultEnabled))
            featureToggles[feature] = checkbox
            content.addView(checkbox)
        }

        // User Address / Nickname Field
        content.addView(label("Maya tumhe kya bulaye? (e.g. Boss, Sir, Pradip)", 14f, MayaColors.accent, true))
        val userAddressInput = EditText(this).apply {
            hint = "Boss / Sir / Apna naam"
            setTextColor(Color.WHITE)
            setHintTextColor(MayaColors.muted)
            setSingleLine(true)
            setText(MayaUserPrefs.getUserAddress(this@MayaActivity))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBorder(MayaColors.surface, MayaColors.neonGlow, dp(10), dp(1))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(4)
                bottomMargin = dp(12)
            }
        }
        content.addView(userAddressInput)

        val provider = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MayaActivity,
                android.R.layout.simple_spinner_dropdown_item,
                ProviderDefaults.providers
            )
            setSelection(ProviderDefaults.providers.indexOf(preferences.provider).coerceAtLeast(0))
        }
        content.addView(label("AI provider", 14f, MayaColors.accent, true))
        content.addView(provider)
        content.addView(toggle("Offline basic assistant", preferences.offline).also { offlineToggle = it })
        content.addView(toggle("Save chat history on this device", preferences.remember).also { historyToggle = it })
        content.addView(toggle("Speak replies using on-device text-to-speech", preferences.voiceEnabled).also { ttsToggle = it })
        content.addView(label("Speech recognition language", 14f, MayaColors.accent, true))
        val languageSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MayaActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Auto detect", "Hindi", "English (India)", "Hinglish")
            )
            setSelection(listOf("auto", "hi-IN", "en-IN", "hinglish").indexOf(preferences.speechLanguage).coerceAtLeast(0))
        }
        content.addView(languageSpinner)
        content.addView(label("Optional modules", 14f, MayaColors.accent, true))
        addFeature(MayaFeature.AI_PROVIDERS, "Online AI providers", true)
        addFeature(MayaFeature.VOICE, "Voice input and local speech output", true)
        addFeature(MayaFeature.VISION, "Camera and image understanding", true)
        addFeature(MayaFeature.PHONE_ACTIONS, "App launching and reminders", true)
        addFeature(MayaFeature.CLOUD_BACKUP, "Encrypted backup and restore", true)
        addFeature(MayaFeature.UPDATES, "Version and APK update checks", true)
        addFeature(MayaFeature.PERSONAL_MEMORY, "Use approved personal memories in chat", false)
        addFeature(MayaFeature.WAKE_WORD, "Hey Maya on-device wake phrase (higher battery use)", false)

        fun settingsAction(text: String, onClick: () -> Unit) = Button(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            background = roundedBorder(MayaColors.surface, MayaColors.neonGlow, dp(12), dp(1))
            val lp = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            layoutParams = lp
            setOnClickListener { onClick() }
        }

        content.addView(settingsAction("Wake phrase privacy and battery details") {
            darkDialog()
                .setTitle("Optional foreground listening")
                .setMessage("When enabled, MAYA keeps the microphone active and uses Android's on-device speech recognizer on Android 12 or newer. This is not a low-power hardware detector and can use more battery. A persistent notification provides a Stop control.")
                .setPositiveButton("OK", null)
                .show()
        })
        content.addView(settingsAction("API key, model, and endpoint…") {
            if (featureToggles[MayaFeature.AI_PROVIDERS]?.isChecked == true) {
                showProviderSettings(ProviderDefaults.providers[provider.selectedItemPosition])
            } else showError("Enable Online AI providers first.")
        })
        content.addView(settingsAction("Test provider connection") {
            if (offlineToggle.isChecked || featureToggles[MayaFeature.AI_PROVIDERS]?.isChecked != true) {
                showError("Turn off offline mode to test the selected provider.")
            } else {
                testProvider(ProviderDefaults.providers[provider.selectedItemPosition])
            }
        })
        content.addView(settingsAction("Manage personal memories") { showMemoryManager() })
        content.addView(settingsAction("View saved chat history") { showSavedHistory() })
        content.addView(settingsAction("Export encrypted history and memories") {
            if (featureToggles[MayaFeature.CLOUD_BACKUP]?.isChecked == true) promptBackupPassphrase(export = true)
            else showError("Enable encrypted backup and restore first.")
        })
        content.addView(settingsAction("Import encrypted history and memories") {
            if (featureToggles[MayaFeature.CLOUD_BACKUP]?.isChecked == true) promptBackupPassphrase(export = false)
            else showError("Enable encrypted backup and restore first.")
        })
        content.addView(settingsAction("Check for updates") {
            if (featureToggles[MayaFeature.UPDATES]?.isChecked == true) checkUpdates()
            else showError("Enable version and APK update checks first.")
        })
        content.addView(settingsAction("Clear saved conversations") {
            darkDialog()
                .setMessage("Delete saved conversation history from this device?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete") { _, _ ->
                    preferences.clearHistory()
                    messages.removeAllViews()
                    addMessage("Your saved conversation has been cleared, ${userName()}.", true)
                }.show()
        })

        val scrollableContent = ScrollView(this).apply {
            setBackgroundColor(MayaColors.background)
            addView(content)
        }
        darkDialog()
            .setTitle("Maya settings")
            .setView(scrollableContent)
            .setNegativeButton("Close", null)
            .setPositiveButton("Save") { _, _ ->
                MayaUserPrefs.saveUserAddress(this, userAddressInput.text.toString())
                greetingTitle.text = "Hello, ${userName()} ✨"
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
                connectionStatus.text = if (preferences.offline) "Offline mode · ready" else "Ready · ${preferences.provider}"
                toast("Settings saved! Ab Maya tumhe '${userName()}' bulayegi.")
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
        darkDialog()
            .setTitle("Enable Hey Maya?")
            .setMessage("MAYA will continuously use the microphone while this foreground service is active. Battery use may increase. A persistent notification includes a Stop button. Enable listening now?")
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
                        darkDialog()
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
        memoryDialog = darkDialog()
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
            setTextColor(Color.WHITE)
            setHintTextColor(MayaColors.muted)
            minLines = 2
            maxLines = 5
            setText(memory?.text.orEmpty())
        }
        darkDialog()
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
        val currentName = userName().uppercase(Locale.getDefault())
        val content = if (history.isEmpty()) {
            "No saved chat history. Turn on “Save chat history on this device” in Settings to keep future conversations."
        } else {
            history.joinToString("\n\n") {
                "${if (it.role == "assistant") "MAYA" else currentName}: ${it.text}"
            }
        }
        darkDialog()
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
        darkDialog()
            .setTitle("Choose an app")
            .setItems(names) { _, index ->
                val info = apps[index].activityInfo
                val launch = packageManager.getLaunchIntentForPackage(info.packageName)
                if (launch == null || launch.resolveActivity(packageManager) == null) {
                    showError("${names[index]} is no longer available.")
                } else {
                    darkDialog()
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
            setTextColor(Color.WHITE)
            setHintTextColor(MayaColors.muted)
            setSingleLine(true)
            setText(preferences.model(name))
        }
        val key = EditText(this).apply {
            hint = "API key (encrypted with Android Keystore)"
            setTextColor(Color.WHITE)
            setHintTextColor(MayaColors.muted)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setText(preferences.apiKey(name))
        }
        val endpoint = EditText(this).apply {
            hint = "Optional custom HTTPS endpoint"
            setTextColor(Color.WHITE)
            setHintTextColor(MayaColors.muted)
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
        darkDialog()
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
        AiProviderClient.send(config, emptyList(), "Reply only: connection successful", null, userAddress = userName()) { result ->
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
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to ${activeCompanion.name}")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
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
        try {
            startActivityForResult(intent, REQUEST_SPEECH)
        } catch (_: ActivityNotFoundException) {
            showError("No speech recognition service is available.")
        }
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
        toast("Image attached. Ask ${activeCompanion.name} about it, then send.")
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
        val title = EditText(this).apply {
            hint = "Reminder title"
            setTextColor(Color.WHITE)
            setHintTextColor(MayaColors.muted)
            setSingleLine(true)
        }
        val hour = EditText(this).apply {
            hint = "Hour (0–23)"
            setTextColor(Color.WHITE)
            setHintTextColor(MayaColors.muted)
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val minute = EditText(this).apply {
            hint = "Minute (0–59)"
            setTextColor(Color.WHITE)
            setHintTextColor(MayaColors.muted)
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, dp(20), 0)
            addView(title)
            addView(hour)
            addView(minute)
        }
        darkDialog()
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
                    else darkDialog()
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
            setTextColor(Color.WHITE)
            setHintTextColor(MayaColors.muted)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        darkDialog()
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
                        darkDialog()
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
                        darkDialog()
                            .setTitle("Install MAYA ${release.version}?")
                            .setMessage("Android's package installer will verify the APK signature and show its own final confirmation.")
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
            darkDialog()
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

    @Suppress("DEPRECATION")
    private fun darkDialog() = AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)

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

    private fun iconButton(text: String, description: String, action: () -> Unit) =
        TextView(this).apply {
            this.text = text
            contentDescription = description
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(MayaColors.accent)
            background = roundedBorder(MayaColors.surface, MayaColors.neonGlow, dp(18), dp(1))
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(42)).apply { marginStart = dp(6) }
        }

    private fun pillButton(text: String, highlight: Boolean = false, action: () -> Unit) =
        TextView(this).apply {
            this.text = text
            textSize = 12.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(if (highlight) Color.WHITE else MayaColors.silver)
            background = if (highlight) {
                roundedBorder(MayaColors.userBubble, MayaColors.accent, dp(18), dp(1))
            } else {
                roundedBorder(MayaColors.surface, MayaColors.neonGlow, dp(18), dp(1))
            }
            setPadding(dp(14), dp(9), dp(14), dp(9))
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) }
        }

    private fun roundedBorder(fill: Int, stroke: Int, radius: Int, strokeWidth: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius.toFloat()
        setStroke(strokeWidth, stroke)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun showError(message: String) {
        darkDialog().setTitle("MAYA").setMessage(message).setPositiveButton("OK", null).show()
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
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
            if (requestCode == REQUEST_EXPORT || requestCode == REQUEST_IMPORT) {
                backupPassphrase?.fill('\u0000')
                backupPassphrase = null
            }
            return
        }
        when (requestCode) {
            REQUEST_SPEECH -> data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()?.let { input.setText(it); sendMessage() }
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
    }
}
