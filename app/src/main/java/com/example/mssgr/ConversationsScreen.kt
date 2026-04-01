package com.example.mssgr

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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationsScreen(
    myLogin: String,
    onStartChat: (String) -> Unit,
    viewModel: ChatViewModel = viewModel()
) {
    val conversations by viewModel.conversations.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    var showNewChatDialog by remember { mutableStateOf(false) }
    var newChatUser by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Диалоги ($myLogin)") },
                actions = {
                    IconButton(onClick = { showNewChatDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Новый чат")
                    }
                }
            )
        },
        content = { paddingValues ->
            Box(modifier = Modifier.padding(paddingValues)) {
                when (connectionState) {
                    is ConnectionState.Connecting -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    is ConnectionState.Error -> {
                        Text(
                            text = "Ошибка: ${(connectionState as ConnectionState.Error).message}",
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                    else -> {
                        if (conversations.isEmpty()) {
                            Text(
                                text = "Нет диалогов. Начните новый чат.",
                                modifier = Modifier.padding(16.dp)
                            )
                        } else {
                            LazyColumn {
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
    )

    if (showNewChatDialog) {
        AlertDialog(
            onDismissRequest = { showNewChatDialog = false },
            title = { Text("Новый чат") },
            text = {
                OutlinedTextField(
                    value = newChatUser,
                    onValueChange = { newChatUser = it },
                    label = { Text("Логин собеседника") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newChatUser.isNotBlank()) {
                            showNewChatDialog = false
                            onStartChat(newChatUser)
                        }
                    }
                ) {
                    Text("Начать")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewChatDialog = false }) {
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
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clickable { onClick() },
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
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