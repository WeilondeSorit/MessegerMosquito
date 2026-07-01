```markdown
# MessegerMosquito

Android chat client using WebSocket and Jetpack Compose. Connects to `Server-for-Mosquito` backend.
```
## Structure

```
app/src/main/java/com/example/mssgr/
├── MainActivity.kt          # entry point, navigation
├── LoginScreen.kt           # username input
├── ConversationsScreen.kt   # list of chats
├── ChatScreen.kt            # messaging UI
├── ChatViewModel.kt         # WebSocket logic, state management
├── Models.kt                # data classes and states
└── ui/theme/                # Compose theming
```

## Tech Stack

- Kotlin
- Jetpack Compose (UI)
- OkHttp (WebSocket client)
- org.json (JSON parsing)
- ViewModel (state management)

## Requirements

- Android Studio Ladybug or later
- Android SDK (minSdk 24, targetSdk 35)
- Running WebSocket server (see `Server-for-Mosquito`)

## Setup

1. Clone the repository
2. Open in Android Studio
3. Update WebSocket URL in `MainActivity.kt`:
   ```kotlin
   val serverUrl = "ws://your-server-address:port"
   ```
4. Build and run

## Usage

1. Enter a username on login screen
2. Tap + to start a new chat
3. Select a contact from the list
4. Send and receive messages
```
