package com.example.mssgr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    myLogin: String,
    otherLogin: String,
    onBack: () -> Unit,
    onCall: () -> Unit,
    viewModel: ChatViewModel = viewModel()
) {
    val messages by viewModel.messages.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val listState = rememberLazyListState()
    var inputText by remember { mutableStateOf("") }

    LaunchedEffect(otherLogin) {
        viewModel.loadMessagesWith(otherLogin)
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.clearMessages() }
    }

    // Scaffold держит TopAppBar закреплённым сверху отдельно от контента,
    // поэтому при появлении клавиатуры верхняя панель больше не уезжает за экран.
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Чат с $otherLogin") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Text("←") }
                },
                actions = {
                    IconButton(onClick = onCall) {
                        Icon(Icons.Default.Phone, contentDescription = "Позвонить")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                // paddingValues уже учитывает высоту TopAppBar и системную нижнюю панель (жесты/кнопки),
                // а imePadding дополнительно поднимает контент над клавиатурой, когда она открыта.
                .padding(paddingValues)
                .imePadding()
        ) {
            when (connectionState) {
                is ConnectionState.Connecting -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                is ConnectionState.Error -> Text(
                    text = "Ошибка: ${(connectionState as ConnectionState.Error).message}",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(8.dp)
                )
                else -> {}
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                state = listState,
                // Если сообщений мало (начало переписки), они выравниваются по низу,
                // рядом с полем ввода, а не «прилипают» наверху экрана под панелью.
                verticalArrangement = Arrangement.Bottom
            ) {
                items(messages) { msg ->
                    MessageBubble(message = msg)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Сообщение") },
                    singleLine = true
                )
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            viewModel.sendMessage(inputText, otherLogin)
                            inputText = ""
                        }
                    },
                    enabled = connectionState is ConnectionState.Connected
                ) {
                    Text("→")
                }
            }
        }
    }
}

@Composable
fun MessageBubble(message: ChatMessage) {
    val isMine = message.isMine
    val backgroundColor = if (isMine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
    val alignment = if (isMine) Alignment.End else Alignment.Start

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalAlignment = alignment
    ) {
        Box(
            modifier = Modifier
                .clip(MaterialTheme.shapes.medium)
                .background(backgroundColor)
                .padding(8.dp)
        ) {
            Text(text = message.text)
        }
        Text(
            text = formatTime(message.timestamp),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

private fun formatTime(timestamp: Long): String {
    val date = Date(timestamp * 1000)
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
}