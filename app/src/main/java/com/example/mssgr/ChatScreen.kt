package com.example.mssgr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mssgr.ui.theme.NeumorphicShapes
import com.example.mssgr.ui.theme.neumorphic
import com.example.mssgr.ui.theme.neumorphicElevated
import com.example.mssgr.ui.theme.neumorphicPressed
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    myLogin: String,
    otherLogin: String,
    onBack: () -> Unit,
    onCall: () -> Unit,
    onOpenAiChat: (String) -> Unit,
    viewModel: ChatViewModel = viewModel(),
    aiViewModel: LocalAiViewModel = viewModel()
) {
    val messages by viewModel.messages.collectAsState()
    val conversations by viewModel.conversations.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val models by aiViewModel.models.collectAsState()
    val aiError by aiViewModel.error.collectAsState()
    val listState = rememberLazyListState()
    var inputText by remember { mutableStateOf("") }
    var showContinueDialog by remember { mutableStateOf(false) }
    var selectedModel by remember { mutableStateOf("") }
    val chatTitle = conversations.firstOrNull { it.with == otherLogin }?.displayName ?: otherLogin

    var restoredReadPosition by remember(otherLogin) { mutableStateOf(false) }

    LaunchedEffect(otherLogin) {
        viewModel.loadMessagesWith(otherLogin)
    }

    LaunchedEffect(otherLogin, messages.size) {
        if (!restoredReadPosition && messages.isNotEmpty()) {
            val savedPosition = viewModel.getReadPosition(otherLogin)
            val target = if (savedPosition < 0) messages.lastIndex
                else savedPosition.coerceIn(0, messages.lastIndex)
            listState.scrollToItem(target)
            restoredReadPosition = true
            if (target == 0) viewModel.loadOlderMessages(otherLogin)
        } else if (restoredReadPosition && messages.isNotEmpty() && listState.firstVisibleItemIndex == 0) {
            viewModel.loadOlderMessages(otherLogin)
        }
    }

    LaunchedEffect(otherLogin) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .drop(1)
            .distinctUntilChanged()
            .collect { position ->
                viewModel.saveReadPosition(otherLogin, position)
                if (position == 0) viewModel.loadOlderMessages(otherLogin)
            }
    }

    LaunchedEffect(showContinueDialog) {
        if (showContinueDialog) aiViewModel.refreshModels()
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.clearMessages() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Чат с $chatTitle") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium)
                    ) { Text("<", color = MaterialTheme.colorScheme.primary) }
                },
                actions = {
                    IconButton(
                        onClick = { showContinueDialog = true },
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = "Продолжить с помощью ИИ", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(
                        onClick = onCall,
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium)
                    ) {
                        Icon(Icons.Default.Phone, contentDescription = "Позвонить", tint = MaterialTheme.colorScheme.primary)
                    }
                },
                modifier = Modifier.neumorphicPressed(cornerRadius = NeumorphicShapes.medium)
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
        ) {
            when (connectionState) {
                is ConnectionState.Connecting -> LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary
                )
                is ConnectionState.Error -> Text(
                    text = "Оффлайн: показывается сохранённая история. Отправка станет доступна после подключения.",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    style = MaterialTheme.typography.labelMedium
                )
                else -> Unit
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                state = listState,
                verticalArrangement = Arrangement.Bottom
            ) {
                items(messages, key = { if (it.serverId > 0) "server-${it.serverId}" else "${it.from}_${it.timestamp}_${it.text.hashCode()}" }) {
                    MessageBubble(it)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier
                        .weight(1f)
                        .neumorphicPressed(cornerRadius = NeumorphicShapes.medium),
                    placeholder = { Text("Сообщение") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                        focusedLabelColor = MaterialTheme.colorScheme.primary,
                        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        cursorColor = MaterialTheme.colorScheme.primary
                    )
                )
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            viewModel.sendMessage(inputText, otherLogin)
                            inputText = ""
                        }
                    },
                    enabled = inputText.isNotBlank() && connectionState is ConnectionState.Connected,
                    modifier = Modifier
                        .size(50.dp)
                        .neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        disabledContainerColor = MaterialTheme.colorScheme.surface,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    elevation = null,
                    contentPadding = PaddingValues(0.dp)
                ) { Text(">", color = MaterialTheme.colorScheme.primary) }
            }
        }
    }

    if (showContinueDialog) {
        AlertDialog(
            onDismissRequest = { showContinueDialog = false },
            title = { Text("Продолжить чат с ИИ") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("В модель будет передана история до сообщения, которое сейчас находится в верхней части экрана.")
                    if (models.isEmpty()) {
                        Text("Модели Ollama не получены. Проверь подключение в настройках локальных персонажей.")
                    } else {
                        var expanded by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (selectedModel.isBlank()) "Выбрать модель" else selectedModel)
                            }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                models.forEach { model ->
                                    DropdownMenuItem(
                                        text = { Text(model) },
                                        onClick = { selectedModel = model; expanded = false }
                                    )
                                }
                            }
                        }
                    }
                    aiError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text("Сообщений в передаваемой истории: ${(listState.firstVisibleItemIndex + 1).coerceAtMost(messages.size)}")
                }
            },
            confirmButton = {
                TextButton(
                    enabled = models.isNotEmpty() && selectedModel.isNotBlank() && messages.isNotEmpty(),
                    onClick = {
                        val end = (listState.firstVisibleItemIndex + 1).coerceIn(1, messages.size)
                        val history = messages.take(end)
                        val id = aiViewModel.createChatFromHistory(
                            title = "Продолжение: $chatTitle",
                            model = selectedModel,
                            history = history
                        )
                        showContinueDialog = false
                        if (id != null) onOpenAiChat(id)
                    }
                ) { Text("Создать AI-чат") }
            },
            dismissButton = {
                TextButton(onClick = { showContinueDialog = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
fun MessageBubble(message: ChatMessage) {
    val alignment = if (message.isMine) Alignment.End else Alignment.Start
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalAlignment = alignment
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(NeumorphicShapes.medium))
                .neumorphic(
                    cornerRadius = NeumorphicShapes.medium,
                    isPressed = message.isMine
                )
                .padding(12.dp)
        ) {
            Text(text = message.text, color = MaterialTheme.colorScheme.onSurface)
        }
        Text(
            text = formatMessageTime(message.timestamp),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatMessageTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp * 1000))
