package com.sahl.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditUpgradesTest {
    private val dayMs = 86_400_000L

    // ── KeepInTouch ──

    @Test
    fun keepInTouch_offCadenceNeverOverdue() {
        assertFalse(KeepInTouch.isOverdue(nowMs = 100 * dayMs, cadenceDays = 0, lastContactMs = 0L, enabledAtMs = 0L, lastNotifMs = 0L))
    }

    @Test
    fun keepInTouch_doesNotSpamImmediatelyWhenEnabledWithNoHistory() {
        val now = 100 * dayMs
        assertFalse(KeepInTouch.isOverdue(nowMs = now, cadenceDays = 7, lastContactMs = 0L, enabledAtMs = now - 2 * dayMs, lastNotifMs = 0L))
        assertTrue(KeepInTouch.isOverdue(nowMs = now, cadenceDays = 7, lastContactMs = 0L, enabledAtMs = now - 8 * dayMs, lastNotifMs = 0L))
    }

    @Test
    fun keepInTouch_respectsRecentContactAndCooldown() {
        val now = 100 * dayMs
        // Contacted 3 days ago on a 7-day cadence -> not overdue
        assertFalse(KeepInTouch.isOverdue(nowMs = now, cadenceDays = 7, lastContactMs = now - 3 * dayMs, enabledAtMs = now - 30 * dayMs, lastNotifMs = 0L))
        // Contacted 10 days ago, notified 1 day ago -> suppressed by 3-day cooldown
        assertFalse(KeepInTouch.isOverdue(nowMs = now, cadenceDays = 7, lastContactMs = now - 10 * dayMs, enabledAtMs = now - 30 * dayMs, lastNotifMs = now - 1 * dayMs))
        // Contacted 10 days ago, notified 4 days ago -> overdue
        assertTrue(KeepInTouch.isOverdue(nowMs = now, cadenceDays = 7, lastContactMs = now - 10 * dayMs, enabledAtMs = now - 30 * dayMs, lastNotifMs = now - 4 * dayMs))
    }

    // ── MyCardStore.vcard ──

    @Test
    fun myCardVcard_includesRequiredNAndEscapesSpecialChars() {
        val card = MyCardData(
            name = "Ali Sherif",
            company = "Acme; Corp, Inc\\HQ",
            jobTitle = "Lead, Eng",
            personal = "+97455551234",
            address = "Line 1\nDoha, QA; 123",
            sAddress = true
        )
        val vcf = MyCardStore.vcard(card)
        assertTrue(vcf.contains("VERSION:3.0"))
        assertTrue("Expected N:Sherif;Ali;;; in:\n$vcf", vcf.contains("N:Sherif;Ali;;;"))
        assertTrue(vcf.contains("FN:Ali Sherif"))
        assertTrue(vcf.contains("ORG:Acme\\; Corp\\, Inc\\\\HQ"))
        assertTrue(vcf.contains("TITLE:Lead\\, Eng"))
        assertTrue(vcf.contains("ADR:;;Line 1\\nDoha\\, QA\\; 123;;;;"))
    }

    @Test
    fun myCardVcard_singleWordNameUsesGivenSlot() {
        val vcf = MyCardStore.vcard(MyCardData(name = "Omar"))
        assertTrue("Expected N:;Omar;;; in:\n$vcf", vcf.contains("N:;Omar;;;"))
        assertTrue(vcf.contains("FN:Omar"))
    }

    // ── Country-code-aware dedupe ──

    @Test
    fun canonicalKey_distinguishesSameLast8DigitsInDifferentCountries() {
        val qatar = LastCalledMatcher.canonicalKey("+97455551234", "974")
        val saudi = LastCalledMatcher.canonicalKey("+96655551234", "974")
        val localQatar = LastCalledMatcher.canonicalKey("55551234", "974")
        assertNotEquals(qatar, saudi)
        assertEquals(qatar, localQatar)
    }

    @Test
    fun dupesFind_doesNotMergeDifferentCountriesSharingTrailingDigits() {
        val a = Person(1L, "k1", "Alpha", null, false, listOf("+97455551234"), "alpha", "A", "97455551234 55551234")
        val b = Person(2L, "k2", "Beta", null, false, listOf("+96655551234"), "beta", "B", "96655551234 55551234")
        assertTrue(Dupes.find(listOf(a, b), "974").isEmpty())

        val c = Person(3L, "k3", "Gamma", null, false, listOf("55551234"), "gamma", "G", "55551234")
        val groups = Dupes.find(listOf(a, b, c), "974")
        assertEquals(1, groups.size)
        assertEquals(setOf(1L, 3L), groups[0].map { it.id }.toSet())
    }

    // ── VcfImporter ──

    @Test
    fun vcfImporter_parsesUnfoldedEscapedAndQuotedPrintable() {
        val raw = """
            BEGIN:VCARD
            VERSION:3.0
            N:Khan;Tariq;;;
            FN:Tariq Khan
            TEL;TYPE=CELL:+97455550001
            TEL;TYPE=WORK:+97444440002
            EMAIL:tariq@example.com
            ORG:Sahl\; Labs
            NOTE:Line one\nLine two, folded
             continuation
            BDAY:1992-05-14
            END:VCARD
            BEGIN:VCARD
            VERSION:2.1
            FN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:=D8=A3=D8=AD=D9=85=D8=AF
            TEL;CELL:+97455550003
            BDAY:--09-21
            END:VCARD
        """.trimIndent()
        val cards = VcfImporter.parse(raw)
        assertEquals(2, cards.size)

        val first = cards[0]
        assertEquals("Tariq Khan", first.name)
        assertEquals(2, first.phones.size)
        assertEquals(listOf("tariq@example.com"), first.emails)
        assertEquals("Sahl; Labs", first.company)
        assertEquals("Line one\nLine two, foldedcontinuation", first.note)
        assertEquals("1992-05-14", first.birthday)

        val second = cards[1]
        assertEquals("أحمد", second.name)
        assertEquals("--09-21", second.birthday)
    }
}
