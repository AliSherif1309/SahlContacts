package com.sahl.contacts

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : SahlActivity() {
    private lateinit var body: LinearLayout
    private lateinit var trashBtn: TextView
    private lateinit var backupFolderBtn: TextView
    private lateinit var healthBadge: TextView
    private var healthSheet: ContactsHealth.SheetHandle? = null
    private var isAr = false
    private var requestedContactsPerm = false
    private var requestedNotifPerm = false
    private lateinit var updates: AppUpdates

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        root.addView(header(getString(R.string.settings), true))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(6), px(16), px(32)) }
        root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        val p = Sahl.prefs(this)
        val ar = resources.configuration.locales[0].language == "ar"
        isAr = ar

        // ── 1. General & Appearance ──
        sectionHeader(if (ar) "عام والمظهر" else "General & Appearance", first = true)
        val generalCard = settingsCard()
        addChoiceRow(
            generalCard,
            R.string.language,
            listOf("system" to getString(R.string.system), "ar" to "العربية", "en" to "English"),
            "lang"
        )
        addDivider(generalCard)
        addChoiceRow(
            generalCard,
            R.string.theme,
            listOf("system" to getString(R.string.system), "light" to getString(R.string.light), "dark" to getString(R.string.dark)),
            "theme"
        )
        addDivider(generalCard)
        addChoiceRow(
            generalCard,
            R.string.widget_tap_action,
            listOf(
                "call" to getString(R.string.widget_call),
                "whatsapp" to getString(R.string.widget_whatsapp),
                "card" to getString(R.string.widget_card)
            ),
            "widget_action",
            defaultVal = "call",
            restart = false
        ) { FavWidget.refresh(this) }
        addDivider(generalCard)
        val (healthRow, healthVal) = pickerRow(
            if (ar) "الإعداد والأذونات" else "Setup & Permissions",
            if (ar) "جارٍ الفحص…" else "Checking…"
        ) { openHealthSheet() }
        healthBadge = healthVal
        generalCard.addView(healthRow)

        val ccCard = settingsCard(R.string.country_code)
        ccCard.addView(text(getString(R.string.country_code_hint), 12.5f, col(R.color.sub)).apply {
            setPadding(0, px(2), 0, px(8))
        })
        ccCard.addView(EditText(this).apply {
            setText(Sahl.countryCode(this@SettingsActivity))
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 16f
            typeface = font
            setTextColor(col(R.color.text))
            setHintTextColor(col(R.color.sub))
            background = round(col(R.color.tonal), 14f, col(R.color.line))
            setPadding(px(14), px(10), px(14), px(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val v = Norm.digits(s?.toString() ?: "")
                    if (v.isNotEmpty()) p.edit().putString("cc", v).apply()
                }
            })
        }, LinearLayout.LayoutParams(-1, -2))

        // ── 2. Contacts & Cleanup ──
        sectionHeader(if (ar) "جهات الاتصال والتنظيف" else "Contacts & Cleanup")
        val cleanupCard = settingsCard(R.string.tools)
        cleanupCard.addView(
            pillButton(getString(R.string.number_cleanup), PillStyle.TONAL, R.drawable.ic_tune) { numberCleanup() },
            btnParams(topDp = 6)
        )
        cleanupCard.addView(
            pillButton(getString(R.string.duplicates), PillStyle.TONAL, R.drawable.ic_people) {
                startActivity(Intent(this@SettingsActivity, DuplicatesActivity::class.java))
            },
            btnParams(topDp = 8)
        )
        trashBtn = pillButton(getString(R.string.trash), PillStyle.OUTLINED, R.drawable.ic_delete) {
            startActivity(Intent(this@SettingsActivity, TrashActivity::class.java))
        }
        cleanupCard.addView(trashBtn, btnParams(topDp = 8))

        // ── 3. Reminders & Backup ──
        sectionHeader(if (ar) "التذكيرات والنسخ الاحتياطي" else "Reminders & Backup")
        val remBackupCard = settingsCard(R.string.backup)
        remBackupCard.addView(toggleRow(
            title = getString(R.string.birthday_reminders),
            checked = Birthdays.enabled(this)
        ) { on -> p.edit().putBoolean("bday", on).apply() })
        addDivider(remBackupCard)
        remBackupCard.addView(toggleRow(
            title = getString(R.string.auto_backup),
            subtitle = getString(R.string.backup_hint),
            checked = AutoBackup.enabled(this)
        ) { on ->
            p.edit().putBoolean("auto_backup_on", on).apply()
            if (on && AutoBackup.treeUri(this@SettingsActivity) == null) pickBackupFolder()
            refreshHealthUi()
        })
        backupFolderBtn = pillButton(getString(R.string.choose_backup_folder), PillStyle.TONAL) { pickBackupFolder() }
        remBackupCard.addView(backupFolderBtn, btnParams(topDp = 8))

        remBackupCard.addView(
            text(
                if (ar) "جهات الاتصال (VCF)" else "Contacts (VCF)",
                12.5f,
                col(R.color.sub),
                true
            ).apply { setPadding(px(2), px(12), px(2), px(6)) }
        )
        val vcfRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        vcfRow.addView(
            pillButton(getString(R.string.export_vcf), PillStyle.PRIMARY, R.drawable.ic_share) {
                val name = "SahlContacts-" + java.time.LocalDate.now() + ".vcf"
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(
                        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("text/x-vcard").putExtra(Intent.EXTRA_TITLE, name),
                        30
                    )
                } catch (_: Exception) { }
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) }
        )
        vcfRow.addView(
            pillButton(getString(R.string.import_vcf), PillStyle.OUTLINED) {
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(
                        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
                        31
                    )
                } catch (_: Exception) { }
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        remBackupCard.addView(vcfRow, LinearLayout.LayoutParams(-1, -2))

        addDivider(remBackupCard)
        remBackupCard.addView(
            text(
                if (ar) "بيانات التطبيق (JSON) — بطاقتي، صلة الرحم، الخزنة والإعدادات"
                else "App Data (JSON) — My Card, Keep in Touch, Vault & Settings",
                12.5f,
                col(R.color.sub),
                true
            ).apply { setPadding(px(2), px(8), px(2), px(6)) }
        )
        val appDataRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        appDataRow.addView(
            pillButton(
                if (ar) "تصدير البيانات (JSON)" else "Export App Data (JSON)",
                PillStyle.TONAL,
                R.drawable.ic_share
            ) {
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(
                        Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json")
                            .putExtra(Intent.EXTRA_TITLE, ContactsBackup.DEFAULT_FILE_NAME),
                        33
                    )
                } catch (_: Exception) { }
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) }
        )
        appDataRow.addView(
            pillButton(
                if (ar) "استيراد البيانات (JSON)" else "Import App Data (JSON)",
                PillStyle.OUTLINED
            ) {
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(
                        Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("*/*")
                            .putExtra(
                                Intent.EXTRA_MIME_TYPES,
                                arrayOf("application/json", "text/plain", "application/octet-stream")
                            ),
                        34
                    )
                } catch (_: Exception) { }
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        remBackupCard.addView(appDataRow, LinearLayout.LayoutParams(-1, -2))

        // ── 4. Sahl Suite & Updates ──
        sectionHeader(if (ar) "تطبيقات سهل والتحديثات" else "Sahl Suite & Updates")
        val unionCard = settingsCard(R.string.union)
        unionCard.addView(text(getString(R.string.union_desc), 13.5f, col(R.color.sub)).apply {
            setPadding(0, px(2), 0, px(4))
        })
        unionCard.addView(SahlUnionApps.strip(this, typeface = font))

        updates = AppUpdates(this)
        val updateCard = settingsCard(R.string.update_section)
        updateCard.addView(text(getString(R.string.update_version, BuildConfig.VERSION_NAME), 14f, col(R.color.sub)).apply {
            setPadding(0, px(2), 0, px(4))
        })
        val updateStatus = text(getString(R.string.update_check_prompt), 13f, col(R.color.sub)).apply {
            setPadding(0, 0, 0, px(10))
        }
        updateCard.addView(updateStatus)
        updates.onStatus = { msg -> updateStatus.text = msg }
        val updateBtn = pillButton(getString(R.string.check_updates), PillStyle.PRIMARY) { updates.check(true) }
        updateCard.addView(updateBtn, btnParams(topDp = 0))
        addDivider(updateCard)
        updateCard.addView(toggleRow(
            title = getString(R.string.update_auto),
            checked = Updater.automatic(this)
        ) { on -> Updater.setAutomatic(this, on) })
    }

    override fun onResume() {
        super.onResume()
        updates.onResume()
        refreshAsyncState()
        refreshHealthUi()
    }

    override fun onPause() {
        updates.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        healthSheet?.dismiss()
        healthSheet = null
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == ContactsHealth.REQ_CONTACTS_PERM || requestCode == ContactsHealth.REQ_NOTIF_PERM) {
            refreshHealthUi()
        }
    }

    private fun inspectHealth(): List<ContactsHealth.Item> = ContactsHealth.inspect(
        activity = this,
        ar = isAr,
        onPickBackupFolder = { pickBackupFolder() },
        contactsRequested = { requestedContactsPerm },
        markContactsRequested = { requestedContactsPerm = true },
        notifRequested = { requestedNotifPerm },
        markNotifRequested = { requestedNotifPerm = true }
    )

    private fun refreshHealthUi() {
        val items = inspectHealth()
        val (label, allReady) = ContactsHealth.summary(items, isAr)
        val badgeColor = if (allReady) col(R.color.ok) else 0xFFD9822B.toInt()
        val badgeBg = if (allReady) 0x221E9E63 else 0x22D9822B
        healthBadge.text = label
        healthBadge.setTextColor(badgeColor)
        healthBadge.background = round(badgeBg, 14f, badgeColor)
        healthSheet?.refresh()
    }

    private fun openHealthSheet() {
        healthSheet?.dismiss()
        healthSheet = ContactsHealth.showSheet(
            activity = this,
            ar = isAr,
            itemsProvider = { inspectHealth() },
            onDismiss = { healthSheet = null }
        )
    }

    /** Loads Trash count and verifies persisted SAF backup folder permissions off the main thread. */
    private fun refreshAsyncState() {
        runBg({
            val trashCount = try { TrashStore.list(this).size } catch (_: Exception) { 0 }
            val treeUri = AutoBackup.treeUri(this)
            val hasBackupFolder = if (treeUri != null) {
                try {
                    contentResolver.persistedUriPermissions.any { it.uri == treeUri && it.isWritePermission }
                } catch (_: Exception) { true }
            } else false
            trashCount to hasBackupFolder
        }) { (trashCount, hasBackupFolder) ->
            trashBtn.text = getString(R.string.trash) + if (trashCount > 0) " ($trashCount)" else ""
            backupFolderBtn.text = getString(
                if (hasBackupFolder) R.string.backup_folder_set else R.string.choose_backup_folder
            )
        }
    }

    @Deprecated("Activity result")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(req, res, data)
        val uri = data?.data ?: return
        if (res != RESULT_OK) return
        if (req == 31) {
            runBg({
                try {
                    contentResolver.openInputStream(uri)?.use { input ->
                        VcfImporter.importStream(this, input)
                    } ?: -1
                } catch (_: Exception) { -1 }
            }) { imported ->
                if (imported > 0) {
                    Toast.makeText(this, getString(R.string.imported_count, imported), Toast.LENGTH_LONG).show()
                } else {
                    // Fallback to Android's own vCard importer if parsing yields 0 or fails
                    try {
                        startActivity(
                            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "text/x-vcard")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        )
                    } catch (_: Exception) { toast(R.string.save_failed) }
                }
            }
            return
        }
        if (req == 32) {
            runBg({
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                    Sahl.prefs(this).edit()
                        .putString("auto_backup_uri", uri.toString())
                        .putBoolean("auto_backup_on", true)
                        .apply()
                    true
                } catch (_: Exception) { false }
            }) { ok ->
                if (ok) {
                    toast(R.string.backup_folder_set)
                    backupFolderBtn.text = getString(R.string.backup_folder_set)
                    AutoBackup.runIfDue(this)
                    refreshHealthUi()
                }
            }
            return
        }
        if (req == 33) {
            runBg({
                try {
                    val payload = ContactsBackup.exportPrefs(Sahl.prefs(this))
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    } ?: return@runBg false
                    true
                } catch (_: Exception) { false }
            }) { ok ->
                val msg = if (ok) {
                    if (isAr) "تم تصدير بيانات التطبيق بنجاح" else "App data exported"
                } else {
                    getString(R.string.save_failed)
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
            return
        }
        if (req == 34) {
            runBg({
                val raw = try {
                    contentResolver.openInputStream(uri)?.use { input ->
                        val maxBytes = 4 * 1024 * 1024
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) return@use null
                            out.write(buf, 0, read)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }
                } catch (_: Exception) { null }
                if (raw == null) null to ContactsBackup.ParseResult.Invalid("Could not read file")
                else raw to ContactsBackup.parseBackup(raw)
            }) { (raw, parsed) ->
                if (raw == null || parsed !is ContactsBackup.ParseResult.Valid) {
                    val msg = if (isAr) "ملف النسخ الاحتياطي غير صالح" else "Invalid Sahl Contacts backup file"
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    return@runBg
                }
                val count = parsed.entries.size
                sahlAlertDialog(
                    title = if (isAr) "استيراد بيانات التطبيق" else "Import App Data",
                    message = if (isAr) {
                        "هل تريد استعادة $count من إعدادات التطبيق (بطاقتي، صلة الرحم، الخزنة والتفضيلات)؟ لن تتأثر جهات الاتصال أو مجلد النسخ الاحتياطي."
                    } else {
                        "Restore $count app settings (My Card, Keep in Touch, Vault keys, and preferences)? Your contacts and auto-backup folder will not be changed."
                    },
                    positiveText = if (isAr) "استعادة" else "Restore",
                    onPositive = {
                        runBg({
                            ContactsBackup.importPrefs(Sahl.prefs(this), raw)
                        }) { result ->
                            when (result) {
                                is ContactsBackup.ImportResult.Success -> {
                                    val msg = if (isAr) {
                                        "تمت استعادة ${result.restoredCount} من إعدادات التطبيق"
                                    } else {
                                        "Restored ${result.restoredCount} app settings"
                                    }
                                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                                    FavWidget.refresh(this)
                                    refreshAsyncState()
                                    refreshHealthUi()
                                }
                                is ContactsBackup.ImportResult.Failure -> {
                                    val msg = if (isAr) "تعذّر استيراد النسخة الاحتياطية" else "Failed to import backup"
                                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    negativeText = getString(R.string.cancel)
                )
            }
            return
        }
        if (req != 30) return
        runBg({
            var n = 0
            try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    for (p in Repo.list(this)) {
                        if (p.lookup.isEmpty()) continue
                        try {
                            contentResolver.openInputStream(
                                android.net.Uri.withAppendedPath(
                                    android.provider.ContactsContract.Contacts.CONTENT_VCARD_URI,
                                    p.lookup
                                )
                            )?.use { it.copyTo(out) }
                            n++
                        } catch (_: Exception) { }
                    }
                }
            } catch (_: Exception) { }
            n
        }) { count ->
            Toast.makeText(this, getString(R.string.exported, count), Toast.LENGTH_LONG).show()
        }
    }

    /** One tap: make all numbers the same clean form (+974…). Shows a preview first. */
    private fun numberCleanup() {
        runBg({
            try { Repo.numberFixes(this) } catch (_: Exception) { emptyList() }
        }) { fixes ->
            if (fixes.isEmpty()) { toast(R.string.numbers_clean); return@runBg }
            val preview = fixes.take(8).joinToString("\n") { "${it.name}:  ${it.from}  →  ${it.to}" } +
                if (fixes.size > 8) "\n…" else ""
            sahlAlertDialog(
                title = getString(R.string.fix_n_numbers, fixes.size),
                message = preview,
                positiveText = getString(R.string.fix_all),
                onPositive = {
                    runBg({
                        Repo.applyFixes(this, fixes)
                    }) { n ->
                        Toast.makeText(this, getString(R.string.fixed_n, n), Toast.LENGTH_LONG).show()
                    }
                },
                negativeText = getString(R.string.cancel)
            )
        }
    }

    private fun sectionHeader(title: String, first: Boolean = false) {
        body.addView(
            text(title, 13f, col(R.color.emerald), true).apply {
                setPaddingRelative(px(6), px(if (first) 6 else 18), px(6), px(4))
            }
        )
    }

    private fun settingsCard(title: Int? = null): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(col(R.color.card), 22f)
            setPadding(px(16), px(14), px(16), px(14))
            elevation = 1f * dp
        }
        if (title != null) {
            c.addView(text(getString(title), 13f, col(R.color.gold), true).apply {
                setPadding(0, 0, 0, px(6))
            })
        }
        body.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        return c
    }

    private fun addDivider(parent: LinearLayout) {
        parent.addView(View(this).apply { setBackgroundColor(col(R.color.line)) },
            LinearLayout.LayoutParams(-1, px(1)).apply { topMargin = px(2); bottomMargin = px(2) })
    }

    private fun btnParams(topDp: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(topDp) }

    private fun pickBackupFolder() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                ),
                32
            )
        } catch (_: Exception) { }
    }

    private fun addChoiceRow(
        container: LinearLayout,
        title: Int,
        options: List<Pair<String, String>>,
        key: String,
        defaultVal: String = "system",
        restart: Boolean = true,
        onPick: () -> Unit = {}
    ) {
        val p = Sahl.prefs(this)
        val cur = p.getString(key, defaultVal) ?: defaultVal
        val curLabel = options.firstOrNull { it.first == cur }?.second ?: options.first().second
        lateinit var valueView: TextView
        val (row, vv) = pickerRow(getString(title), curLabel) {
            val latest = p.getString(key, defaultVal) ?: defaultVal
            choiceSheet(getString(title), options, latest) { v, lbl ->
                if (v == p.getString(key, defaultVal)) return@choiceSheet
                p.edit().putString(key, v).commit()
                valueView.text = lbl
                onPick()
                if (restart) {
                    finishAffinity()
                    startActivity(Intent(this, MainActivity::class.java))
                }
            }
        }
        valueView = vv
        container.addView(row)
    }
}
