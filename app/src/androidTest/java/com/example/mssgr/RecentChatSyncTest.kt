package com.example.mssgr

import org.junit.Assert.*
import org.junit.Test

class RecentChatSyncTest {
    @Test fun committedPreviewsMatchStorageAndRespectLocalDeletion() {
        LocalMessageStore(App.instance, databaseName = null).use { store ->
            val old = Conversation("friend", "first", 10, 1, lastServerId = 42)
            store.syncConversations("me", listOf(old))
            store.markOpened("me", old.with)
            store.renameConversation("me", old.with, "Local title")
            store.saveReadPosition("me", old.with, 1)
            val update = old.copy(lastMessage = "second", timestamp = 20, messageCount = 2, lastServerId = 43)
            val applied = store.syncConversations("me", listOf(update))
            assertEquals(store.loadConversations("me"), applied)
            assertEquals("Local title", applied.single().title)
            assertEquals(1, applied.single().readPosition)
            store.deleteConversation("me", old.with)
            assertTrue(store.syncConversations("me", listOf(update)).isEmpty())
            assertTrue(store.loadConversations("me").isEmpty())
            val newer = update.copy(lastServerId = 44)
            assertEquals(listOf(newer), store.syncConversations("me", listOf(newer)))
        }
    }
}
