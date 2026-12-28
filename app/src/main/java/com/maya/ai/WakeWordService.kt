package com.maya.ai

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class WakeWordService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var preferences: MayaPreferences
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var retryDelayMs = INITIAL_RETRY_MS

    override fun onCreate() {
        super.onCreate()
        preferences = MayaPreferences(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMonitoring()
            return START_NOT_STICKY
        }
        if (!canListen()) {
            preferences.setFeatureEnabled(MayaFeature.WAKE_WORD, false)
            stopSelf()
            return START_NOT_STICKY
        }
        listening = true
        try {
            val notification = monitoringNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            startRecognition()
        } catch (_: SecurityException) {
            stopAfterFailure("Microphone or notification permission was revoked.")
        } catch (_: IllegalStateException) {
            stopAfterFailure("On-device speech recognition could not start.")
        }
        return START_NOT_STICKY
    }

    private fun canListen(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this) &&
            preferences.featureEnabled(MayaFeature.WAKE_WORD, false)

    private fun startRecognition() {
        if (!listening) return
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
                setRecognitionListener(listener)
            }
        }
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            when (preferences.speechLanguage) {
                "hi-IN" -> putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                "en-IN" -> putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                "hinglish" -> {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                    putExtra("android.speech.extra.LANGUAGE_SWITCH_ALLOWED", true)
                }
                else -> {
                    putExtra("android.speech.extra.LANGUAGE_DETECTION_ALLOWED", true)
                    putExtra("android.speech.extra.LANGUAGE_SWITCH_ALLOWED", true)
                }
            }
        }
        try {
            recognizer?.startListening(request)
        } catch (_: SecurityException) {
            stopAfterFailure("Microphone permission is no longer available.")
        } catch (_: IllegalStateException) {
            scheduleRestart()
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            retryDelayMs = INITIAL_RETRY_MS
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            scheduleRestart()
        }

        override fun onResults(results: Bundle?) {
            if (handleRecognition(results)) return
            retryDelayMs = INITIAL_RETRY_MS
            handler.postDelayed({ startRecognition() }, NORMAL_RESTART_MS)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            handleRecognition(partialResults)
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun handleRecognition(bundle: Bundle?): Boolean {
        if (!listening) return false
        val results = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        for (transcript in results) {
            val match = WAKE_PHRASE.find(transcript) ?: continue
            val command = transcript.substring(match.range.last + 1)
                .trim()
                .trimStart(',', '.', ':', ';', '-', ' ')
            deliverCommand(command)
            return true
        }
        return false
    }

    private fun deliverCommand(command: String) {
        if (!listening) return
        listening = false
        handler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        preferences.setFeatureEnabled(MayaFeature.WAKE_WORD, false)

        val intent = Intent(this, MayaActivity::class.java)
            .putExtra(EXTRA_WAKE_COMMAND, command)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openMaya = PendingIntent.getActivity(
            this,
            FOLLOW_UP_REQUEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        notificationManager().notify(
            FOLLOW_UP_NOTIFICATION_ID,
            followUpNotification(openMaya)
        )
        stopForeground(true)
        stopSelf()
    }

    private fun scheduleRestart() {
        if (!listening) return
        destroyRecognizer()
        handler.removeCallbacksAndMessages(null)
        val delay = retryDelayMs
        retryDelayMs = (retryDelayMs * 2).coerceAtMost(MAX_RETRY_MS)
        handler.postDelayed({ startRecognition() }, delay)
    }

    private fun destroyRecognizer() {
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
    }

    private fun stopAfterFailure(message: String) {
        listening = false
        preferences.setFeatureEnabled(MayaFeature.WAKE_WORD, false)
        handler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        stopForeground(true)
        stopSelf()
        notificationManager().notify(
            FOLLOW_UP_NOTIFICATION_ID,
            failureNotification(message)
        )
    }

    private fun stopMonitoring() {
        listening = false
        preferences.setFeatureEnabled(MayaFeature.WAKE_WORD, false)
        handler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        stopForeground(true)
        stopSelf()
    }

    private fun monitoringNotification(): Notification {
        val stopIntent = Intent(this, WakeWordService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this,
            STOP_REQUEST,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = Intent(this, MayaActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            OPEN_REQUEST,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return notificationBuilder()
            .setContentTitle("Hey Maya is on")
            .setContentText("On-device listening is active · higher battery use")
            .setContentIntent(openPending)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Stop listening",
                    stopPending
                ).build()
            )
            .build()
    }

    private fun followUpNotification(openPending: PendingIntent) =
        notificationBuilder()
            .setContentTitle("Maya heard you")
            .setContentText("Tap to review your request. It has not been sent.")
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()

    private fun failureNotification(message: String) =
        notificationBuilder()
            .setContentTitle("Hey Maya stopped")
            .setContentText(message)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()

    private fun notificationBuilder(): Notification.Builder {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(Notification.PRIORITY_LOW)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Hey Maya listening",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Visible control for user-enabled on-device wake phrase detection."
                setShowBadge(false)
            }
            notificationManager().createNotificationChannel(channel)
        }
    }

    private fun notificationManager() =
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override fun onDestroy() {
        listening = false
        handler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.maya.ai.action.STOP_WAKE_WORD"
        const val EXTRA_WAKE_COMMAND = "com.maya.ai.extra.WAKE_COMMAND"

        private const val CHANNEL_ID = "maya_wake_word"
        private const val NOTIFICATION_ID = 8201
        private const val FOLLOW_UP_NOTIFICATION_ID = 8202
        private const val STOP_REQUEST = 8203
        private const val OPEN_REQUEST = 8204
        private const val FOLLOW_UP_REQUEST = 8205
        private const val INITIAL_RETRY_MS = 1_000L
        private const val NORMAL_RESTART_MS = 500L
        private const val MAX_RETRY_MS = 30_000L
        private val WAKE_PHRASE = Regex("(?i)\\bhey[\\s,]+maya\\b|हे[\\s,]+माया")
    }
}
