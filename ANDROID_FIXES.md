# Mosquito Android fixes

This source snapshot contains targeted fixes for call setup and local human-chat deletion.

## Files changed

- `app/src/main/java/com/example/mssgr/WebRTCManager.kt`
  - Fixed the recursive ICE callback: the observer now invokes the explicitly named `onLocalIceCandidate` callback.
  - Added guarded setup/SDP/ICE operations, diagnostic logging, pending native resource cleanup, and a pending screen-capture cleanup path.
  - Reserves a bidirectional video transceiver during initial call negotiation so screen sharing can start without renegotiating or disrupting audio.
  - Publishes the remote video receiver track and keeps screen-capture failures separate from fatal audio-call errors.
- `app/src/main/java/com/example/mssgr/ChatViewModel.kt`
  - Buffers an SDP offer that arrives before the local peer connection is initialized.
  - Queues early ICE candidates and delivers them after setup.
  - Exposes the incoming video track to the call UI and reports screen-share errors without ending the audio call.
  - Adds guarded WebRTC construction/startup and useful Logcat diagnostics.
- `app/src/main/java/com/example/mssgr/CallScreen.kt`
  - Adds a separate Cast button that opens a live remote-screen viewer during an active call.
  - Keeps the existing microphone, speakerphone, screen-share, and hang-up controls.
  - Deletes local conversation data and clears the active cached message list.
- `app/src/main/java/com/example/mssgr/LocalMessageStore.kt`
  - Adds SQLite schema version 2 and migrates previously hidden chats into minimal deletion tombstones.
  - Deletes the local conversation row and all cached messages on deletion.
  - Uses the tombstone server-message cursor to avoid immediately downloading old history again.
  - Allows a later, genuinely new message to recreate the conversation.
- `app/src/main/java/com/example/mssgr/ConversationsScreen.kt`
  - Updates delete labels and confirmation text; adds confirmation to the main conversation list.
- `app/src/main/AndroidManifest.xml`
  - Adds `MODIFY_AUDIO_SETTINGS` for WebRTC audio routing.

## Build

Open this folder in Android Studio and let Gradle sync. Then run:

```bash
./gradlew :app:assembleDebug
```

The local machine-specific `local.properties`, `.git`, and old build outputs were intentionally not included. Android Studio should generate a new `local.properties` with that machine's Android SDK path.

## Data deletion semantics

Deleting a human conversation removes the local conversation row and message bodies. A separate `conversation_tombstones` row retains only the account, peer key, last known server message ID, and deletion timestamp. This technical marker is needed so the periodic server conversation refresh does not immediately restore the old preview or download the full history again. The server-side PostgreSQL history is not deleted.

## Validation performed

- SQLite migration/deletion/cursor/reactivation behavior was exercised against SQLite.
- `AndroidManifest.xml` was parsed as XML.
- Modified Kotlin files passed delimiter and syntax-oriented checks.
- The new remote-screen panel attaches/detaches its `SurfaceViewRenderer` from the incoming WebRTC `VideoTrack` when the viewer opens/closes.
- A full Android Gradle build was **not run** in the editing environment because the project requires Gradle 9.5 and an Android SDK, neither of which was available locally; the Gradle wrapper download was blocked by the environment's lack of network access.
