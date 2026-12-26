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
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalAiHomeScreen(
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    vm: LocalAiViewModel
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

    LandscapeScaffold(
        title = "Локальные персонажи",
        onBack = onBack,
        wallpaper = Wallpaper.STARS,
        actions = {
            IconButton(onClick = { showSettings = true }) {
                Icon(Icons.Default.Settings, contentDescription = "Настройки Ollama")
            }
            IconButton(onClick = { showCreate = true }) {
                Icon(Icons.Default.Add, contentDescription = "Новый персонаж")
            }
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
                color = Color.White
            )
            error?.let { message ->
                OfflineBanner(message)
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
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).clickable {
                                        onOpenChat(chat.id)
                                    }.padding(vertical = 4.dp)
                                ) {
                                    Text(chat.title, style = MaterialTheme.typography.titleMedium)
                                    Text(chat.model, style = MaterialTheme.typography.labelSmall)
                                    Text(chat.messages.lastOrNull()?.content?.take(240) ?: "Новый разговор", maxLines = 1)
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
                    Text("Пример: https://ollama.example.org")
                    if (endpoint.startsWith("http:", ignoreCase = true)) {
                        Text(
                            if (BuildConfig.DEBUG) "HTTP передаёт переписку без шифрования."
                            else "Для этой сборки нужен адрес HTTPS.",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = isValidEndpoint(endpoint, BuildConfig.DEBUG), onClick = {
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
    vm: LocalAiViewModel
) {
    val chats by vm.chats.collectAsState()
    val busy by vm.busy.collectAsState()
    val streamingChatId by vm.streamingChatId.collectAsState()
    val error by vm.error.collectAsState()
    val models by vm.models.collectAsState()
    val chat = chats.firstOrNull { it.id == chatId } ?: return

    val profiles by vm.descriptions.collectAsState()
    val selectedProfile = profiles.firstOrNull { it.id == chat.userDescriptionId }
    var showProfiles by remember(chatId) { mutableStateOf(false) }
    val formatter = rememberMessageTimeFormatter()
    var showSettings by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(chatId) { vm.markOpened(chatId) }
    ChatScroll(
        chatId, listState, chat.messages.size, chat.messages.size, chat.readPosition,
        onSave = { vm.saveReadPosition(chatId, it) }
    )

    LandscapeScaffold(
        title = chat.title,
        subtitle = chat.model,
        onBack = onBack,
        chatKey = ollamaStyle(vm.suffix, chatId),
        actions = {
            IconButton(onClick = { showProfiles = true }) {
                Icon(Icons.Default.Person, contentDescription = "Описание пользователя",
                    tint = if (selectedProfile == null) Color.White
                        else mint)
            }
            IconButton(onClick = { showSettings = true }) {
                Icon(Icons.Default.Settings, contentDescription = "Настройки персонажа")
            }
        }
    ) { padding ->
        // Match ChatScreen: apply Scaffold insets first, then IME insets to the
        // entire content column. Keeping imePadding only on a Scaffold bottomBar
        // can place the composer underneath Android's navigation controls.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
        ) {
            error?.let { OfflineBanner(it) }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                state = listState,
                reverseLayout = true,
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.Bottom
            ) {
                items(chat.messages.size, key = { chat.messages.lastIndex - it }) { index ->
                    val message = chat.messages[chat.messages.lastIndex - index]
                    val isStreamingAssistant =
                        streamingChatId == chatId &&
                            message.role == "assistant" &&
                            index == 0
                    val visibleText = if (isStreamingAssistant) {
                        val response by vm.streamingText.collectAsState()
                        if (response.isBlank()) "…" else response + "▌"
                    } else message.content
                    MessageBubble(
                        ChatMessage(
                            from = if (message.role == "user") "me" else chat.title,
                            to = "",
                            text = visibleText,
                            timestamp = message.timestamp / 1000L,
                            isMine = message.role == "user"
                        ), Modifier.animateItem(), formatter
                    )
                }
            }
            if (busy && streamingChatId == chatId) {
                Text(
                    "${chat.title} генерирует ответ…",
                    modifier = Modifier.padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }

            ChatDraft(chatId, !busy) {
                vm.send(chatId, it)
                true
            }
        }
    }

    if (showSettings) {
        CharacterSettingsDialog(
            profileName = selectedProfile?.name,
            onProfiles = { showProfiles = true },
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

    if (showProfiles) {
        DescriptionPicker(
            profiles = profiles,
            selected = chat.userDescriptionId,
            onSelect = { vm.selectDescription(chatId, it); showProfiles = false },
            onSave = vm::saveDescription,
            onDelete = vm::deleteDescription,
            onDismiss = { showProfiles = false }
        )
    }
}

@Composable
private fun CharacterSettingsDialog(
    profileName: String?,
    onProfiles: () -> Unit,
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
                OutlinedButton(onClick = onProfiles, modifier = Modifier.fillMaxWidth()) {
                    Text("Описание пользователя: ${profileName ?: "не выбрано"}")
                }
                Text("Выбранное описание отправляется в Ollama с каждым запросом этого чата.",
                    style = MaterialTheme.typography.bodySmall)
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
