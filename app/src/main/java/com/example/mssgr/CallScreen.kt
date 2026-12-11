package com.example.mssgr

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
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
import androidx.core.content.ContextCompat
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
    var microphoneDenied by remember { mutableStateOf(false) }

    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        microphoneDenied = !granted
        if (granted) viewModel.joinCall(otherLogin)
    }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            viewModel.startScreenShare(result.data!!)
            isScreenSharing = true
        }
    }

    LaunchedEffect(otherLogin) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            viewModel.joinCall(otherLogin)
        } else {
            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Звонок с $otherLogin") },
                navigationIcon = {
                    IconButton(
                        onClick = onEndCall,
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Завершить звонок")
                    }
                },
                modifier = Modifier.neumorphicPressed(cornerRadius = NeumorphicShapes.medium)
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center
        ) {
            when {
                microphoneDenied -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text("Для звонка нужен доступ к микрофону.")
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        elevation = null
                    ) { Text("Разрешить микрофон") }
                }
                callState is CallState.Idle -> Text("Подготовка звонка...")
                callState is CallState.WaitingForOther -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(16.dp))
                    Text("Ожидание подключения собеседника...")
                }
                callState is CallState.Connecting -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(16.dp))
                    Text("Установка соединения...")
                }
                callState is CallState.Connected -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Соединение установлено", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(32.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        IconButton(
                            onClick = {
                                isMuted = !isMuted
                                viewModel.toggleMicrophone(isMuted)
                            },
                            modifier = Modifier.size(72.dp).neumorphicElevated(NeumorphicShapes.medium)
                        ) {
                            Icon(
                                if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "Микрофон",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                if (isScreenSharing) {
                                    viewModel.stopScreenShare()
                                    isScreenSharing = false
                                } else {
                                    val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
                                }
                            },
                            modifier = Modifier.size(72.dp).neumorphicElevated(NeumorphicShapes.medium)
                        ) {
                            Icon(
                                if (isScreenSharing) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                                contentDescription = "Демонстрация экрана",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                    Button(
                        onClick = onEndCall,
                        modifier = Modifier.neumorphicElevated(NeumorphicShapes.medium),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        elevation = null
                    ) { Text("Завершить звонок") }
                }
                callState is CallState.Ended -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Звонок завершён: ${(callState as CallState.Ended).reason}",
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onEndCall,
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        elevation = null
                    ) { Text("Выйти") }
                }
            }
        }
    }
}
