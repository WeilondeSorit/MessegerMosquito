package com.example.mssgr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.input.key.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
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
    viewModel: ChatViewModel = viewModel()
) {
    val messages by viewModel.messages.collectAsState()
    val conversations by viewModel.conversations.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val listState = rememberLazyListState()
    val formatter = rememberMessageTimeFormatter()
    val conversation = conversations.firstOrNull { it.with == otherLogin }
    val chatTitle = conversation?.displayName ?: otherLogin

    LaunchedEffect(otherLogin) { viewModel.loadMessagesWith(otherLogin) }
    ChatScroll(
        otherLogin, listState, messages.size, messages.lastOrNull(),
        conversation?.readPosition ?: -1,
        onSave = { viewModel.saveReadPosition(otherLogin, it) },
        onOlder = { viewModel.loadOlderMessages(otherLogin) }
    )

    DisposableEffect(Unit) {
        onDispose { viewModel.clearMessages() }
    }

    LandscapeScaffold(
        title = chatTitle,
        subtitle = if (chatTitle != otherLogin) otherLogin else "Личный чат",
        chatKey = humanStyle(myLogin, otherLogin),
        onBack = onBack,
        actions = {
            IconButton(onClick = onCall) { Icon(Icons.Default.Phone, "Позвонить") }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .imePadding()
        ) {
            when (connectionState) {
                is ConnectionState.Connecting -> LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = mint
                )
                is ConnectionState.Error -> OfflineBanner(
                    text = "Оффлайн: показывается сохранённая история. Отправка станет доступна после подключения."
                )
                else -> Unit
            }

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
                items(messages.asReversed(), key = { if (it.serverId > 0) "server-${it.serverId}" else "${it.from}_${it.timestamp}_${it.text.hashCode()}" }) {
                    MessageBubble(it, Modifier.animateItem(), formatter)
                }
            }

            ChatDraft(otherLogin, connectionState is ConnectionState.Connected) {
                viewModel.sendMessage(it, otherLogin)
            }
        }
    }
}

@Composable
internal fun ChatDraft(chatId: String, available: Boolean, send: (String) -> Boolean) {
    var draft by remember(chatId) { mutableStateOf("") }
    MessageComposer(draft, { draft = it }, available) {
        if (send(draft)) draft = ""
    }
}

@Composable
internal fun MessageComposer(
    text: String,
    onChange: (String) -> Unit,
    available: Boolean,
    onSend: () -> Unit
) {
    val enabled = available && text.isNotBlank()
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = onChange,
            modifier = Modifier.weight(1f).onPreviewKeyEvent {
                if (it.key != Key.Enter && it.key != Key.NumPadEnter) false else {
                    if (enabled && it.type == KeyEventType.KeyUp) onSend()
                    true
                }
            },
            placeholder = { Text("Сообщение") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (enabled) onSend() }),
            shape = RoundedCornerShape(28.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedBorderColor = mint,
                unfocusedBorderColor = Color.Transparent
            )
        )
        FilledIconButton(
            onClick = onSend,
            enabled = enabled,
            modifier = Modifier.size(52.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = mint, contentColor = ink,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        ) { Icon(Icons.AutoMirrored.Filled.Send, "Отправить") }
    }
}

@Composable
internal fun rememberMessageTimeFormatter(): SimpleDateFormat =
    remember(Locale.getDefault()) { SimpleDateFormat("HH:mm", Locale.getDefault()) }

@Composable
fun MessageBubble(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    formatter: SimpleDateFormat = rememberMessageTimeFormatter()
) {
    ChatBubble(
        text = message.text,
        mine = message.isMine,
        footer = remember(message.timestamp, formatter) { formatter.format(Date(message.timestamp * 1000)) },
        modifier = modifier
    )
}

@Composable
internal fun ChatBubble(
    text: String,
    mine: Boolean,
    modifier: Modifier = Modifier,
    footer: String? = null,
    large: Boolean = LocalLargeMessages.current,
    selected: Boolean = false
) {
    Box(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
        contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            modifier = Modifier.fillMaxWidth(.88f).wrapContentWidth(if (mine) Alignment.End else Alignment.Start)
                .widthIn(max = 540.dp),
            shape = if (mine) RoundedCornerShape(20.dp, 20.dp, 3.dp, 20.dp)
                else RoundedCornerShape(20.dp, 20.dp, 20.dp, 3.dp),
            color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            contentColor = if (mine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(text, style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge)
                if (footer != null) Text(footer, Modifier.align(Alignment.End).padding(top = 3.dp),
                    style = MaterialTheme.typography.labelSmall, color = LocalContentColor.current.copy(alpha = .8f))
            }
        }
    }
}
