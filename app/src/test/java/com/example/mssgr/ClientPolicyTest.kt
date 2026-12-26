package com.example.mssgr

import org.junit.Assert.*
import org.junit.Test

class ClientPolicyTest {
    @Test fun historyPrependKeepsSameDistanceFromBottom() {
        assertEquals(restoreIndex(12, 100), restoreIndex(512, 600))
    }

    @Test fun restorePositionOrBottom() {
        assertEquals(87, restoreIndex(12, 100))
        assertEquals(0, restoreIndex(-1, 100))
        assertEquals(0, restoreIndex(99, 100))
        assertEquals(0, restoreIndex(42, 1))
    }

    @Test fun refreshExpiringTurnCredentialsBeforeNegotiation() {
        assertTrue(needsTurnRefresh(0, 100))
        assertTrue(needsTurnRefresh(130, 100))
        assertFalse(needsTurnRefresh(131, 100))
    }

    @Test fun onlyOnePeerCreatesTheOffer() {
        for ((a, b) in listOf("alice" to "Bob", "Лена" to "Анна", "test1" to "test10")) {
            assertNotEquals(isOfferer(a, b), isOfferer(b, a))
        }
    }

    @Test fun onlyAcceptCurrentPartnerOrUnlabelledServerFrames() {
        assertTrue(acceptsSignal("bob", "", "bob"))
        assertTrue(acceptsSignal("bob", "bob", ""))
        assertTrue(acceptsSignal("bob", "", ""))
        assertFalse(acceptsSignal("bob", "eve", "bob"))
        assertFalse(acceptsSignal("bob", "", "eve"))
    }

    @Test fun includeOnlyTheChosenDescriptionWithoutReplacingTheCharacter() {
        val profiles = listOf(UserDescription("First", "Likes tea", "1"), UserDescription("Other", "Likes coffee", "2"))
        val prompt = buildSystemPrompt("You are a chef", "1", profiles)
        assertTrue(prompt.startsWith("You are a chef"))
        assertTrue(prompt.contains("Likes tea"))
        assertFalse(prompt.contains("Likes coffee"))
        assertEquals("Character", buildSystemPrompt("Character", null, profiles))
        assertEquals("Character", buildSystemPrompt("Character", "deleted", profiles))
    }

    @Test fun endpointPolicy() {
        assertTrue(isValidEndpoint("https://chat.example.org:443/api", false))
        assertFalse(isValidEndpoint("http://192.168.0.10:11434", false))
        assertTrue(isValidEndpoint("http://192.168.0.10:11434", true))
        assertFalse(isValidEndpoint("https://secret@chat.example.org", true))
        assertFalse(isValidEndpoint("https://example.org:90000", true))
        assertFalse(isValidEndpoint("file:///data", true))
    }
}
