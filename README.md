# MAYA AI 3

MAYA AI 3 is a native Android personal assistant with a purple-blue interface and a custom-drawn, always-visible avatar. It targets Android 14+ behavior, compiles against SDK 35, supports Android 6.0+ (API 23), and uses Java 17.

## Features

- Hindi, English, and Hinglish chat, with a small deterministic offline assistant.
- Optional Gemini, OpenAI, DeepSeek, and Groq chat and vision APIs. Configure a provider, model, and key in Settings; no key is bundled. Keys and opted-in chat history are encrypted with AES-GCM and an Android Keystore key.
- Explicit, opt-in local conversation memory, capped at 100 messages.
- Image attachment from the camera app or photo picker. Images are sent to the configured provider only when a message is sent; offline mode does not interpret images.
- User-triggered speech recognition with runtime microphone permission, plus on-device Android text-to-speech when a local voice is installed (preferring a Hindi voice identified as female when available).
- Confirmation before supported app-launch and alarm intents.
- Encrypted passphrase-protected history export/import. The Android document picker can save or open the file from a user-selected cloud drive; MAYA does not operate its own cloud-sync server.
- In-app GitHub release checking and a link to the release page. Installation is user-confirmed through Android; the app does not silently install updates.

Provider requests use HTTPS, reject redirects, and show connection errors without exposing API keys. A provider receives the chat content and any attached image. Android system speech recognition may process audio according to the installed recognition service's own privacy policy. Android app-data backup is disabled because Keystore-encrypted local data is device-bound.

## Build

Use JDK 17, Gradle 8.9, and Android SDK Platform 35:

```sh
gradle --no-daemon :app:assembleDebug
```

GitHub Actions runs the same debug APK build and publishes `app-debug.apk` as a workflow artifact.