package com.sahl.contacts

import org.junit.Assert.*
import org.junit.Test

class UpdaterTest {
    @Test
    fun comparesVersions() {
        assertTrue(Updater.compareVersions("v1.14", "v1.15")!! < 0)
        assertTrue(Updater.compareVersions("v1.14", "v1.14.1")!! < 0)
        assertEquals(0, Updater.compareVersions("v1.14", "1.14.0"))
        assertNull(Updater.compareVersions("v1.14-beta", "1.14"))
        assertNull(Updater.compareVersions("", "1.14"))
        assertNull(Updater.compareVersions("1.999999999999999999", "1.14"))
    }

    @Test
    fun parsesReleaseAndSelectsExpectedAsset() {
        val json = """{"tag_name":"v1.15","body":"# Changes\nBetter contacts","assets":[
            {"name":"other.apk","browser_download_url":"https://github.com/AliSherif1309/SahlContacts/releases/download/v1.15/other.apk"},
            {"name":"SahlContacts-v1.15.apk","state":"uploaded","browser_download_url":"https://github.com/AliSherif1309/SahlContacts/releases/download/v1.15/SahlContacts-v1.15.apk"}]}"""
        val r = Updater.parseRelease(json)
        assertEquals("v1.15", r.tag)
        assertTrue(r.apk.endsWith("/SahlContacts-v1.15.apk"))
        assertEquals("https://github.com/AliSherif1309/SahlContacts/releases/tag/v1.15", r.page)
        assertEquals("Better contacts", r.notes)
        assertThrows(Exception::class.java) { Updater.parseRelease(json.replace("https://github.com", "http://github.com")) }
        assertThrows(Exception::class.java) { Updater.parseRelease(json.replace("v1.15/SahlContacts-v1.15.apk", "v1.14/SahlContacts-v1.15.apk")) }
        assertThrows(Exception::class.java) { Updater.parseRelease(json.replace("\"tag_name\":\"v1.15\"", "\"tag_name\":\"v1.15\",\"draft\":true")) }
        assertThrows(Exception::class.java) { Updater.parseRelease(json.replace("\"tag_name\":\"v1.15\"", "\"tag_name\":\"v1.15\",\"prerelease\":true")) }
        assertThrows(Exception::class.java) { Updater.parseRelease(json.replace("\"state\":\"uploaded\"", "\"state\":\"starter\"")) }
    }

    @Test
    fun rejectsUnsafeUrlsAndValidatesRedirects() {
        val good = "https://github.com/AliSherif1309/SahlContacts/releases/download/v1.15/SahlContacts-v1.15.apk"
        assertTrue(Updater.validAsset(good))
        for (bad in listOf(
            good.replace("https:", "http:"),
            good.replace("github.com", "github.com.evil.test"),
            good.replace("github.com", "user@github.com"),
            good + "?x=1",
            good + "#frag",
            good.replace("v1.15/", "%2e%2e/")
        )) {
            assertFalse(bad, Updater.validAsset(bad))
        }
        assertTrue(Updater.allowedRedirect("https://release-assets.githubusercontent.com/github-production-release-asset/123?sig=abc"))
        assertTrue(Updater.allowedRedirect("https://github.com/AliSherif1309/SahlContacts/releases/download/v1.15/SahlContacts-v1.15.apk"))
        assertFalse(Updater.allowedRedirect("http://release-assets.githubusercontent.com/file.apk"))
        assertFalse(Updater.allowedRedirect("https://evil.example/file.apk"))
    }

    @Test
    fun throttlesAutomaticChecks() {
        val interval = Updater.INTERVAL
        assertTrue(Updater.due(interval, 0))
        assertFalse(Updater.due(interval, 1))
        assertTrue(Updater.due(interval + 1, 1))
        assertTrue(Updater.due(10, 20))
    }
}
