package com.example.mssgr

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mssgr.ui.theme.NeumorphicShapes
import com.example.mssgr.ui.theme.neumorphicElevated
import com.example.mssgr.ui.theme.neumorphicPressed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationsScreen(
    myLogin: String,
    onStartChat: (String) -> Unit,
    onStartSsh: (SshConnectionParams) -> Unit,
    onOpenCharacterArchive: () -> Unit,
    viewModel: ChatViewModel = viewModel()
) {
    val conversations by viewModel.conversations.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    var showNewChatDialog by remember { mutableStateOf(false) }
    var newChatUser by remember { mutableStateOf("") }

    var plusTapCount by remember { mutableIntStateOf(0) }
    var developerModeEnabled by remember { mutableStateOf(false) }
    var isSshMode by remember { mutableStateOf(false) }
    var sshLogin by remember { mutableStateOf("") }
    var sshHost by remember { mutableStateOf("") }
    var sshPort by remember { mutableStateOf("22") }
    var sshPassword by remember { mutableStateOf("") }

    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Mosquito")
                        Text(myLogin, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            plusTapCount++
                            if (plusTapCount >= 6 && !developerModeEnabled) {
                                developerModeEnabled = true
                                Toast.makeText(context, "Режим разработчика включён", Toast.LENGTH_SHORT).show()
                            }
                            showNewChatDialog = true
                        },
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.small)
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Новый чат",
                            tint = MaterialTheme.colorScheme.primary
                        )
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
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                is ConnectionState.Error -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            "Ошибка соединения: ${(connectionState as ConnectionState.Error).message}",
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(12.dp))
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Text("Повторное подключение...")
                    }
                }
                else -> {
                    if (conversations.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Пока нет диалогов", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(conversations, key = { it.with }) { conversation ->
                                ConversationItem(conversation) { onStartChat(conversation.with) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewChatDialog) {
        AlertDialog(
            onDismissRequest = { showNewChatDialog = false },
            title = { Text(if (!developerModeEnabled) "Новый чат" else if (isSshMode) "SSH-подключение" else "Меню разработчика") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (developerModeEnabled) {
                        Text("Инструменты разработчика", style = MaterialTheme.typography.titleSmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = isSshMode,
                                onCheckedChange = { isSshMode = it },
                                colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                            )
                            Text("Подключиться к компьютеру по SSH")
                        }
                        OutlinedButton(
                            onClick = {
                                showNewChatDialog = false
                                onOpenCharacterArchive()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Text("Character.AI: архив диалогов")
                        }
                    }

                    if (developerModeEnabled && isSshMode) {
                        OutlinedTextField(
                            value = sshLogin,
                            onValueChange = { sshLogin = it },
                            label = { Text("Пользователь SSH") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = sshHost,
                            onValueChange = { sshHost = it },
                            label = { Text("Хост или IP") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = sshPort,
                            onValueChange = { sshPort = it.filter(Char::isDigit).take(5) },
                            label = { Text("Порт") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = sshPassword,
                            onValueChange = { sshPassword = it },
                            label = { Text("Пароль (необязательно)") },
                            singleLine = true
                        )
                    } else {
                        OutlinedTextField(
                            value = newChatUser,
                            onValueChange = { newChatUser = it },
                            label = { Text("Никнейм собеседника") },
                            singleLine = true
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
                            onStartSsh(
                                SshConnectionParams(
                                    login = sshLogin.trim(),
                                    host = sshHost.trim(),
                                    port = port,
                                    password = sshPassword
                                )
                            )
                        } else if (newChatUser.isNotBlank()) {
                            onStartChat(newChatUser.trim())
                        }
                    },
                    modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Начать", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showNewChatDialog = false },
                    modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Отмена", color = MaterialTheme.colorScheme.primary)
                }
            }
        )
    }
}

@Composable
fun ConversationItem(conversation: Conversation, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp)
        ) {
            Text(conversation.with, style = MaterialTheme.typography.titleMedium)
            Text(
                conversation.lastMessage,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Text(
                formatConversationTime(conversation.timestamp),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

private fun formatConversationTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm dd.MM", Locale.getDefault()).format(Date(timestamp * 1000))

data class SshConnectionParams(
    val login: String,
    val host: String,
    val port: Int = 22,
    val password: String = ""
)
