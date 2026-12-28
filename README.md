# MAYA AI 3

MAYA AI 3 is a native Android personal assistant with a purple-blue interface and a custom-drawn, always-visible avatar. It targets Android 14+ behavior, compiles against SDK 35, supports Android 6.0+ (API 23), and uses Java 17.

## Features

- Hindi, English, and Hinglish chat, with a small deterministic offline assistant.
- Optional Gemini, OpenAI, DeepSeek, and Groq chat and vision APIs. Configure a provider, model, and key in Settings; no key is bundled. Keys and opted-in chat history are encrypted with AES-GCM and an Android Keystore key.
- Explicit, opt-in local conversation memory, capped at 100 messages.
- User-approved personal memories can be viewed, edited, and deleted. They are encrypted at rest and sent as context only when personal memory is enabled.
- Image attachment from full-resolution camera capture or the photo picker. Images are sent to the configured provider only when a message is sent; offline mode does not interpret images.
- User-triggered Hindi, English, Hinglish, or auto-selected speech recognition with runtime microphone permission. Speech prefers offline recognition when the Android service supports it. Text-to-speech uses installed on-device voices and prefers a Hindi voice identified as female when available.
- Confirmation before supported app launches, reminders, and alarms. The app picker only launches an app after the user selects it and confirms.
- Optional “Hey Maya” listening uses Android 12+ on-device speech recognition in a microphone foreground service. It is off by default, requires explicit in-app consent plus microphone and notification permissions, and shows a persistent Stop notification. This is not a low-power hardware wake-word detector and may use more battery. On detection, MAYA stops listening and puts the recognized words in the chat for review; it does not automatically send them to an AI provider. Availability depends on the device's on-device recognition service. This feature has not been validated on physical devices.
- Encrypted passphrase-protected history and memory export/import, including compatibility with the earlier history-only backup format. The Android document picker can save or open the file from a user-selected cloud drive; MAYA does not operate its own cloud-sync server.
- In-app GitHub release checking and secure APK download from the official repository's release assets. MAYA verifies the package ID and version; Android verifies the signing identity and requires the user to confirm installation. Unknown-app permission is requested only as part of this user-initiated flow.
- Modular controls for voice, memory, vision, phone actions, providers, backups, and updates.

Provider requests use HTTPS, reject redirects, and show connection errors without exposing API keys. A provider receives the chat content, enabled personal memories, and any attached image. Android system speech recognition may process audio according to the installed recognition service's own privacy policy. Android app-data backup is disabled because Keystore-encrypted local data is device-bound.

The optional Hey Maya service is **not a low-battery detector**. When the user explicitly enables it, it keeps an on-device speech recognizer active in the foreground; users can stop it from its persistent notification or Settings. No wake-word listening occurs by default. Android system speech recognition is device-provided, so behavior and language support can vary.

## Build

Use JDK 17, Gradle 8.9, and Android SDK Platform 35:

```sh
gradle --no-daemon :app:assembleDebug
```

GitHub Actions runs the same debug APK build and publishes `app-debug.apk` as a workflow artifact.