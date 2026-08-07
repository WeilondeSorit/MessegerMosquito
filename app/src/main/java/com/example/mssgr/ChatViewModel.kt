package com.example.mssgr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ChatMessage(val from: String, val to: String, val text: String, val timestamp: Long, val isMine: Boolean = false)
data class Conversation(val with: String, val lastMessage: String, val timestamp: Long)
sealed class ConnectionState {
    object Connecting : ConnectionState()
    object Connected : ConnectionState()
    data class Error(val message: String) : ConnectionState()
}
sealed class CallState {
    object Idle : CallState()
    object WaitingForOther : CallState()
    object Connecting : CallState()
    object Connected : CallState()
    data class Ended(val reason: String = "") : CallState()
}

class ChatViewModel : ViewModel() {
    private val client = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var myLogin: String = ""

    // Поле для хранения фоновой задачи обновления
    private var refreshJob: Job? = null

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Connecting)
    val connectionState: StateFlow<ConnectionState> = _connectionState

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    private val _callState = MutableStateFlow<CallState>(CallState.Idle)
    val callState: StateFlow<CallState> = _callState

    private var currentCallPartner: String? = null
    private var webRTCManager: WebRTCManager? = null

    fun connect(login: String, serverUrl: String) {
        myLogin = login
        _connectionState.value = ConnectionState.Connecting

        val request = Request.Builder()
            .url("$serverUrl?username=$login")
            .build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _connectionState.value = ConnectionState.Connected
                webSocket.send("""{"type":"get_conversations"}""")

                // Запускаем периодическое обновление списка чатов
                refreshJob?.cancel() // на случай, если предыдущий ещё жив
                refreshJob = viewModelScope.launch {
                    while (isActive) {
                        delay(20000) // 20 секунд
                        // Отправляем запрос только если сокет ещё открыт
                        if (webSocket != null) {
                            sendJsonOverWebSocket(JSONObject().apply {
                                put("type", "get_conversations")
                            })
                        } else {
                            // сокет закрыт – выходим из цикла
                            break
                        }
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncomingMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _connectionState.value = ConnectionState.Error(t.message ?: "Connection error")
                // Отменяем таймер при сбое
                refreshJob?.cancel()
                refreshJob = null

                viewModelScope.launch {
                    delay(3000)
                    connect(myLogin, serverUrl)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _connectionState.value = ConnectionState.Error("Соединение закрыто")
                // Отменяем таймер при закрытии
                refreshJob?.cancel()
                refreshJob = null
            }
        })
    }

    private fun handleIncomingMessage(text: String) {
        try {
            val json = JSONObject(text)
            when (json.optString("type")) {
                "conversations" -> {
                    val list = json.getJSONArray("list")
                    val conversations = mutableListOf<Conversation>()
                    for (i in 0 until list.length()) {
                        val obj = list.getJSONObject(i)
                        conversations.add(Conversation(
                            with = obj.getString("with"),
                            lastMessage = obj.optString("last_message", ""),
                            timestamp = obj.optLong("timestamp")
                        ))
                    }
                    _conversations.value = conversations
                }
                "messages" -> {
                    val list = json.getJSONArray("list")
                    val messages = mutableListOf<ChatMessage>()
                    for (i in 0 until list.length()) {
                        val obj = list.getJSONObject(i)
                        val from = obj.getString("from")
                        messages.add(ChatMessage(
                            from = from,
                            to = obj.getString("to"),
                            text = obj.getString("text"),
                            timestamp = obj.optLong("timestamp"),
                            isMine = from == myLogin
                        ))
                    }
                    _messages.value = messages
                }
                "call_waiting" -> {
                    _callState.value = CallState.WaitingForOther
                }
                "call_started" -> {
                    val with = json.optString("with")
                    currentCallPartner = with
                    _callState.value = CallState.Connecting
                    webRTCManager = WebRTCManager(
                        myLogin,
                        with,
                        ::sendJsonOverWebSocket,
                        onLocalOfferGenerated = { sdp ->
                            sendJsonOverWebSocket(JSONObject().apply {
                                put("type", "call_offer")
                                put("to", with)
                                put("sdp", sdp)
                            })
                        },
                        onLocalAnswerGenerated = { sdp ->
                            sendJsonOverWebSocket(JSONObject().apply {
                                put("type", "call_answer")
                                put("to", with)
                                put("sdp", sdp)
                            })
                        },
                        onIceCandidate = { candidate ->
                            sendJsonOverWebSocket(JSONObject().apply {
                                put("type", "ice_candidate")
                                put("to", with)
                                put("candidate", candidate.sdp)
                                put("sdpMid", candidate.sdpMid)
                                put("sdpMLineIndex", candidate.sdpMLineIndex)
                            })
                        },
                        onConnectionEstablished = {
                            _callState.value = CallState.Connected
                        },
                        onError = { error ->
                            _callState.value = CallState.Ended(error)
                        }
                    )
                    webRTCManager?.startCall()
                }
                "call_offer" -> {
                    val sdp = json.getString("sdp")
                    webRTCManager?.onRemoteOffer(sdp)
                }
                "call_answer" -> {
                    val sdp = json.getString("sdp")
                    webRTCManager?.onRemoteAnswer(sdp)
                }
                "ice_candidate" -> {
                    val candidate = json.getString("candidate")
                    val sdpMid = json.optString("sdpMid")
                    val sdpMLineIndex = json.optInt("sdpMLineIndex")
                    webRTCManager?.addIceCandidate(candidate, sdpMid, sdpMLineIndex)
                }
                "call_ended" -> {
                    val reason = json.optString("reason", "unknown")
                    _callState.value = CallState.Ended(reason)
                    webRTCManager?.dispose()
                    webRTCManager = null
                    currentCallPartner = null
                }
                else -> {
                    val from = json.optString("from")
                    val msg = ChatMessage(
                        from = from,
                        to = json.optString("to"),
                        text = json.optString("text"),
                        timestamp = json.optLong("timestamp"),
                        isMine = from == myLogin
                    )
                    if (msg.from.isNotEmpty()) {
                        _messages.value = _messages.value + msg
                    }
                }
            }
        } catch (_: Exception) { }
    }

    fun sendMessage(text: String, to: String) {
        val msg = JSONObject().apply {
            put("type", "chat")
            put("from", myLogin)
            put("to", to)
            put("text", text)
        }
        sendJsonOverWebSocket(msg)
    }

    fun loadMessagesWith(other: String) {
        val request = JSONObject().apply {
            put("type", "get_messages")
            put("with", other)
        }
        sendJsonOverWebSocket(request)
    }

    fun clearMessages() {
        _messages.value = emptyList()
    }

    fun joinCall(other: String) {
        if (_callState.value != CallState.Idle) return
        currentCallPartner = other
        val msg = JSONObject().apply {
            put("type", "call_join")
            put("to", other)
        }
        sendJsonOverWebSocket(msg)
    }

    fun leaveCall() {
        webRTCManager?.dispose()
        webRTCManager = null
        val other = currentCallPartner ?: return
        val msg = JSONObject().apply {
            put("type", "call_leave")
            put("to", other)
        }
        sendJsonOverWebSocket(msg)
        _callState.value = CallState.Idle
        currentCallPartner = null
    }

    fun toggleMicrophone(mute: Boolean) {
        webRTCManager?.setMicrophoneMuted(mute)
    }

    fun startScreenShare(mediaProjectionIntent: android.content.Intent) {
        webRTCManager?.startScreenCapture(mediaProjectionIntent)
    }

    private fun sendJsonOverWebSocket(json: JSONObject) {
        webSocket?.send(json.toString())
    }

    override fun onCleared() {
        super.onCleared()
        // Отменяем таймер при уничтожении ViewModel
        refreshJob?.cancel()
        refreshJob = null
        webRTCManager?.dispose()
        webSocket?.close(1000, "App closed")
    }
}