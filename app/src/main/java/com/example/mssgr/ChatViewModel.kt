package com.example.mssgr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import org.webrtc.IceCandidate
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap

data class ChatMessage(
    val from: String,
    val to: String,
    val text: String,
    val timestamp: Long,
    val isMine: Boolean = false,
    val serverId: Long = 0L
)

data class Conversation(
    val with: String,
    val lastMessage: String,
    val timestamp: Long,
    val messageCount: Int = 0,
    val title: String? = null,
    val lastOpenedAt: Long = 0L,
    val readPosition: Int = -1,
    val isHidden: Boolean = false,
    val lastServerId: Long = 0L
) {
    val displayName: String get() = title?.takeIf { it.isNotBlank() } ?: with
}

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
    private val httpClient = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .build()
    private val localStore = LocalMessageStore(App.instance)

    private var webSocket: WebSocket? = null
    private var username: String = ""
    private var accessToken: String = ""
    private var webSocketUrl: String = ""
    private var reconnectJob: Job? = null
    private var refreshJob: Job? = null
    private var authenticationRejected = false
    @Volatile private var currentPeer: String? = null
    @Volatile private var olderHistoryPeer: String? = null
    private val olderHistoryExhausted = ConcurrentHashMap.newKeySet<String>()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Connecting)
    val connectionState: StateFlow<ConnectionState> = _connectionState

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    private val _callState = MutableStateFlow<CallState>(CallState.Idle)
    val callState: StateFlow<CallState> = _callState

    private var currentCallPartner: String? = null
    private var webRtcManager: WebRTCManager? = null
    private val pendingIceCandidates = mutableListOf<IceCandidate>()

    fun connect(login: String, url: String, token: String) {
        username = login
        webSocketUrl = url
        accessToken = token
        authenticationRejected = false
        _conversations.value = localStore.loadConversations(login)
        openSocket()
    }

    /** Called after refresh-token rotation. Existing authenticated sockets stay valid until closed. */
    fun updateAccessToken(token: String) {
        if (token.isBlank()) return
        accessToken = token
        if (authenticationRejected || webSocket == null) {
            authenticationRejected = false
            openSocket()
        }
    }

    private fun openSocket() {
        if (username.isBlank() || accessToken.isBlank() || webSocketUrl.isBlank()) return
        reconnectJob?.cancel()
        _connectionState.value = ConnectionState.Connecting
        webSocket?.close(1000, "Replacing connection")

        val request = Request.Builder()
            .url(webSocketUrl)
            .header("Authorization", "Bearer $accessToken")
            .build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(socket: WebSocket, response: Response) {
                if (socket !== webSocket) return
                authenticationRejected = false
                _connectionState.value = ConnectionState.Connected
                sendJson(JSONObject().put("type", "get_conversations"))
                currentPeer?.let { peer ->
                    requestHistory(peer)
                    if (getReadPosition(peer) == 0) loadOlderMessages(peer)
                }

                refreshJob?.cancel()
                refreshJob = viewModelScope.launch {
                    while (isActive) {
                        delay(20_000)
                        if (socket !== webSocket || !socket.send("""{"type":"get_conversations"}""")) break
                    }
                }
            }

            override fun onMessage(socket: WebSocket, text: String) {
                if (socket === webSocket) handleIncomingMessage(text)
            }

            override fun onFailure(socket: WebSocket, throwable: Throwable, response: Response?) {
                if (socket !== webSocket) return
                refreshJob?.cancel()
                olderHistoryPeer = null
                val status = response?.code
                _connectionState.value = ConnectionState.Error(
                    if (status != null) "Ошибка соединения с сервером ($status)."
                    else (throwable.message ?: "Ошибка соединения.")
                )
                if (status == 401 || status == 403) {
                    authenticationRejected = true
                } else {
                    scheduleReconnect()
                }
            }

            override fun onClosed(socket: WebSocket, code: Int, reason: String) {
                if (socket !== webSocket) return
                refreshJob?.cancel()
                olderHistoryPeer = null
                _connectionState.value = ConnectionState.Error("Соединение закрыто: $reason")
                // A clean server-side close is still a disconnection. Reconnect until the
                // user leaves the app; onCleared cancels this viewModelScope automatically.
                scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        reconnectJob = viewModelScope.launch {
            delay(3_000)
            if (accessToken.isNotBlank()) openSocket()
        }
    }

    private fun handleIncomingMessage(raw: String) {
        try {
            val json = JSONObject(raw)
            when (json.optString("type")) {
                "conversations" -> {
                    val list = json.getJSONArray("list")
                    val serverConversations = buildList {
                        for (index in 0 until list.length()) {
                            val item = list.getJSONObject(index)
                            add(
                                Conversation(
                                    with = item.getString("with"),
                                    lastMessage = item.optString("last_message", ""),
                                    timestamp = item.optLong("timestamp"),
                                    messageCount = item.optInt("message_count", 0),
                                    lastServerId = item.optLong("last_message_id", 0L)
                                )
                            )
                        }
                    }
                    localStore.syncConversations(username, serverConversations)
                    _conversations.value = localStore.loadConversations(username)
                }
                "messages" -> {
                    val peer = json.optString("with", currentPeer.orEmpty())
                    val historyMode = json.optString("mode", "newer")
                    val isOlderResponse = historyMode == "older"
                    val isInitialResponse = historyMode == "initial"
                    if (isOlderResponse && olderHistoryPeer == peer) olderHistoryPeer = null
                    val list = json.getJSONArray("list")
                    val incoming = buildList {
                        for (index in 0 until list.length()) {
                            val item = list.getJSONObject(index)
                            val from = item.getString("from")
                            add(
                                ChatMessage(
                                    from = from,
                                    to = item.getString("to"),
                                    text = item.getString("text"),
                                    timestamp = item.optLong("timestamp"),
                                    isMine = from == username,
                                    serverId = item.optLong("id", 0L)
                                )
                            )
                        }
                    }
                    localStore.saveMessages(username, peer, incoming)
                    if (currentPeer == peer) {
                        _messages.value = localStore.loadMessages(username, peer)
                    }
                    if ((isOlderResponse || isInitialResponse) && !json.optBoolean("has_older")) {
                        olderHistoryExhausted.add(peer)
                    }
                    if (json.optBoolean("has_more") && currentPeer == peer) requestHistory(peer)
                    _conversations.value = localStore.loadConversations(username)
                }
                "chat_message" -> {
                    val from = json.optString("from")
                    val to = json.optString("to")
                    val peer = if (from == username) to else from
                    val message = ChatMessage(
                        from = from,
                        to = to,
                        text = json.optString("text"),
                        timestamp = json.optLong("timestamp"),
                        isMine = from == username,
                        serverId = json.optLong("id", 0L)
                    )
                    localStore.saveMessages(username, peer, listOf(message), updateSummary = true)
                    if (currentPeer == peer) _messages.value = localStore.loadMessages(username, peer)
                    _conversations.value = localStore.loadConversations(username)
                }
                "call_waiting" -> _callState.value = CallState.WaitingForOther
                "call_started" -> startWebRtc(json.optString("with"))
                "call_offer" -> webRtcManager?.onRemoteOffer(json.getString("sdp"))
                "call_answer" -> webRtcManager?.onRemoteAnswer(json.getString("sdp"))
                "ice_candidate" -> {
                    val candidate = IceCandidate(
                        json.optString("sdpMid").takeIf { it.isNotBlank() },
                        json.optInt("sdpMLineIndex"),
                        json.getString("candidate")
                    )
                    val manager = webRtcManager
                    if (manager == null) pendingIceCandidates.add(candidate)
                    else manager.addIceCandidate(candidate)
                }
                "call_ended" -> {
                    _callState.value = CallState.Ended(json.optString("reason", "unknown"))
                    disposeWebRtc()
                    pendingIceCandidates.clear()
                    currentCallPartner = null
                }
                "error" -> {
                    // A request-level error does not necessarily mean the WebSocket is offline.
                    // Release an older-history request so it can be retried after reconnect.
                    olderHistoryPeer = null
                }
            }
        } catch (_: Exception) {
            // Ignore malformed server frames; valid frames continue to be processed.
        }
    }

    private fun requestHistory(peer: String) {
        val afterId = localStore.lastServerMessageId(username, peer)
        sendJson(
            JSONObject()
                .put("type", "get_messages")
                .put("with", peer)
                .put("after_id", afterId)
                .put("limit", 500)
        )
    }

    fun loadOlderMessages(peer: String) {
        if (peer.isBlank() || _connectionState.value !is ConnectionState.Connected) return
        if (olderHistoryPeer == peer || peer in olderHistoryExhausted) return
        val beforeId = localStore.firstServerMessageId(username, peer)
        if (beforeId <= 0L) return
        olderHistoryPeer = peer
        sendJson(
            JSONObject()
                .put("type", "get_messages")
                .put("with", peer)
                .put("before_id", beforeId)
                .put("limit", 500)
        )
    }

    private fun startWebRtc(partner: String) {
        if (partner.isBlank() || partner != currentCallPartner) return
        if (webRtcManager != null) return

        _callState.value = CallState.Connecting
        webRtcManager = WebRTCManager(
            localUsername = username,
            remoteUsername = partner,
            onLocalOfferGenerated = { sdp ->
                sendJson(JSONObject().put("type", "call_offer").put("to", partner).put("sdp", sdp))
            },
            onLocalAnswerGenerated = { sdp ->
                sendJson(JSONObject().put("type", "call_answer").put("to", partner).put("sdp", sdp))
            },
            onIceCandidate = { candidate ->
                sendJson(
                    JSONObject()
                        .put("type", "ice_candidate")
                        .put("to", partner)
                        .put("candidate", candidate.sdp)
                        .put("sdpMid", candidate.sdpMid)
                        .put("sdpMLineIndex", candidate.sdpMLineIndex)
                )
            },
            onConnectionEstablished = { _callState.value = CallState.Connected },
            onError = { _callState.value = CallState.Ended(it) }
        ).also { manager ->
            manager.startCall()
            pendingIceCandidates.forEach(manager::addIceCandidate)
            pendingIceCandidates.clear()
        }
    }

    fun sendMessage(text: String, to: String) {
        if (text.isNotBlank()) sendJson(JSONObject().put("to", to).put("text", text))
    }

    fun loadMessagesWith(other: String) {
        currentPeer = other
        localStore.markOpened(username, other)
        _conversations.value = localStore.loadConversations(username)
        _messages.value = localStore.loadMessages(username, other)
        if (_connectionState.value is ConnectionState.Connected) requestHistory(other)
    }

    fun getCachedMessages(other: String): List<ChatMessage> = localStore.loadMessages(username, other)

    fun getReadPosition(other: String): Int =
        localStore.loadConversations(username, includeHidden = true)
            .firstOrNull { it.with == other }?.readPosition ?: -1

    fun saveReadPosition(other: String, position: Int) {
        localStore.saveReadPosition(username, other, position)
        _conversations.value = localStore.loadConversations(username)
    }

    fun renameConversation(other: String, title: String) {
        localStore.renameConversation(username, other, title)
        _conversations.value = localStore.loadConversations(username)
    }

    fun deleteConversationFromList(other: String) {
        localStore.hideConversation(username, other)
        _conversations.value = localStore.loadConversations(username)
    }

    fun deleteSingleMessageChats(): Int {
        val removed = localStore.hideSingleMessageConversations(username)
        _conversations.value = localStore.loadConversations(username)
        return removed
    }

    fun clearMessages() {
        currentPeer = null
        olderHistoryPeer = null
        _messages.value = emptyList()
    }

    fun joinCall(other: String) {
        if (other.isBlank() ||
            (_callState.value != CallState.Idle && _callState.value !is CallState.Ended)) return

        disposeWebRtc()
        pendingIceCandidates.clear()
        currentCallPartner = other
        _callState.value = CallState.WaitingForOther
        sendJson(JSONObject().put("type", "call_join").put("to", other))
    }

    fun leaveCall() {
        val partner = currentCallPartner
        if (partner != null) sendJson(JSONObject().put("type", "call_leave").put("to", partner))
        disposeWebRtc()
        pendingIceCandidates.clear()
        currentCallPartner = null
        _callState.value = CallState.Idle
    }

    fun toggleMicrophone(muted: Boolean) {
        webRtcManager?.setMicrophoneMuted(muted)
    }

    fun startScreenShare(intent: android.content.Intent) {
        webRtcManager?.startScreenCapture(intent)
    }

    fun stopScreenShare() {
        webRtcManager?.stopScreenCapture()
    }

    private fun sendJson(json: JSONObject) {
        webSocket?.send(json.toString())
    }

    private fun disposeWebRtc() {
        runCatching { webRtcManager?.dispose() }
        webRtcManager = null
    }

    override fun onCleared() {
        refreshJob?.cancel()
        reconnectJob?.cancel()
        disposeWebRtc()
        webSocket?.close(1000, "App closed")
        super.onCleared()
    }
}
