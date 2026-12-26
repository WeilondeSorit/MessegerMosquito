package com.example.mssgr

import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PerformanceRegressionTest {
    private fun messages(vararg ids: Long) = ids.map { ChatMessage("a", "b", "text", 0, serverId = it) }

    @Test fun consecutivePagesMergeInBothDirections() {
        val cached = messages(4, 5)
        assertEquals(messages(2, 3, 4, 5), mergeHistoryPage(cached, messages(3, 2), 2))
        assertEquals(messages(4, 5, 6, 8), mergeHistoryPage(cached, messages(8, 6), 2))
        assertEquals(messages(4, 5), cached)
    }

    @Test fun uncertainHistoryOrderFallsBackToDatabase() {
        val cached = messages(4, 6)
        assertNull(mergeHistoryPage(cached, messages(5), 1))
        assertNull(mergeHistoryPage(cached, messages(7, 7), 1))
        assertNull(mergeHistoryPage(cached, messages(0), 1))
        assertNull(mergeHistoryPage(messages(1, 0), messages(7), 1))
        assertNull(mergeHistoryPage(emptyList(), messages(7), 1))
    }

    @Test fun updatedPreviewKeepsSortOrderAndOtherRows() {
        val a = Conversation("a", "first", 10, lastOpenedAt = 2)
        val b = Conversation("b", "second", 9)
        val updated = b.copy(timestamp = 10, lastOpenedAt = 3)
        val c = Conversation("c", "third", 11)
        assertEquals(listOf(c, updated, a), listOf(a, b).withUpdatedPreview(updated).withUpdatedPreview(c))
    }

    @Test fun archiveOnlyDecodesMissingRows() = runBlocking {
        val reads = mutableListOf<IntRange>()
        var window = emptyMap<Int, Int>()
        for (start in listOf(0, 40, 0, 400, 400)) {
            window = shiftArchiveWindow(window, start, start + 120) { from, end ->
                reads.add(from until end)
                (from until end).toList()
            }
            assertEquals((start until start + 120).associateWith { it }, window)
        }
        assertEquals(listOf(0..119, 120..159, 0..39, 400..519), reads)
    }

    @Test fun rapidTokensProduceOneCompleteReply() = runBlocking {
        val chunks = List(10000) { "part $it " }
        val snapshots = mutableListOf<String>()
        chunks.asFlow().collectReply { snapshots.add(it) }
        assertEquals(listOf(chunks.joinToString("")), snapshots)
    }

    @Test fun interruptedReplyFlushesPartialTextAndPropagatesFailure() = runBlocking {
        var visible = ""
        try {
            flow {
                emit("partial")
                throw IOException()
            }.collectReply { visible = it }
            fail("Expected the stream failure")
        } catch (_: IOException) {
            assertEquals("partial", visible)
        }
    }

    @Test fun terminalBurstRetainsOnlyTheNewestThreeThousandLines() = runBlocking {
        val input = (1..10000).joinToString("\n").byteInputStream()
        var latest = emptyList<String>()
        collectTerminalOutput(input) { latest = it }
        assertEquals((7001..10000).map { it.toString() }, latest)
    }

    @Test fun terminalKeepsTextWhileRemovingEscapeCodes() {
        assertEquals("ok", filterAnsi("\u001b[?2004h\u001b[32mok\u001b[0m\r"))
        assertEquals("hello\tworld", filterAnsi("hello\tworld"))
    }
}
