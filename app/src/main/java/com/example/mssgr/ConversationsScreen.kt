package com.example.mssgr

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.IdentityHashMap
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConversationsScreen(
    myLogin: String,
    tab: ChatTab,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onSelectTab: (ChatTab) -> Unit,
    onLogout: () -> Unit,
    onStartChat: (String) -> Unit,
    onStartSsh: (SshConnectionParams) -> Unit,
    onOpenCharacterArchive: () -> Unit,
    onOpenCharacterChat: (String, String) -> Unit,
    onOpenLocalAi: () -> Unit,
    onOpenLocalAiChat: (String) -> Unit,
    viewModel: ChatViewModel = viewModel(),
    aiViewModel: LocalAiViewModel,
    characterViewModel: CharacterExportViewModel,
    cache: RecentChatCache = rememberRecentChatCache(myLogin)
) {
    val connectionState by viewModel.connectionState.collectAsState()

    var showNewChatDialog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showGuide by rememberSaveable(myLogin) { mutableStateOf(false) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }
    var newChatUser by remember { mutableStateOf("") }

    var isSshMode by remember { mutableStateOf(false) }
    var sshLogin by remember { mutableStateOf("") }
    var sshHost by remember { mutableStateOf("") }
    var sshPort by remember { mutableStateOf("22") }
    var sshPassword by remember { mutableStateOf("") }
    val context = LocalContext.current

    val prefs = remember { context.getSharedPreferences("settings", 0) }
    val bookmarkKey = "bookmarks:$myLogin"
    var saved by remember(myLogin) {
        mutableStateOf(prefs.getStringSet(bookmarkKey, emptySet()).orEmpty().toSet())
    }

    val tabs by remember(myLogin, viewModel, aiViewModel, characterViewModel, cache) {
        combine(viewModel.conversations, aiViewModel.chats, characterViewModel.recentChats) {
                conversations, aiChats, archives ->
            buildRecentChats(conversations, aiChats, archives, cache)
        }.combine(snapshotFlow { saved }) { all, bookmarks ->
            RecentTabs(all, all.filter { it.key in bookmarks }, all.filter { it.type != RecentChatType.HUMAN })
        }.flowOn(Dispatchers.Default)
    }.collectAsState(initial = null)

    if (showGuide) {
        ChatOnboarding(
            onClose = { showGuide = false },
            onOpen = { destination ->
                if (showGuide) {
                    showGuide = false
                    when (destination) {
                        ChatDestination.PERSON -> showNewChatDialog = true
                        ChatDestination.OLLAMA -> onOpenLocalAi()
                        ChatDestination.ARCHIVE -> onOpenCharacterArchive()
                    }
                }
            }
        )
        return
    }

    LandscapeScaffold(
        title = "Mosquito",
        subtitle = myLogin,
        wallpaper = when (tab) {
            ChatTab.ALL -> Wallpaper.FOREST
            ChatTab.SAVED -> Wallpaper.CITY
            ChatTab.AI -> Wallpaper.STARS
        },
        bottomBar = {
            NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
                ChatTab.entries.forEach { entry ->
                    NavigationBarItem(
                        selected = entry == tab,
                        onClick = { onSelectTab(entry) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = ink, indicatorColor = mint, selectedTextColor = mint,
                            unselectedIconColor = Color.White, unselectedTextColor = Color.White
                        ),
                        icon = {
                            Icon(when (entry) {
                                ChatTab.ALL -> Icons.Default.Forum
                                ChatTab.SAVED -> Icons.Default.Bookmark
                                ChatTab.AI -> Icons.Default.SmartToy
                            }, contentDescription = null)
                        },
                        label = { Text(entry.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        },
        actions = {
            IconButton(onClick = { showBulkDeleteDialog = true }) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "Удалить чаты с одним сообщением")
            }
            IconButton(onClick = { showSettings = true }) {
                Icon(Icons.Default.Settings, contentDescription = "Настройки")
            }
            FilledIconButton(
                onClick = { if (tab == ChatTab.AI) onOpenLocalAi() else showNewChatDialog = true },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = mint, contentColor = ink)
            ) { Icon(Icons.Default.Add, contentDescription = "Новый чат") }
        }
    ) { paddingValues ->
        // Don't reset the restored scroll position by measuring an empty list before loading.
        val loaded = tabs ?: return@LandscapeScaffold
        val visible = when (tab) {
            ChatTab.ALL -> loaded.all
            ChatTab.SAVED -> loaded.saved
            ChatTab.AI -> loaded.ai
        }
        val styles = rememberRowStyles()
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(paddingValues),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 24.dp, bottom = 12.dp),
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

            if (tab == ChatTab.AI) {
                item {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            TextButton(onClick = onOpenLocalAi) { Text("Персонажи Ollama") }
                            TextButton(onClick = onOpenCharacterArchive) { Text("Архив Character.AI") }
                        }
                    }
                }
            }
            if (visible.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        ChatBubble(when (tab) {
                            ChatTab.ALL -> "Пока нет диалогов. С кем хотите поговорить?"
                            ChatTab.SAVED -> "В меню чата выберите «Сохранить», чтобы добавить его сюда."
                            ChatTab.AI -> "Создайте персонажа или откройте диалог из архива."
                        }, mine = false)
                        if (tab == ChatTab.ALL) {
                            Button(onClick = { showGuide = true }, modifier = Modifier.align(Alignment.CenterHorizontally),
                                colors = ButtonDefaults.buttonColors(containerColor = mint, contentColor = ink)) {
                                Icon(Icons.Default.Forum, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Подобрать чат")
                            }
                        }
                    }
                }
            }
            items(visible, key = { it.key }, contentType = { it.type }) { recent ->
                RecentChatRow(
                    item = recent,
                    styles = styles,
                    saved = recent.key in saved,
                    onBookmark = {
                        saved = if (recent.key in saved) saved - recent.key else saved + recent.key
                        prefs.edit().putStringSet(bookmarkKey, saved).apply()
                    },
                    onClick = {
                        when (recent.type) {
                            RecentChatType.HUMAN -> onStartChat(recent.id)
                            RecentChatType.OLLAMA -> onOpenLocalAiChat(recent.id)
                            RecentChatType.CHARACTER_AI -> recent.exportId?.let { exportId ->
                                onOpenCharacterChat(exportId, recent.id)
                            }
                        }
                    },
                    onRename = { newTitle ->
                        when (recent.type) {
                            RecentChatType.HUMAN -> viewModel.renameConversation(recent.id, newTitle)
                            RecentChatType.OLLAMA -> aiViewModel.chats.value.firstOrNull { it.id == recent.id }?.let { aiViewModel.updateChat(it.copy(title = newTitle)) }
                            RecentChatType.CHARACTER_AI -> recent.exportId?.let { characterViewModel.renameChat(it, recent.id, newTitle) }
                        }
                    },
                    onDelete = {
                        when (recent.type) {
                            RecentChatType.HUMAN -> viewModel.deleteConversationFromList(recent.id)
                            RecentChatType.OLLAMA -> aiViewModel.deleteChat(recent.id)
                            RecentChatType.CHARACTER_AI -> recent.exportId?.let { characterViewModel.deleteChat(it, recent.id) }
                        }
                    }
                )
            }
        }
    }

    if (showBulkDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteDialog = false },
            title = { Text("Удалить короткие чаты?") },
            text = { Text("Будут удалены с этого устройства локальные сообщения и данные обычных чатов и Ollama-чатов с одним сообщением, а также односообщенческие диалоги из архива Character.AI. История обычных чатов на сервере останется.") },
            confirmButton = {
                TextButton(onClick = {
                    val app = context.applicationContext
                    var total = aiViewModel.deleteSingleMessageChats()
                    var remaining = 2
                    // Both ViewModels deliver their counts on the main thread.
                    fun report(count: Int) {
                        total += count
                        if (--remaining == 0) {
                            Toast.makeText(app, "Очищено коротких чатов: $total", Toast.LENGTH_SHORT).show()
                        }
                    }
                    viewModel.deleteSingleMessageChats(::report)
                    characterViewModel.deleteSingleMessageChats(null, ::report)
                    showBulkDeleteDialog = false
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { showBulkDeleteDialog = false }) { Text("Отмена") } }
        )
    }

    if (showSettings) {
        var taps by remember { mutableIntStateOf(0) }
        var developer by remember { mutableStateOf(prefs.getBoolean("developer", false)) }
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Настройки") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(myLogin, style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = {
                        if (!developer && ++taps == 6) {
                            developer = true
                            prefs.edit().putBoolean("developer", true).apply()
                            Toast.makeText(context, "Режим разработчика включён", Toast.LENGTH_SHORT).show()
                        }
                    }) { Text("Версия приложения ${BuildConfig.VERSION_NAME}") }
                    OutlinedButton(onClick = {
                        showSettings = false
                        showGuide = true
                    }) { Text("Подобрать чат") }
                    if (developer) {
                        Text("Меню разработчика", style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = { showSettings = false; onOpenLocalAi() }) {
                            Text("Локальные персонажи Ollama")
                        }
                        OutlinedButton(onClick = { showSettings = false; onOpenCharacterArchive() }) {
                            Text("Архив Character.AI")
                        }
                        OutlinedButton(onClick = {
                            showSettings = false
                            showNewChatDialog = true
                            isSshMode = true
                        }) { Text("Подключиться по SSH") }
                        TextButton(onClick = {
                            developer = false
                            taps = 0
                            prefs.edit().putBoolean("developer", false).apply()
                        }) { Text("Отключить режим разработчика") }
                    }
                    TextButton(onClick = onLogout) { Text("Выйти из аккаунта") }
                }
            },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Закрыть") } }
        )
    }

    if (showNewChatDialog) {
        AlertDialog(
            onDismissRequest = { showNewChatDialog = false; isSshMode = false; sshPassword = "" },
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
                        OutlinedTextField(value = sshPassword, visualTransformation = PasswordVisualTransformation(), onValueChange = { sshPassword = it }, label = { Text("Пароль (необязательно)") }, singleLine = true)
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
                        sshPassword = ""
                        isSshMode = false
                    } else if (newChatUser.isNotBlank()) onStartChat(newChatUser.trim())
                }) { Text("Начать") }
            },
            dismissButton = { TextButton(onClick = { showNewChatDialog = false; isSshMode = false; sshPassword = "" }) { Text("Отмена") } }
        )
    }
}

@Composable
internal fun OfflineBanner(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), style = MaterialTheme.typography.labelMedium)
    }
}

enum class ChatTab(val label: String) { ALL("Все чаты"), SAVED("Сохранённые"), AI("Чаты с ИИ") }

private class RecentTabs(
    val all: List<RecentChatItem>,
    val saved: List<RecentChatItem>,
    val ai: List<RecentChatItem>
)

@Composable
internal fun rememberRecentChatCache(login: String): RecentChatCache {
    val locale = Locale.getDefault()
    val zone = TimeZone.getDefault()
    return remember(login, locale, zone) { RecentChatCache(locale, zone) }
}

// The three StateFlows replace changed records and retain unchanged ones. Use
// identity so looking up an AI chat never hashes its entire message history.
// Retain just the latest snapshot across navigation within this login.
internal class RecentChatCache(locale: Locale = Locale.getDefault(), zone: TimeZone = TimeZone.getDefault()) {
    private val formatter by lazy { SimpleDateFormat("HH:mm dd.MM", locale).apply { timeZone = zone } }
    private var previous = IdentityHashMap<Any, RecentChatItem>()

    // A previous collector may still be finishing a sort during rapid navigation.
    @Synchronized
    fun build(
        conversations: List<Conversation>,
        aiChats: List<LocalAiChat>,
        archives: List<CharacterRecentChat>
    ): List<RecentChatItem> {
        val size = conversations.size + aiChats.size + archives.size
        val next = IdentityHashMap<Any, RecentChatItem>(size)
        val rows = ArrayList<RecentChatItem>(size)
        fun add(source: Any, makeRow: () -> RecentChatItem) {
            val row = previous[source] ?: makeRow()
            next[source] = row
            rows.add(row)
        }
        conversations.forEach { chat ->
            if (!chat.isHidden) add(chat) {
                RecentChatItem(
                    id = chat.with, title = chat.displayName, preview = chat.lastMessage.take(240),
                    openedAt = chat.lastOpenedAt, type = RecentChatType.HUMAN,
                    timestamp = chat.timestamp, subtitle = chat.with.takeIf { chat.title != null },
                    time = formatTime(chat.timestamp)
                )
            }
        }
        aiChats.forEach { chat ->
            add(chat) {
                RecentChatItem(
                    id = chat.id, title = chat.title,
                    preview = chat.messages.lastOrNull()?.content?.take(240) ?: "Локальный AI-чат",
                    openedAt = chat.lastOpenedAt, type = RecentChatType.OLLAMA,
                    timestamp = chat.updatedAt / 1000, subtitle = chat.model,
                    time = formatTime(chat.updatedAt / 1000)
                )
            }
        }
        archives.forEach { chat ->
            add(chat) {
                RecentChatItem(
                    id = chat.chatId, exportId = chat.exportId, title = chat.title,
                    preview = chat.preview.take(240).ifBlank { "Архивный диалог Character.AI" },
                    openedAt = chat.openedAt, type = RecentChatType.CHARACTER_AI,
                    readPosition = chat.readPosition, messageCount = chat.messageCount,
                    time = formatTime(chat.openedAt / 1000)
                )
            }
        }
        previous = next
        rows.sortWith { a, b -> b.sortTime.compareTo(a.sortTime) }
        return rows
    }

    private fun formatTime(timestamp: Long) =
        if (timestamp > 0) formatter.format(Date(timestamp * 1000)) else "Новый чат"
}

internal fun buildRecentChats(
    conversations: List<Conversation>,
    aiChats: List<LocalAiChat>,
    characterRecentChats: List<CharacterRecentChat>,
    cache: RecentChatCache = RecentChatCache()
): List<RecentChatItem> = cache.build(conversations, aiChats, characterRecentChats)

internal enum class RecentChatType(val label: String) {
    HUMAN("Личный чат"), OLLAMA("Ollama"), CHARACTER_AI("Character.AI")
}

internal data class RecentChatItem(
    val id: String,
    val title: String,
    val preview: String,
    val openedAt: Long,
    val type: RecentChatType,
    val exportId: String? = null,
    val readPosition: Int? = null,
    val messageCount: Long? = null,
    val timestamp: Long = openedAt / 1000,
    val subtitle: String? = null,
    val time: String
) {
    val sortTime = maxOf(openedAt, timestamp * 1000)
    val displayTitle = title.take(160)
    val displaySubtitle = subtitle?.take(160)
    val footer = "${type.label} · $time"
    val progress = if (type == RecentChatType.CHARACTER_AI && (readPosition ?: 0) > 0)
        "Прочитано: $readPosition из $messageCount" else null
    val key = "$type:${exportId.orEmpty().length}:${exportId.orEmpty()}:$id"
}

private val chatShape = RoundedCornerShape(22.dp, 22.dp, 22.dp, 5.dp)

private class RowStyles(
    val title: TextStyle,
    val subtitle: TextStyle,
    val preview: TextStyle,
    val progress: TextStyle,
    val footer: TextStyle
)

@Composable
private fun rememberRowStyles(): RowStyles {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    return remember(colors, typography) {
        RowStyles(
            typography.titleMedium.copy(color = colors.onSurface),
            typography.labelSmall.copy(color = colors.onSurface),
            typography.bodyMedium.copy(color = colors.onSurfaceVariant),
            typography.labelSmall.copy(color = colors.secondary),
            typography.labelSmall.copy(color = colors.primary)
        )
    }
}

private enum class RowAction { MENU, RENAME, DELETE }

@Composable
private fun RecentChatRow(
    item: RecentChatItem,
    styles: RowStyles,
    saved: Boolean,
    onBookmark: () -> Unit,
    onClick: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit
) {
    var action by remember { mutableStateOf<RowAction?>(null) }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().background(colors.surface, chatShape)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 2.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val icon = when (item.type) {
            RecentChatType.HUMAN -> Icons.Default.Person
            RecentChatType.OLLAMA -> Icons.Default.SmartToy
            RecentChatType.CHARACTER_AI -> Icons.Default.Inventory2
        }
        Icon(icon, item.type.label,
            Modifier.size(44.dp).background(colors.primaryContainer, CircleShape).padding(11.dp),
            tint = colors.onPrimaryContainer)
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (saved) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChatLine(item.displayTitle, styles.title, Modifier.weight(1f))
                    Icon(Icons.Default.Bookmark, "Сохранено", Modifier.size(18.dp), tint = colors.primary)
                }
            } else ChatLine(item.displayTitle, styles.title)
            item.displaySubtitle?.let { ChatLine(it, styles.subtitle) }
            ChatLine(item.preview, styles.preview)
            item.progress?.let { BasicText(it, style = styles.progress) }
            BasicText(item.footer, style = styles.footer)
        }
        Box {
            Icon(
                Icons.Default.MoreVert, contentDescription = "Действия с чатом",
                modifier = Modifier.size(48.dp).clickable(role = Role.Button) { action = RowAction.MENU }
                    .padding(12.dp),
                tint = colors.onSurface
            )
            if (action == RowAction.MENU) DropdownMenu(expanded = true, onDismissRequest = { action = null }) {
                DropdownMenuItem(
                    text = { Text(if (saved) "Убрать из сохранённых" else "Сохранить") },
                    onClick = { action = null; onBookmark() }
                )
                DropdownMenuItem(text = { Text("Переименовать") }, onClick = { action = RowAction.RENAME })
                DropdownMenuItem(text = { Text("Удалить чат") }, onClick = { action = RowAction.DELETE })
            }
        }
    }
    if (action == RowAction.RENAME) {
        var newTitle by remember(item.title) { mutableStateOf(item.title) }
        AlertDialog(
            onDismissRequest = { action = null },
            title = { Text("Название чата") },
            text = {
                OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("Имя чата") }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = { onRename(newTitle.trim()); action = null }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { action = null }) { Text("Отмена") } }
        )
    }
    if (action == RowAction.DELETE) {
        AlertDialog(
            onDismissRequest = { action = null },
            title = { Text("Удалить чат?") },
            text = {
                Text(when (item.type) {
                    RecentChatType.HUMAN -> "Все локальные сообщения и данные диалога будут удалены с этого устройства. История на сервере останется."
                    RecentChatType.OLLAMA -> "Локальная история этого AI-чата будет удалена с устройства."
                    RecentChatType.CHARACTER_AI -> "Все сообщения этого диалога будут удалены из локального архива Character.AI."
                })
            },
            confirmButton = {
                TextButton(onClick = { onDelete(); action = null }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { action = null }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun ChatLine(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}

data class SshConnectionParams(
    val login: String,
    val host: String,
    val port: Int = 22,
    val password: String = ""
)
