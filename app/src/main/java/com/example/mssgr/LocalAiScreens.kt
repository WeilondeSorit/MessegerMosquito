package com.example.mssgr

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import com.example.mssgr.ui.theme.NeumorphicShapes
import com.example.mssgr.ui.theme.neumorphicElevated
import com.example.mssgr.ui.theme.neumorphicPressed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalAiHomeScreen(
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    vm: LocalAiViewModel = viewModel()
) {
    val chats by vm.chats.collectAsState()
    val url by vm.baseUrl.collectAsState()
    val models by vm.models.collectAsState()
    val error by vm.error.collectAsState()

    var showSettings by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var endpoint by remember(url) { mutableStateOf(url) }
    var title by remember { mutableStateOf("") }
    var selectedModel by remember { mutableStateOf("") }
    var modelMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.refreshModels()
    }

    LaunchedEffect(models) {
        if (models.isNotEmpty() && selectedModel !in models) {
            selectedModel = models.first()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Локальные персонажи") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("‹") }
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Настройки Ollama")
                    }
                    IconButton(onClick = { showCreate = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Новый персонаж")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
        ) {
            Text(
                text = "Ollama: $url",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            error?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error)
            }

            if (chats.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Персонажей пока нет. Создай первый чат.")
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(chats, key = { it.id }) { chat ->
                        var menuExpanded by remember(chat.id) { mutableStateOf(false) }
                        var showRename by remember(chat.id) { mutableStateOf(false) }
                        var chatTitle by remember(chat.id) { mutableStateOf(chat.title) }
                        Card(
                            modifier = Modifier.fillMaxWidth().neumorphicElevated(NeumorphicShapes.medium),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).clickable {
                                        vm.markOpened(chat.id)
                                        onOpenChat(chat.id)
                                    }.padding(vertical = 4.dp)
                                ) {
                                    Text(chat.title, style = MaterialTheme.typography.titleMedium)
                                    Text(chat.model, style = MaterialTheme.typography.labelSmall)
                                    Text(chat.messages.lastOrNull()?.content ?: "Новый разговор", maxLines = 1)
                                    Text("Сообщений: ${chat.messages.size}", style = MaterialTheme.typography.labelSmall)
                                }
                                Box {
                                    IconButton(onClick = { menuExpanded = true }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "Действия с AI-чатом")
                                    }
                                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                        DropdownMenuItem(
                                            text = { Text("Переименовать") },
                                            onClick = { menuExpanded = false; showRename = true }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Удалить из списка") },
                                            onClick = { menuExpanded = false; vm.deleteChat(chat.id) }
                                        )
                                    }
                                }
                            }
                        }
                        if (showRename) {
                            AlertDialog(
                                onDismissRequest = { showRename = false },
                                title = { Text("Название AI-чата") },
                                text = {
                                    OutlinedTextField(
                                        value = chatTitle,
                                        onValueChange = { chatTitle = it },
                                        label = { Text("Имя чата") },
                                        singleLine = true
                                    )
                                },
                                confirmButton = {
                                    TextButton(onClick = {
                                        vm.updateChat(chat.copy(title = chatTitle.trim().ifBlank { chat.title }))
                                        showRename = false
                                    }) { Text("Сохранить") }
                                },
                                dismissButton = { TextButton(onClick = { showRename = false }) { Text("Отмена") } }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Подключение Ollama") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = endpoint,
                        onValueChange = { endpoint = it },
                        label = { Text("URL сервера") },
                        singleLine = true
                    )
                    Text("Пример: http://192.168.1.100:11434")
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setBaseUrl(endpoint)
                    vm.refreshModels()
                    showSettings = false
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { showSettings = false }) { Text("Отмена") }
            }
        )
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Новый персонаж") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Имя / название чата") },
                        singleLine = true
                    )

                    if (models.isEmpty()) {
                        Text("Сначала проверь подключение Ollama и обнови список моделей.")
                    } else {
                        Box {
                            OutlinedButton(
                                onClick = { modelMenuExpanded = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (selectedModel.isBlank()) "Выбрать модель" else selectedModel)
                            }
                            androidx.compose.material3.DropdownMenu(
                                expanded = modelMenuExpanded,
                                onDismissRequest = { modelMenuExpanded = false }
                            ) {
                                models.forEach { modelName ->
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(modelName) },
                                        onClick = {
                                            selectedModel = modelName
                                            modelMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    TextButton(onClick = { vm.refreshModels() }) {
                        Text("Обновить список моделей")
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = title.isNotBlank() && selectedModel.isNotBlank(),
                    onClick = {
                        vm.createChat(title, selectedModel)
                        title = ""
                        showCreate = false
                    }
                ) { Text("Создать") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text("Отмена") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalAiChatScreen(
    chatId: String,
    onBack: () -> Unit,
    vm: LocalAiViewModel = viewModel()
) {
    val chats by vm.chats.collectAsState()
    val busy by vm.busy.collectAsState()
    val streamingChatId by vm.streamingChatId.collectAsState()
    val error by vm.error.collectAsState()
    val models by vm.models.collectAsState()
    val chat = chats.firstOrNull { it.id == chatId } ?: return

    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    val initialPosition = if (chat.readPosition < 0) chat.messages.lastIndex.coerceAtLeast(0)
        else chat.readPosition.coerceIn(0, chat.messages.lastIndex.coerceAtLeast(0))
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialPosition)

    LaunchedEffect(chatId) {
        vm.markOpened(chatId)
        snapshotFlow { listState.firstVisibleItemIndex }
            .drop(1)
            .distinctUntilChanged()
            .collect { position -> vm.saveReadPosition(chatId, position) }
    }

    // Auto-follow only while an assistant response is streaming. Opening an old chat
    // restores its last reading position rather than jumping to the newest message.
    LaunchedEffect(chat.messages.lastOrNull()?.content?.length, streamingChatId) {
        if (streamingChatId == chatId && chat.messages.isNotEmpty()) {
            listState.scrollToItem(chat.messages.lastIndex)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(chat.title)
                        Text(chat.model, style = MaterialTheme.typography.labelSmall)
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("‹") }
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Настройки персонажа")
                    }
                }
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Сообщение") },
                    maxLines = 4
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = input.isNotBlank() && !busy,
                    onClick = {
                        vm.send(chatId, input)
                        input = ""
                    },
                    modifier = Modifier
                        .size(50.dp)
                        .neumorphicElevated(NeumorphicShapes.medium),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("➤")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            error?.let { message ->
                Text(
                    message,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(8.dp)
                )
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                state = listState,
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.Bottom
            ) {
                items(chat.messages, key = { "${it.role}_${it.timestamp}" }) { message ->
                    // Reuse the exact bubble component used by ordinary messenger chats.
                    // The cursor is only appended to the currently streaming AI message.
                    val isStreamingAssistant =
                        streamingChatId == chatId &&
                                message.role == "assistant" &&
                                message.timestamp == chat.messages.lastOrNull()?.timestamp
                    val visibleText = when {
                        isStreamingAssistant && message.content.isBlank() -> "…"
                        isStreamingAssistant -> message.content + "▌"
                        else -> message.content
                    }
                    MessageBubble(
                        ChatMessage(
                            from = if (message.role == "user") "me" else chat.title,
                            to = "",
                            text = visibleText,
                            timestamp = message.timestamp / 1000L,
                            isMine = message.role == "user"
                        )
                    )
                }
                if (busy && streamingChatId == chatId) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${chat.title} генерирует ответ…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        CharacterSettingsDialog(
            chat = chat,
            availableModels = models,
            onDismiss = { showSettings = false },
            onSave = { updated ->
                vm.updateChat(updated)
                showSettings = false
            },
            onDelete = {
                vm.deleteChat(chatId)
                showSettings = false
                onBack()
            }
        )
    }
}

@Composable
private fun CharacterSettingsDialog(
    chat: LocalAiChat,
    availableModels: List<String>,
    onDismiss: () -> Unit,
    onSave: (LocalAiChat) -> Unit,
    onDelete: () -> Unit
) {
    var title by remember(chat.id) { mutableStateOf(chat.title) }
    var model by remember(chat.id) { mutableStateOf(chat.model) }
    var prompt by remember(chat.id) { mutableStateOf(chat.systemPrompt) }
    var think by remember(chat.id) { mutableStateOf(chat.think) }
    var temperature by remember(chat.id) { mutableStateOf(chat.temperature.toString()) }
    var contextLength by remember(chat.id) { mutableStateOf(chat.contextLength.toString()) }
    var modelMenuExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройки персонажа") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Название чата") },
                    singleLine = true
                )
                if (availableModels.isNotEmpty()) {
                    Box {
                        OutlinedButton(
                            onClick = { modelMenuExpanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Модель: $model")
                        }
                        androidx.compose.material3.DropdownMenu(
                            expanded = modelMenuExpanded,
                            onDismissRequest = { modelMenuExpanded = false }
                        ) {
                            availableModels.forEach { modelName ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(modelName) },
                                    onClick = {
                                        model = modelName
                                        modelMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("Системный промпт") },
                    minLines = 4
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = think,
                        onCheckedChange = { think = it }
                    )
                    Text("Разрешить Thinking (think=true)")
                }
                OutlinedTextField(
                    value = temperature,
                    onValueChange = { temperature = it },
                    label = { Text("Temperature") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = contextLength,
                    onValueChange = { contextLength = it.filter(Char::isDigit).take(7) },
                    label = { Text("Context length (num_ctx)") },
                    singleLine = true
                )
                Text(
                    "Если Thinking выключен, запрос отправляет think=false в Ollama.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        chat.copy(
                            title = title.trim().ifBlank { chat.title },
                            model = model,
                            systemPrompt = prompt,
                            think = think,
                            temperature = temperature.toDoubleOrNull()
                                ?.coerceIn(0.0, 2.0) ?: chat.temperature,
                            contextLength = contextLength.toIntOrNull()
                                ?.coerceIn(512, 262144) ?: chat.contextLength
                        )
                    )
                }
            ) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Удалить") }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        }
    )
}
