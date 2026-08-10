package com.example.mssgr

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mssgr.ui.theme.NeumorphicShapes
import com.example.mssgr.ui.theme.neumorphicElevated
import com.example.mssgr.ui.theme.neumorphicPressed
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationsScreen(
    myLogin: String,
    onStartChat: (String) -> Unit,
    onStartSsh: (SshConnectionParams) -> Unit,
    viewModel: ChatViewModel = viewModel()
) {
    val conversations by viewModel.conversations.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    var showNewChatDialog by remember { mutableStateOf(false) }
    var newChatUser by remember { mutableStateOf("") }

    // Для режима разработчика
    var dialogOpenCount by remember { mutableStateOf(0) }
    var developerModeEnabled by remember { mutableStateOf(false) }
    var isSshMode by remember { mutableStateOf(false) }
    // Поля SSH
    var sshLogin by remember { mutableStateOf("") }
    var sshHost by remember { mutableStateOf("") }
    var sshPort by remember { mutableStateOf("22") }
    var sshPassword by remember { mutableStateOf("") }

    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Диалоги ($myLogin)") },
                actions = {
                    IconButton(
                        onClick = { showNewChatDialog = true },
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.small)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Новый чат")
                    }
                },
                modifier = Modifier.neumorphicPressed(cornerRadius = NeumorphicShapes.small)
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when (connectionState) {
                is ConnectionState.Connecting -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.neumorphicPressed(cornerRadius = NeumorphicShapes.medium)
                        )
                    }
                }
                is ConnectionState.Error -> {
                    Text(
                        text = "Ошибка: ${(connectionState as ConnectionState.Error).message}",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                else -> {
                    if (conversations.isEmpty()) {
                        Text(
                            text = "Нет диалогов. Начните новый чат.",
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(conversations) { conv ->
                                ConversationItem(conv) {
                                    onStartChat(conv.with)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Диалог нового чата
    if (showNewChatDialog) {
        AlertDialog(
            onDismissRequest = {
                showNewChatDialog = false
                dialogOpenCount++
                if (dialogOpenCount >= 6 && !developerModeEnabled) {
                    developerModeEnabled = true
                    Toast.makeText(context, "Режим разработчика включён!", Toast.LENGTH_SHORT).show()
                }
            },
            title = { Text("Новый чат") },
            text = {
                Column {
                    if (developerModeEnabled) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = isSshMode,
                                onCheckedChange = { isSshMode = it }
                            )
                            Text("Подключиться к компьютеру по SSH")
                        }
                        if (isSshMode) {
                            OutlinedTextField(
                                value = sshLogin,
                                onValueChange = { sshLogin = it },
                                label = { Text("Логин (пользователь)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .neumorphicPressed(cornerRadius = NeumorphicShapes.small),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    disabledBorderColor = Color.Transparent,
                                    focusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                    unfocusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = sshHost,
                                onValueChange = { sshHost = it },
                                label = { Text("Хост (IP или домен)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .neumorphicPressed(cornerRadius = NeumorphicShapes.small),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    disabledBorderColor = Color.Transparent,
                                    focusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                    unfocusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = sshPort,
                                onValueChange = { sshPort = it },
                                label = { Text("Порт (по умолчанию 22)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .neumorphicPressed(cornerRadius = NeumorphicShapes.small),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    disabledBorderColor = Color.Transparent,
                                    focusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                    unfocusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = sshPassword,
                                onValueChange = { sshPassword = it },
                                label = { Text("Пароль (опционально)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .neumorphicPressed(cornerRadius = NeumorphicShapes.small),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    disabledBorderColor = Color.Transparent,
                                    focusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                    unfocusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                            )
                        } else {
                            OutlinedTextField(
                                value = newChatUser,
                                onValueChange = { newChatUser = it },
                                label = { Text("Логин собеседника") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .neumorphicPressed(cornerRadius = NeumorphicShapes.small),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    disabledBorderColor = Color.Transparent,
                                    focusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                    unfocusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = newChatUser,
                            onValueChange = { newChatUser = it },
                            label = { Text("Логин собеседника") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicPressed(cornerRadius = NeumorphicShapes.small),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                disabledBorderColor = Color.Transparent,
                                focusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                unfocusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                            )
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNewChatDialog = false
                        if (developerModeEnabled && isSshMode) {
                            val port = sshPort.toIntOrNull() ?: 22
                            val params = SshConnectionParams(
                                login = sshLogin,
                                host = sshHost,
                                port = port,
                                password = sshPassword
                            )
                            onStartSsh(params)
                        } else {
                            if (newChatUser.isNotBlank()) {
                                onStartChat(newChatUser)
                            }
                        }
                    },
                    modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium)
                ) {
                    Text("Начать")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showNewChatDialog = false
                        dialogOpenCount++
                        if (dialogOpenCount >= 6 && !developerModeEnabled) {
                            developerModeEnabled = true
                            Toast.makeText(context, "Режим разработчика включён!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium)
                ) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
fun ConversationItem(conv: Conversation, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Text(
                text = conv.with,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = conv.lastMessage,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Text(
                text = formatTime(conv.timestamp),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

private fun formatTime(timestamp: Long): String {
    val date = Date(timestamp * 1000)
    return SimpleDateFormat("HH:mm dd.MM", Locale.getDefault()).format(date)
}

data class SshConnectionParams(
    val login: String,
    val host: String,
    val port: Int = 22,
    val password: String = ""
)