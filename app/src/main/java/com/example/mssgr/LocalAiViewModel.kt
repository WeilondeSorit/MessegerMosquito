package com.example.mssgr

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

class LocalAiViewModel(application: Application, internal val suffix: String) : AndroidViewModel(application) {
    private val store = LocalAiStore(application, suffix)
    private val api = OllamaClient()

    private val _chats = MutableStateFlow<List<LocalAiChat>>(emptyList())
    val chats: StateFlow<List<LocalAiChat>> = _chats

    private val _descriptions = MutableStateFlow<List<UserDescription>>(emptyList())
    val descriptions: StateFlow<List<UserDescription>> = _descriptions

    fun saveDescription(profile: UserDescription) {
        val updated = listOf(profile) + _descriptions.value.filterNot { it.id == profile.id }
        _descriptions.value = updated
        store.saveDescriptions(updated)
    }

    fun selectDescription(chatId: String, profileId: String?) {
        replaceChats(_chats.value.map {
            if (it.id == chatId) it.copy(userDescriptionId = profileId) else it
        })
    }

    fun deleteDescription(profileId: String) {
        _descriptions.value = _descriptions.value.filterNot { it.id == profileId }
        store.saveDescriptions(_descriptions.value)
        replaceChats(_chats.value.map {
            if (it.userDescriptionId == profileId) it.copy(userDescriptionId = null) else it
        })
    }

    private val _baseUrl = MutableStateFlow("")
    val baseUrl: StateFlow<String> = _baseUrl

    private val _models = MutableStateFlow<List<String>>(emptyList())
    val models: StateFlow<List<String>> = _models

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private var loaded = false

    private val loadSettings = viewModelScope.launch {
        try {
            val endpoint = withContext(Dispatchers.IO) { store.baseUrl() }
            _baseUrl.compareAndSet("", endpoint)
        } catch (_: ClassCastException) {
            _error.value = "Проверьте адрес сервера Ollama."
        }
    }

    init {
        viewModelScope.launch {
            try {
                loadSettings.join()
                val (history, profiles) = store.readSnapshot()
                _chats.value = history
                _descriptions.value = profiles
                loaded = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _error.value = "Не удалось открыть хранилище ИИ. Существующие данные сохранены."
            }
        }
    }

    private fun ready(): Boolean {
        if (!loaded && _error.value == null) _error.value = "Дождитесь загрузки чатов."
        return loaded
    }

    fun setBaseUrl(url: String) {
        val normalized = url.trim().trimEnd('/')
        _baseUrl.value = normalized
        store.setBaseUrl(normalized)
    }

    fun refreshModels() {
        viewModelScope.launch {
            _error.value = null
            try {
                loadSettings.join()
                val endpoint = _baseUrl.value
                val models = api.models(endpoint)
                if (endpoint == _baseUrl.value) _models.value = models
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                _error.value = exception.message ?: "Не удалось получить список моделей Ollama."
            }
        }
    }

    fun createChat(title: String, model: String) {
        if (!ready() || title.isBlank() || model.isBlank()) return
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

    private fun clearAppearance(ids: List<String>) {
        if (ids.isNotEmpty()) viewModelScope.launch {
            ChatAppearanceStore(getApplication<Application>()).clear(ids.map { ollamaStyle(suffix, it) })
        }
    }

    fun deleteChat(chatId: String) {
        clearAppearance(listOf(chatId))
        replaceChats(_chats.value.filterNot { it.id == chatId })
    }

    fun markOpened(chatId: String) {
        val now = System.currentTimeMillis()
        replaceChats(_chats.value.map { chat ->
            if (chat.id == chatId) chat.copy(lastOpenedAt = now, updatedAt = now) else chat
        })
    }

    fun saveReadPosition(chatId: String, position: Int) {
        if (_chats.value.none { it.id == chatId && it.readPosition != position }) return
        _chats.value = _chats.value.map {
            if (it.id == chatId) it.copy(readPosition = position) else it
        }
        store.savePosition(chatId, position)
    }

    fun deleteSingleMessageChats(): Int {
        if (!loaded) return 0
        val (removed, kept) = _chats.value.partition { it.messages.size == 1 }
        replaceChats(kept)
        clearAppearance(removed.map { it.id })
        return removed.size
    }

    /** Creates a separate Ollama conversation from a Character.AI archive reader position. */
    suspend fun createChatFromCharacterHistory(
        title: String,
        model: String,
        history: List<CharacterExportMessage>
    ): String? {
        if (!ready() || title.isBlank() || model.isBlank() || history.isEmpty()) return null
        val now = System.currentTimeMillis()
        val imported = withContext(Dispatchers.Default) {
            history.mapIndexedNotNull { index, message ->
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
        _streamingText.value = ""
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
                    userText = input,
                    systemPrompt = buildSystemPrompt(
                        originalChat.systemPrompt, originalChat.userDescriptionId, _descriptions.value
                    )
                ).collectReply { response ->
                    _streamingText.value = response

                    // Persist partial output periodically without rewriting preferences
                    // for every tiny token. The final partial/full response is saved below.
                    val now = System.currentTimeMillis()
                    if (now - lastPersistAt >= 750L) {
                        persistResponse(chatId, assistantTimestamp, final = false)
                        lastPersistAt = now
                    }
                }

                if (_streamingText.value.isBlank()) _error.value = "Ollama вернул пустой ответ."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                _error.value = exception.message ?: "Ошибка запроса к Ollama."
            } finally {
                persistResponse(chatId, assistantTimestamp, final = true)
                _busy.value = false
                _streamingChatId.value = null
            }
        }
    }

    private val _streamingChatId = MutableStateFlow<String?>(null)
    val streamingChatId: StateFlow<String?> = _streamingChatId
    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText

    private fun persistResponse(chatId: String, timestamp: Long, final: Boolean) {
        val chat = _chats.value.firstOrNull { it.id == chatId } ?: return
        val last = chat.messages.lastOrNull() ?: return
        if (last.role != "assistant" || last.timestamp != timestamp) return
        if (last.content == _streamingText.value && last.content.isNotBlank()) return
        val messages = chat.messages.toMutableList()
        if (final && _streamingText.value.isBlank()) messages.removeAt(messages.lastIndex)
        else messages[messages.lastIndex] = last.copy(content = _streamingText.value)
        updateChat(chat.copy(messages = messages))
    }
}

// Both jobs run on the ViewModel's main dispatcher. Flush the last burst even on failure.
internal suspend fun Flow<String>.collectReply(publish: (String) -> Unit) = coroutineScope {
    val reply = StringBuilder()
    var pending: Job? = null
    try {
        collect { token ->
            reply.append(token)
            if (pending == null) {
                pending = launch {
                    delay(50)
                    publish(reply.toString())
                    pending = null
                }
            }
        }
    } finally {
        pending?.cancel()
        if (pending != null) publish(reply.toString())
    }
}
