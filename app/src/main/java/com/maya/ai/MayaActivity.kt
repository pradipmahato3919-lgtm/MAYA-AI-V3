package com.maya.ai

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.util.Locale

class MayaActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var preferences: MayaPreferences
    private lateinit var messages: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var header: LinearLayout
    private lateinit var greetingTitle: TextView
    private lateinit var companionTitle: TextView
    private lateinit var statusText: TextView
    private lateinit var tts: TextToSpeech
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ttsReady = false
    private var activeName = "MAYA AI 3"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = MayaPreferences(this)
        tts = TextToSpeech(this, this)
        buildScreen()
        restoreHistory()
    }

    private fun userName(): String =
        getSharedPreferences("maya_user", Context.MODE_PRIVATE).getString("name", "Dost") ?: "Dost"

    private fun saveUserName(name: String) {
        getSharedPreferences("maya_user", Context.MODE_PRIVATE)
            .edit()
            .putString("name", name.trim().ifEmpty { "Dost" })
            .apply()
    }

    private fun buildScreen() {
        val currentCompanion = MayaCompanions.byName(activeName)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(MayaColors.background, 0xFF1A103D.toInt(), 0xFF0E0924.toInt())
            )
        }

        // Top Header
        header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBorder(MayaColors.surface, currentCompanion.glowColor, dp(22))
        }
        header.addView(MayaAvatarView(this), LinearLayout.LayoutParams(dp(56), dp(56)))
        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        greetingTitle = label("Hello, ${userName()} ✨", 12f, MayaColors.silver, true)
        companionTitle = label(currentCompanion.name, 19f, currentCompanion.glowColor, true)
        statusText = label(
            if (preferences.offline) "Offline mode" else currentCompanion.tagline,
            11f,
            MayaColors.success
        )
        labels.addView(greetingTitle)
        labels.addView(companionTitle)
        labels.addView(statusText)
        header.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(iconButton("⚙") { showSettings() })
        root.addView(header)

        // Companion Switcher (5 Girls with colors, tagline & voice)
        val row = LinearLayout(this).apply { setPadding(0, dp(8), 0, dp(4)) }
        MayaCompanions.all.forEach { companion ->
            row.addView(pillButton(companion.name) {
                activeName = companion.name
                companionTitle.text = companion.name
                companionTitle.setTextColor(companion.glowColor)
                header.background = roundedBorder(MayaColors.surface, companion.glowColor, dp(22))
                statusText.text = if (preferences.offline) "Offline mode" else companion.tagline
                input.hint = "Message ${companion.name}…"
                toast("${companion.name} active 💜")
            })
        }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        })

        // Chat Area
        scroll = ScrollView(this).apply { isFillViewport = true }
        messages = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        scroll.addView(messages)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Quick Tools
        val tools = LinearLayout(this).apply { setPadding(0, dp(6), 0, dp(6)) }
        tools.addView(pillButton("🎙 Tap to Talk", true) { startVoiceInput() })
        tools.addView(pillButton("🌙 Good Night") {
            input.setText("Good night, $activeName")
            sendMessage()
        })
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tools)
        })

        // Composer
        val composer = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBorder(MayaColors.surface, MayaColors.neonGlow, dp(24))
            setPadding(dp(12), dp(4), dp(6), dp(4))
        }
        input = EditText(this).apply {
            hint = "Message $activeName…"
            setHintTextColor(MayaColors.muted)
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_SEND) {
                    sendMessage()
                    true
                } else false
            }
        }
        composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(iconButton("➤") { sendMessage() })
        root.addView(composer)
        setContentView(root)
    }

    private fun sendMessage() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.text.clear()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)

        val currentName = userName()
        addMessage(text, false)
        val context = preferences.history()
        if (preferences.remember) preferences.append(ChatMessage("user", text))

        val config = try {
            preferences.config()
        } catch (e: Exception) {
            showError(e.message ?: "Settings error")
            return
        }
        if (config == null) {
            reply(OfflineAssistant.reply(text))
            return
        }

        statusText.text = "Connecting to ${config.provider}…"
        AiProviderClient.send(config, context, text, null, emptyList(), userAddress = currentName) { result ->
            mainHandler.post {
                result.fold(
                    onSuccess = ::reply,
                    onFailure = {
                        statusText.text = "Error"
                        showError("${config.provider}: ${it.message}")
                    }
                )
            }
        }
    }

    private fun reply(text: String) {
        val companion = MayaCompanions.byName(activeName)
        addMessage(text, true)
        if (preferences.remember) preferences.append(ChatMessage("assistant", text))
        statusText.text = if (preferences.offline) "Offline mode" else companion.tagline
        if (preferences.voiceEnabled && ttsReady) {
            val locale = if (text.any { it in '\u0900'..'\u097F' }) Locale("hi", "IN") else Locale.US
            val voice = tts.voices.orEmpty().firstOrNull {
                !it.isNetworkConnectionRequired && it.locale.language == locale.language
            }
            if (voice != null) {
                tts.voice = voice
                tts.setPitch(companion.pitch)
                tts.setSpeechRate(companion.speed)
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "maya")
            }
        }
    }

    private fun addMessage(text: String, fromMaya: Boolean) {
        val speaker = if (fromMaya) activeName.uppercase() else userName().uppercase()
        val bubble = TextView(this).apply {
            this.text = "$speaker · $text"
            textSize = 14.5f
            setTextColor(if (fromMaya) MayaColors.text else Color.WHITE)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = roundedBorder(
                if (fromMaya) MayaColors.mayaBubble else MayaColors.userBubble,
                if (fromMaya) MayaCompanions.byName(activeName).glowColor else MayaColors.accent,
                dp(16)
            )
        }
        messages.addView(LinearLayout(this).apply {
            gravity = if (fromMaya) Gravity.START else Gravity.END
            setPadding(0, dp(4), 0, dp(4))
            addView(bubble, LinearLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.8f).toInt(), -2))
        })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun restoreHistory() {
        preferences.history().forEach { addMessage(it.text, it.role == "assistant") }
        if (messages.childCount == 0) {
            addMessage("Hello ${userName()}! 💜 Main $activeName hoon.", true)
        }
    }

    private fun showSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        box.addView(label("Maya tumhe kya bulaye?", 14f, MayaColors.accent, true))
        val nameInput = EditText(this).apply {
            setText(userName())
            setTextColor(Color.WHITE)
            setSingleLine(true)
        }
        box.addView(nameInput)

        val provider = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MayaActivity,
                android.R.layout.simple_spinner_dropdown_item,
                ProviderDefaults.providers
            )
            setSelection(ProviderDefaults.providers.indexOf(preferences.provider).coerceAtLeast(0))
        }
        box.addView(label("AI Provider", 14f, MayaColors.accent, true))
        box.addView(provider)
        val offlineCheck = CheckBox(this).apply {
            text = "Offline mode"
            setTextColor(Color.WHITE)
            isChecked = preferences.offline
        }
        val voiceCheck = CheckBox(this).apply {
            text = "Speak replies (TTS)"
            setTextColor(Color.WHITE)
            isChecked = preferences.voiceEnabled
        }
        box.addView(offlineCheck)
        box.addView(voiceCheck)

        box.addView(Button(this).apply {
            text = "API Key & Model Setup"
            setOnClickListener { showProviderSetup(ProviderDefaults.providers[provider.selectedItemPosition]) }
        })

        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("Maya Settings")
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Close", null)
            .setPositiveButton("Save") { _, _ ->
                saveUserName(nameInput.text.toString())
                greetingTitle.text = "Hello, ${userName()} ✨"
                preferences.provider = ProviderDefaults.providers[provider.selectedItemPosition]
                preferences.offline = offlineCheck.isChecked
                preferences.voiceEnabled = voiceCheck.isChecked
                statusText.text = if (preferences.offline) "Offline mode" else MayaCompanions.byName(activeName).tagline
                toast("Saved! Ab Maya tumhe '${userName()}' bulayegi.")
            }.show()
    }

    private fun showProviderSetup(name: String) {
        val model = EditText(this).apply {
            hint = "Model"
            setText(preferences.model(name))
            setTextColor(Color.WHITE)
        }
        val key = EditText(this).apply {
            hint = "API Key"
            setText(preferences.apiKey(name))
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
            addView(model)
            addView(key)
        }
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("$name Setup")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                preferences.saveProvider(name, model.text.toString().trim(), key.text.toString().trim(), "")
                toast("$name saved!")
            }.show()
    }

    private fun startVoiceInput() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 20)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
        }
        try {
            startActivityForResult(intent, 21)
        } catch (_: ActivityNotFoundException) {
            showError("Speech recognition unavailable")
        }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 21 && resultCode == RESULT_OK) {
            data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
                input.setText(it)
                sendMessage()
            }
        }
    }

    override fun onDestroy() {
        if (::tts.isInitialized) tts.shutdown()
        super.onDestroy()
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun iconButton(text: String, action: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 18f
        gravity = Gravity.CENTER
        setTextColor(MayaColors.accent)
        background = roundedBorder(MayaColors.surface, MayaColors.neonGlow, dp(16))
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(6) }
    }

    private fun pillButton(text: String, highlight: Boolean = false, action: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(if (highlight) Color.WHITE else MayaColors.silver)
        background = roundedBorder(
            if (highlight) MayaColors.userBubble else MayaColors.surface,
            MayaColors.neonGlow,
            dp(16)
        )
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) }
    }

    private fun roundedBorder(fill: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius.toFloat()
        setStroke(dp(1), stroke)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
    private fun showError(m: String) = AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
        .setTitle("MAYA")
        .setMessage(m)
        .setPositiveButton("OK", null)
        .show()
}
