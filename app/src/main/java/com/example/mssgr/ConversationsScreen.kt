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
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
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
    onOpenLocalAi: () -> Unit,
    onOpenLocalAiChat: (String) -> Unit,
    viewModel: ChatViewModel = viewModel(),
    aiViewModel: LocalAiViewModel = viewModel()
) {
    val conversations by viewModel.conversations.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val aiChats by aiViewModel.chats.collectAsState()

    var showNewChatDialog by remember { mutableStateOf(false) }
    var showDeveloperMenu by remember { mutableStateOf(false) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }
    var newChatUser by remember { mutableStateOf("") }
    var plusTapCount by remember { mutableIntStateOf(0) }
    var developerModeEnabled by remember { mutableStateOf(false) }
    var isSshMode by remember { mutableStateOf(false) }
    var sshLogin by remember { mutableStateOf("") }
    var sshHost by remember { mutableStateOf("") }
    var sshPort by remember { mutableStateOf("22") }
    var sshPassword by remember { mutableStateOf("") }
    val context = LocalContext.current

    val recentItems = remember(conversations, aiChats) {
        buildList {
            conversations.filter { it.lastOpenedAt > 0L && !it.isHidden }.forEach { chat ->
                add(
                    RecentChatItem(
                        id = chat.with,
                        title = chat.displayName,
                        preview = chat.lastMessage,
                        openedAt = chat.lastOpenedAt,
                        isAi = false
                    )
                )
            }
            aiChats.filter { it.lastOpenedAt > 0L }.forEach { chat ->
                add(
                    RecentChatItem(
                        id = chat.id,
                        title = chat.title,
                        preview = chat.messages.lastOrNull()?.content ?: "Локальный AI-чат",
                        openedAt = chat.lastOpenedAt,
                        isAi = true
                    )
                )
            }
        }.sortedByDescending { it.openedAt }.take(8)
    }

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
                    IconButton(onClick = { showBulkDeleteDialog = true }) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "Удалить чаты с одним сообщением", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(
                        onClick = {
                            if (developerModeEnabled) showDeveloperMenu = true
                            else {
                                plusTapCount++
                                if (plusTapCount >= 6) {
                                    developerModeEnabled = true
                                    showDeveloperMenu = true
                                    Toast.makeText(context, "Режим разработчика включён", Toast.LENGTH_SHORT).show()
                                } else showNewChatDialog = true
                            }
                        },
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.small)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Новый чат", tint = MaterialTheme.colorScheme.primary)
                    }
                },
                modifier = Modifier.neumorphicPressed(cornerRadius = NeumorphicShapes.small)
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(paddingValues),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            when (connectionState) {
                is ConnectionState.Error -> item {
                    OfflineBanner("ОФФЛАЙН • сохранённые чаты доступны. Переподключение продолжается.")
                }
                is ConnectionState.Connecting -> item {
                    OfflineBanner("Подключение к серверу… локальные чаты доступны.")
                }
                is ConnectionState.Connected -> Unit
            }

            if (recentItems.isNotEmpty()) {
                item {
                    Text("Недавно открытые", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 4.dp))
                }
                items(recentItems, key = { "recent_${it.isAi}_${it.id}" }) { recent ->
                    RecentChatRow(
                        item = recent,
                        onClick = {
                            if (recent.isAi) onOpenLocalAiChat(recent.id)
                            else onStartChat(recent.id)
                        }
                    )
                }
            }

            item {
                Text("Чаты", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
            }
            if (conversations.isEmpty()) {
                item {
                    Text(
                        if (connectionState is ConnectionState.Error) "Нет сохранённых диалогов. Подключись к серверу, чтобы загрузить список."
                        else "Пока нет диалогов",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 18.dp)
                    )
                }
            } else {
                items(conversations, key = { "peer_${it.with}" }) { conversation ->
                    ConversationItem(
                        conversation = conversation,
                        onClick = { onStartChat(conversation.with) },
                        onRename = { title -> viewModel.renameConversation(conversation.with, title) },
                        onDelete = { viewModel.deleteConversationFromList(conversation.with) }
                    )
                }
            }
        }
    }

    if (showBulkDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteDialog = false },
            title = { Text("Удалить короткие чаты?") },
            text = { Text("Из списка будут скрыты обычные и AI-чаты, в которых ровно одно сообщение. История на сервере не удаляется.") },
            confirmButton = {
                TextButton(onClick = {
                    val human = viewModel.deleteSingleMessageChats()
                    val ai = aiViewModel.deleteSingleMessageChats()
                    showBulkDeleteDialog = false
                    Toast.makeText(context, "Скрыто чатов: ${human + ai}", Toast.LENGTH_SHORT).show()
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { showBulkDeleteDialog = false }) { Text("Отмена") } }
        )
    }

    if (showDeveloperMenu) {
        AlertDialog(
            onDismissRequest = { showDeveloperMenu = false },
            title = { Text("Меню разработчика") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Инструменты разработчика", style = MaterialTheme.typography.titleSmall)
                    OutlinedButton(onClick = { showDeveloperMenu = false; onOpenLocalAi() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Локальные персонажи Ollama")
                    }
                    OutlinedButton(onClick = { showDeveloperMenu = false; onOpenCharacterArchive() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Character.AI: архив диалогов")
                    }
                    OutlinedButton(onClick = {
                        showDeveloperMenu = false
                        showNewChatDialog = true
                        isSshMode = true
                    }, modifier = Modifier.fillMaxWidth()) { Text("Подключиться по SSH") }
                }
            },
            confirmButton = { TextButton(onClick = { showDeveloperMenu = false }) { Text("Закрыть") } }
        )
    }

    if (showNewChatDialog) {
        AlertDialog(
            onDismissRequest = { showNewChatDialog = false; isSshMode = false },
            title = { Text(if (isSshMode) "SSH-подключение" else "Новый чат") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isSshMode) {
                        OutlinedTextField(value = sshLogin, onValueChange = { sshLogin = it }, label = { Text("Пользователь SSH") }, singleLine = true)
                        OutlinedTextField(value = sshHost, onValueChange = { sshHost = it }, label = { Text("Хост или IP") }, singleLine = true)
                        OutlinedTextField(value = sshPort, onValueChange = { sshPort = it.filter(Char::isDigit).take(5) }, label = { Text("Порт") }, singleLine = true)
                        OutlinedTextField(value = sshPassword, onValueChange = { sshPassword = it }, label = { Text("Пароль (необязательно)") }, singleLine = true)
                    } else {
                        OutlinedTextField(value = newChatUser, onValueChange = { newChatUser = it }, label = { Text("Никнейм собеседника") }, singleLine = true)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showNewChatDialog = false
                    if (isSshMode) {
                        onStartSsh(SshConnectionParams(sshLogin.trim(), sshHost.trim(), sshPort.toIntOrNull() ?: 22, sshPassword))
                        isSshMode = false
                    } else if (newChatUser.isNotBlank()) onStartChat(newChatUser.trim())
                }) { Text("Начать") }
            },
            dismissButton = { TextButton(onClick = { showNewChatDialog = false; isSshMode = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun OfflineBanner(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), style = MaterialTheme.typography.labelMedium)
    }
}

private data class RecentChatItem(
    val id: String,
    val title: String,
    val preview: String,
    val openedAt: Long,
    val isAi: Boolean
)

@Composable
private fun RecentChatRow(item: RecentChatItem, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(if (item.isAi) "AI" else "Чат", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            Text(item.preview, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(formatConversationTime(item.openedAt / 1000L), style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.End))
        }
    }
}

@Composable
fun ConversationItem(
    conversation: Conversation,
    onClick: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var newTitle by remember(conversation.title) { mutableStateOf(conversation.displayName) }

    Card(
        modifier = Modifier.fillMaxWidth().neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 4.dp)) {
                Text(conversation.displayName, style = MaterialTheme.typography.titleMedium)
                if (conversation.title != null) Text(conversation.with, style = MaterialTheme.typography.labelSmall)
                Text(conversation.lastMessage, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (conversation.timestamp > 0) formatConversationTime(conversation.timestamp) else "Новый чат",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.End)
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Действия с чатом")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("Переименовать") }, onClick = { menuExpanded = false; renameDialog = true })
                    DropdownMenuItem(text = { Text("Удалить из списка") }, onClick = { menuExpanded = false; onDelete() })
                }
            }
        }
    }

    if (renameDialog) {
        AlertDialog(
            onDismissRequest = { renameDialog = false },
            title = { Text("Название чата") },
            text = {
                OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("Имя чата") }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = { onRename(newTitle.trim()); renameDialog = false }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { renameDialog = false }) { Text("Отмена") } }
        )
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
