package com.maya.ai.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.maya.ai.assistant.HindiSpeechOutput
import java.util.Locale
import java.util.UUID

enum class VoiceEngineState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR,
}

data class VoiceEngineStatus(
    val state: VoiceEngineState = VoiceEngineState.IDLE,
    val message: String = "Voice is off. Microphone is not active.",
)

interface VoiceEngineListener {
    fun onStatusChanged(status: VoiceEngineStatus)
    fun onRecognizedText(text: String)
}

class NativeVoiceEngine(context: Context) : AutoCloseable, HindiSpeechOutput {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private var listener: VoiceEngineListener? = null
    private var recognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitializing = false
    private var onDeviceSpeechVoiceAvailable = false
    private var pendingSpeech: String? = null
    private var activeUtteranceId: String? = null
    private var closed = false
    private var audioFocusHeld = false
    private var status = VoiceEngineStatus()
    private var voiceDescription = "Hindi system voice will be selected when available."

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        if (focusChange < 0) {
            mainHandler.post {
                recognizer?.let { activeRecognizer ->
                    recognizer = null
                    activeRecognizer.cancel()
                    activeRecognizer.destroy()
                }
                textToSpeech?.stop()
                abandonAudioFocus()
                publish(VoiceEngineState.IDLE, "Voice stopped because audio focus changed.")
            }
        }
    }

    private val audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(audioAttributes)
        .setOnAudioFocusChangeListener(audioFocusListener, mainHandler)
        .build()

    fun setListener(newListener: VoiceEngineListener?) {
        listener = newListener
        newListener?.onStatusChanged(status)
    }

    fun startListening() {
        if (closed) return
        stopSpeaking()
        releaseRecognizer(cancel = true)

        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            publish(VoiceEngineState.ERROR, "Android speech recognition is unavailable on this device.")
            return
        }
        if (!requestAudioFocus()) {
            publish(VoiceEngineState.ERROR, "Audio focus is unavailable. Try listening again.")
            return
        }

        val activeRecognizer = try {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        } catch (_: IllegalStateException) {
            abandonAudioFocus()
            publish(VoiceEngineState.ERROR, "Android speech recognition could not be started.")
            return
        } catch (_: SecurityException) {
            abandonAudioFocus()
            publish(VoiceEngineState.ERROR, "Microphone access is not available. Check app permissions.")
            return
        }
        recognizer = activeRecognizer
        activeRecognizer.setRecognitionListener(createRecognitionListener(activeRecognizer))

        try {
            activeRecognizer.startListening(createRecognitionIntent())
            publish(VoiceEngineState.LISTENING, "Listening now. Tap Stop when you are finished.")
        } catch (_: IllegalStateException) {
            releaseRecognizer(cancel = true)
            abandonAudioFocus()
            publish(VoiceEngineState.ERROR, "Android speech recognition is busy. Try again.")
        } catch (_: SecurityException) {
            releaseRecognizer(cancel = true)
            abandonAudioFocus()
            publish(VoiceEngineState.ERROR, "Microphone access is not available. Check app permissions.")
        }
    }

    fun stopListening() {
        releaseRecognizer(cancel = true)
        abandonAudioFocus()
        if (status.state == VoiceEngineState.LISTENING || status.state == VoiceEngineState.THINKING) {
            publish(VoiceEngineState.IDLE, "Listening stopped. No audio is stored by MAYA.")
        }
    }

    fun prepareSpeech() {
        if (!closed) initializeTextToSpeech()
    }

    override fun speak(text: String) {
        if (closed || text.isBlank()) return
        pendingSpeech = text
        initializeTextToSpeech()
        if (ttsReady) speakPendingText()
    }

    fun setThinking(message: String = "Thinking…") {
        if (!closed) publish(VoiceEngineState.THINKING, message)
    }

    fun setIdle(message: String = "Ready. Microphone is not active.") {
        if (!closed) publish(VoiceEngineState.IDLE, message)
    }

    fun setError(message: String) {
        if (!closed) publish(VoiceEngineState.ERROR, message)
    }

    override fun stop() {
        releaseRecognizer(cancel = true)
        pendingSpeech = null
        activeUtteranceId = null
        textToSpeech?.stop()
        abandonAudioFocus()
        publish(VoiceEngineState.IDLE, "Voice stopped. Microphone is not active.")
    }

    fun disable() {
        stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        ttsReady = false
        ttsInitializing = false
        onDeviceSpeechVoiceAvailable = false
    }

    override fun close() {
        if (closed) return
        releaseRecognizer(cancel = true)
        pendingSpeech = null
        activeUtteranceId = null
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        ttsReady = false
        ttsInitializing = false
        abandonAudioFocus()
        listener = null
        closed = true
    }

    private fun createRecognitionIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED, true)
            } else {
                val systemLanguage = Locale.getDefault()
                val language = if (systemLanguage.language == "hi" || systemLanguage.language == "en") {
                    systemLanguage.toLanguageTag()
                } else {
                    HINDI_LOCALE.toLanguageTag()
                }
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            }
        }

    private fun createRecognitionListener(activeRecognizer: SpeechRecognizer) =
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (recognizer !== activeRecognizer) return
                publish(
                    VoiceEngineState.LISTENING,
                    "Listening. Hindi, English and Hinglish recognition depend on your Android speech service.",
                )
            }

            override fun onBeginningOfSpeech() {
                if (recognizer !== activeRecognizer) return
                publish(VoiceEngineState.LISTENING, "Listening…")
            }

            override fun onRmsChanged(rmsdB: Float) = Unit

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                if (recognizer !== activeRecognizer) return
                abandonAudioFocus()
                publish(VoiceEngineState.THINKING, "Recognizing speech…")
            }

            override fun onError(error: Int) {
                if (recognizer !== activeRecognizer) return
                recognizer = null
                activeRecognizer.destroy()
                abandonAudioFocus()
                publish(VoiceEngineState.ERROR, recognitionErrorMessage(error))
            }

            override fun onResults(results: Bundle?) {
                if (recognizer !== activeRecognizer) return
                recognizer = null
                activeRecognizer.destroy()
                abandonAudioFocus()
                val recognized = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                if (recognized.isNullOrEmpty()) {
                    publish(VoiceEngineState.ERROR, "No speech was recognized. Tap Listen to try again.")
                } else {
                    publish(VoiceEngineState.THINKING, "MAYA is preparing a response…")
                    mainHandler.post {
                        if (!closed) listener?.onRecognizedText(recognized)
                    }
                }
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }

    private fun recognitionErrorMessage(error: Int): String =
        when (error) {
            SpeechRecognizer.ERROR_AUDIO -> "Microphone audio could not be processed."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                "Microphone permission is required. Enable it in Android app settings."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "The Android speech service could not be reached. Check the connection and try again."
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                "No speech was recognized. Tap Listen to try again."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Android speech recognition is busy. Try again."
            else -> "Speech recognition ended. Tap Listen to try again."
        }

    private fun initializeTextToSpeech() {
        if (ttsReady || ttsInitializing || closed) return
        ttsInitializing = true
        try {
            textToSpeech = TextToSpeech(appContext) { result ->
                mainHandler.post {
                    ttsInitializing = false
                    val engine = textToSpeech
                    if (closed || engine == null) return@post
                    if (result != TextToSpeech.SUCCESS) {
                        publish(VoiceEngineState.ERROR, "Android text-to-speech is unavailable.")
                        return@post
                    }
                    configureHindiVoice(engine)
                    engine.setAudioAttributes(audioAttributes)
                    engine.setOnUtteranceProgressListener(createUtteranceListener())
                    ttsReady = true
                    publish(VoiceEngineState.IDLE, voiceDescription)
                    speakPendingText()
                }
            }
        } catch (_: IllegalStateException) {
            ttsInitializing = false
            publish(VoiceEngineState.ERROR, "Android text-to-speech could not be initialized.")
        } catch (_: SecurityException) {
            ttsInitializing = false
            publish(VoiceEngineState.ERROR, "Android text-to-speech is blocked by device settings.")
        }
    }

    private fun configureHindiVoice(engine: TextToSpeech) {
        val onDeviceVoices = engine.voices.orEmpty().filterNot {
            it.isNetworkConnectionRequired
        }
        val hindiVoices = onDeviceVoices.filter {
            it.locale.language == HINDI_LOCALE.language &&
                (it.locale.country.isEmpty() || it.locale.country == HINDI_LOCALE.country)
        }
        val femaleVoice = hindiVoices.firstOrNull {
            it.name.contains("female", ignoreCase = true)
        }
        val localFemaleVoice = onDeviceVoices.firstOrNull {
            it.name.contains("female", ignoreCase = true)
        }
        val systemLanguageVoices = onDeviceVoices.filter {
            it.locale.language == Locale.getDefault().language
        }
        val selectedVoice = femaleVoice
            ?: hindiVoices.firstOrNull()
            ?: localFemaleVoice
            ?: systemLanguageVoices.firstOrNull()
            ?: onDeviceVoices.firstOrNull()

        if (selectedVoice == null) {
            voiceDescription = "No on-device system voice is installed. Text responses remain available."
            return
        }
        if (engine.setVoice(selectedVoice) != TextToSpeech.SUCCESS) {
            voiceDescription = "An on-device system voice could not be selected. Text responses remain available."
            return
        }
        onDeviceSpeechVoiceAvailable = true
        voiceDescription = when {
            femaleVoice != null -> "On-device Hindi female system voice selected."
            hindiVoices.isNotEmpty() ->
                "On-device Hindi system voice selected; voice gender depends on installed voices."
            else ->
                "No on-device Hindi voice is installed; using a local system voice."
        }
    }

    private fun createUtteranceListener() = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            mainHandler.post {
                if (!closed && utteranceId == activeUtteranceId) {
                    publish(VoiceEngineState.SPEAKING, "MAYA is speaking.")
                }
            }
        }

        override fun onDone(utteranceId: String?) {
            mainHandler.post {
                if (!closed && utteranceId == activeUtteranceId) {
                    activeUtteranceId = null
                    abandonAudioFocus()
                    publish(VoiceEngineState.IDLE, "Speech finished.")
                }
            }
        }

        @Deprecated("Deprecated in Android API; retained for API compatibility.")
        override fun onError(utteranceId: String?) {
            onSpeechError(utteranceId)
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            onSpeechError(utteranceId)
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
            mainHandler.post {
                if (!closed && utteranceId == activeUtteranceId) {
                    activeUtteranceId = null
                    abandonAudioFocus()
                    if (interrupted) publish(VoiceEngineState.IDLE, "Speech stopped.")
                }
            }
        }
    }

    private fun onSpeechError(utteranceId: String?) {
        mainHandler.post {
            if (!closed && utteranceId == activeUtteranceId) {
                activeUtteranceId = null
                abandonAudioFocus()
                publish(VoiceEngineState.ERROR, "Speech could not be played. Your text response is still available.")
            }
        }
    }

    private fun speakPendingText() {
        val engine = textToSpeech ?: return
        if (!ttsReady) return
        val text = pendingSpeech ?: return
        if (!onDeviceSpeechVoiceAvailable) {
            pendingSpeech = null
            publish(VoiceEngineState.ERROR, "No usable on-device system voice is available. Your text response is still available.")
            return
        }
        if (!requestAudioFocus()) {
            pendingSpeech = null
            publish(VoiceEngineState.ERROR, "Audio focus is unavailable. Your text response is still available.")
            return
        }
        pendingSpeech = null
        val utteranceId = UUID.randomUUID().toString()
        activeUtteranceId = utteranceId
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            activeUtteranceId = null
            abandonAudioFocus()
            publish(VoiceEngineState.ERROR, "Speech could not be started. Your text response is still available.")
        }
    }

    private fun stopSpeaking() {
        pendingSpeech = null
        activeUtteranceId = null
        textToSpeech?.stop()
        abandonAudioFocus()
    }

    private fun releaseRecognizer(cancel: Boolean) {
        val activeRecognizer = recognizer ?: return
        recognizer = null
        if (cancel) activeRecognizer.cancel()
        activeRecognizer.destroy()
    }

    private fun abandonAudioFocus() {
        if (audioFocusHeld) {
            audioManager.abandonAudioFocusRequest(audioFocusRequest)
            audioFocusHeld = false
        }
    }

    private fun requestAudioFocus(): Boolean {
        if (audioFocusHeld) return true
        audioFocusHeld =
            audioManager.requestAudioFocus(audioFocusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return audioFocusHeld
    }

    private fun publish(state: VoiceEngineState, message: String) {
        val nextStatus = VoiceEngineStatus(state, message)
        val update = {
            if (!closed) {
                status = nextStatus
                listener?.onStatusChanged(nextStatus)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) update() else mainHandler.post { update() }
    }

    private companion object {
        val HINDI_LOCALE = Locale.forLanguageTag("hi-IN")
    }
}
