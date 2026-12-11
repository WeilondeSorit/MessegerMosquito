package com.example.mssgr

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** State for the one-message-at-a-time reader. */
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
    }

    fun refreshExports() {
        viewModelScope.launch {
            runCatching { repository.getExports() }
                .onSuccess { _exports.value = it }
                .onFailure { _status.value = "Не удалось загрузить список архивов: ${it.message}" }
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
                .onSuccess { _chats.value = it }
                .onFailure { _status.value = "Не удалось прочитать список диалогов: ${it.message}" }
        }
    }

    fun openChat(chatId: String) {
        val exportId = _selectedExportId.value ?: return
        val summary = _chats.value.firstOrNull { it.chatId == chatId } ?: return
        viewModelScope.launch {
            _selectedChatId.value = chatId
            _status.value = null
            runCatching { repository.getNextMessage(exportId, chatId) }
                .onSuccess { first ->
                    _reader.value = CharacterReaderState(
                        currentMessage = first,
                        currentPosition = if (first == null) 0 else 1,
                        totalMessages = summary.messageCount,
                        finished = first == null
                    )
                }
                .onFailure { _status.value = "Не удалось открыть диалог: ${it.message}" }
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
                        _reader.value = current.copy(
                            currentMessage = next,
                            currentPosition = current.currentPosition + 1,
                            finished = false
                        )
                    }
                }
                .onFailure { _status.value = "Не удалось загрузить следующее сообщение: ${it.message}" }
        }
    }

    fun backToChats() {
        _selectedChatId.value = null
        _reader.value = CharacterReaderState()
        _status.value = null
    }

    fun backToExports() {
        _selectedChatId.value = null
        _selectedExportId.value = null
        _chats.value = emptyList()
        _reader.value = CharacterReaderState()
        _status.value = null
        refreshExports()
    }
}
