package com.sahl.contacts

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class SahlUnionAppsTest {
    @Test fun excludesSelfAndOrdersByPriorityThenLabel() {
        val entries = listOf(
            SahlUnionApps.Entry("self", "Contacts", 20),
            SahlUnionApps.Entry("z", "Voice", 50),
            SahlUnionApps.Entry("a", "Adhan", 50),
            SahlUnionApps.Entry("p", "Phone", 10),
            SahlUnionApps.Entry("p", "Phone", 90)
        )
        assertEquals(listOf("p", "a", "z"),
            SahlUnionApps.ordered(entries, "self", Locale.ENGLISH).map { it.pkg })
    }

    @Test fun handlesEmptyDiscovery() {
        assertEquals(emptyList<SahlUnionApps.Entry>(),
            SahlUnionApps.ordered(emptyList(), "self", Locale.ENGLISH))
    }
}
