package com.maya.ai

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maya.ai.assistant.ConversationMemory
import com.maya.ai.assistant.ConversationMessage
import com.maya.ai.assistant.ConversationRole
import com.maya.ai.assistant.EncryptedConversationMemory
import com.maya.ai.assistant.MemoryLoadResult
import com.maya.ai.assistant.MemoryWriteResult
import com.maya.ai.assistant.OfflineAssistantProvider
import com.maya.ai.assistant.ProviderConfigSaveResult
import com.maya.ai.assistant.ProviderId
import com.maya.ai.assistant.ProviderManager
import com.maya.ai.assistant.ProviderResult
import com.maya.ai.assistant.ProviderSettingsStore
import com.maya.ai.voice.NativeVoiceEngine
import com.maya.ai.voice.VoiceEngineListener
import com.maya.ai.voice.VoiceEngineState
import com.maya.ai.voice.VoiceEngineStatus

private const val PREFERENCES_NAME = "maya_preferences"
private const val PREFERRED_NAME_KEY = "preferred_name"
private const val VOICE_ENABLED_KEY = "voice_enabled"
private const val MAX_CONVERSATION_MESSAGES = 100

private val DeepBackground = Color(0xFF090817)
private val Panel = Color(0xFF151329)
private val PanelRaised = Color(0xFF1D1A38)
private val NeonBlue = Color(0xFF52D8FF)
private val SoftPurple = Color(0xFFB79CFF)
private val MutedText = Color(0xFFA8A5C3)

class MainActivity : ComponentActivity() {
    private lateinit var providerManager: ProviderManager
    private lateinit var voiceEngine: NativeVoiceEngine
    var isVoiceLifecycleActive = false
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        val conversationMemory = EncryptedConversationMemory(applicationContext)
        val providerSettings = ProviderSettingsStore(applicationContext)
        providerManager = ProviderManager(providerSettings)
        voiceEngine = NativeVoiceEngine(applicationContext)
        setContent {
            MayaApp(preferences, conversationMemory, providerSettings, providerManager, voiceEngine)
        }
    }

    override fun onResume() {
        super.onResume()
        isVoiceLifecycleActive = true
    }

    override fun onPause() {
        isVoiceLifecycleActive = false
        voiceEngine.stop()
        super.onPause()
    }

    override fun onDestroy() {
        providerManager.close()
        voiceEngine.close()
        super.onDestroy()
    }
}

@Composable
private fun MayaApp(
    preferences: SharedPreferences,
    conversationMemory: ConversationMemory,
    providerSettings: ProviderSettingsStore,
    providerManager: ProviderManager,
    voiceEngine: NativeVoiceEngine,
) {
    val context = LocalContext.current
    var savedName by remember {
        mutableStateOf(preferences.getString(PREFERRED_NAME_KEY, "").orEmpty())
    }
    var voiceEnabled by remember {
        mutableStateOf(preferences.getBoolean(VOICE_ENABLED_KEY, false))
    }
    var voiceStatus by remember { mutableStateOf(VoiceEngineStatus()) }
    var showMicrophoneDisclosure by remember { mutableStateOf(false) }
    var microphonePermissionDenied by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf(savedName) }
    var isSettingsOpen by remember { mutableStateOf(false) }
    var activeFeature by remember { mutableStateOf("Chat") }
    var draftMessage by remember { mutableStateOf("") }
    val initialMemory = remember { conversationMemory.load() }
    var messages by remember {
        mutableStateOf((initialMemory as? MemoryLoadResult.Loaded)?.messages.orEmpty())
    }
    var memoryNotice by remember {
        mutableStateOf((initialMemory as? MemoryLoadResult.Failed)?.reason.orEmpty())
    }
    var nameSaved by remember { mutableStateOf(false) }
    var showClearMemoryDialog by remember { mutableStateOf(false) }
    var selectedProvider by remember { mutableStateOf(providerSettings.selectedProvider()) }
    var providerKeyPresent by remember {
        mutableStateOf(providerSettings.configuration(selectedProvider).hasApiKey)
    }
    var providerNotice by remember { mutableStateOf("") }
    var requestPending by remember { mutableStateOf(false) }
    var suppressNextVoiceResponse by remember { mutableStateOf(false) }
    var modelDraft by remember(selectedProvider) {
        mutableStateOf(providerSettings.configuration(selectedProvider).model)
    }
    var endpointDraft by remember(selectedProvider) {
        mutableStateOf(providerSettings.configuration(selectedProvider).customEndpoint)
    }
    var apiKeyDraft by remember(selectedProvider) { mutableStateOf("") }
    val offlineAssistant = remember { OfflineAssistantProvider() }

    fun persistConversation(updatedMessages: List<ConversationMessage>) {
        memoryNotice = when (val result = conversationMemory.save(updatedMessages)) {
            MemoryWriteResult.Saved -> ""
            is MemoryWriteResult.Failed -> result.reason
        }
    }

    fun sendMessage(input: String) {
        val text = input.trim()
        if (text.isEmpty() || requestPending) return

        val updatedMessages = (messages + ConversationMessage(ConversationRole.USER, text))
            .takeLast(MAX_CONVERSATION_MESSAGES)
        messages = updatedMessages
        persistConversation(updatedMessages)
        draftMessage = ""
        activeFeature = "Chat"
        if (voiceEnabled) voiceEngine.setThinking()

        if (selectedProvider == ProviderId.OFFLINE) {
            val reply = offlineAssistant.reply(text, savedName)
            messages = (updatedMessages + ConversationMessage(ConversationRole.ASSISTANT, reply))
                .takeLast(MAX_CONVERSATION_MESSAGES)
            persistConversation(messages)
            if (voiceEnabled) voiceEngine.speak(reply)
        } else {
            requestPending = true
            suppressNextVoiceResponse = false
            providerNotice = ""
            providerManager.completeAsync(selectedProvider, updatedMessages) { result ->
                val activity = context.findMainActivity()
                if (activity?.isFinishing == true || activity?.isDestroyed == true) return@completeAsync
                requestPending = false
                when (result) {
                    is ProviderResult.Success -> {
                        messages = (messages + ConversationMessage(
                            ConversationRole.ASSISTANT,
                            result.text,
                        )).takeLast(MAX_CONVERSATION_MESSAGES)
                        persistConversation(messages)
                        providerNotice =
                            "Received a successful response from ${result.provider.displayName}."
                        if (
                            voiceEnabled &&
                            !suppressNextVoiceResponse &&
                            activity?.isVoiceLifecycleActive == true
                        ) {
                            voiceEngine.speak(result.text)
                        }
                        suppressNextVoiceResponse = false
                    }
                    is ProviderResult.Failure -> {
                        providerNotice = result.message
                        if (voiceEnabled) {
                            voiceEngine.setIdle("The request failed. Text chat is still available.")
                        }
                        suppressNextVoiceResponse = false
                    }
                }
            }
        }
    }

    fun startListening() {
        if (!voiceEnabled) {
            isSettingsOpen = true
            return
        }
        showMicrophoneDisclosure = true
    }

    fun openMicrophoneSettings() {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ),
        )
    }

    DisposableEffect(voiceEngine) {
        val voiceListener = object : VoiceEngineListener {
            override fun onStatusChanged(status: VoiceEngineStatus) {
                voiceStatus = status
            }

            override fun onRecognizedText(text: String) {
                if (requestPending) {
                    draftMessage = text
                    voiceEngine.setError("A previous reply is still pending. Recognized text is ready in the chat field.")
                } else {
                    sendMessage(text)
                }
            }
        }
        voiceEngine.setListener(voiceListener)
        if (voiceEnabled) voiceEngine.prepareSpeech()
        onDispose { voiceEngine.setListener(null) }
    }

    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        microphonePermissionDenied = !granted
        if (granted) {
            voiceEngine.startListening()
        } else {
            voiceEngine.setError("Microphone permission is required for voice input. Enable it in Android app settings.")
        }
    }

    MaterialTheme(colorScheme = mayaColorScheme()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF12102A), DeepBackground, Color(0xFF080B17)),
                    ),
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                AppHeader(
                    isSettingsOpen = isSettingsOpen,
                    onOpenSettings = {
                        nameDraft = savedName
                        nameSaved = false
                        isSettingsOpen = true
                    },
                    onBack = { isSettingsOpen = false },
                )

                if (isSettingsOpen) {
                    SettingsScreen(
                        modifier = Modifier.weight(1f),
                        name = nameDraft,
                        nameSaved = nameSaved,
                        memoryNotice = memoryNotice,
                        selectedProvider = selectedProvider,
                        voiceEnabled = voiceEnabled,
                        model = modelDraft,
                        endpoint = endpointDraft,
                        apiKey = apiKeyDraft,
                        hasStoredApiKey = providerKeyPresent,
                        providerNotice = providerNotice,
                        onSelectProvider = { provider ->
                            if (providerSettings.selectProvider(provider)) {
                                selectedProvider = provider
                                providerKeyPresent = providerSettings.configuration(provider).hasApiKey
                                providerNotice = ""
                            } else {
                                providerNotice = "Provider selection could not be saved."
                            }
                        },
                        onModelChange = { modelDraft = it },
                        onEndpointChange = { endpointDraft = it },
                        onApiKeyChange = { apiKeyDraft = it },
                        onSaveProvider = {
                            when (val result = providerSettings.save(
                                selectedProvider,
                                modelDraft,
                                endpointDraft,
                                apiKeyDraft,
                            )) {
                                ProviderConfigSaveResult.Saved -> {
                                    providerKeyPresent =
                                        providerSettings.configuration(selectedProvider).hasApiKey
                                    apiKeyDraft = ""
                                    providerNotice = if (providerKeyPresent) {
                                        "Settings saved. The API key is encrypted locally; connection is not confirmed until a successful response."
                                    } else {
                                        "Model and endpoint saved. Add an API key before sending requests."
                                    }
                                }
                                is ProviderConfigSaveResult.Failed -> providerNotice = result.message
                            }
                        },
                        onClearProviderKey = {
                            if (providerSettings.clearApiKey(selectedProvider)) {
                                providerKeyPresent = false
                                apiKeyDraft = ""
                                providerNotice = "Stored API key removed."
                            } else {
                                providerNotice = "Stored API key could not be removed."
                            }
                        },
                        onVoiceEnabledChange = { enabled ->
                            voiceEnabled = enabled
                            preferences.edit().putBoolean(VOICE_ENABLED_KEY, enabled).apply()
                            if (enabled) {
                                voiceEngine.prepareSpeech()
                            } else {
                                if (requestPending) suppressNextVoiceResponse = true
                                voiceEngine.disable()
                            }
                        },
                        onNameChange = {
                            nameDraft = it
                            nameSaved = false
                        },
                        onSave = {
                            val normalizedName = nameDraft.trim()
                            preferences.edit().putString(PREFERRED_NAME_KEY, normalizedName).apply()
                            savedName = normalizedName
                            nameDraft = normalizedName
                            nameSaved = true
                        },
                        onClearMemory = { showClearMemoryDialog = true },
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp),
                    ) {
                        WelcomeBlock(name = savedName)
                        Spacer(Modifier.height(18.dp))
                        AvatarPlaceholder(voiceStatus, voiceEnabled)
                        Spacer(Modifier.height(16.dp))
                        VoiceOrbPreview(voiceStatus, voiceEnabled)
                        Spacer(Modifier.height(12.dp))
                        VoiceControls(
                            voiceEnabled = voiceEnabled,
                            voiceStatus = voiceStatus,
                            requestPending = requestPending,
                            microphonePermissionDenied = microphonePermissionDenied,
                            onListen = ::startListening,
                            onStop = {
                                if (requestPending) suppressNextVoiceResponse = true
                                voiceEngine.stop()
                            },
                            onOpenMicrophoneSettings = ::openMicrophoneSettings,
                            onOpenVoiceSettings = {
                                nameDraft = savedName
                                nameSaved = false
                                isSettingsOpen = true
                            },
                        )
                        Spacer(Modifier.height(18.dp))
                        FeatureGrid(
                            activeFeature = activeFeature,
                            onSelect = { feature ->
                                if (feature == "Settings") {
                                    nameDraft = savedName
                                    nameSaved = false
                                    isSettingsOpen = true
                                } else {
                                    activeFeature = feature
                                }
                            },
                        )
                        Spacer(Modifier.height(12.dp))
                        FeatureStatus(
                            feature = activeFeature,
                            provider = selectedProvider,
                            voiceEnabled = voiceEnabled,
                            voiceStatus = voiceStatus,
                        )
                        if (providerNotice.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = providerNotice,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.045f))
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                                color = if (providerNotice.startsWith("Received a successful response")) NeonBlue else MutedText,
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                        if (requestPending) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Waiting for ${selectedProvider.displayName} over HTTPS…",
                                modifier = Modifier.fillMaxWidth(),
                                color = NeonBlue,
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                        if (memoryNotice.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = memoryNotice,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF3A2536))
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                                color = Color(0xFFFFC4D0),
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                        if (messages.isNotEmpty()) {
                            Spacer(Modifier.height(14.dp))
                            messages.takeLast(4).forEach { message ->
                                ChatBubble(message = message)
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    ChatComposer(
                        message = draftMessage,
                        isSending = requestPending,
                        onMessageChange = { draftMessage = it },
                        onSend = { sendMessage(draftMessage) },
                    )
                }
            }
            if (showClearMemoryDialog) {
                AlertDialog(
                    onDismissRequest = { showClearMemoryDialog = false },
                    title = { Text("Clear saved conversation?") },
                    text = { Text("This permanently removes the encrypted conversation history from this device.") },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                memoryNotice = when (val result = conversationMemory.clear()) {
                                    MemoryWriteResult.Saved -> {
                                        messages = emptyList()
                                        "Saved conversation cleared."
                                    }
                                    is MemoryWriteResult.Failed -> result.reason
                                }
                                showClearMemoryDialog = false
                            },
                        ) {
                            Text("CLEAR", color = Color(0xFFFF8FA3))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showClearMemoryDialog = false }) {
                            Text("CANCEL")
                        }
                    },
                )
            }
            if (showMicrophoneDisclosure) {
                AlertDialog(
                    onDismissRequest = { showMicrophoneDisclosure = false },
                    title = { Text("Use microphone for this request?") },
                    text = {
                        Text(
                            "MAYA listens only after you tap Listen. Android's speech-recognition service may process audio online, depending on your device and service. MAYA does not save raw audio. Recognized text is added to your encrypted conversation memory and may be sent to your selected AI provider.",
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showMicrophoneDisclosure = false
                                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                                    PackageManager.PERMISSION_GRANTED
                                ) {
                                    microphonePermissionDenied = false
                                    voiceEngine.startListening()
                                } else {
                                    microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                        ) {
                            Text("CONTINUE", color = NeonBlue)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showMicrophoneDisclosure = false }) {
                            Text("CANCEL")
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun AppHeader(
    isSettingsOpen: Boolean,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(
                text = "MAYA AI V3",
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.1.sp,
            )
            Text(
                text = if (isSettingsOpen) "PERSONALIZE YOUR DASHBOARD" else "OFFLINE BASIC MODE",
                color = MutedText,
                fontSize = 9.sp,
                letterSpacing = 1.25.sp,
            )
        }
        if (isSettingsOpen) {
            TextButton(onClick = onBack) {
                Text("BACK", color = NeonBlue, fontWeight = FontWeight.SemiBold)
            }
        } else {
            OutlinedButton(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("SETTINGS", fontSize = 11.sp, letterSpacing = 0.8.sp)
            }
        }
    }
}

@Composable
private fun WelcomeBlock(name: String) {
    val greeting = if (name.isBlank()) {
        "नमस्ते!"
    } else {
        "नमस्ते, ${name.trim()}!"
    }
    Column(modifier = Modifier.padding(top = 5.dp)) {
        Text(
            text = greeting,
            color = Color.White,
            fontSize = 25.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "MAYA AI V3 में आपका स्वागत है।",
            color = MutedText,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun AvatarPlaceholder(status: VoiceEngineStatus, voiceEnabled: Boolean) {
    val activeVoiceState = status.state != VoiceEngineState.IDLE && voiceEnabled
    val voiceAccent = if (activeVoiceState) NeonBlue else MutedText
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(258.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF211A45), Color(0xFF13152D), Color(0xFF10101E)),
                ),
            )
            .border(1.dp, Color(0xFF7061B8).copy(alpha = 0.35f), RoundedCornerShape(28.dp)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val points = listOf(
                Offset(size.width * 0.13f, size.height * 0.23f),
                Offset(size.width * 0.82f, size.height * 0.19f),
                Offset(size.width * 0.76f, size.height * 0.61f),
                Offset(size.width * 0.23f, size.height * 0.72f),
                Offset(size.width * 0.9f, size.height * 0.43f),
            )
            points.forEachIndexed { index, point ->
                drawCircle(
                    color = if (index % 2 == 0) NeonBlue.copy(alpha = 0.7f) else SoftPurple.copy(alpha = 0.75f),
                    radius = (1.5f + index % 2) * density,
                    center = point,
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(190.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF5C58C8).copy(alpha = 0.28f), Color.Transparent),
                    ),
                    CircleShape,
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxHeight(0.68f)
                .width(180.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = 7.dp)
                    .size(78.dp)
                    .shadow(20.dp, CircleShape, ambientColor = SoftPurple.copy(alpha = 0.38f))
                    .background(
                        Brush.linearGradient(listOf(Color(0xFFB7A7FF), Color(0xFF62D9F4))),
                        CircleShape,
                    ),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .width(158.dp)
                    .height(100.dp)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF7365D4), Color(0xFF378CB7)),
                        ),
                        RoundedCornerShape(
                            topStart = 78.dp,
                            topEnd = 78.dp,
                            bottomStart = 20.dp,
                            bottomEnd = 20.dp,
                        ),
                    ),
            )
        }
        Text(
            text = "ILLUSTRATION PLACEHOLDER",
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 16.dp, top = 14.dp),
            color = Color(0xFFD8D4FF),
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.15.sp,
        )
        Text(
            text = voiceStateLabel(status.state, voiceEnabled),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 14.dp, top = 12.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DeepBackground.copy(alpha = 0.7f))
                .border(1.dp, voiceAccent.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            color = voiceAccent,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp,
        )
        Text(
            text = "Reserved for MAYA character art",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp),
            color = MutedText,
            fontSize = 10.sp,
        )
    }
}

@Composable
private fun VoiceOrbPreview(status: VoiceEngineStatus, voiceEnabled: Boolean) {
    val voiceActive = voiceEnabled && status.state in setOf(
        VoiceEngineState.LISTENING,
        VoiceEngineState.THINKING,
        VoiceEngineState.SPEAKING,
    )
    val orbAccent = if (voiceActive) NeonBlue else SoftPurple
    val transition = rememberInfiniteTransition(label = "voice-orb")
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = if (status.state == VoiceEngineState.LISTENING && voiceEnabled) 1.14f else 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orb-pulse",
    )
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(animation = tween(7000)),
        label = "orb-rotation",
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(modifier = Modifier.size(104.dp), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(98.dp)
                    .graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    }
                    .alpha(0.75f)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(orbAccent.copy(alpha = 0.42f), Color(0xFF7464FF).copy(alpha = 0.1f), Color.Transparent),
                        ),
                        CircleShape,
                    ),
            )
            Canvas(
                modifier = Modifier
                    .size(82.dp)
                    .graphicsLayer { rotationZ = rotation },
            ) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(orbAccent, SoftPurple, Color.Transparent, orbAccent)),
                    startAngle = -25f,
                    sweepAngle = 285f,
                    useCenter = false,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(
                        Brush.radialGradient(listOf(Color(0xFF59DFFF), Color(0xFF4D58C9), Color(0xFF261C50))),
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text("M", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                if (voiceEnabled) "NATIVE VOICE ENGINE" else "VOICE ENGINE · OFF",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
            Text(status.message, modifier = Modifier.widthIn(max = 210.dp), color = MutedText, fontSize = 10.sp)
            Spacer(Modifier.height(7.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(8.dp, 15.dp, 10.dp, 20.dp, 12.dp, 17.dp, 7.dp).forEachIndexed { index, barHeight ->
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(barHeight * pulse)
                            .clip(CircleShape)
                            .background(if (index % 2 == 0) NeonBlue else SoftPurple),
                    )
                }
                Spacer(Modifier.width(5.dp))
                Text(
                    voiceStateLabel(status.state, voiceEnabled),
                    color = if (voiceActive) NeonBlue else MutedText,
                    fontSize = 8.sp,
                    letterSpacing = 0.7.sp,
                )
            }
        }
    }
}

@Composable
private fun VoiceControls(
    voiceEnabled: Boolean,
    voiceStatus: VoiceEngineStatus,
    requestPending: Boolean,
    microphonePermissionDenied: Boolean,
    onListen: () -> Unit,
    onStop: () -> Unit,
    onOpenMicrophoneSettings: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
) {
    val canStop = voiceStatus.state in setOf(
        VoiceEngineState.LISTENING,
        VoiceEngineState.THINKING,
        VoiceEngineState.SPEAKING,
    )
    val canStart = voiceEnabled && !requestPending && voiceStatus.state !in setOf(
        VoiceEngineState.LISTENING,
        VoiceEngineState.THINKING,
        VoiceEngineState.SPEAKING,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(
            onClick = if (voiceEnabled) onListen else onOpenVoiceSettings,
            modifier = Modifier.weight(1f),
            enabled = !voiceEnabled || canStart,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
            containerColor = NeonBlue,
            contentColor = Color(0xFF07111A),
            ),
        ) {
            Text(if (voiceEnabled) "LISTEN" else "TURN ON VOICE", fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        OutlinedButton(
            onClick = onStop,
            modifier = Modifier.weight(1f),
            enabled = canStop,
            shape = RoundedCornerShape(16.dp),
        ) {
            Text("STOP", fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (microphonePermissionDenied) {
        TextButton(
            onClick = onOpenMicrophoneSettings,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("OPEN MICROPHONE PERMISSION SETTINGS", color = NeonBlue, fontSize = 10.sp)
        }
    }
}

@Composable
private fun FeatureGrid(
    activeFeature: String,
    onSelect: (String) -> Unit,
) {
    val features = listOf(
        Feature("Chat", "C"),
        Feature("Voice", "V"),
        Feature("Memory", "M"),
        Feature("Vision", "V"),
        Feature("Search", "S"),
        Feature("Settings", "S"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        features.chunked(3).forEach { rowFeatures ->
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                rowFeatures.forEach { feature ->
                    FeatureButton(
                        modifier = Modifier.weight(1f),
                        feature = feature,
                        selected = activeFeature == feature.label,
                        onClick = { onSelect(feature.label) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureButton(
    modifier: Modifier = Modifier,
    feature: Feature,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tileShape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .clip(tileShape)
            .background(if (selected) Color(0xFF252249) else Panel.copy(alpha = 0.92f))
            .border(
                width = 1.dp,
                color = if (selected) NeonBlue.copy(alpha = 0.52f) else Color.White.copy(alpha = 0.07f),
                shape = tileShape,
            )
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(29.dp)
                .background(
                    if (selected) NeonBlue.copy(alpha = 0.18f) else SoftPurple.copy(alpha = 0.12f),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                feature.mark,
                color = if (selected) NeonBlue else SoftPurple,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
            )
        }
        Text(
            text = feature.label,
            color = if (selected) Color.White else MutedText,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun FeatureStatus(
    feature: String,
    provider: ProviderId,
    voiceEnabled: Boolean,
    voiceStatus: VoiceEngineStatus,
) {
    val description = when (feature) {
        "Voice" -> if (voiceEnabled) {
            "${voiceStatus.message} Tap Listen to start one-shot recognition; no always-on wake-word service is running."
        } else {
            "Voice is off. Enable it in Settings; the microphone is used only after you tap Listen."
        }
        "Memory" -> "Conversation history is stored encrypted on this device and can be cleared in Settings."
        "Vision" -> "Vision is a placeholder. The camera is not active."
        "Search" -> "Search is a visual preview; no web search is connected."
        "Chat" -> if (provider == ProviderId.OFFLINE) {
            "Offline basic replies are local and scripted; no AI service is connected."
        } else {
            "Selected provider: ${provider.displayName}. Connectivity is confirmed only after a successful response."
        }
        else -> "Choose and configure a provider in Settings."
    }
    Text(
        text = description,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.035f))
            .padding(horizontal = 13.dp, vertical = 11.dp),
        color = MutedText,
        fontSize = 11.sp,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun ChatBubble(message: ConversationMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.role == ConversationRole.USER) Arrangement.End else Arrangement.Start,
    ) {
        Text(
            text = message.content,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (message.role == ConversationRole.USER) Color(0xFF303064) else PanelRaised)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            color = Color.White,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun ChatComposer(
    message: String,
    isSending: Boolean,
    onMessageChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(DeepBackground.copy(alpha = 0.96f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        OutlinedTextField(
            value = message,
            onValueChange = onMessageChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text("Message MAYA…", fontSize = 13.sp) },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
        )
        Button(
            onClick = onSend,
            enabled = !isSending,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = Color(0xFF07111A)),
        ) {
            Text(if (isSending) "WAIT" else "SEND", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        }
    }
}

@Composable
private fun SettingsScreen(
    modifier: Modifier,
    name: String,
    nameSaved: Boolean,
    memoryNotice: String,
    selectedProvider: ProviderId,
    voiceEnabled: Boolean,
    model: String,
    endpoint: String,
    apiKey: String,
    hasStoredApiKey: Boolean,
    providerNotice: String,
    onNameChange: (String) -> Unit,
    onSave: () -> Unit,
    onClearMemory: () -> Unit,
    onSelectProvider: (ProviderId) -> Unit,
    onVoiceEnabledChange: (Boolean) -> Unit,
    onModelChange: (String) -> Unit,
    onEndpointChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSaveProvider: () -> Unit,
    onClearProviderKey: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Personalize MAYA", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text(
            "Choose how MAYA AI V3 greets you. Your preferred name is stored on this device.",
            color = MutedText,
            fontSize = 14.sp,
        )
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("What should Maya call me?") },
            placeholder = { Text("Your name") },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
        )
        Button(
            onClick = onSave,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = Color(0xFF07111A)),
        ) {
            Text("SAVE NAME", fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
        }
        if (nameSaved) {
            Text("Saved on this device.", color = NeonBlue, fontSize = 12.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text("Voice engine", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Panel)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(if (voiceEnabled) "Voice ON" else "Voice OFF", color = Color.White, fontSize = 14.sp)
                Text(
                    "Voice input and spoken replies",
                    color = MutedText,
                    fontSize = 11.sp,
                )
            }
            Switch(checked = voiceEnabled, onCheckedChange = onVoiceEnabledChange)
        }
        Text(
            "Voice input starts only when you tap Listen and grant microphone permission. Android speech recognition may process audio online; language detection for Hindi, English and Hinglish depends on the installed service (Android 14+ is asked to auto-detect). MAYA does not store raw audio. Speech output uses on-device voices only, preferring Hindi and a voice identified as female when available.",
            color = MutedText,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text("AI provider", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Choose Offline, Gemini, OpenAI ChatGPT, DeepSeek or Groq.",
            color = MutedText,
            fontSize = 12.sp,
        )
        ProviderId.entries.forEach { provider ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selectedProvider == provider) PanelRaised else Color.Transparent)
                    .clickable { onSelectProvider(provider) }
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = selectedProvider == provider,
                    onClick = { onSelectProvider(provider) },
                )
                Text(provider.displayName, color = Color.White, fontSize = 14.sp)
            }
        }
        if (selectedProvider != ProviderId.OFFLINE) {
            Text(
                "Provider credentials are encrypted with Android Keystore. Chat content is sent to the selected provider over HTTPS.",
                color = MutedText,
                fontSize = 12.sp,
            )
            OutlinedTextField(
                value = model,
                onValueChange = onModelChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Model name") },
                placeholder = { Text(selectedProvider.defaultModel) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                value = endpoint,
                onValueChange = onEndpointChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Custom HTTPS endpoint (optional)") },
                placeholder = { Text(selectedProvider.defaultEndpoint) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            if (selectedProvider == ProviderId.GEMINI) {
                Text(
                    "For a custom Gemini endpoint, include {model} in the URL or enter the full generateContent URL.",
                    color = MutedText,
                    fontSize = 11.sp,
                )
            }
            OutlinedTextField(
                value = apiKey,
                onValueChange = onApiKeyChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Provider API key") },
                placeholder = { Text(if (hasStoredApiKey) "Saved securely; leave blank to keep it" else "Enter API key") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            )
            if (hasStoredApiKey) {
                TextButton(onClick = onClearProviderKey) {
                    Text("REMOVE STORED API KEY", color = Color(0xFFFF8FA3), fontSize = 11.sp)
                }
            }
            Button(
                onClick = onSaveProvider,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = Color(0xFF07111A)),
            ) {
                Text("SAVE PROVIDER SETTINGS", fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp)
            }
            Text(
                "Saving settings does not connect the provider. A successful response is required to confirm connectivity.",
                color = MutedText,
                fontSize = 11.sp,
            )
        } else {
            Text(
                "Offline mode uses local scripted replies and does not send chat messages over the network.",
                color = MutedText,
                fontSize = 12.sp,
            )
        }
        if (providerNotice.isNotEmpty()) {
            Text(providerNotice, color = MutedText, fontSize = 12.sp)
        }
        Text(
            "Conversation memory is encrypted locally with Android Keystore.",
            color = MutedText,
            fontSize = 12.sp,
        )
        OutlinedButton(
            onClick = onClearMemory,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text("CLEAR SAVED CONVERSATION", color = Color(0xFFFF8FA3), fontSize = 11.sp)
        }
        if (memoryNotice.isNotEmpty()) {
            Text(memoryNotice, color = MutedText, fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Camera, web search and phone actions are not connected. Hey Maya wake-word detection is not implemented; no background microphone service runs.",
            color = MutedText,
            fontSize = 12.sp,
        )
    }
}

private fun mayaColorScheme(): ColorScheme = darkColorScheme(
    primary = NeonBlue,
    onPrimary = Color(0xFF07111A),
    secondary = SoftPurple,
    onSecondary = Color(0xFF19112B),
    tertiary = Color(0xFF927EFF),
    background = DeepBackground,
    surface = Panel,
    surfaceVariant = PanelRaised,
    onSurface = Color.White,
    onSurfaceVariant = MutedText,
    outline = Color(0xFF514D70),
)

private fun voiceStateLabel(state: VoiceEngineState, voiceEnabled: Boolean): String {
    if (!voiceEnabled) return "VOICE OFF"
    return when (state) {
        VoiceEngineState.IDLE -> "READY"
        VoiceEngineState.LISTENING -> "LISTENING"
        VoiceEngineState.THINKING -> "THINKING"
        VoiceEngineState.SPEAKING -> "SPEAKING"
        VoiceEngineState.ERROR -> "VOICE ISSUE"
    }
}

private fun Context.findMainActivity(): MainActivity? {
    var candidate = this
    while (candidate is ContextWrapper) {
        if (candidate is MainActivity) return candidate
        candidate = candidate.baseContext
    }
    return candidate as? MainActivity
}

private data class Feature(val label: String, val mark: String)
