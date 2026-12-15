package com.example.mssgr

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** State for the one-message-at-a-time Character.AI archive reader. */
enum class CharacterChatSortMode(val label: String) {
    OLDEST_FIRST("Creation date · oldest first"),
    NEWEST_FIRST("Creation date · newest first"),
    FEWEST_MESSAGES("Message count · fewest first"),
    MOST_MESSAGES("Message count · most first")
}

data class CharacterReaderState(
    val currentMessage: CharacterExportMessage? = null,
    val currentPosition: Long = 0,
    val totalMessages: Long = 0,
    val finished: Boolean = false
)

class CharacterExportViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = CharacterExportRepository(application)

    private val _exports = MutableStateFlow<List<CharacterExportInfo>>(emptyList())
    val exports: StateFlow<List<CharacterExportInfo>> = _exports

    private val _chats = MutableStateFlow<List<CharacterChatInfo>>(emptyList())
    val chats: StateFlow<List<CharacterChatInfo>> = _chats

    private val _recentChats = MutableStateFlow<List<CharacterRecentChat>>(emptyList())
    val recentChats: StateFlow<List<CharacterRecentChat>> = _recentChats

    private val sortPreferences = application.getSharedPreferences("character_archive", 0)
    private val _chatSortMode = MutableStateFlow(
        runCatching {
            CharacterChatSortMode.valueOf(
                sortPreferences.getString("chat_sort_mode", CharacterChatSortMode.OLDEST_FIRST.name)!!
            )
        }.getOrDefault(CharacterChatSortMode.OLDEST_FIRST)
    )
    val chatSortMode: StateFlow<CharacterChatSortMode> = _chatSortMode

    fun setChatSortMode(mode: CharacterChatSortMode) {
        _chatSortMode.value = mode
        sortPreferences.edit().putString("chat_sort_mode", mode.name).apply()
        _chats.value = sortChats(_chats.value, mode)
    }

    private fun sortChats(items: List<CharacterChatInfo>, mode: CharacterChatSortMode): List<CharacterChatInfo> = when (mode) {
        CharacterChatSortMode.OLDEST_FIRST -> items.sortedWith(compareBy<CharacterChatInfo> { it.firstTimestampMicros }.thenBy { it.chatId })
        CharacterChatSortMode.NEWEST_FIRST -> items.sortedWith(compareByDescending<CharacterChatInfo> { it.firstTimestampMicros }.thenBy { it.chatId })
        CharacterChatSortMode.FEWEST_MESSAGES -> items.sortedWith(compareBy<CharacterChatInfo> { it.messageCount }.thenBy { it.firstTimestampMicros })
        CharacterChatSortMode.MOST_MESSAGES -> items.sortedWith(compareByDescending<CharacterChatInfo> { it.messageCount }.thenBy { it.firstTimestampMicros })
    }

    private val _selectedExportId = MutableStateFlow<String?>(null)
    val selectedExportId: StateFlow<String?> = _selectedExportId

    private val _selectedChatId = MutableStateFlow<String?>(null)
    val selectedChatId: StateFlow<String?> = _selectedChatId

    private val _reader = MutableStateFlow(CharacterReaderState())
    val reader: StateFlow<CharacterReaderState> = _reader

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting

    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status

    init {
        refreshExports()
        refreshRecentChats()
    }

    fun refreshExports() {
        viewModelScope.launch {
            runCatching { repository.getExports() }
                .onSuccess { _exports.value = it }
                .onFailure { _status.value = "Не удалось загрузить список архивов: ${it.message}" }
        }
    }

    fun refreshRecentChats() {
        viewModelScope.launch {
            runCatching { repository.getRecentChats() }
                .onSuccess { _recentChats.value = it }
                .onFailure { _status.value = "Не удалось обновить недавние диалоги Character.AI: ${it.message}" }
        }
    }

    fun importExport(uri: Uri, displayName: String) {
        if (_isImporting.value) return
        viewModelScope.launch {
            _isImporting.value = true
            _status.value = "Импорт и индексация $displayName…"
            try {
                val imported = repository.importExport(uri, displayName)
                _exports.value = repository.getExports()
                _recentChats.value = repository.getRecentChats()
                _status.value = "Импортировано сообщений: ${imported.messageCount}; диалогов: ${imported.chatCount}."
            } catch (error: Exception) {
                _status.value = "Ошибка импорта: ${error.message ?: "неизвестная ошибка"}"
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun openExport(exportId: String) {
        viewModelScope.launch {
            _selectedExportId.value = exportId
            _selectedChatId.value = null
            _reader.value = CharacterReaderState()
            _status.value = null
            runCatching { repository.getChats(exportId) }
                .onSuccess { _chats.value = sortChats(it, _chatSortMode.value) }
                .onFailure { _status.value = "Не удалось прочитать список диалогов: ${it.message}" }
        }
    }

    /** Opens a Character.AI chat directly from the mixed recent-chat list. */
    fun openRecentChat(exportId: String, chatId: String) {
        viewModelScope.launch {
            _selectedExportId.value = exportId
            _selectedChatId.value = null
            _reader.value = CharacterReaderState()
            _status.value = null
            runCatching { repository.getChats(exportId) }
                .onSuccess {
                    _chats.value = sortChats(it, _chatSortMode.value)
                    openChat(chatId)
                }
                .onFailure { _status.value = "Не удалось открыть архивный диалог: ${it.message}" }
        }
    }

    fun openChat(chatId: String) {
        val exportId = _selectedExportId.value ?: return
        val summary = _chats.value.firstOrNull { it.chatId == chatId } ?: return
        viewModelScope.launch {
            _selectedChatId.value = chatId
            _status.value = null
            runCatching {
                repository.markChatOpened(exportId, chatId)
                val savedPosition = summary.readPosition.takeIf { it > 0 } ?: 1
                val target = savedPosition.coerceIn(1, summary.messageCount.toInt().coerceAtLeast(1))
                repository.getMessageAtPosition(exportId, chatId, target)
            }.onSuccess { message ->
                val position = if (message == null) 0L else summary.readPosition
                    .takeIf { it > 0 }
                    ?.coerceIn(1, summary.messageCount.toInt().coerceAtLeast(1))
                    ?.toLong() ?: 1L
                _reader.value = CharacterReaderState(
                    currentMessage = message,
                    currentPosition = position,
                    totalMessages = summary.messageCount,
                    finished = message == null
                )
                if (message != null) repository.saveReadPosition(exportId, chatId, position.toInt())
                refreshRecentChats()
            }.onFailure { _status.value = "Не удалось открыть диалог: ${it.message}" }
        }
    }

    fun nextMessage() {
        val exportId = _selectedExportId.value ?: return
        val chatId = _selectedChatId.value ?: return
        val current = _reader.value
        val previous = current.currentMessage ?: return
        if (current.currentPosition >= current.totalMessages) return

        viewModelScope.launch {
            runCatching { repository.getNextMessage(exportId, chatId, previous) }
                .onSuccess { next ->
                    if (next == null) {
                        _reader.value = current.copy(finished = true)
                    } else {
                        val position = current.currentPosition + 1
                        _reader.value = current.copy(currentMessage = next, currentPosition = position, finished = false)
                        repository.saveReadPosition(exportId, chatId, position.toInt())
                        refreshRecentChats()
                    }
                }
                .onFailure { _status.value = "Не удалось загрузить следующее сообщение: ${it.message}" }
        }
    }

    fun previousMessage() {
        val exportId = _selectedExportId.value ?: return
        val chatId = _selectedChatId.value ?: return
        val current = _reader.value
        val message = current.currentMessage ?: return
        if (current.currentPosition <= 1) return

        viewModelScope.launch {
            runCatching { repository.getPreviousMessage(exportId, chatId, message) }
                .onSuccess { previous ->
                    if (previous != null) {
                        val position = (current.currentPosition - 1).coerceAtLeast(1)
                        _reader.value = current.copy(currentMessage = previous, currentPosition = position, finished = false)
                        repository.saveReadPosition(exportId, chatId, position.toInt())
                        refreshRecentChats()
                    }
                }
                .onFailure { _status.value = "Не удалось загрузить предыдущее сообщение: ${it.message}" }
        }
    }

    fun renameChat(exportId: String, chatId: String, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            runCatching { repository.renameChat(exportId, chatId, title) }
                .onSuccess {
                    reloadSelectedExport(exportId)
                    refreshRecentChats()
                }
                .onFailure { _status.value = "Не удалось переименовать диалог: ${it.message}" }
        }
    }

    fun deleteChat(exportId: String, chatId: String) {
        viewModelScope.launch {
            runCatching { repository.deleteChat(exportId, chatId) }
                .onSuccess {
                    if (_selectedExportId.value == exportId && _selectedChatId.value == chatId) backToChats()
                    reloadSelectedExport(exportId)
                    refreshExports()
                    refreshRecentChats()
                }
                .onFailure { _status.value = "Не удалось удалить диалог: ${it.message}" }
        }
    }

    fun deleteSingleMessageChats(exportId: String? = _selectedExportId.value, onDone: (Int) -> Unit = {}) {
        viewModelScope.launch {
            runCatching { repository.deleteSingleMessageChats(exportId) }
                .onSuccess { count ->
                    if (exportId != null) reloadSelectedExport(exportId)
                    refreshExports()
                    refreshRecentChats()
                    onDone(count)
                }
                .onFailure { _status.value = "Не удалось удалить короткие диалоги: ${it.message}" }
        }
    }

    suspend fun getHistoryThroughSavedPosition(exportId: String, chatId: String): List<CharacterExportMessage> {
        val summary = repository.getChats(exportId).firstOrNull { it.chatId == chatId } ?: return emptyList()
        val position = summary.readPosition.takeIf { it > 0 }
            ?: summary.messageCount.toInt().coerceAtLeast(1)
        return repository.getMessagesThroughPosition(exportId, chatId, position)
    }

    suspend fun getHistoryThroughCurrentMessage(): List<CharacterExportMessage> {
        val exportId = _selectedExportId.value ?: return emptyList()
        val chatId = _selectedChatId.value ?: return emptyList()
        val position = _reader.value.currentPosition.toInt()
        return repository.getMessagesThroughPosition(exportId, chatId, position)
    }

    fun backToChats() {
        _selectedChatId.value = null
        _reader.value = CharacterReaderState()
        _status.value = null
        refreshRecentChats()
    }

    fun backToExports() {
        _selectedChatId.value = null
        _selectedExportId.value = null
        _chats.value = emptyList()
        _reader.value = CharacterReaderState()
        _status.value = null
        refreshExports()
        refreshRecentChats()
    }

    private fun reloadSelectedExport(exportId: String) {
        if (_selectedExportId.value != exportId) return
        viewModelScope.launch {
            runCatching { repository.getChats(exportId) }
                .onSuccess { _chats.value = sortChats(it, _chatSortMode.value) }
                .onFailure { _status.value = "Не удалось обновить список диалогов: ${it.message}" }
        }
    }
}
