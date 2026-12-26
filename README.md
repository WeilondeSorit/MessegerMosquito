# Mosquito Android client

Kotlin + Jetpack Compose client for the Mosquito self-hosted messenger.

## Included features

- WebSocket one-to-one messaging and WebRTC calls, including optional screen sharing with a separate remote-screen viewer.
- Local Ollama character chats with streaming responses.
- On-device SQLite cache for ordinary conversations and messages.
- Incremental history synchronization using stable server message IDs, with older-page loading when scrolling back.
- Saved reading position for ordinary and Ollama chats.
- Local chat names, per-account bookmarks and bulk cleanup of one-message chats.
- All, Saved and AI tabs with independent scroll positions. The AI tab also opens Character.AI archives.
- Offline reading of cached conversations while the client continues reconnecting.
- Encrypted local storage for authentication tokens.

## Requirements

- Android Studio with Android SDK 35.
- JDK 17 or newer.
- A running Mosquito backend for human-to-human messaging.
- An Ollama endpoint reachable from the Android device for local AI chats.

## Build

Open the project in Android Studio and run the `app` configuration. The project uses the Gradle wrapper (`./gradlew assembleDebug`).

Configure the messenger with a Gradle property. The client derives the WebSocket URL by appending `ws` to the base path and changing the scheme.

```sh
./gradlew -PmosquitoApiUrl=https://chat.example.org assembleDebug
```

Release builds require HTTPS/WSS, including HTTPS for Ollama. Without an override the release build attempts TLS on the original IP and port. Set the property to the actual TLS endpoint before distributing. Debug builds without an override retain the original HTTP/WS server for compatibility. Avoid real credentials on cleartext connections. Changing the endpoint requires signing in again.

## Using the client

- Choose **Сохранить** in a chat's overflow menu to bookmark it on this device. Removing a bookmark leaves the transcript intact.
- In an Ollama chat, tap the person icon or open **Настройки персонажа → Описание пользователя**. Create a named description, search saved descriptions, or choose **Без описания**. Each chat remembers its own selection. The selected text is sent to the configured Ollama server in the system message. Editing a shared description affects future requests in every chat that uses it.
- In a Character.AI archive, scroll or tap a message to select where to continue with Ollama. The highlighted message is included in the exported history.
- Tap the version six times under **Настройки** to enable the developer menu. This setting persists until disabled. Verify the SSH host key fingerprint before accepting it for the first time.
- During a connected call, tap the screen sharing button and grant Android capture permission. The other participant opens **Посмотреть экран собеседника** and taps the expand icon for full screen. Tap `<` or use Android Back to return to the call menu. **Завершить звонок** ends the call. Stop and restart capture with a fresh permission grant each time.

## Storage and upgrades

Ordinary messages are cached locally in `mosquito_local_cache.db`. The client requests messages newer than the last cached server ID on reconnect. Deleting a conversation removes local messages and records a synchronization cursor. It leaves the server transcript intact. Deleting an Ollama or imported conversation removes its local history.

SQLite schema 3 migrates message text and previews to authenticated encryption. Local AI chat data and user descriptions are encrypted as well. Indexed metadata such as peer names and timestamps remains readable in the app sandbox. These protections apply to local storage and do not provide end-to-end text messaging encryption. Backups and device transfers of databases and preferences are excluded.

The existing local AI and archive files stay with the saved account, or the first account opened after upgrading if there is no saved session. Other accounts use separate files. Test upgrades on a copy of important archives before distribution. Older versions cannot open the upgraded databases.

## Verification

```sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug assembleRelease
./gradlew connectedDebugAndroidTest
```

The second command requires an Android device or emulator. For a two-device test, verify a call in both directions across different networks, reconnect while waiting, start and stop screen sharing twice on each side, and confirm audio continues after closing the viewer. Test long conversations with the keyboard open, including a streaming Ollama response, and verify that loading an older page keeps the current message visible.
