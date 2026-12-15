package com.example.mssgr

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterExportScreen(
    onBack: () -> Unit,
    initialExportId: String? = null,
    initialChatId: String? = null,
    onOpenAiChat: (String) -> Unit = {},
    viewModel: CharacterExportViewModel = viewModel(),
    aiViewModel: LocalAiViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exports by viewModel.exports.collectAsState()
    val chats by viewModel.chats.collectAsState()
    val chatSortMode by viewModel.chatSortMode.collectAsState()
    val selectedExportId by viewModel.selectedExportId.collectAsState()
    val selectedChatId by viewModel.selectedChatId.collectAsState()
    val reader by viewModel.reader.collectAsState()
    val isImporting by viewModel.isImporting.collectAsState()
    val status by viewModel.status.collectAsState()
    val models by aiViewModel.models.collectAsState()
    val aiError by aiViewModel.error.collectAsState()

    var showContinueDialog by remember { mutableStateOf(false) }
    var selectedModel by remember { mutableStateOf("") }
    var modelMenuExpanded by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CharacterChatInfo?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<CharacterChatInfo?>(null) }
    var pendingContinueChat by remember { mutableStateOf<CharacterChatInfo?>(null) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }
    var creatingAiChat by remember { mutableStateOf(false) }

    LaunchedEffect(initialExportId, initialChatId) {
        if (!initialExportId.isNullOrBlank() && !initialChatId.isNullOrBlank()) {
            viewModel.openRecentChat(initialExportId, initialChatId)
        }
    }
    LaunchedEffect(showContinueDialog) {
        if (showContinueDialog) aiViewModel.refreshModels()
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importExport(uri, getDisplayName(context, uri))
    }

    val selectedChat = chats.firstOrNull { it.chatId == selectedChatId }
    val title = when {
        selectedChat != null -> selectedChat.title
        selectedChatId != null -> "Диалог Character.AI"
        selectedExportId != null -> "Диалоги архива"
        else -> "Архив Character.AI"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            when {
                                initialChatId != null -> onBack()
                                selectedChatId != null -> viewModel.backToChats()
                                selectedExportId != null -> viewModel.backToExports()
                                else -> onBack()
                            }
                        }
                    ) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    if (selectedExportId != null && selectedChatId == null) {
                        IconButton(onClick = { showBulkDeleteDialog = true }) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "Удалить короткие архивные чаты")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (selectedChatId == null) {
                OutlinedButton(
                    onClick = {
                        filePicker.launch(arrayOf("application/json", "text/json", "text/plain", "application/octet-stream"))
                    },
                    enabled = !isImporting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isImporting) "Импортирование…" else "Импортировать message.json")
                }
            }

            if (isImporting) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            status?.let { message -> Text(message, style = MaterialTheme.typography.bodySmall) }

            when {
                selectedChatId != null -> {
                    CharacterMessageReader(
                        chatId = selectedChat?.title ?: selectedChatId,
                        state = reader,
                        onPrevious = viewModel::previousMessage,
                        onNext = viewModel::nextMessage,
                        onContinueWithAi = { pendingContinueChat = null; showContinueDialog = true }
                    )
                }
                selectedExportId != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Диалогов в архиве: ${chats.size}",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        var sortMenuExpanded by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { sortMenuExpanded = true }) {
                                Text("Сортировка")
                            }
                            DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                                CharacterChatSortMode.values().forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text(mode.label) },
                                        onClick = {
                                            viewModel.setChatSortMode(mode)
                                            sortMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                    if (chats.isEmpty()) {
                        Text("В этом архиве нет доступных диалогов.")
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(chats, key = { it.chatId }) { chat ->
                                CharacterArchiveChatRow(
                                    chat = chat,
                                    onOpen = { viewModel.openChat(chat.chatId) },
                                    onRename = {
                                        renameTarget = chat
                                        renameText = chat.title
                                    },
                                    onDelete = { deleteTarget = chat },
                                    onContinue = {
                                        pendingContinueChat = chat
                                        showContinueDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        "Импортированные архивы хранятся на телефоне. Открытые диалоги появятся в разделе недавно открытых на главном экране.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (exports.isEmpty()) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) { Text("Архивы ещё не импортированы. Выберите message.json выше.") }
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(exports, key = { it.id }) { export ->
                                Card(
                                    modifier = Modifier.fillMaxWidth().clickable { viewModel.openExport(export.id) },
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(export.displayName, fontWeight = FontWeight.SemiBold)
                                        Text("Диалогов: ${export.chatCount} · сообщений: ${export.messageCount}")
                                        Text("Импортирован ${formatImportedAt(export.importedAt)}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (renameTarget != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Название диалога") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Имя чата") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val exportId = selectedExportId
                    val target = renameTarget
                    if (exportId != null && target != null) viewModel.renameChat(exportId, target.chatId, renameText)
                    renameTarget = null
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Отмена") } }
        )
    }

    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Удалить диалог из архива?") },
            text = { Text("Сообщения этого диалога будут удалены из локальной базы приложения. Остальные диалоги архива останутся.") },
            confirmButton = {
                TextButton(onClick = {
                    val exportId = selectedExportId
                    val chat = deleteTarget
                    if (exportId != null && chat != null) viewModel.deleteChat(exportId, chat.chatId)
                    deleteTarget = null
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Отмена") } }
        )
    }

    if (showBulkDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteDialog = false },
            title = { Text("Удалить короткие диалоги?") },
            text = { Text("Будут удалены из текущего архива Character.AI диалоги, содержащие ровно одно сообщение.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteSingleMessageChats(selectedExportId) { count ->
                        Toast.makeText(context, "Удалено коротких диалогов: $count", Toast.LENGTH_SHORT).show()
                    }
                    showBulkDeleteDialog = false
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { showBulkDeleteDialog = false }) { Text("Отмена") } }
        )
    }

    if (showContinueDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!creatingAiChat) {
                    showContinueDialog = false
                    pendingContinueChat = null
                }
            },
            title = { Text("Продолжить диалог с ИИ") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (pendingContinueChat != null) {
                            "В Ollama будет передана история до последнего сохранённого места чтения этого диалога."
                        } else {
                            "В Ollama будет передана история до текущего сообщения включительно."
                        }
                    )
                    if (models.isEmpty()) {
                        Text("Список моделей не получен. Проверь подключение Ollama и открой настройки локальных персонажей.")
                        TextButton(onClick = { aiViewModel.refreshModels() }) { Text("Повторить загрузку моделей") }
                    } else {
                        Box {
                            OutlinedButton(onClick = { modelMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (selectedModel.isBlank()) "Выбрать модель" else selectedModel)
                            }
                            DropdownMenu(expanded = modelMenuExpanded, onDismissRequest = { modelMenuExpanded = false }) {
                                models.forEach { model ->
                                    DropdownMenuItem(
                                        text = { Text(model) },
                                        onClick = { selectedModel = model; modelMenuExpanded = false }
                                    )
                                }
                            }
                        }
                    }
                    aiError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text(
                        "Сообщений в передаваемой истории: ${pendingContinueChat?.let { it.readPosition.takeIf { position -> position > 0 } ?: it.messageCount } ?: reader.currentPosition}"
                    )
                    if (creatingAiChat) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !creatingAiChat && models.isNotEmpty() && selectedModel.isNotBlank() &&
                            (pendingContinueChat != null || reader.currentPosition > 0),
                    onClick = {
                        creatingAiChat = true
                        scope.launch {
                            try {
                                val pendingChat = pendingContinueChat
                                val exportId = selectedExportId

                                val history = if (pendingChat != null && exportId != null) {
                                    viewModel.getHistoryThroughSavedPosition(
                                        exportId,
                                        pendingChat.chatId
                                    )
                                } else {
                                    viewModel.getHistoryThroughCurrentMessage()
                                }

                                val titleForAi =
                                    "Продолжение: ${pendingChat?.title ?: selectedChat?.title ?: selectedChatId.orEmpty()}"

                                val id = aiViewModel.createChatFromCharacterHistory(
                                    titleForAi,
                                    selectedModel,
                                    history
                                )

                                if (id != null) {
                                    showContinueDialog = false
                                    pendingContinueChat = null
                                    onOpenAiChat(id)
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Не удалось подготовить историю для Ollama.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            } finally {
                                creatingAiChat = false
                            }
                        }
                    }
                ) { Text("Создать AI-чат") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showContinueDialog = false
                    pendingContinueChat = null
                }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun CharacterArchiveChatRow(
    chat: CharacterChatInfo,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onContinue: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen).padding(vertical = 5.dp)) {
                Text(chat.title, fontWeight = FontWeight.SemiBold)
                if (chat.title != chat.chatId) Text(chat.chatId, style = MaterialTheme.typography.labelSmall)
                Text("${chat.messageCount} сообщений", style = MaterialTheme.typography.bodySmall)
                Text(
                    "${formatTimestamp(chat.firstTimestampMicros)} → ${formatTimestamp(chat.lastTimestampMicros)}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (chat.readPosition > 0) {
                    Text("Последнее чтение: ${chat.readPosition} из ${chat.messageCount}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Действия с Character.AI диалогом")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("Открыть") }, onClick = { menuExpanded = false; onOpen() })
                    DropdownMenuItem(text = { Text("Переименовать") }, onClick = { menuExpanded = false; onRename() })
                    DropdownMenuItem(text = { Text("Продолжить с ИИ") }, onClick = { menuExpanded = false; onContinue() })
                    DropdownMenuItem(text = { Text("Удалить из архива") }, onClick = { menuExpanded = false; onDelete() })
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.CharacterMessageReader(
    chatId: String?,
    state: CharacterReaderState,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onContinueWithAi: () -> Unit
) {
    Text(chatId.orEmpty(), style = MaterialTheme.typography.labelSmall)
    Text(
        if (state.totalMessages == 0L) "Нет сообщений" else "Сообщение ${state.currentPosition} из ${state.totalMessages}",
        style = MaterialTheme.typography.titleMedium
    )
    if (state.totalMessages > 0) {
        LinearProgressIndicator(
            progress = (state.currentPosition.toFloat() / state.totalMessages.toFloat()).coerceIn(0f, 1f),
            modifier = Modifier.fillMaxWidth()
        )
    }

    val message = state.currentMessage
    if (message == null) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("В этом диалоге нет сообщений для чтения.")
        }
    } else {
        Card(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
            ) {
                Text(
                    when (message.isHuman) {
                        true -> "Вы"
                        false -> "Персонаж Character.AI"
                        null -> "Сообщение"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(formatTimestamp(message.timestampMicros), style = MaterialTheme.typography.labelSmall)
                Spacer(modifier = Modifier.height(12.dp))
                Text(text = message.content, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onPrevious,
            enabled = message != null && state.currentPosition > 1,
            modifier = Modifier.weight(1f)
        ) { Text("← Предыдущее") }
        OutlinedButton(
            onClick = onNext,
            enabled = message != null && state.currentPosition < state.totalMessages,
            modifier = Modifier.weight(1f)
        ) { Text("Следующее →") }
    }

    OutlinedButton(
        onClick = onContinueWithAi,
        enabled = message != null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Default.AutoAwesome, contentDescription = null)
        Text("Продолжить с ИИ с этого сообщения")
    }
}

private fun getDisplayName(context: Context, uri: Uri): String {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
    return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "message.json"
}

private fun formatTimestamp(timestampMicros: Long): String {
    if (timestampMicros == 0L) return "Неизвестная дата"
    return SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault()).format(Date(timestampMicros / 1_000L))
}

private fun formatImportedAt(timestamp: Long): String =
    SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(timestamp))
