package com.example.mssgr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallRecoveryTest {
    @Test fun serverDisconnectAndUnknownReasonsKeepMediaAlive() {
        for (reason in listOf("User disconnected", "USER_DISCONNECTED", "Peer disconnected!", "Собеседник отключился.")) {
            assertTrue(isDisconnectError(reason))
            assertFalse(isExplicitHangup("call_ended", reason))
            assertFalse(isExplicitHangup("call_leave", reason))
        }
        for (reason in listOf("", "timeout", "network changed", "unknown")) {
            assertFalse(isExplicitHangup("call_ended", reason))
        }
        assertFalse(isDisconnectError("Invalid message"))
    }

    @Test fun explicitLeaveEndsTheCall() {
        assertTrue(isExplicitHangup("call_leave", ""))
        assertTrue(isExplicitHangup("call_ended", "User left."))
        assertTrue(isExplicitHangup("call_ended", "hang_up"))
        assertFalse(isExplicitHangup("call_error", "hang_up"))
    }

    @Test fun longOutagesKeepACappedRetryInterval() {
        assertEquals(12_000L, rejoinDelayMillis(0))
        assertEquals(24_000L, rejoinDelayMillis(7))
        assertEquals(24_000L, rejoinDelayMillis(10_000))
    }

    @Test fun qualityDropsImmediatelyAndNeedsConsecutiveHealthySamplesToRecover() {
        val quality = ScreenQuality()
        assertFalse(quality.reduced)
        quality.sample(500_000.0, 0.1)
        assertTrue(quality.reduced)
        repeat(3) { quality.sample(2_000_000.0, 0.1) }
        assertTrue(quality.reduced)
        quality.sample(1_000_000.0, 0.1)
        repeat(3) { quality.sample(2_000_000.0, 0.1) }
        assertTrue(quality.reduced)
        quality.sample(2_000_000.0, 0.1)
        assertFalse(quality.reduced)
        quality.sample(2_000_000.0, 0.5)
        assertTrue(quality.reduced)
    }

    @Test fun interruptionResetsRecoveryEvenWithoutBandwidthStats() {
        val quality = ScreenQuality()
        quality.interrupted()
        repeat(3) { quality.sample(null, null) }
        quality.interrupted()
        quality.sample(null, null)
        assertTrue(quality.reduced)
        repeat(3) { quality.sample(null, null) }
        assertFalse(quality.reduced)
    }
}
