package com.example.mssgr

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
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

// Sync preserves the highest known ID, including when a legacy snapshot omits it.
internal fun Conversation.summaryDiffersFrom(cached: Conversation?): Boolean =
    cached == null || timestamp != cached.timestamp || lastServerId > cached.lastServerId ||
        messageCount != cached.messageCount || lastMessage != cached.lastMessage

// Only splice pages whose entire contents were inserted outside the cached range.
// Overlaps, legacy IDs and out-of-order inserts need SQLite's canonical ordering.
internal fun mergeHistoryPage(
    cached: List<ChatMessage>,
    incoming: List<ChatMessage>,
    inserted: Int
): List<ChatMessage>? {
    if (cached.isEmpty() || inserted == 0 || inserted != incoming.size) return null
    if (cached.last().serverId <= 0L) return null
    val page = incoming.sortedBy { it.serverId }
    return when {
        page.first().serverId <= 0L -> null
        page.last().serverId < cached.first().serverId -> page + cached
        page.first().serverId > cached.last().serverId -> cached + page
        else -> null
    }
}

internal fun List<Conversation>.withUpdatedPreview(row: Conversation): List<Conversation> {
    val result = filterNotTo(ArrayList(size + 1)) { it.with == row.with }
    val index = result.indexOfFirst {
        it.timestamp < row.timestamp ||
            (it.timestamp == row.timestamp && it.lastOpenedAt < row.lastOpenedAt)
    }
    result.add(if (index < 0) result.size else index, row)
    return result
}

internal fun List<Conversation>.mergePreviews(changed: List<Conversation>): List<Conversation> {
    if (changed.isEmpty()) return this
    if (changed.size == 1) return withUpdatedPreview(changed.single())
    val byPeer = associateByTo(LinkedHashMap(size + changed.size)) { it.with }
    changed.forEach { byPeer[it.with] = it }
    return byPeer.values.sortedWith(
        compareByDescending<Conversation> { it.timestamp }.thenByDescending { it.lastOpenedAt }
    )
}

sealed class ConnectionState {
    object Connecting : ConnectionState()
    object Connected : ConnectionState()
    data class Error(val message: String) : ConnectionState()
}

class ChatViewModel : ViewModel() {
    private val httpClient = OkHttpClient.Builder()
        .pingInterval(10, TimeUnit.SECONDS)
        .build()
    private val localStore = LocalMessageStore(App.instance)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val storage = Dispatchers.IO.limitedParallelism(1)
    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var username: String = ""
    private var accessToken: String = ""
    private var apiBaseUrl: String = ""
    private var webSocketUrl: String = ""
    internal val authRepository = AuthRepository(App.instance)
    private var reconnectJob: Job? = null
    private var refreshJob: Job? = null
    private var authenticationRejected = false
    private var reconnectAttempt = 0
    @Volatile private var currentPeer: String? = null
    @Volatile private var olderHistoryPeer: String? = null
    private val olderHistoryExhausted = ConcurrentHashMap.newKeySet<String>()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Connecting)
    val connectionState: StateFlow<ConnectionState> = _connectionState

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    val calls = CallManager(
        viewModelScope, connectionState, { username },
        { authRepository.fetchTurnCredentials(apiBaseUrl, accessToken) }, ::sendJson
    )

    fun connect(login: String, apiUrl: String, url: String, token: String) {
        // MainActivity can be recreated while a foreground call is active. Keep the
        // existing signaling socket instead of replacing it and interrupting ICE signaling.
        if (username == login && webSocketUrl == url && webSocket != null &&
            _connectionState.value is ConnectionState.Connected) {
            apiBaseUrl = apiUrl
            accessToken = token
            return
        }

        if (username.isNotBlank() && username != login) endSession()
        username = login
        apiBaseUrl = apiUrl
        webSocketUrl = url
        accessToken = token
        authenticationRejected = false
        refreshConversations(login)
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

    private fun refreshConversations(login: String) {
        viewModelScope.launch(storage) {
            val rows = localStore.loadConversations(login)
            if (username == login) _conversations.value = rows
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
                viewModelScope.launch {
                    if (socket !== webSocket) return@launch
                    authenticationRejected = false
                    _connectionState.value = ConnectionState.Connected
                    calls.onSocketOpen()
                    sendJson(JSONObject().put("type", "get_conversations"))
                    currentPeer?.let { peer ->
                        viewModelScope.launch(storage) {
                            if (socket === webSocket && currentPeer == peer) {
                                requestHistory(peer)
                                if (_conversations.value.any { it.with == peer && it.readPosition == 0 }) {
                                    requestOlder(peer)
                                }
                            }
                        }
                    }

                    refreshJob?.cancel()
                    refreshJob = viewModelScope.launch {
                        while (isActive) {
                            delay(20_000)
                            reconnectAttempt = 0
                            if (socket !== webSocket || !socket.send("""{"type":"get_conversations"}""")) break
                        }
                    }
                }
            }

            override fun onMessage(socket: WebSocket, text: String) {
                val json = runCatching { JSONObject(text) }.getOrNull() ?: return
                val type = json.optString("type")
                val disconnect = type == "error" && listOf("message", "reason", "error", "code", "detail")
                    .any { isDisconnectError(json.optString(it)) }
                if (type.startsWith("call_") || type == "ice_candidate" ||
                    type == "user_disconnected" || disconnect) {
                    // Call negotiation cannot wait behind a history import or database upgrade.
                    viewModelScope.launch {
                        if (socket !== webSocket) return@launch
                        if (disconnect) olderHistoryPeer = null
                        calls.handleSignal(json)
                    }
                } else viewModelScope.launch(storage) {
                    if (socket === webSocket) handleIncomingMessage(socket, json)
                }
            }

            override fun onFailure(socket: WebSocket, throwable: Throwable, response: Response?) {
                viewModelScope.launch {
                    if (socket !== webSocket) return@launch
                    refreshJob?.cancel()
                    calls.onSocketLost()
                    olderHistoryPeer = null
                    val status = response?.code
                    _connectionState.value = ConnectionState.Error(
                        if (status != null) "Ошибка соединения с сервером ($status)."
                        else (throwable.message ?: "Ошибка соединения.")
                    )
                    if (status == 401 || status == 403) {
                        authenticationRejected = true
                    }
                    scheduleReconnect()
                }
            }

            override fun onClosing(socket: WebSocket, code: Int, reason: String) {
                socket.close(1000, null)
            }

            override fun onClosed(socket: WebSocket, code: Int, reason: String) {
                viewModelScope.launch {
                    if (socket !== webSocket) return@launch
                    refreshJob?.cancel()
                    calls.onSocketLost()
                    olderHistoryPeer = null
                    _connectionState.value = ConnectionState.Error("Соединение закрыто: $reason")
                    if (shouldReconnect(code)) scheduleReconnect()
                    else calls.onSocketRejected(code)
                }
            }
        })
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        reconnectJob = viewModelScope.launch {
            while (isActive) {
                delay(reconnectDelayMillis(reconnectAttempt++))
                if (authenticationRejected) {
                    // An ongoing foreground call can outlive MainActivity's refresh loop.
                    val refreshed = authRepository.refreshSession(apiBaseUrl)
                    if (refreshed == null) {
                        if (!authRepository.hasSavedSession()) {
                            endSession()
                            return@launch
                        }
                        continue
                    }
                    if (refreshed.username != username || refreshed.accessToken == accessToken) continue
                    accessToken = refreshed.accessToken
                    authenticationRejected = false
                }
                openSocket()
                return@launch
            }
        }
    }

    private fun handleIncomingMessage(socket: WebSocket, json: JSONObject) {
        val account = username
        if (account.isEmpty() || socket !== webSocket) return
        try {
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
                    // Periodic snapshots usually contain no changes. Avoid rewriting and
                    // re-encrypting every preview while the user scrolls a large list.
                    val cached = _conversations.value.associateBy { it.with }
                    val changed = serverConversations.filter { it.summaryDiffersFrom(cached[it.with]) }
                    if (changed.isNotEmpty() && socket === webSocket) {
                        val applied = localStore.syncConversations(account, changed)
                        _conversations.update { rows ->
                            if (socket === webSocket && account == username) rows.mergePreviews(applied) else rows
                        }
                    }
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
                                    isMine = from == account,
                                    serverId = item.optLong("id", 0L)
                                )
                            )
                        }
                    }
                    val inserted = localStore.saveMessages(account, peer, incoming)
                    if (inserted > 0 && currentPeer == peer && socket === webSocket) {
                        val cached = _messages.value
                        val merged = mergeHistoryPage(cached, incoming, inserted)
                        if (merged == null) publishMessages(socket, account, peer)
                        else if (currentPeer == peer && socket === webSocket) _messages.value = merged
                    }
                    if ((isOlderResponse || isInitialResponse) && !json.optBoolean("has_older")) {
                        olderHistoryExhausted.add(peer)
                    }
                    if (socket === webSocket && json.optBoolean("has_more") && currentPeer == peer) requestHistory(peer)
                    if (inserted > 0) publishPreview(socket, account, peer)
                }
                "chat_message" -> {
                    val from = json.optString("from")
                    val to = json.optString("to")
                    val peer = if (from == account) to else from
                    val message = ChatMessage(
                        from = from,
                        to = to,
                        text = json.optString("text"),
                        timestamp = json.optLong("timestamp"),
                        isMine = from == account,
                        serverId = json.optLong("id", 0L)
                    )
                    val added = localStore.saveMessages(account, peer, listOf(message), updateSummary = true)
                    if (added > 0 && currentPeer == peer && socket === webSocket) {
                        val cached = _messages.value
                        val last = cached.lastOrNull()?.serverId
                        if (last != null && last > 0 && message.serverId > last) {
                            _messages.value = cached + message
                        } else publishMessages(socket, account, peer)
                    }
                    if (added > 0) publishPreview(socket, account, peer)
                }
                "error" -> olderHistoryPeer = null

            }
        } catch (_: Exception) {
            Log.w(TAG, "Invalid server frame")
        }
    }

    private fun publishMessages(socket: WebSocket, account: String, peer: String) {
        val messages = localStore.loadMessages(account, peer)
        if (socket === webSocket && currentPeer == peer) _messages.value = messages
    }

    private fun publishPreview(socket: WebSocket, account: String, peer: String) {
        val row = localStore.loadConversations(account, peer = peer).singleOrNull() ?: return
        _conversations.update { rows ->
            if (socket === webSocket && account == username) rows.withUpdatedPreview(row) else rows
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
        viewModelScope.launch(storage) {
            if (currentPeer == peer) requestOlder(peer)
        }
    }

    private fun requestOlder(peer: String) {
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

    fun sendMessage(text: String, to: String): Boolean =
        text.isNotBlank() && sendJson(JSONObject().put("to", to).put("text", text))

    fun loadMessagesWith(other: String) {
        currentPeer = other
        val account = username
        viewModelScope.launch(storage) {
            localStore.markOpened(account, other)
            val conversation = localStore.loadConversations(account, peer = other).singleOrNull()
            val messages = localStore.loadMessages(account, other)
            if (account != username || currentPeer != other) return@launch
            if (conversation != null) _conversations.update { rows ->
                if (account == username) rows.withUpdatedPreview(conversation) else rows
            }
            if (account != username || currentPeer != other) return@launch
            _messages.value = messages
            if (_connectionState.value is ConnectionState.Connected) requestHistory(other)
        }
    }

    fun saveReadPosition(other: String, position: Int) {
        val account = username
        if (account.isBlank()) return
        viewModelScope.launch(storage) { localStore.saveReadPosition(account, other, position) }
    }

    fun renameConversation(other: String, title: String) {
        val account = username
        if (account.isBlank()) return
        viewModelScope.launch(storage) {
            localStore.renameConversation(account, other, title)
            val row = localStore.loadConversations(account, peer = other).singleOrNull()
            _conversations.update { rows ->
                if (account == username && row != null) rows.withUpdatedPreview(row) else rows
            }
        }
    }

    fun deleteConversationFromList(other: String) {
        val account = username
        if (account.isBlank()) return
        viewModelScope.launch(storage) {
            localStore.deleteConversation(account, other)
            removeDeletedPeers(account, listOf(other))
        }
    }

    fun deleteSingleMessageChats(onDone: (Int) -> Unit) {
        val account = username
        if (account.isBlank()) return
        viewModelScope.launch(storage) {
            val removed = localStore.deleteSingleMessageConversations(account) { peers ->
                removeDeletedPeers(account, peers)
            }
            viewModelScope.launch {
                if (username == account) onDone(removed)
            }
        }
    }

    private fun removeDeletedPeers(account: String, peers: List<String>) {
        if (peers.isEmpty()) return
        val removed = peers.toHashSet()
        if (username == account) {
            _conversations.update { rows ->
                if (username == account) rows.filterNot { it.with in removed } else rows
            }
            olderHistoryExhausted.removeAll(removed)
            if (olderHistoryPeer in removed) olderHistoryPeer = null
            if (currentPeer in removed) clearMessages()
        }
        viewModelScope.launch(storage) {
            ChatAppearanceStore(App.instance).clear(peers.map { humanStyle(account, it) })
        }
    }

    fun clearMessages() {
        currentPeer = null
        olderHistoryPeer = null
        _messages.value = emptyList()
    }

    fun endSession() {
        if (calls.callState.value != CallState.Idle) calls.leaveCall()
        disconnect()
        username = ""
        accessToken = ""
        clearMessages()
        _conversations.value = emptyList()
        olderHistoryExhausted.clear()
    }

    fun disconnect() {
        if (calls.activeCallPartner.value != null) return
        refreshJob?.cancel()
        refreshJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectAttempt = 0
        val socket = webSocket
        webSocket = null
        socket?.close(1000, "App closed")
        _connectionState.value = ConnectionState.Error("Соединение закрыто.")
    }

    private fun sendJson(json: JSONObject): Boolean =
        webSocket?.send(json.toString()) == true

    override fun onCleared() {
        refreshJob?.cancel()
        reconnectJob?.cancel()
        calls.leaveCall()
        webSocket?.close(1000, "App closed")
        localStore.close()
        httpClient.connectionPool.evictAll()
        httpClient.dispatcher.executorService.shutdown()
        super.onCleared()
    }

    companion object {
        private const val TAG = "MosquitoChatViewModel"
    }
}
