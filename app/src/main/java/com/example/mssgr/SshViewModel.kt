package com.example.mssgr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.InputStream
import java.io.OutputStream

class SshViewModel : ViewModel() {
    private var session: Session? = null
    private var channel: ChannelShell? = null
    private var inputStream: InputStream? = null
    private var outputStream: OutputStream? = null
    private var readJob: Job? = null

    private val _outputLines = MutableStateFlow<List<String>>(emptyList())
    val outputLines: StateFlow<List<String>> = _outputLines.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Connecting)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun connect(login: String, host: String, port: Int, password: String) {
        viewModelScope.launch {
            _connectionState.value = ConnectionState.Connecting
            try {
                withContext(Dispatchers.IO) {
                    val jsch = JSch()
                    session = jsch.getSession(login, host, port)
                    if (password.isNotEmpty()) {
                        session?.setPassword(password)
                    }
                    session?.setConfig("StrictHostKeyChecking", "no")
                    session?.connect(10000)

                    channel = session?.openChannel("shell") as ChannelShell
                    // Устанавливаем тип псевдотерминала
                    channel?.setPtyType("xterm-256color")
                    inputStream = channel?.inputStream
                    outputStream = channel?.outputStream
                    channel?.connect()

                    _connectionState.value = ConnectionState.Connected
                    readJob = launch {
                        readOutput()
                    }
                }
            } catch (e: Exception) {
                _connectionState.value = ConnectionState.Error(e.message ?: "Unknown error")
                _error.value = e.message
                disconnect()
            }
        }
    }

    private suspend fun readOutput() {
        val reader = inputStream?.bufferedReader() ?: return
        var line: String?
        try {
            while (currentCoroutineContext().isActive) {
                line = withContext(Dispatchers.IO) { reader.readLine() }
                if (line == null) break
                val filtered = filterAnsi(line)
                if (filtered.isNotEmpty()) {
                    _outputLines.value = _outputLines.value + filtered
                }
            }
        } catch (_: Exception) {
            // Поток закрыт
        }
    }

    private fun filterAnsi(text: String): String {
        // Удаляем CSI последовательности (ESC [ ... m, K, и т.д.)
        var result = text.replace(Regex("\\u001B\\[[;\\d]*[A-Za-z]"), "")
        // Удаляем последовательности типа ESC ( ...
        result = result.replace(Regex("\\u001B\\([A-Za-z]"), "")
        // Удаляем OSC (ESC ] ... BEL)
        result = result.replace(Regex("\\u001B\\]\\d+;[^\\u0007]*\\u0007"), "")
        // Удаляем последовательности типа ESC [? ... h/l (например, ?2004)
        result = result.replace(Regex("\\u001B\\[[?\\d;]*[hl]"), "")
        // Дополнительно: удаляем символы возврата каретки и другие управляющие
        result = result.replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]"), "")
        return result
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
        readJob?.cancel()
        readJob = null
        channel?.disconnect()
        channel = null
        session?.disconnect()
        session = null
        inputStream = null
        outputStream = null
        _connectionState.value = ConnectionState.Error("Disconnected")
    }

    override fun onCleared() {
        disconnect()
        super.onCleared()
    }
}