# Background calls and speakerphone

## Changes

- Added a persistent speakerphone toggle backed by Android's communication audio routing. The selected route is not tied to the call screen's Compose lifecycle.
- Added `CallForegroundService` with the Android microphone foreground-service type and an ongoing notification that opens the active call screen.
- Added a partial wake lock while a call is active so WebRTC/audio processing can continue with the display off. It is released when the service stops.
- Moved `ChatViewModel` to an application-scoped `ViewModelStore`, so Android can recreate `MainActivity` without immediately destroying the call session.
- Separated hiding the call screen from ending a call. Back navigation returns to the previous screen; **Завершить звонок** explicitly hangs up.
- Added runtime notification permission handling on Android 13+; declining it does not prevent the call itself, but Android may hide the ongoing notification from the notification drawer.

## Manual test

1. Install the app on two devices and establish a Mosquito call.
2. Tap the speakerphone button. Confirm audio switches to the loudspeaker and remains there while navigating away from the call screen.
3. Return to the call and tap the speakerphone button again. Confirm audio returns to the normal communication route.
4. Press Home and turn the display off. Confirm the call remains active and the Mosquito ongoing-call notification is present (when notifications are allowed).
5. Tap the notification to reopen the call screen, then use **Завершить звонок**. Confirm the notification disappears and the audio route resets.

The project still needs to be built and tested on physical Android devices, especially on Android 13-15 where foreground-service and notification behavior is enforced by the OS.

# Remote screen viewing

- The call negotiates a bidirectional video transceiver with the initial SDP offer/answer.
- The screen-share sender attaches its `ScreenCapturerAndroid` video track to that pre-negotiated sender, avoiding an audio-call renegotiation when sharing starts.
- The other participant has a separate Cast button that opens a viewer dialog and renders the incoming `VideoTrack` with `SurfaceViewRenderer`.
- Closing the viewer only detaches/releases its renderer; it does not stop the remote share or affect the audio call.
- Screen-sharing errors are surfaced in the call UI without deliberately ending the audio call.
- The local screen-sharing state is held in the shared `ChatViewModel`, so hiding and reopening the call UI does not make the share button forget that sharing is active.

For this negotiated video channel to work reliably, both participants should run the updated app build. Test audio-only calls as well as sharing in both directions, starting and stopping the share, opening/closing the viewer, and leaving/reopening the call screen.
