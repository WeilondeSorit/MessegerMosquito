# Mosquito Android client

Kotlin + Jetpack Compose client for the Mosquito self-hosted messenger.

## Included features

- WebSocket one-to-one messaging and WebRTC calls.
- Local Ollama character chats with streaming responses.
- On-device SQLite cache for ordinary conversations and messages.
- Incremental history synchronization using stable server message IDs, with older-page loading when scrolling back.
- Saved reading position for ordinary and Ollama chats.
- Local chat display names, hide-from-list action, and bulk hiding of one-message chats.
- Unified recent list for human conversations and Ollama chats.
- Offline reading of cached conversations while the client continues reconnecting.
- Encrypted local storage for authentication tokens.

## Requirements

- Android Studio with Android SDK 35.
- JDK 17 or newer.
- A running Mosquito backend for human-to-human messaging.
- An Ollama endpoint reachable from the Android device for local AI chats.

## Build

Open the project in Android Studio and run the `app` configuration. The project uses the Gradle wrapper (`./gradlew assembleDebug`).

The API and WebSocket endpoint are configured in `app/src/main/java/com/example/mssgr/MainActivity.kt`.

## Offline behavior and local storage

Ordinary messages are cached locally in `mosquito_local_cache.db`; local chat aliases, hidden state, recently opened time, and read position are kept on the device. When the connection returns, the client asks the server for messages newer than the last cached server message ID. Local Ollama chats remain on the device in the existing local AI store.

Removing an ordinary conversation from the list only hides it on this device. It does not erase the server-side transcript. The bulk one-message cleanup follows the same rule for ordinary chats; one-message Ollama chats are removed from local storage.
