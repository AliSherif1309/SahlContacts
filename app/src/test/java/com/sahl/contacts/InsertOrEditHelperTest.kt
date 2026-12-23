package com.sahl.contacts

import android.provider.ContactsContract.CommonDataKinds.Phone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InsertOrEditHelperTest {
    @Test
    fun extractsAndTrimsIncomingExtras() {
        val data = InsertOrEditHelper.extractExtras(
            phone = "  +974 5555 1234  ",
            name = "  Ali Ahmed ",
            email = "  ali@example.com ",
            notes = "  Met at conference  "
        )
        assertEquals("+974 5555 1234", data.phone)
        assertEquals("Ali Ahmed", data.name)
        assertEquals("ali@example.com", data.email)
        assertEquals("Met at conference", data.notes)
        assertTrue(data.hasAny)

        val empty = InsertOrEditHelper.extractExtras(null, "   ", null, "")
        assertEquals("", empty.phone)
        assertEquals("", empty.name)
        assertEquals("", empty.email)
        assertEquals("", empty.notes)
        assertFalse(empty.hasAny)
    }

    @Test
    fun recognizesInsertOrEditAction() {
        assertTrue(InsertOrEditHelper.isInsertOrEditAction("android.intent.action.INSERT_OR_EDIT"))
        assertFalse(InsertOrEditHelper.isInsertOrEditAction("android.intent.action.INSERT"))
        assertFalse(InsertOrEditHelper.isInsertOrEditAction(null))
    }

    @Test
    fun appendsNewPhoneNonDestructivelyToExistingContact() {
        val existing = listOf(
            PhoneNum("+974 5555 0001", Phone.TYPE_HOME),
            PhoneNum("+974 3333 0002", Phone.TYPE_WORK)
        )
        val merged = InsertOrEditHelper.appendPhoneIfMissing(existing, " +974 7777 0003 ", Phone.TYPE_MOBILE, "974")
        assertEquals(3, merged.size)
        assertEquals(existing[0], merged[0])
        assertEquals(existing[1], merged[1])
        assertEquals(PhoneNum("+974 7777 0003", Phone.TYPE_MOBILE), merged[2])
    }

    @Test
    fun skipsDuplicatePhoneAcrossFormattingAndArabicDigits() {
        val existing = listOf(PhoneNum("+974 5555 1234", Phone.TYPE_MOBILE))
        assertEquals(existing, InsertOrEditHelper.appendPhoneIfMissing(existing, "55551234", Phone.TYPE_MOBILE, "974"))
        assertEquals(existing, InsertOrEditHelper.appendPhoneIfMissing(existing, "00974 5555-1234", Phone.TYPE_WORK, "974"))
        assertEquals(existing, InsertOrEditHelper.appendPhoneIfMissing(existing, "٥٥٥٥١٢٣٤", Phone.TYPE_MOBILE, "974"))
        assertEquals(existing, InsertOrEditHelper.appendPhoneIfMissing(existing, "   ", Phone.TYPE_MOBILE, "974"))
    }

    @Test
    fun keepsDistinctCountryCodesWithSameTrailingDigits() {
        val existing = listOf(PhoneNum("+974 5555 1234", Phone.TYPE_MOBILE))
        val merged = InsertOrEditHelper.appendPhoneIfMissing(existing, "+20 10 5555 1234", Phone.TYPE_MOBILE, "974")
        assertEquals(2, merged.size)
        assertEquals("+974 5555 1234", merged[0].number)
        assertEquals("+20 10 5555 1234", merged[1].number)
    }

    @Test
    fun appendsEmailAndMergesNoteNonDestructively() {
        val emails = InsertOrEditHelper.appendEmailIfMissing(listOf("work@example.com"), "WORK@EXAMPLE.COM")
        assertEquals(listOf("work@example.com"), emails)
        val emailsAdded = InsertOrEditHelper.appendEmailIfMissing(listOf("work@example.com"), " personal@example.com ")
        assertEquals(listOf("work@example.com", "personal@example.com"), emailsAdded)

        assertEquals("VIP client", InsertOrEditHelper.mergeNote(null, "VIP client"))
        assertEquals("VIP client\nReferred by Omar", InsertOrEditHelper.mergeNote("VIP client", "Referred by Omar"))
        assertEquals("VIP client\nReferred by Omar", InsertOrEditHelper.mergeNote("VIP client\nReferred by Omar", "referred by omar"))
        assertEquals("Existing", InsertOrEditHelper.mergeNote("Existing", "  "))
    }

    @Test
    fun filtersContactsByArabicNameAndPhoneDigits() {
        val p1 = Person(
            id = 1L, lookup = "a", name = "أحمد علي", photo = null, starred = false,
            numbers = listOf("+974 5555 1234"), key = Norm.text("أحمد علي"), section = "ا",
            digits = "97455551234 55551234", email = "ahmed@example.com", searchBlob = Norm.text("ahmed@example.com")
        )
        val p2 = Person(
            id = 2L, lookup = "b", name = "Sara Hassan", photo = null, starred = false,
            numbers = listOf("+20 10 9999 8888"), key = Norm.text("Sara Hassan"), section = "S",
            digits = "201099998888 99998888", company = "Sahl Studio", searchBlob = Norm.text("Sahl Studio")
        )
        val all = listOf(p1, p2)
        assertEquals(2, InsertOrEditHelper.filterContacts(all, "").size)
        assertEquals(listOf(p1), InsertOrEditHelper.filterContacts(all, "احمد"))
        assertEquals(listOf(p1), InsertOrEditHelper.filterContacts(all, "55551234"))
        assertEquals(listOf(p2), InsertOrEditHelper.filterContacts(all, "sahl"))
        assertEquals(emptyList<Person>(), InsertOrEditHelper.filterContacts(all, "nonexistent"))
    }
}
