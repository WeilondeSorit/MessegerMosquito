package com.example.mssgr

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class RecentChatsTest {
    @Test fun oneChangedChatReusesTheOtherRowsAndMovesToTop() {
        val people = List(5000) { Conversation("user$it", "old", it.toLong()) }
        val cache = RecentChatCache(Locale.US, TimeZone.getTimeZone("UTC"))
        val before = cache.build(people, emptyList(), emptyList())
        val changed = people.first().copy(lastMessage = "new", timestamp = 86400)
        val after = cache.build(people.mergePreviews(listOf(changed)), emptyList(), emptyList())
        assertEquals("new", after.first().preview)
        assertEquals("Личный чат · 00:00 02.01", after.first().footer)
        for (index in 1 until after.size) assertSame(before[index - 1], after[index])
    }

    @Test fun updatesFromDifferentSourcesAndDeletionInvalidateOnlyAffectedRows() {
        val cache = RecentChatCache()
        val ai = LocalAiChat("same", "Assistant", "model")
        val archive = CharacterRecentChat("export", "same", "Archive", "file", 8, "text", 100, 1)
        val before = cache.build(emptyList(), listOf(ai), listOf(archive))
        val after = cache.build(emptyList(), listOf(ai), listOf(archive.copy(readPosition = 3)))
        assertSame(before.first(), after.first())
        assertEquals("Прочитано: 3 из 8", after.last().progress)
        assertEquals(listOf(after.first()), cache.build(emptyList(), listOf(ai), emptyList()))
        assertTrue(cache.build(emptyList(), emptyList(), emptyList()).isEmpty())
    }

    @Test fun batchMergeKeepsUnchangedPeersAndSortsByLocalOpenTimeOnTies() {
        val a = Conversation("a", "old", 20, lastOpenedAt = 5)
        val b = Conversation("b", "old", 10)
        val rows = listOf(a, b)
        val update = b.copy(timestamp = 20, lastOpenedAt = 7)
        val c = Conversation("c", "new", 30)
        assertSame(rows, rows.mergePreviews(emptyList()))
        assertEquals(listOf(c, update, a), rows.mergePreviews(listOf(update, c)))
    }

    @Test fun staleOrMissingServerIdDoesNotRepeatTheSameWrite() {
        val cached = Conversation("friend", "preview", 12, lastServerId = 50)
        assertFalse(cached.copy(lastServerId = 0).summaryDiffersFrom(cached))
        assertFalse(cached.copy(lastServerId = 49).summaryDiffersFrom(cached))
        assertTrue(cached.copy(lastServerId = 51).summaryDiffersFrom(cached))
        assertTrue(cached.copy(lastServerId = 0, lastMessage = "changed").summaryDiffersFrom(cached))
    }
}
