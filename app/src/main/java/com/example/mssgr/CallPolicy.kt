package com.example.mssgr

internal fun needsTurnRefresh(expiresAt: Long, now: Long): Boolean = expiresAt <= now + 30

internal fun acceptsSignal(partner: String, from: String, with: String): Boolean =
    partner.isNotBlank() && from.ifBlank { with }.let { it.isBlank() || it == partner }

internal fun isOfferer(local: String, remote: String): Boolean = local < remote

// 1008 is the server's "Signed in elsewhere" close. Reconnecting would
// repeatedly evict the other device. Never retry protocol violations either.
internal fun shouldReconnect(code: Int): Boolean = code !in setOf(1002, 1003, 1007, 1008, 1009)

internal fun reconnectDelayMillis(attempt: Int): Long = 1_000L shl attempt.coerceIn(0, 3)

// A server may tear down its pairing on socket loss. Only an explicit leave
// should tear down the local media session.
private fun normalizedReason(reason: String) =
    reason.trim().trimEnd('.', '!').lowercase().replace('_', ' ').replace('-', ' ')

internal fun isExplicitHangup(type: String, reason: String): Boolean {
    if (type == "call_leave") return !isDisconnectError(reason)
    if (type != "call_ended") return false
    return when (normalizedReason(reason)) {
        "call leave", "leave", "left", "user left", "peer left", "user left the call",
        "user left call", "peer left the call", "partner left", "hangup", "hang up",
        "hung up", "user hung up", "peer hung up", "user ended the call", "user ended call",
        "call ended by user", "собеседник завершил звонок", "пользователь завершил звонок" -> true
        else -> false
    }
}

internal fun isDisconnectError(reason: String): Boolean {
    val text = normalizedReason(reason)
    return text.contains("user disconnected") || text.contains("peer disconnected") ||
        text.contains("partner disconnected") || text.contains("пользователь отключился") ||
        text.contains("собеседник отключился")
}

// Allow time for an ICE restart before requesting another one.
internal fun rejoinDelayMillis(attempt: Int): Long = 12_000L shl attempt.coerceIn(0, 1)

internal class ScreenQuality {
    var reduced = false
        private set
    private var healthySamples = 0

    fun interrupted() {
        reduced = true
        healthySamples = 0
    }

    // Sample every three seconds. Use separate thresholds to avoid toggling
    // resolution when the bandwidth estimate hovers near the cutoff.
    fun sample(bitrateBps: Double?, roundTripSeconds: Double?) {
        if ((bitrateBps != null && bitrateBps < 800_000) ||
            (roundTripSeconds != null && roundTripSeconds > 0.4)) {
            interrupted()
        } else if (reduced) {
            if ((bitrateBps != null && bitrateBps < 1_200_000) ||
                (roundTripSeconds != null && roundTripSeconds > 0.25)) {
                healthySamples = 0
            } else if (++healthySamples >= 4) {
                // Also probe normal quality if the platform omits estimates.
                reduced = false
            }
        }
    }
}
