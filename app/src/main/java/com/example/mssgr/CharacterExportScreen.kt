package com.example.mssgr

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.SimpleDateFormat
import java.util.Date
import androidx.compose.runtime.setValue
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterExportScreen(
    onBack: () -> Unit,
    viewModel: CharacterExportViewModel = viewModel()
) {
    val context = LocalContext.current
    val exports by viewModel.exports.collectAsState()
    val chats by viewModel.chats.collectAsState()
    val chatSortMode by viewModel.chatSortMode.collectAsState()
    val selectedExportId by viewModel.selectedExportId.collectAsState()
    val selectedChatId by viewModel.selectedChatId.collectAsState()
    val reader by viewModel.reader.collectAsState()
    val isImporting by viewModel.isImporting.collectAsState()
    val status by viewModel.status.collectAsState()

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importExport(uri, getDisplayName(context, uri))
        }
    }

    val title = when {
        selectedChatId != null -> "Диалог Character.AI"
        selectedExportId != null -> "ID диалогов"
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
                                selectedChatId != null -> viewModel.backToChats()
                                selectedExportId != null -> viewModel.backToExports()
                                else -> onBack()
                            }
                        }
                    ) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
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
            Button(
                onClick = {
                    filePicker.launch(
                        arrayOf("application/json", "text/json", "text/plain", "application/octet-stream")
                    )
                },
                enabled = !isImporting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isImporting) "Импортирование…" else "Импортировать message.json")
            }

            if (isImporting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            status?.let { message ->
                Text(message, style = MaterialTheme.typography.bodySmall)
            }

            when {
                selectedChatId != null -> {
                    CharacterMessageReader(
                        chatId = selectedChatId,
                        state = reader,
                        onPrevious = viewModel::previousMessage,
                        onNext = viewModel::nextMessage
                    )
                }
                selectedExportId != null -> {
                    Text(
                        text = "Диалогов в архиве: ${chats.size}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    var sortMenuExpanded by remember { androidx.compose.runtime.mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { sortMenuExpanded = true }) {
                            Text("Сортировка: ${chatSortMode.label}")
                        }
                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false }
                        ) {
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
                    if (chats.isEmpty()) {
                        Text("В этом файле не найдены ID диалогов.")
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(chats) { chat ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewModel.openChat(chat.chatId) },
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(chat.chatId, fontWeight = FontWeight.SemiBold)
                                        Text("${chat.messageCount} messages")
                                        Text(
                                            "${formatTimestamp(chat.firstTimestampMicros)}  →  ${formatTimestamp(chat.lastTimestampMicros)}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        "Импортированные архивы сохраняются на этом телефоне. Выберите архив, чтобы увидеть его диалоги.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (exports.isEmpty()) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Архивы ещё не импортированы. Выберите message.json выше.")
                        }
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(exports) { export ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewModel.openExport(export.id) },
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(export.displayName, fontWeight = FontWeight.SemiBold)
                                        Text("Диалогов: ${export.chatCount} · сообщений: ${export.messageCount}")
                                        Text(
                                            "Imported ${formatImportedAt(export.importedAt)}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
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
    onNext: () -> Unit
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
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Text(
                    formatTimestamp(message.timestampMicros),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge
                )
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
        ) {
            Text("← Предыдущее")
        }
        OutlinedButton(
            onClick = onNext,
            enabled = message != null && state.currentPosition < state.totalMessages,
            modifier = Modifier.weight(1f)
        ) {
            Text("Следующее →")
        }
    }
}

private fun getDisplayName(context: Context, uri: Uri): String {
    val name = context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
    return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "message.json"
}

private fun formatTimestamp(timestampMicros: Long): String {
    if (timestampMicros == 0L) return "Unknown date"
    return SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault())
        .format(Date(timestampMicros / 1_000L))
}

private fun formatImportedAt(timestamp: Long): String =
    SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(timestamp))
