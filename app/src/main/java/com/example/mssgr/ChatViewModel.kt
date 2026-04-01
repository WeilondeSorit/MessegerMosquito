package com.example.mssgr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.*
import okhttp3.logging.HttpLoggingInterceptor
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ChatViewModel : ViewModel() {

    // Состояния
    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private var webSocket: WebSocket? = null
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BODY))
        .build()

    private var myLogin: String = ""
    private var currentOtherUser: String? = null

    // Подключение к серверу
    fun connect(login: String, serverUrl: String) {
        myLogin = login
        val request = Request.Builder().url("$serverUrl?username=$login").build()
        webSocket = client.newWebSocket(request, createWebSocketListener())
        _connectionState.value = ConnectionState.Connecting
    }

    // Запрос списка диалогов
    fun loadConversations() {
        val json = JSONObject().apply {
            put("type", "get_conversations")
        }
        webSocket?.send(json.toString())
    }

    // Запрос истории сообщений с конкретным пользователем
    fun loadMessagesWith(otherUser: String) {
        currentOtherUser = otherUser
        val json = JSONObject().apply {
            put("type", "get_messages")
            put("with", otherUser)
        }
        webSocket?.send(json.toString())
    }

    // Отправка обычного сообщения
    fun sendMessage(text: String, toUser: String) {
        val json = JSONObject().apply {
            put("type", "chat")
            put("from", myLogin)
            put("to", toUser)
            put("text", text)
        }
        webSocket?.send(json.toString())

        // Оптимистичное добавление
        val msg = ChatMessage(
            from = myLogin,
            to = toUser,
            text = text,
            timestamp = System.currentTimeMillis() / 1000,
            isMine = true
        )
        _messages.value += msg
    }

    // Закрытие соединения
    fun disconnect() {
        webSocket?.close(1000, "Пользователь вышел")
        webSocket = null
        _connectionState.value = ConnectionState.Disconnected
    }

    // Очистка сообщений (при смене собеседника)
    fun clearMessages() {
        _messages.value = emptyList()
        currentOtherUser = null
    }

    private fun createWebSocketListener() = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            _connectionState.value = ConnectionState.Connected
            // После подключения сразу запрашиваем список диалогов
            loadConversations()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            try {
                val json = JSONObject(text)
                val type = json.optString("type")

                when (type) {
                    "conversations" -> {
                        // Получен список диалогов
                        val list = json.getJSONArray("list")
                        val convList = mutableListOf<Conversation>()
                        for (i in 0 until list.length()) {
                            val item = list.getJSONObject(i)
                            convList.add(
                                Conversation(
                                    with = item.getString("with"),
                                    lastMessage = item.getString("last_message"),
                                    timestamp = item.getLong("timestamp")
                                )
                            )
                        }
                        _conversations.value = convList
                    }
                    "messages" -> {
                        // Получена история сообщений с otherUser
                        val with = json.getString("with")
                        if (with == currentOtherUser) {
                            val list = json.getJSONArray("list")
                            val msgList = mutableListOf<ChatMessage>()
                            for (i in 0 until list.length()) {
                                val item = list.getJSONObject(i)
                                msgList.add(
                                    ChatMessage(
                                        from = item.getString("from"),
                                        to = item.getString("to"),
                                        text = item.getString("text"),
                                        timestamp = item.getLong("timestamp"),
                                        isMine = item.getString("from") == myLogin
                                    )
                                )
                            }
                            _messages.value = msgList
                        }
                    }
                    else -> {
                        // Обычное чат-сообщение (без type или type = "chat")
                        val from = json.getString("from")
                        val to = json.getString("to")
                        val msgText = json.getString("text")
                        val timestamp = json.getLong("timestamp")

                        val message = ChatMessage(
                            from = from,
                            to = to,
                            text = msgText,
                            timestamp = timestamp,
                            isMine = from == myLogin
                        )
                        _messages.value += message
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            _connectionState.value = ConnectionState.Error(t.message ?: "Ошибка соединения")
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            _connectionState.value = ConnectionState.Disconnected
        }
    }

    override fun onCleared() {
        super.onCleared()
        disconnect()
    }
}

