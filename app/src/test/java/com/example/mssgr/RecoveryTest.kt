package com.example.mssgr

import org.junit.Assert.*
import org.junit.Test

class RecoveryTest {
    @Test fun transientSocketFailuresBackOffButSessionReplacementStops() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 8000L), (0..4).map(::reconnectDelayMillis))
        assertTrue(shouldReconnect(1001))
        assertTrue(shouldReconnect(1011))
        assertFalse(shouldReconnect(1008))
    }

    @Test fun skipUnchangedServerSnapshotsButPreserveNewActivity() {
        val item = Conversation("alice", "hello", 123, messageCount = 5, lastServerId = 42)
        assertFalse(item.summaryDiffersFrom(item.copy(title = "rename", lastOpenedAt = 2000)))
        assertTrue(item.summaryDiffersFrom(null))
        assertTrue(item.summaryDiffersFrom(item.copy(lastServerId = 41)))
        assertTrue(item.summaryDiffersFrom(item.copy(lastMessage = "old")))
        assertTrue(item.summaryDiffersFrom(item.copy(messageCount = 4)))
        assertTrue(item.summaryDiffersFrom(item.copy(timestamp = 122)))
    }

    @Test fun largeHomeListRetainsOrderingUniqueKeysAndBoundedPreviews() {
        val long = "a".repeat(50_000)
        val chats = List(5000) { Conversation(it.toString(), long, it.toLong(), isHidden = it == 4999) }
        val ai = LocalAiChat(id = "42", title = "AI", model = "model",
            messages = listOf(LocalAiMessage("user", long)), updatedAt = 10, lastOpenedAt = 5_000_000)
        val archive = CharacterRecentChat("export", "42", "Archive", "Export", 1, long, 4_999_000, 0)
        val rows = buildRecentChats(chats, listOf(ai), listOf(archive))
        assertEquals(5001, rows.size)
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
        assertEquals(RecentChatType.OLLAMA, rows.first().type)
        assertEquals(RecentChatType.CHARACTER_AI, rows[1].type)
        assertEquals("4998", rows[2].id)
        assertTrue(rows.all { it.preview.length == 240 })
    }
}
