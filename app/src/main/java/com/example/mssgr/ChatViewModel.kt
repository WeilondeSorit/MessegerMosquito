package com.example.mssgr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ChatViewModel : ViewModel() {

    // Состояния
    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    // Переменные для WebSocket и переподключения
    private var webSocket: WebSocket? = null
    private var currentUsername = ""
    private var currentServerUrl = ""
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 10
    private var isManualDisconnect = false

    fun connect(username: String, serverUrl: String) {
        currentUsername = username
        currentServerUrl = serverUrl
        isManualDisconnect = false
        reconnectAttempts = 0
        _connectionState.value = ConnectionState.Connecting
        establishConnection()
    }

    private fun establishConnection() {
        val client = OkHttpClient.Builder()
            .pingInterval(30, TimeUnit.SECONDS)
            .build()

        val request = Request.Builder()
            .url("$currentServerUrl?username=$currentUsername")
            .build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                viewModelScope.launch {
                    _connectionState.value = ConnectionState.Connected
                    reconnectAttempts = 0
                    sendRequest("get_conversations")
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncomingMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                // не используется
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                viewModelScope.launch {
                    _connectionState.value = ConnectionState.Disconnected
                    attemptReconnect()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
                viewModelScope.launch {
                    _connectionState.value = ConnectionState.Error(t.message ?: "Connection error")
                    attemptReconnect()
                }
            }
        })
    }

    private fun attemptReconnect() {
        if (isManualDisconnect) return
        if (reconnectAttempts >= maxReconnectAttempts) {
            _connectionState.value = ConnectionState.Error("Max reconnect attempts exceeded")
            return
        }
        viewModelScope.launch {
            val delay = calculateBackoffDelay(reconnectAttempts)
            delay(delay)
            reconnectAttempts++
            _connectionState.value = ConnectionState.Connecting
            establishConnection()
        }
    }

    private fun calculateBackoffDelay(attempt: Int): Long {
        val base = 1000L
        val max = 30000L
        val delay = base * (1L shl attempt.coerceAtMost(5))
        return delay.coerceAtMost(max)
    }

    private fun handleIncomingMessage(text: String) {
        try {
            val json = JSONObject(text)
            val type = json.optString("type")
            when (type) {
                "conversations" -> {
                    val list = json.getJSONArray("list")
                    val convs = (0 until list.length()).map { i ->
                        val obj = list.getJSONObject(i)
                        Conversation(
                            with = obj.getString("with"),
                            lastMessage = obj.getString("last_message"),
                            timestamp = obj.getLong("timestamp")
                        )
                    }
                    _conversations.value = convs
                }
                "messages" -> {
                    val with = json.getString("with")
                    val list = json.getJSONArray("list")
                    val msgs = (0 until list.length()).map { i ->
                        val obj = list.getJSONObject(i)
                        ChatMessage(
                            from = obj.getString("from"),
                            to = obj.getString("to"),
                            text = obj.getString("text"),
                            timestamp = obj.getLong("timestamp"),
                            isMine = obj.getString("from") == currentUsername
                        )
                    }
                    _messages.value = msgs
                }
                "error" -> {
                    val errorMsg = json.optString("error", "Unknown error")
                    _connectionState.value = ConnectionState.Error(errorMsg)
                }
                else -> {
                    // Обычное сообщение
                    val from = json.getString("from")
                    val to = json.getString("to")
                    val text = json.getString("text")
                    val timestamp = json.getLong("timestamp")
                    val newMsg = ChatMessage(from, to, text, timestamp, from == currentUsername)
                    _messages.value = _messages.value + newMsg
                }
            }
        } catch (e: Exception) {
            // игнорируем
        }
    }

    fun sendMessage(text: String, toUser: String) {
        val timestamp = System.currentTimeMillis() / 1000
        val json = JSONObject().apply {
            put("type", "chat")
            put("from", currentUsername)
            put("to", toUser)
            put("text", text)
            put("timestamp", timestamp)
        }
        webSocket?.send(json.toString())
        // Оптимистичное добавление
        val tempMsg = ChatMessage(currentUsername, toUser, text, timestamp, true)
        _messages.value = _messages.value + tempMsg
    }

    fun loadMessagesWith(otherUser: String) {
        sendRequest("get_messages", "with" to otherUser)
    }

    private fun sendRequest(type: String, vararg params: Pair<String, String>) {
        val json = JSONObject().apply {
            put("type", type)
            params.forEach { (key, value) -> put(key, value) }
        }
        webSocket?.send(json.toString())
    }

    fun clearMessages() {
        _messages.value = emptyList()
    }

    fun disconnect() {
        isManualDisconnect = true
        webSocket?.close(1000, "User logout")
        webSocket = null
        _connectionState.value = ConnectionState.Disconnected
    }

    override fun onCleared() {
        disconnect()
        super.onCleared()
    }
}