
# MessegerMosquito

A self-hosted messenger consisting of an Android client and a WebSocket backend. The entire application can be deployed locally, allowing users to run their own messaging server without relying on a third-party service. 
The Android client is built with Kotlin and Jetpack Compose, while the backend provides real-time communication through WebSockets.

## Features
- Real-time messaging over WebSockets
- Android client built with Kotlin and Jetpack Compose
- Self-hosted backend
- Local deployment without external messaging services
- Username-based authentication
- One-to-one conversations
- Docker-based backend deployment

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

1. Clone this repository
2. Open in Android Studio
3. Run server:
   ```bash
   git clone https://github.com/WeilondeSorit/Server-for-Mosquito.git
   cd Server-for-Mosquito
   docke-compose up --build
   ```
5. Update WebSocket URL in `MainActivity.kt`:
   ```kotlin
   val serverUrl = "ws://your-server-address:port"
   ```
6. Build and run

## Usage

1. Enter a username on login screen
2. Tap + to start a new chat
3. Select a contact from the list
4. Send and receive messages
