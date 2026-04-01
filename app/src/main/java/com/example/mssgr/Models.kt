package com.example.mssgr

data class ChatMessage(
    val from: String,
    val to: String,
    val text: String,
    val timestamp: Long,
    val isMine: Boolean
)

data class Conversation(
    val with: String,
    val lastMessage: String,
    val timestamp: Long
)

sealed class ConnectionState {
    object Connecting : ConnectionState()
    object Connected : ConnectionState()
    object Disconnected : ConnectionState()
    data class Error(val message: String) : ConnectionState()
}