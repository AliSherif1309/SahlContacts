package com.sahl.contacts

import android.Manifest
import android.app.Dialog
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure JSON backup/restore helpers for Sahl Contacts' SharedPreferences("sahl").
 * Captures MyCardStore, KeepInTouch cadences/timestamps, Vault hidden keys, and app settings
 * while excluding device-bound SAF grants and transient timestamps.
 */
object ContactsBackup {
    const val APP_ID = "com.sahl.contacts"
    const val SCHEMA_VERSION = 1
    const val DEFAULT_FILE_NAME = "sahl-contacts-backup.json"

    /** Device-bound or transient keys that must never be exported or overwritten across devices. */
    val EXCLUDED_KEYS: Set<String> = setOf(
        "auto_backup_uri",
        "auto_backup_last",
        "lastUpdateCheck",
        "crash"
    )

    sealed class ParseResult {
        data class Valid(val entries: Map<String, Any>, val exportedAt: Long) : ParseResult()
        data class Invalid(val reason: String) : ParseResult()
    }

    sealed class ImportResult {
        data class Success(val restoredCount: Int) : ImportResult()
        data class Failure(val reason: String) : ImportResult()
    }

    fun exportPrefs(
        prefs: SharedPreferences,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String = exportMap(prefs.all, exportedAtMs)

    fun exportMap(
        allPrefs: Map<String, *>,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val prefsObj = JSONObject()
        for (key in allPrefs.keys.sorted()) {
            if (key in EXCLUDED_KEYS) continue
            val value = allPrefs[key] ?: continue
            val entry = encodeValue(value) ?: continue
            prefsObj.put(key, entry)
        }
        return JSONObject()
            .put("appId", APP_ID)
            .put("schemaVersion", SCHEMA_VERSION)
            .put("exportedAt", exportedAtMs)
            .put("prefs", prefsObj)
            .toString(2)
    }

    fun parseBackup(rawJson: String): ParseResult {
        if (rawJson.isBlank()) return ParseResult.Invalid("Empty backup payload")
        val root = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            return ParseResult.Invalid("Malformed JSON")
        }

        val appId = if (root.has("appId") && !root.isNull("appId")) root.opt("appId") as? String else null
        if (appId != APP_ID) {
            return ParseResult.Invalid("Unexpected appId: ${appId ?: "missing"}")
        }

        val rawVersion = if (root.has("schemaVersion") && !root.isNull("schemaVersion")) root.opt("schemaVersion") else null
        val versionNum = rawVersion as? Number
        if (versionNum == null || versionNum.toDouble() != SCHEMA_VERSION.toDouble()) {
            return ParseResult.Invalid("Unsupported schemaVersion: ${rawVersion ?: "missing"}")
        }

        val prefsObj = root.optJSONObject("prefs")
            ?: return ParseResult.Invalid("Missing prefs object")
        if (prefsObj.length() == 0) {
            return ParseResult.Invalid("Empty backup payload")
        }

        val parsed = LinkedHashMap<String, Any>()
        val keys = prefsObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key in EXCLUDED_KEYS) continue
            val entry = prefsObj.optJSONObject(key)
                ?: return ParseResult.Invalid("Invalid entry for key: $key")
            val decoded = decodeValue(entry)
                ?: return ParseResult.Invalid("Invalid typed value for key: $key")
            parsed[key] = decoded
        }

        if (parsed.isEmpty()) {
            return ParseResult.Invalid("Backup contains no restorable preferences")
        }

        val exportedAt = (root.opt("exportedAt") as? Number)?.toLong() ?: 0L
        return ParseResult.Valid(parsed, exportedAt)
    }

    fun importPrefs(prefs: SharedPreferences, rawJson: String): ImportResult {
        val parsed = parseBackup(rawJson)
        if (parsed is ParseResult.Invalid) {
            return ImportResult.Failure(parsed.reason)
        }
        val entries = (parsed as ParseResult.Valid).entries
        val ed = prefs.edit()
        for (existingKey in prefs.all.keys) {
            if (existingKey !in EXCLUDED_KEYS) {
                ed.remove(existingKey)
            }
        }
        for ((key, value) in entries) {
            when (value) {
                is Boolean -> ed.putBoolean(key, value)
                is Int -> ed.putInt(key, value)
                is Long -> ed.putLong(key, value)
                is Float -> ed.putFloat(key, value)
                is String -> ed.putString(key, value)
                is Set<*> -> {
                    val strSet = LinkedHashSet<String>()
                    for (item in value) {
                        if (item is String) strSet.add(item)
                    }
                    ed.putStringSet(key, strSet)
                }
            }
        }
        ed.commit()
        return ImportResult.Success(entries.size)
    }

    private fun encodeValue(value: Any): JSONObject? = when (value) {
        is Boolean -> JSONObject().put("type", "boolean").put("value", value)
        is Int -> JSONObject().put("type", "int").put("value", value)
        is Long -> JSONObject().put("type", "long").put("value", value)
        is Float -> if (value.isFinite()) JSONObject().put("type", "float").put("value", value.toDouble()) else null
        is String -> JSONObject().put("type", "string").put("value", value)
        is Set<*> -> {
            val arr = JSONArray()
            val sorted = value.filterIsInstance<String>().sorted()
            for (s in sorted) arr.put(s)
            JSONObject().put("type", "string_set").put("value", arr)
        }
        else -> null
    }

    private fun decodeValue(entry: JSONObject): Any? {
        val type = entry.opt("type") as? String ?: return null
        if (!entry.has("value") || entry.isNull("value")) return null
        val raw = entry.opt("value") ?: return null
        return when (type) {
            "boolean" -> raw as? Boolean
            "int" -> {
                val n = raw as? Number ?: return null
                val d = n.toDouble()
                val l = n.toLong()
                if (!d.isFinite() || d != l.toDouble() || l < Int.MIN_VALUE || l > Int.MAX_VALUE) null
                else l.toInt()
            }
            "long" -> {
                val n = raw as? Number ?: return null
                val d = n.toDouble()
                if (!d.isFinite() || (raw is Double && d != n.toLong().toDouble())) null
                else n.toLong()
            }
            "float" -> {
                val n = raw as? Number ?: return null
                val f = n.toFloat()
                if (f.isFinite()) f else null
            }
            "string" -> raw as? String
            "string_set" -> {
                val arr = raw as? JSONArray ?: return null
                val out = LinkedHashSet<String>(arr.length())
                for (i in 0 until arr.length()) {
                    val elem = arr.opt(i) as? String ?: return null
                    out.add(elem)
                }
                out
            }
            else -> null
        }
    }
}

/**
 * Setup & Permissions Health Check for Sahl Contacts.
 * Evaluates runtime permissions, battery optimization, SAF backup folder grants, and Vault lock readiness.
 */
object ContactsHealth {
    const val REQ_CONTACTS_PERM = 40
    const val REQ_NOTIF_PERM = 41

    private const val COLOR_AMBER = 0xFFD9822B.toInt()
    private const val COLOR_AMBER_BG = 0x22D9822B
    private const val COLOR_OK_BG = 0x221E9E63

    enum class Status { READY, NEEDS_SETUP }

    data class Item(
        val id: String,
        val title: String,
        val detail: String,
        val status: Status,
        val optional: Boolean = false,
        val actionLabel: String? = null,
        val onFix: (() -> Unit)? = null
    )

    class SheetHandle(
        private val dialog: Dialog,
        private val onRefresh: () -> Unit
    ) {
        val isShowing: Boolean get() = dialog.isShowing
        fun refresh() {
            if (dialog.isShowing) onRefresh()
        }
        fun dismiss() {
            if (dialog.isShowing) dialog.dismiss()
        }
    }

    fun inspect(
        activity: SahlActivity,
        ar: Boolean,
        onPickBackupFolder: () -> Unit,
        contactsRequested: () -> Boolean,
        markContactsRequested: () -> Unit,
        notifRequested: () -> Boolean,
        markNotifRequested: () -> Unit
    ): List<Item> {
        val items = ArrayList<Item>(5)

        // 1. Contacts Access (READ_CONTACTS & WRITE_CONTACTS)
        val hasRead = activity.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val hasWrite = activity.checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val contactsReady = hasRead && hasWrite
        items.add(
            Item(
                id = "contacts",
                title = if (ar) "الوصول لجهات الاتصال" else "Contacts Access",
                detail = if (contactsReady) {
                    if (ar) "أذونات قراءة وتعديل جهات الاتصال مفعّلة" else "Read & write contacts permissions granted"
                } else {
                    if (ar) "مطلوب لعرض وتعديل ونسخ جهات الاتصال" else "Required to view, edit, and back up your contacts"
                },
                status = if (contactsReady) Status.READY else Status.NEEDS_SETUP,
                actionLabel = if (ar) "إصلاح" else "Fix",
                onFix = if (contactsReady) null else {
                    {
                        if (!contactsRequested()) {
                            markContactsRequested()
                            activity.requestPermissions(
                                arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS),
                                REQ_CONTACTS_PERM
                            )
                        } else {
                            openAppDetails(activity)
                        }
                    }
                }
            )
        )

        // 2. Notifications (areNotificationsEnabled + POST_NOTIFICATIONS on API 33+)
        val nm = activity.getSystemService(NotificationManager::class.java)
        val notifEnabled = try { nm?.areNotificationsEnabled() == true } catch (_: Exception) { true }
        val postGranted = if (Build.VERSION.SDK_INT >= 33) {
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val notifReady = notifEnabled && postGranted
        items.add(
            Item(
                id = "notifications",
                title = if (ar) "الإشعارات" else "Notifications",
                detail = if (notifReady) {
                    if (ar) "تنبيهات أعياد الميلاد وصلة الرحم مفعّلة" else "Birthday & Keep-in-Touch reminders are enabled"
                } else {
                    if (ar) "فعّل الإشعارات لتنبيهات أعياد الميلاد وصلة الرحم" else "Enable notifications for birthday & Keep-in-Touch alerts"
                },
                status = if (notifReady) Status.READY else Status.NEEDS_SETUP,
                actionLabel = if (ar) "إصلاح" else "Fix",
                onFix = if (notifReady) null else {
                    {
                        if (Build.VERSION.SDK_INT >= 33 && !postGranted && !notifRequested()) {
                            markNotifRequested()
                            activity.requestPermissions(
                                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                                REQ_NOTIF_PERM
                            )
                        } else {
                            openNotificationSettings(activity)
                        }
                    }
                }
            )
        )

        // 3. Battery Optimization Exemption (critical for daily 9 AM alarms & weekly auto-backup)
        val pm = activity.getSystemService(PowerManager::class.java)
        val batteryReady = try {
            pm?.isIgnoringBatteryOptimizations(activity.packageName) == true
        } catch (_: Exception) {
            false
        }
        items.add(
            Item(
                id = "battery",
                title = if (ar) "استثناء تحسين البطارية" else "Battery Optimization",
                detail = if (batteryReady) {
                    if (ar) "العمل بالخلفية غير مقيّد لتنبيهات ٩ صباحاً والنسخ التلقائي"
                    else "Unrestricted so 9 AM reminders & weekly auto-backup run reliably"
                } else {
                    if (ar) "استثنِ التطبيق لتعمل تنبيهات ٩ صباحاً والنسخ الأسبوعي بانتظام"
                    else "Allow unrestricted battery so daily 9 AM alarms & weekly auto-backup run reliably"
                },
                status = if (batteryReady) Status.READY else Status.NEEDS_SETUP,
                actionLabel = if (ar) "إصلاح" else "Fix",
                onFix = if (batteryReady) null else {
                    { openBatterySettings(activity) }
                }
            )
        )

        // 4. Weekly Auto-Backup Folder Grant
        val treeUri = AutoBackup.treeUri(activity)
        val autoBackupOn = AutoBackup.enabled(activity)
        val folderGranted = if (treeUri != null) {
            try {
                activity.contentResolver.persistedUriPermissions.any {
                    it.uri == treeUri && it.isWritePermission
                }
            } catch (_: Exception) {
                false
            }
        } else false
        val folderRevoked = treeUri != null && !folderGranted
        items.add(
            Item(
                id = "backup_folder",
                title = if (ar) "مجلد النسخ الاحتياطي الأسبوعي" else "Weekly Auto-Backup Folder",
                detail = when {
                    folderGranted -> if (ar) "صلاحية مجلد النسخ الاحتياطي نشطة" else "Persisted backup folder permission is active"
                    folderRevoked -> if (ar) "تم إلغاء صلاحية المجلد — اختر المجلد مجدداً" else "Saved folder grant was revoked — pick a folder again"
                    else -> if (ar) "اختياري: اختر مجلداً للنسخ الأسبوعي التلقائي (VCF)" else "Optional: choose a folder for weekly automatic VCF backups"
                },
                status = if (folderGranted) Status.READY else Status.NEEDS_SETUP,
                optional = !folderRevoked && !autoBackupOn,
                actionLabel = if (ar) "اختيار" else "Pick",
                onFix = if (folderGranted) null else onPickBackupFolder
            )
        )

        // 5. Device Lock / Biometric (Vault readiness)
        val km = activity.getSystemService(KeyguardManager::class.java)
        val deviceSecure = try { km?.isDeviceSecure == true } catch (_: Exception) { false }
        items.add(
            Item(
                id = "vault_lock",
                title = if (ar) "قفل الجهاز / البصمة (الخزنة)" else "Device Lock / Biometric (Vault)",
                detail = if (deviceSecure) {
                    if (ar) "قفل الشاشة جاهز لحماية جهات الاتصال المخفية" else "Screen lock / biometric is configured for Vault protection"
                } else {
                    if (ar) "عيّن قفل شاشة أو بصمة لحماية جهات الاتصال المخفية في الخزنة" else "Set a screen lock or biometric in security settings to protect Vault contacts"
                },
                status = if (deviceSecure) Status.READY else Status.NEEDS_SETUP,
                optional = true,
                actionLabel = if (ar) "الإعدادات" else "Fix",
                onFix = if (deviceSecure) null else {
                    { openSecuritySettings(activity) }
                }
            )
        )

        return items
    }

    fun summary(items: List<Item>, ar: Boolean): Pair<String, Boolean> {
        val requiredPending = items.count { it.status == Status.NEEDS_SETUP && !it.optional }
        return if (requiredPending == 0) {
            (if (ar) "جاهز" else "Ready") to true
        } else {
            (if (ar) "يحتاج إعداد ($requiredPending)" else "Needs setup ($requiredPending)") to false
        }
    }

    fun showSheet(
        activity: SahlActivity,
        ar: Boolean,
        itemsProvider: () -> List<Item>,
        onDismiss: () -> Unit
    ): SheetHandle {
        val d = Dialog(activity)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(activity.col(R.color.card))
                val r = 26f * activity.dp
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(activity.px(1), activity.col(R.color.gold))
            }
            setPadding(activity.px(16), activity.px(12), activity.px(16), activity.px(20))
        }

        box.addView(
            View(activity).apply { background = activity.round(activity.col(R.color.line), 3f) },
            LinearLayout.LayoutParams(activity.px(36), activity.px(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = activity.px(10)
            }
        )
        box.addView(
            activity.text(
                if (ar) "الإعداد والأذونات" else "Setup & Permissions",
                18.5f,
                activity.col(R.color.emerald),
                true
            ).apply { setPadding(activity.px(4), 0, activity.px(4), activity.px(4)) }
        )
        box.addView(
            activity.text(
                if (ar) "يتحدّث تلقائياً عند العودة من إعدادات النظام"
                else "Refreshes automatically when returning from system settings",
                12.5f,
                activity.col(R.color.sub)
            ).apply { setPadding(activity.px(4), 0, activity.px(4), activity.px(12)) }
        )

        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        box.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        box.addView(
            activity.pillButton(if (ar) "إغلاق" else "Close", PillStyle.OUTLINED) { d.dismiss() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.px(12) }
        )

        fun renderItems() {
            list.removeAllViews()
            val items = itemsProvider()
            for (item in items) {
                val isReady = item.status == Status.READY
                val badgeColor = if (isReady) activity.col(R.color.ok) else COLOR_AMBER
                val badgeBg = if (isReady) COLOR_OK_BG else COLOR_AMBER_BG
                val badgeText = when {
                    isReady -> if (ar) "جاهز" else "Ready"
                    item.optional -> if (ar) "اختياري" else "Optional"
                    else -> if (ar) "يحتاج إعداد" else "Needs setup"
                }

                val rowCard = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = activity.round(activity.col(R.color.tonal), 18f, activity.col(R.color.line))
                    setPadding(activity.px(14), activity.px(12), activity.px(14), activity.px(12))
                }

                val top = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                top.addView(
                    activity.text(item.title, 14.5f, activity.col(R.color.text), true),
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.px(8) }
                )
                top.addView(
                    activity.text(badgeText, 12f, badgeColor, true).apply {
                        background = activity.round(badgeBg, 12f, badgeColor)
                        setPadding(activity.px(10), activity.px(4), activity.px(10), activity.px(4))
                    }
                )
                rowCard.addView(top, LinearLayout.LayoutParams(-1, -2))

                val bottom = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, activity.px(6), 0, 0)
                }
                bottom.addView(
                    activity.text(item.detail, 12.5f, activity.col(R.color.sub)).apply {
                        setLineSpacing(0f, 1.15f)
                    },
                    LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (item.onFix != null) marginEnd = activity.px(10)
                    }
                )
                if (item.onFix != null) {
                    val fixBtn = activity.pillButton(
                        item.actionLabel ?: if (ar) "إصلاح" else "Fix",
                        PillStyle.PRIMARY
                    ) { item.onFix.invoke() }.apply {
                        minHeight = activity.px(36)
                        textSize = 13f
                        setPadding(activity.px(14), activity.px(6), activity.px(14), activity.px(6))
                    }
                    bottom.addView(fixBtn, LinearLayout.LayoutParams(-2, -2))
                }
                rowCard.addView(bottom, LinearLayout.LayoutParams(-1, -2))

                list.addView(
                    rowCard,
                    LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = activity.px(8) }
                )
            }
        }

        renderItems()

        d.setContentView(box)
        d.setOnDismissListener { onDismiss() }
        d.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(0))
            w.setGravity(Gravity.BOTTOM)
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.attributes = w.attributes.apply { windowAnimations = android.R.style.Animation_InputMethod }
            if (Build.VERSION.SDK_INT in 30..34) {
                @Suppress("DEPRECATION")
                w.setDecorFitsSystemWindows(false)
            }
        }

        val bl = box.paddingLeft
        val bt = box.paddingTop
        val br = box.paddingRight
        val bb = box.paddingBottom
        box.setOnApplyWindowInsetsListener { v, insets ->
            val (il, ir, ib) = if (Build.VERSION.SDK_INT >= 30) {
                val ins = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime()
                )
                intArrayOf(ins.left, ins.right, ins.bottom)
            } else {
                @Suppress("DEPRECATION")
                intArrayOf(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            v.setPadding(bl + il, bt, br + ir, bb + ib)
            insets
        }
        d.show()
        box.requestApplyInsets()

        return SheetHandle(d) { renderItems() }
    }

    private fun openAppDetails(c: Context) {
        try {
            c.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.fromParts("package", c.packageName, null))
            )
        } catch (_: Exception) { }
    }

    private fun openNotificationSettings(c: Context) {
        try {
            c.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
            )
        } catch (_: Exception) {
            openAppDetails(c)
        }
    }

    private fun openBatterySettings(c: Context) {
        try {
            c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
            openAppDetails(c)
        }
    }

    private fun openSecuritySettings(c: Context) {
        try {
            c.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        } catch (_: Exception) {
            try { c.startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Exception) { }
        }
    }
}
