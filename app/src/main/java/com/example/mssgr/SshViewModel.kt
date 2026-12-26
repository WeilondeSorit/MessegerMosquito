package com.example.mssgr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jcraft.jsch.ChannelShell
import android.util.Base64
import java.security.MessageDigest
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.InputStream
import java.io.OutputStream

class SshViewModel : ViewModel() {
    private var session: Session? = null
    private var channel: ChannelShell? = null
    private var outputStream: OutputStream? = null
    private var connectionJob: Job? = null
    private val _prompt = MutableStateFlow<HostPrompt?>(null)
    val prompt = _prompt.asStateFlow()

    class HostPrompt(val fingerprint: String) {
        val accepted = CompletableDeferred<Boolean>()
    }

    private val _outputLines = MutableStateFlow<List<String>>(emptyList())
    val outputLines: StateFlow<List<String>> = _outputLines.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Connecting)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun connect(login: String, host: String, port: Int, password: String) {
        disconnect()
        _outputLines.value = emptyList()
        _connectionState.value = ConnectionState.Connecting
        connectionJob = viewModelScope.launch {
            val jsch = JSch()
            val pins = App.instance.getSharedPreferences("ssh_hosts", 0)
            val owner = currentCoroutineContext().job
            jsch.hostKeyRepository = object : HostKeyRepository by jsch.hostKeyRepository {
                override fun check(name: String, key: ByteArray): Int {
                    val digest = MessageDigest.getInstance("SHA-256").digest(key)
                    val fingerprint = "SHA256:" + Base64.encodeToString(digest, Base64.NO_WRAP or Base64.NO_PADDING)
                    val address = "$host:$port"
                    val known = pins.getString(address, null)
                    if (known != null) {
                        return if (known == fingerprint) HostKeyRepository.OK else HostKeyRepository.CHANGED
                    }
                    val request = HostPrompt(fingerprint)
                    _prompt.value = request
                    // JSch invokes this synchronous callback on the connection IO worker.
                    val confirmed = try {
                        runBlocking(owner) { withTimeoutOrNull(60_000) { request.accepted.await() } }
                    } finally {
                        _prompt.compareAndSet(request, null)
                    }
                    if (confirmed != true || !owner.isActive) return HostKeyRepository.NOT_INCLUDED
                    return if (pins.edit().putString(address, fingerprint).commit()) HostKeyRepository.OK
                        else HostKeyRepository.NOT_INCLUDED
                }
            }
            try {
                require(host.isNotBlank() && login.isNotBlank() && port in 1..65535) { "Проверьте адрес и порт SSH" }
                val connection = jsch.getSession(login, host, port)
                session = connection
                connection.setConfig("StrictHostKeyChecking", "yes")
                if (password.isNotEmpty()) connection.setPassword(password)
                try {
                    withContext(Dispatchers.IO) { connection.connect(15000) }
                    val shell = connection.openChannel("shell") as ChannelShell
                    channel = shell
                    shell.setPtyType("xterm-256color")
                    val input = shell.inputStream
                    outputStream = shell.outputStream
                    withContext(Dispatchers.IO) { shell.connect(10000) }
                    _connectionState.value = ConnectionState.Connected
                    withContext(Dispatchers.IO) { readOutput(input) }
                    ensureActive()
                    _connectionState.value = ConnectionState.Error("Соединение закрыто")
                } finally {
                    connection.disconnect()
                    if (session === connection) {
                        channel = null
                        outputStream = null
                        session = null
                    }
                }
            } catch (e: Exception) {
                ensureActive()
                _connectionState.value = ConnectionState.Error(e.message ?: "Ошибка подключения")
                _error.value = e.message
            }
        }
    }

    private suspend fun readOutput(input: InputStream) {
        collectTerminalOutput(input) { _outputLines.value = it }
    }

    fun sendCommand(command: String) {
        if (command.isBlank()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                outputStream?.write((command + "\n").toByteArray())
                outputStream?.flush()
            }
        }
    }

    fun disconnect() {
        connectionJob?.cancel()
        connectionJob = null
        _prompt.value = null
        _outputLines.value = emptyList()
        channel?.disconnect()
        channel = null
        session?.disconnect()
        session = null
        outputStream = null
        _connectionState.value = ConnectionState.Error("Disconnected")
    }

    override fun onCleared() {
        disconnect()
        super.onCleared()
    }
}

// The reader can block between lines. Wake the publisher only when output changes,
// and conflate notifications rather than dropping lines during a burst.
internal suspend fun collectTerminalOutput(input: InputStream, publish: (List<String>) -> Unit) = coroutineScope {
    val history = ArrayDeque<String>(3000)
    val changed = Channel<Unit>(Channel.CONFLATED)
    launch(Dispatchers.IO) {
        val reader = input.bufferedReader()
        try {
            while (isActive) {
                val line = reader.readLine() ?: break
                val filtered = filterAnsi(line)
                if (filtered.isEmpty()) continue
                synchronized(history) {
                    if (history.size == 3000) history.removeFirst()
                    history.addLast(filtered)
                }
                changed.send(Unit)
            }
        } finally {
            changed.close()
        }
    }
    for (signal in changed) {
        delay(32)
        val snapshot = synchronized(history) {
            changed.tryReceive()
            history.toList()
        }
        ensureActive()
        publish(snapshot)
    }
}

private val terminalControlCodes = listOf(
    Regex("\\u001B\\[[;\\d]*[A-Za-z]"),
    Regex("\\u001B\\([A-Za-z]"),
    Regex("\\u001B\\]\\d+;[^\\u0007]*\\u0007"),
    Regex("\\u001B\\[[?\\d;]*[hl]"),
    Regex("[\\u0000-\\u0008\\u000B-\\u001F\\u007F]")
)

internal fun filterAnsi(text: String): String =
    terminalControlCodes.fold(text) { line, pattern -> pattern.replace(line, "") }
