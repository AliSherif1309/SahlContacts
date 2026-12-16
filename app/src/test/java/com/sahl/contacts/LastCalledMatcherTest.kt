package com.sahl.contacts

import org.junit.Assert.*
import org.junit.Test

class LastCalledMatcherTest {
    @Test
    fun matchesQatarAndFormattedNumbers() {
        assertTrue(LastCalledMatcher.numbersMatch("+974 5555 1234", "55551234", "974"))
        assertTrue(LastCalledMatcher.numbersMatch("5555-1234", "00974 5555 1234", "974"))
        assertTrue(LastCalledMatcher.numbersMatch("+974 (5555) 1234", "97455551234", "974"))
        assertTrue(LastCalledMatcher.numbersMatch("٥٥٥٥١٢٣٤", "+974 5555 1234", "974"))
    }

    @Test
    fun matchesEgyptAndTrunkZeroVariants() {
        assertTrue(LastCalledMatcher.numbersMatch("+20 10 1234 5678", "01012345678", "974"))
        assertTrue(LastCalledMatcher.numbersMatch("010-1234-5678", "+201012345678", "974"))
        assertTrue(LastCalledMatcher.numbersMatch("+20 010 1234 5678", "0020 101 234 5678", "974"))
        assertTrue(LastCalledMatcher.numbersMatch("٠١٠١٢٣٤٥٦٧٨", "+20 10 1234 5678", "20"))
    }

    @Test
    fun distinguishesDifferentCountryCodesWithSameTrailingDigits() {
        val saved = listOf("+974 5555 1234", "+20 10 5555 1234")
        val calls = listOf(
            LastCalledMatcher.CallEntry("01055551234", 2000L),
            LastCalledMatcher.CallEntry("+974 5555 1234", 1000L)
        )
        val match = LastCalledMatcher.matchMostRecent(saved, calls, "974")
        assertNotNull(match)
        assertEquals(1, match!!.index)
        assertEquals("+20 10 5555 1234", match.savedNumber)
        assertEquals(2000L, match.date)
    }

    @Test
    fun selectsMostRecentlyCalledExistingSavedNumber() {
        val saved = listOf("+974 3333 1111", "+20 10 9999 8888", "+974 5555 2222")
        val calls = listOf(
            LastCalledMatcher.CallEntry("55552222", 1000L),
            LastCalledMatcher.CallEntry("01099998888", 5000L),
            LastCalledMatcher.CallEntry("+974 3333 1111", 3000L)
        )
        val match = LastCalledMatcher.matchMostRecent(saved, calls, "974")
        assertNotNull(match)
        assertEquals(1, match!!.index)
        assertEquals("+20 10 9999 8888", match.savedNumber)
        assertEquals(5000L, match.date)
    }

    @Test
    fun returnsNullWhenNoExistingSavedNumberMatches() {
        val saved = listOf("+974 5555 1234")
        val calls = listOf(
            LastCalledMatcher.CallEntry("+974 5555 9999", 4000L),
            LastCalledMatcher.CallEntry("+20 10 5555 1234", 5000L)
        )
        assertNull(LastCalledMatcher.matchMostRecent(saved, calls, "974"))
        assertNull(LastCalledMatcher.matchMostRecent(emptyList(), calls, "974"))
        assertNull(LastCalledMatcher.matchMostRecent(saved, emptyList(), "974"))
    }
}
