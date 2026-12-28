# MAYA AI V3

## Assistant foundation

- The existing Compose dashboard and abstract avatar placeholder are preserved. No permanent character art is bundled.
- Offline mode uses deterministic local Hindi/English replies; it is not a generative model.
- Gemini, OpenAI ChatGPT, DeepSeek, and Groq can be selected and configured in Settings with a model, API key, and optional custom HTTPS endpoint. Gemini uses `x-goog-api-key`; the other providers use Bearer authentication and their OpenAI-compatible chat-completions format.
- API keys are encrypted with AES-GCM using an Android Keystore key. Keys are not included in source, logs, request URLs, or repository configuration. Custom endpoints must use HTTPS and cannot include URL credentials, query strings, or fragments; redirects are blocked.
- Provider requests run asynchronously, have connection/read and payload limits, and display sanitized errors. A provider is only reported as responding after a successful HTTP response with parsed response text. Configure credentials only for endpoints you trust; remote chat content is sent to the selected provider.
- Conversation history is stored locally, encrypted with a separate Android Keystore key, and limited to the latest 100 messages. Clear saved history from Settings. Android backup and cleartext network traffic are disabled.
- Native Android voice input and output are available when enabled in Settings. Speech recognition starts only after the user taps Listen, sees the microphone disclosure, and grants permission; the installed Android recognition service may process audio online. MAYA does not store raw audio. Recognized text is saved with encrypted conversation memory and may be sent to the configured AI provider. Text chat remains available if speech services fail.
- Android TextToSpeech uses on-device voices only, preferring an installed Hindi voice whose name identifies it as female when available. Voice gender and naturalness depend on the voices installed on the device; without a local voice, text remains available and MAYA does not fall back to a network voice. Voice ON/OFF is stored locally. Speech uses transient audio focus and is stopped when the app is paused.
- Hey Maya wake-word detection is not implemented. There is no foreground microphone service, automatic listening, or wake-word detection in this build. The future service contract requires explicit opt-in, a visible notification, permission-revocation handling, and an on-device low-power detector before it can be implemented.
- Camera capture, web search, and phone actions remain integration contracts only. Phone actions must require explicit user confirmation before any implementation executes.

The existing Android Gradle Plugin, Kotlin, Compose, SDK, and Java 17 configuration is unchanged. Build with Gradle 8.13 and JDK 17. Use `:app:compileDebugKotlin` for a source check without assembling an APK.