package com.sahl.contacts

import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactsToolsHubTest {

    private class FakeSharedPreferences(initial: Map<String, Any> = emptyMap()) : SharedPreferences {
        private val data = LinkedHashMap<String, Any>(initial)

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private var clearAll = false
            private val removals = HashSet<String>()
            private val puts = LinkedHashMap<String, Any>()

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) {
                    if (value == null) removals.add(key) else { removals.remove(key); puts[key] = value }
                }
            }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                if (key != null) {
                    if (values == null) removals.add(key) else { removals.remove(key); puts[key] = LinkedHashSet(values) }
                }
            }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) { removals.remove(key); puts[key] = value }
            }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) { removals.remove(key); puts[key] = value }
            }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) { removals.remove(key); puts[key] = value }
            }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) { removals.remove(key); puts[key] = value }
            }
            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) { puts.remove(key); removals.add(key) }
            }
            override fun clear(): SharedPreferences.Editor = apply {
                clearAll = true
                puts.clear()
                removals.clear()
            }
            override fun commit(): Boolean {
                if (clearAll) data.clear()
                for (k in removals) data.remove(k)
                data.putAll(puts)
                return true
            }
            override fun apply() {
                commit()
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    @Test
    fun roundTripPreservesAllPreferenceTypesAndRealAppKeys() {
        val source = FakeSharedPreferences(
            mapOf(
                "lang" to "ar",
                "theme" to "dark",
                "cc" to "974",
                "widget_action" to "whatsapp",
                "bday" to false,
                "auto_backup_on" to true,
                "my_card" to """{"name":"Ali","personal":"+97455551234"}""",
                "kit_days" to """{"101":14,"202":30}""",
                "kit_sent" to """{"101":1733400000000}""",
                "hidden" to setOf("lookup-alpha", "lookup-beta"),
                "custom_int" to 42,
                "custom_neg_int" to -7,
                "custom_long" to 9_876_543_210_123L,
                "custom_float" to 3.25f
            )
        )

        val json = ContactsBackup.exportPrefs(source, exportedAtMs = 1_733_425_512_000L)
        val root = JSONObject(json)
        assertEquals(ContactsBackup.APP_ID, root.getString("appId"))
        assertEquals(ContactsBackup.SCHEMA_VERSION, root.getInt("schemaVersion"))
        assertEquals(1_733_425_512_000L, root.getLong("exportedAt"))

        val target = FakeSharedPreferences(mapOf("stale_key" to "should_be_removed"))
        val result = ContactsBackup.importPrefs(target, json)
        assertTrue(result is ContactsBackup.ImportResult.Success)
        assertEquals(14, (result as ContactsBackup.ImportResult.Success).restoredCount)

        assertFalse(target.contains("stale_key"))
        assertEquals("ar", target.all["lang"])
        assertEquals("dark", target.all["theme"])
        assertEquals("974", target.all["cc"])
        assertEquals("whatsapp", target.all["widget_action"])
        assertEquals(false, target.all["bday"])
        assertEquals(true, target.all["auto_backup_on"])
        assertEquals("""{"name":"Ali","personal":"+97455551234"}""", target.all["my_card"])
        assertEquals("""{"101":14,"202":30}""", target.all["kit_days"])
        assertEquals("""{"101":1733400000000}""", target.all["kit_sent"])
        assertEquals(setOf("lookup-alpha", "lookup-beta"), target.all["hidden"])

        // Verify exact JVM types preserved
        assertTrue(target.all["bday"] is Boolean)
        assertTrue(target.all["custom_int"] is Int)
        assertEquals(42, target.getInt("custom_int", 0))
        assertTrue(target.all["custom_neg_int"] is Int)
        assertEquals(-7, target.getInt("custom_neg_int", 0))
        assertTrue(target.all["custom_long"] is Long)
        assertEquals(9_876_543_210_123L, target.getLong("custom_long", 0L))
        assertTrue(target.all["custom_float"] is Float)
        assertEquals(3.25f, target.getFloat("custom_float", 0f), 0.0001f)
        assertTrue(target.all["hidden"] is Set<*>)
    }

    @Test
    fun excludesDeviceBoundSafAndTransientKeysOnExportAndPreservesThemOnImport() {
        val source = FakeSharedPreferences(
            mapOf(
                "lang" to "en",
                "auto_backup_uri" to "content://com.android.externalstorage.documents/tree/primary%3ABackups",
                "auto_backup_last" to 1_733_000_000_000L,
                "lastUpdateCheck" to 1_733_400_000_000L,
                "crash" to "v1.29\nNullPointerException"
            )
        )

        val json = ContactsBackup.exportPrefs(source)
        val prefsObj = JSONObject(json).getJSONObject("prefs")
        assertTrue(prefsObj.has("lang"))
        for (excluded in ContactsBackup.EXCLUDED_KEYS) {
            assertFalse("Excluded key $excluded should not be exported", prefsObj.has(excluded))
        }

        // Inject excluded keys into a hand-edited payload and verify import ignores them and preserves device-local ones
        prefsObj.put("auto_backup_uri", JSONObject().put("type", "string").put("value", "content://broken/tree"))
        prefsObj.put("lastUpdateCheck", JSONObject().put("type", "long").put("value", 123L))
        val tampered = JSONObject(json).put("prefs", prefsObj).toString()

        val target = FakeSharedPreferences(
            mapOf(
                "lang" to "ar",
                "auto_backup_uri" to "content://local-device/tree/valid",
                "lastUpdateCheck" to 999_999L
            )
        )
        val res = ContactsBackup.importPrefs(target, tampered)
        assertTrue(res is ContactsBackup.ImportResult.Success)
        assertEquals(1, (res as ContactsBackup.ImportResult.Success).restoredCount)
        assertEquals("en", target.getString("lang", null))
        assertEquals("content://local-device/tree/valid", target.getString("auto_backup_uri", null))
        assertEquals(999_999L, target.getLong("lastUpdateCheck", 0L))
    }

    @Test
    fun rejectsCorruptedWrongAppIdUnsupportedVersionAndEmptyPayloadsWithoutMutation() {
        val initial = mapOf(
            "lang" to "ar",
            "bday" to true,
            "hidden" to setOf("k1")
        )
        val badPayloads = listOf(
            "",
            "   ",
            "{not valid json",
            "{}",
            // Wrong appId
            """{"appId":"com.sahl.phone","schemaVersion":1,"prefs":{"lang":{"type":"string","value":"en"}}}""",
            // Missing appId
            """{"schemaVersion":1,"prefs":{"lang":{"type":"string","value":"en"}}}""",
            // Unsupported schemaVersion
            """{"appId":"com.sahl.contacts","schemaVersion":2,"prefs":{"lang":{"type":"string","value":"en"}}}""",
            """{"appId":"com.sahl.contacts","schemaVersion":0,"prefs":{"lang":{"type":"string","value":"en"}}}""",
            """{"appId":"com.sahl.contacts","schemaVersion":"1","prefs":{"lang":{"type":"string","value":"en"}}}""",
            // Empty prefs payload
            """{"appId":"com.sahl.contacts","schemaVersion":1,"prefs":{}}""",
            // Only excluded keys
            """{"appId":"com.sahl.contacts","schemaVersion":1,"prefs":{"auto_backup_uri":{"type":"string","value":"x"}}}""",
            // Type mismatch inside prefs
            """{"appId":"com.sahl.contacts","schemaVersion":1,"prefs":{"bday":{"type":"boolean","value":"true"}}}""",
            // Unknown type inside prefs
            """{"appId":"com.sahl.contacts","schemaVersion":1,"prefs":{"x":{"type":"bytes","value":"abc"}}}"""
        )

        for (payload in badPayloads) {
            val prefs = FakeSharedPreferences(initial)
            val result = ContactsBackup.importPrefs(prefs, payload)
            assertTrue("Expected failure for payload: $payload", result is ContactsBackup.ImportResult.Failure)
            assertEquals("Prefs must not be mutated for payload: $payload", initial, prefs.all)
        }
    }
}
