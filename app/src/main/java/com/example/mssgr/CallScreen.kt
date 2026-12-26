package com.example.mssgr

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@Composable
fun CallScreen(
    myLogin: String,
    otherLogin: String,
    onBack: () -> Unit,
    onEndCall: () -> Unit,
    calls: CallManager
) {
    val callState by calls.callState.collectAsState()
    val reconnecting by calls.reconnecting.collectAsState()
    val speakerphoneEnabled by calls.speakerphoneEnabled.collectAsState()
    val isMuted by calls.microphoneMuted.collectAsState()
    val remoteVideoTrack by calls.remoteVideoTrack.collectAsState()
    val isScreenSharing by calls.isScreenSharing.collectAsState()
    val screenShareError by calls.screenShareError.collectAsState()
    val context = LocalContext.current
    var viewer by rememberSaveable(otherLogin) { mutableStateOf(StreamView.CLOSED) }
    var microphoneDenied by rememberSaveable(otherLogin) { mutableStateOf(false) }
    var leaving by remember(otherLogin) { mutableStateOf(false) }

    fun exit(end: Boolean) {
        if (leaving) return
        leaving = true
        if (end) onEndCall() else onBack()
    }

    BackHandler { exit(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // Notifications are optional for the audio session itself, but allow the user
        // to return to the call from its persistent notification.
        if (!leaving) calls.joinCall(otherLogin)
    }

    fun continueToCall() {
        if (leaving) return
        val notificationsGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        if (!notificationsGranted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            calls.joinCall(otherLogin)
        }
    }

    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        microphoneDenied = !granted
        if (granted) continueToCall()
    }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (!leaving && result.resultCode == Activity.RESULT_OK && calls.callState.value == CallState.Connected) {
            result.data?.let(calls::startScreenShare)
        }
    }

    LaunchedEffect(callState) {
        if (callState != CallState.Connected) viewer = StreamView.CLOSED
    }

    LaunchedEffect(otherLogin) {
        if (calls.activeCallPartner.value == otherLogin) return@LaunchedEffect
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            continueToCall()
        } else {
            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    if (viewer == StreamView.FULLSCREEN && callState == CallState.Connected) {
        FullScreenStream(
            videoTrack = remoteVideoTrack,
            eglContext = calls.remoteVideoEglContext(),
            onReturn = { viewer = StreamView.CLOSED },
            onEndCall = { exit(true) }
        )
        return
    }

    val ended = callState as? CallState.Ended
    if (microphoneDenied || ended != null) {
        LandscapeScaffold(title = otherLogin, onBack = { exit(false) }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
            ) {
                if (microphoneDenied) {
                    ChatBubble("Для звонка нужен доступ к микрофону.", mine = false)
                    Button(onClick = { microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        colors = landscapeButtonColors()) { Text("Разрешить микрофон") }
                } else if (ended != null) {
                    ChatBubble("Звонок завершён: ${ended.reason}", mine = false)
                    Button(onClick = { continueToCall() }, colors = landscapeButtonColors()) {
                        Text("Повторить звонок")
                    }
                }
                TextButton(onClick = { exit(true) }) { Text("Выйти", color = Color.White) }
            }
        }
        return
    }

    CallPulse(
        local = myLogin,
        remote = otherLogin,
        state = callState,
        reconnecting = reconnecting,
        muted = isMuted,
        speaker = speakerphoneEnabled,
        sharing = isScreenSharing,
        shareError = screenShareError,
        onMinimize = { exit(false) },
        onHangUp = { exit(true) },
        onSpeaker = calls::toggleSpeakerphone,
        onMute = calls::toggleMicrophone,
        onShare = {
            if (isScreenSharing) {
                calls.stopScreenShare()
            } else {
                val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
            }
        },
        onView = { viewer = StreamView.PREVIEW }
    )

    if (viewer == StreamView.PREVIEW && callState == CallState.Connected) {
        RemoteScreenViewerDialog(
            otherLogin = otherLogin,
            videoTrack = remoteVideoTrack,
            eglContext = calls.remoteVideoEglContext(),
            onExpand = { viewer = StreamView.FULLSCREEN },
            onDismiss = { viewer = StreamView.CLOSED }
        )
    }
}

private enum class StreamView { CLOSED, PREVIEW, FULLSCREEN }

@Composable
internal fun FullScreenStream(
    videoTrack: VideoTrack?,
    eglContext: EglBase.Context?,
    onReturn: () -> Unit,
    onEndCall: () -> Unit
) {
    BackHandler(onBack = onReturn)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        StreamContent(videoTrack, eglContext)
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
            FilledIconButton(
                onClick = onReturn,
                modifier = Modifier.align(Alignment.TopStart).size(48.dp)
                    .semantics { contentDescription = "Вернуться к меню звонка" },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.Black.copy(alpha = 0.75f),
                    contentColor = Color.White
                )
            ) {
                Text("<", fontSize = 26.sp)
            }
            Button(
                onClick = onEndCall,
                modifier = Modifier.align(Alignment.BottomCenter).heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFBD202A),
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Default.CallEnd, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Завершить звонок")
            }
        }
    }
}

@Composable
internal fun RemoteScreenViewerDialog(
    otherLogin: String,
    videoTrack: VideoTrack?,
    eglContext: EglBase.Context?,
    onExpand: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(480.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Экран пользователя $otherLogin",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = onExpand) {
                        Icon(Icons.Default.Fullscreen, contentDescription = "На весь экран")
                    }
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    StreamContent(videoTrack, eglContext)
                }
                Spacer(Modifier.height(14.dp))
                OutlinedButton(onClick = onDismiss) {
                    Text("Закрыть просмотр")
                }
            }
        }
    }
}

@Composable
private fun StreamContent(videoTrack: VideoTrack?, eglContext: EglBase.Context?) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            videoTrack == null -> Text(
                "Собеседник ещё не включил демонстрацию экрана.",
                color = Color.White,
                modifier = Modifier.padding(20.dp)
            )
            eglContext == null -> CircularProgressIndicator()
            else -> RemoteScreenVideoSurface(videoTrack, eglContext)
        }
    }
}

@Composable
private fun RemoteScreenVideoSurface(
    videoTrack: VideoTrack,
    eglContext: EglBase.Context
) {
    key(videoTrack, eglContext) {
        var aspect by remember { mutableFloatStateOf(0f) }
        AndroidView(
            factory = { context ->
                SurfaceViewRenderer(context).apply {
                    init(eglContext, object : RendererCommon.RendererEvents {
                        override fun onFirstFrameRendered() = Unit

                        override fun onFrameResolutionChanged(width: Int, height: Int, rotation: Int) {
                            if (width <= 0 || height <= 0) return
                            val ratio = if (rotation % 180 == 0) width.toFloat() / height
                                else height.toFloat() / width
                            post { aspect = ratio }
                        }
                    })
                    setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                    setMirror(false)
                    videoTrack.addSink(this)
                }
            },
            modifier = if (aspect > 0f) Modifier.aspectRatio(aspect) else Modifier.fillMaxSize(),
            onRelease = { renderer ->
                // The native receiver may already have been released by a remote hang-up.
                runCatching { videoTrack.removeSink(renderer) }
                renderer.release()
            }
        )
    }
}
