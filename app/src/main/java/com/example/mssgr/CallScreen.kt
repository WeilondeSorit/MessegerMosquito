package com.example.mssgr

import android.app.Activity
import android.content.Context
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.mssgr.ui.theme.NeumorphicShapes
import com.example.mssgr.ui.theme.neumorphicElevated
import com.example.mssgr.ui.theme.neumorphicPressed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallScreen(
    myLogin: String,
    otherLogin: String,
    onEndCall: () -> Unit,
    viewModel: ChatViewModel
) {
    val callState by viewModel.callState.collectAsState()
    val context = LocalContext.current
    var isMuted by remember { mutableStateOf(false) }
    var isScreenSharing by remember { mutableStateOf(false) }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            viewModel.startScreenShare(result.data!!)
            isScreenSharing = true
        }
    }

    LaunchedEffect(Unit) {
        viewModel.joinCall(otherLogin)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Звонок с $otherLogin") },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            viewModel.leaveCall()
                            onEndCall()
                        },
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium)
                    ) {
                        Icon(Icons.Default.Close, "Завершить")
                    }
                },
                modifier = Modifier.neumorphicPressed(cornerRadius = NeumorphicShapes.medium)
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center
        ) {
            when (val state = callState) {
                is CallState.Idle -> Text("Инициализация...")
                is CallState.WaitingForOther -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            modifier = Modifier.neumorphicPressed(cornerRadius = NeumorphicShapes.medium)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text("Ожидание подключения собеседника...")
                    }
                }
                is CallState.Connecting -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            modifier = Modifier.neumorphicPressed(cornerRadius = NeumorphicShapes.medium)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text("Установка соединения...")
                    }
                }
                is CallState.Connected -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Соединение установлено",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(32.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            IconButton(
                                onClick = {
                                    isMuted = !isMuted
                                    viewModel.toggleMicrophone(isMuted)
                                },
                                modifier = Modifier
                                    .size(72.dp)
                                    .neumorphicElevated(cornerRadius = NeumorphicShapes.medium)
                            ) {
                                Icon(
                                    if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                    contentDescription = "Микрофон",
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (isScreenSharing) {
                                        isScreenSharing = false
                                    } else {
                                        val mediaProjectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                        screenCaptureLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
                                    }
                                },
                                modifier = Modifier
                                    .size(72.dp)
                                    .neumorphicElevated(cornerRadius = NeumorphicShapes.medium)
                            ) {
                                Icon(
                                    if (isScreenSharing) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                                    contentDescription = "Экран",
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                    }
                }
                is CallState.Ended -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Звонок завершён: ${state.reason}",
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = onEndCall,
                            modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                disabledContainerColor = MaterialTheme.colorScheme.surface,
                                disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            ),
                            elevation = null
                        ) {
                            Text("Выйти")
                        }
                    }
                }
            }
        }
    }
}
