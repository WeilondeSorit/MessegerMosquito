package com.example.mssgr

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

class LocalAiViewModel(application: Application) : AndroidViewModel(application) {
    private val store = LocalAiStore(application)
    private val api = OllamaClient()

    private val _chats = MutableStateFlow(store.load())
    val chats: StateFlow<List<LocalAiChat>> = _chats

    private val _baseUrl = MutableStateFlow(store.baseUrl())
    val baseUrl: StateFlow<String> = _baseUrl

    private val _models = MutableStateFlow<List<String>>(emptyList())
    val models: StateFlow<List<String>> = _models

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    fun setBaseUrl(url: String) {
        val normalized = url.trim().trimEnd('/')
        _baseUrl.value = normalized
        store.setBaseUrl(normalized)
    }

    fun refreshModels() {
        viewModelScope.launch {
            _error.value = null
            try {
                _models.value = api.models(_baseUrl.value)
            } catch (exception: Exception) {
                _error.value = exception.message ?: "Не удалось получить список моделей Ollama."
            }
        }
    }

    fun createChat(title: String, model: String) {
        if (title.isBlank() || model.isBlank()) return
        val now = System.currentTimeMillis()
        val chat = LocalAiChat(title = title.trim(), model = model.trim(), lastOpenedAt = now)
        replaceChats(listOf(chat) + _chats.value)
    }

    fun updateChat(chat: LocalAiChat) {
        val updated = chat.copy(updatedAt = System.currentTimeMillis())
        replaceChats(_chats.value.map { current ->
            if (current.id == chat.id) updated else current
        })
    }

    fun deleteChat(chatId: String) {
        replaceChats(_chats.value.filterNot { it.id == chatId })
    }

    fun markOpened(chatId: String) {
        val now = System.currentTimeMillis()
        replaceChats(_chats.value.map { chat ->
            if (chat.id == chatId) chat.copy(lastOpenedAt = now, updatedAt = now) else chat
        })
    }

    fun saveReadPosition(chatId: String, position: Int) {
        replaceChats(_chats.value.map { chat ->
            if (chat.id == chatId) chat.copy(readPosition = position.coerceAtLeast(0)) else chat
        })
    }

    fun deleteSingleMessageChats(): Int {
        val before = _chats.value.size
        replaceChats(_chats.value.filterNot { it.messages.size == 1 })
        return before - _chats.value.size
    }

    /** Creates a separate Ollama conversation from a Character.AI archive reader position. */
    fun createChatFromCharacterHistory(
        title: String,
        model: String,
        history: List<CharacterExportMessage>
    ): String? {
        if (title.isBlank() || model.isBlank() || history.isEmpty()) return null
        val now = System.currentTimeMillis()
        val imported = history.mapIndexedNotNull { index, message ->
            val content = message.content.trim()
            if (content.isEmpty()) return@mapIndexedNotNull null
            val role = when (message.isHuman) {
                true -> "user"
                false -> "assistant"
                null -> if (index % 2 == 0) "user" else "assistant"
            }
            LocalAiMessage(
                role = role,
                content = content,
                timestamp = (message.timestampMicros / 1_000L).takeIf { it > 0L } ?: now
            )
        }
        if (imported.isEmpty()) return null
        val chat = LocalAiChat(
            title = title.trim(),
            model = model.trim(),
            systemPrompt = "Continue this imported Character.AI conversation as the character (assistant). Preserve the character's established voice, personality and context. Only write the character's side of the dialogue. Never impersonate the user. Continue naturally from the last message.",
            messages = imported,
            updatedAt = now,
            lastOpenedAt = now,
            readPosition = imported.lastIndex
        )
        replaceChats(listOf(chat) + _chats.value)
        return chat.id
    }

    private fun replaceChats(chats: List<LocalAiChat>) {
        _chats.value = chats
        store.save(chats)
    }

    fun send(chatId: String, text: String) {
        val input = text.trim()
        if (input.isEmpty() || _busy.value) return

        val originalChat = _chats.value.firstOrNull { it.id == chatId } ?: return
        val assistantTimestamp = System.currentTimeMillis()
        val updatedChat = originalChat.copy(
            messages = originalChat.messages +
                    LocalAiMessage(role = "user", content = input) +
                    LocalAiMessage(role = "assistant", content = "", timestamp = assistantTimestamp),
            updatedAt = assistantTimestamp,
            lastOpenedAt = assistantTimestamp
        )
        replaceChats(_chats.value.map { if (it.id == chatId) updatedChat else it })

        _busy.value = true
        _streamingChatId.value = chatId
        _error.value = null

        viewModelScope.launch {
            var lastPersistAt = System.currentTimeMillis()
            try {
                // The user message is already in the visible/stored chat. Pass only the
                // previous history and let OllamaClient append this input exactly once.
                api.chatStream(
                    baseUrl = _baseUrl.value,
                    chat = updatedChat,
                    history = originalChat.messages,
                    userText = input
                ).collect { token ->
                    appendToStreamingMessage(chatId, assistantTimestamp, token)

                    // Persist partial output periodically without rewriting preferences
                    // for every tiny token. The final partial/full response is saved below.
                    val now = System.currentTimeMillis()
                    if (now - lastPersistAt >= 750L) {
                        store.save(_chats.value)
                        lastPersistAt = now
                    }
                }

                val finished = _chats.value.firstOrNull { it.id == chatId }
                val assistant = finished?.messages?.lastOrNull {
                    it.role == "assistant" && it.timestamp == assistantTimestamp
                }
                if (assistant?.content.isNullOrBlank()) {
                    removeEmptyStreamingMessage(chatId, assistantTimestamp)
                    _error.value = "Ollama вернул пустой ответ."
                }
                store.save(_chats.value)
            } catch (cancelled: CancellationException) {
                // Preserve any text already received, then propagate coroutine cancellation.
                store.save(_chats.value)
                throw cancelled
            } catch (exception: Exception) {
                val current = _chats.value.firstOrNull { it.id == chatId }
                val assistant = current?.messages?.lastOrNull {
                    it.role == "assistant" && it.timestamp == assistantTimestamp
                }
                if (assistant?.content.isNullOrBlank()) {
                    removeEmptyStreamingMessage(chatId, assistantTimestamp)
                }
                store.save(_chats.value)
                _error.value = exception.message ?: "Ошибка запроса к Ollama."
            } finally {
                _busy.value = false
                _streamingChatId.value = null
            }
        }
    }

    private val _streamingChatId = MutableStateFlow<String?>(null)
    val streamingChatId: StateFlow<String?> = _streamingChatId

    private fun appendToStreamingMessage(chatId: String, timestamp: Long, token: String) {
        val current = _chats.value.firstOrNull { it.id == chatId } ?: return
        val index = current.messages.indexOfLast {
            it.role == "assistant" && it.timestamp == timestamp
        }
        if (index < 0) return

        val updatedMessages = current.messages.toMutableList()
        val previous = updatedMessages[index]
        updatedMessages[index] = previous.copy(content = previous.content + token)
        val updatedChat = current.copy(
            messages = updatedMessages,
            updatedAt = System.currentTimeMillis()
        )
        _chats.value = _chats.value.map { if (it.id == chatId) updatedChat else it }
    }

    private fun removeEmptyStreamingMessage(chatId: String, timestamp: Long) {
        val current = _chats.value.firstOrNull { it.id == chatId } ?: return
        val updatedChat = current.copy(
            messages = current.messages.filterNot {
                it.role == "assistant" && it.timestamp == timestamp && it.content.isBlank()
            },
            updatedAt = System.currentTimeMillis()
        )
        replaceChats(_chats.value.map { if (it.id == chatId) updatedChat else it })
    }
}
