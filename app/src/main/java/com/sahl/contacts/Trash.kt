package com.sahl.contacts

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class TrashItem(
    val uid: String,
    val deletedAt: Long,
    val name: String,
    val phones: List<PhoneNum>,
    val emails: List<String>,
    val birthday: String?,
    val company: String?,
    val jobTitle: String?,
    val nickname: String?,
    val address: String?,
    val website: String?,
    val note: String?,
    val groupIds: Set<Long>,
    val events: List<CustomEvent>,
    val account: Account
)

object TrashStore {
    private const val MAX_AGE_MS = 30L * 86_400_000L
    private fun file(c: Context) = File(c.filesDir, "trash.json")

    @Synchronized
    fun list(c: Context): List<TrashItem> {
        val f = file(c)
        if (!f.exists()) return emptyList()
        val now = System.currentTimeMillis()
        val out = ArrayList<TrashItem>()
        try {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val j = arr.getJSONObject(i)
                val ts = j.optLong("deletedAt", 0L)
                if (now - ts > MAX_AGE_MS) continue
                val phones = ArrayList<PhoneNum>()
                j.optJSONArray("phones")?.let { pa ->
                    for (k in 0 until pa.length()) {
                        val po = pa.getJSONObject(k)
                        phones.add(PhoneNum(po.getString("n"), po.optInt("t", 2)))
                    }
                }
                val emails = ArrayList<String>()
                j.optJSONArray("emails")?.let { ea -> for (k in 0 until ea.length()) emails.add(ea.getString(k)) }
                val gids = HashSet<Long>()
                j.optJSONArray("groups")?.let { ga -> for (k in 0 until ga.length()) gids.add(ga.getLong(k)) }
                val evs = ArrayList<CustomEvent>()
                j.optJSONArray("events")?.let { eva ->
                    for (k in 0 until eva.length()) {
                        val eo = eva.getJSONObject(k)
                        evs.add(CustomEvent(eo.getString("d"), eo.optInt("t", 0), eo.optString("l").ifEmpty { null }))
                    }
                }
                out.add(TrashItem(
                    j.getString("uid"), ts, j.optString("name"),
                    phones, emails,
                    j.optString("birthday").ifEmpty { null },
                    j.optString("company").ifEmpty { null },
                    j.optString("jobTitle").ifEmpty { null },
                    j.optString("nickname").ifEmpty { null },
                    j.optString("address").ifEmpty { null },
                    j.optString("website").ifEmpty { null },
                    j.optString("note").ifEmpty { null },
                    gids, evs,
                    Account(j.optString("accType").ifEmpty { null }, j.optString("accName").ifEmpty { null })
                ))
            }
            if (out.size != arr.length()) write(c, out)
        } catch (e: Exception) { }
        return out.sortedByDescending { it.deletedAt }
    }

    @Synchronized
    private fun write(c: Context, items: List<TrashItem>) {
        val arr = JSONArray()
        for (x in items) {
            val pa = JSONArray().apply { x.phones.forEach { put(JSONObject().put("n", it.number).put("t", it.type)) } }
            val ea = JSONArray().apply { x.emails.forEach { put(it) } }
            val ga = JSONArray().apply { x.groupIds.forEach { put(it) } }
            val eva = JSONArray().apply { x.events.forEach { put(JSONObject().put("d", it.date).put("t", it.type).put("l", it.label ?: "")) } }
            arr.put(JSONObject()
                .put("uid", x.uid).put("deletedAt", x.deletedAt).put("name", x.name)
                .put("phones", pa).put("emails", ea).put("groups", ga).put("events", eva)
                .put("birthday", x.birthday ?: "").put("company", x.company ?: "")
                .put("jobTitle", x.jobTitle ?: "").put("nickname", x.nickname ?: "")
                .put("address", x.address ?: "").put("website", x.website ?: "")
                .put("note", x.note ?: "")
                .put("accType", x.account.type ?: "").put("accName", x.account.name ?: ""))
        }
        try { file(c).writeText(arr.toString()) } catch (e: Exception) { }
    }

    fun save(c: Context, f: Full): TrashItem {
        val item = TrashItem(
            "${f.id}_${System.currentTimeMillis()}", System.currentTimeMillis(),
            f.name, f.phones, f.emails, f.birthday, f.company, f.jobTitle, f.nickname,
            f.address, f.website, f.note, f.groupIds, f.events, f.account
        )
        write(c, listOf(item) + list(c))
        return item
    }

    fun restore(c: Context, item: TrashItem): Long? {
        val id = Repo.save(
            c, null, item.account, item.name, item.phones, item.emails,
            item.birthday, item.company, item.note, item.groupIds, null,
            emptyList(), item.jobTitle, item.nickname, item.address, item.website, item.events
        )
        if (id != null) write(c, list(c).filter { it.uid != item.uid })
        return id
    }

    fun clear(c: Context) { write(c, emptyList()) }
}

class TrashActivity : SahlActivity() {
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        root.addView(header(getString(R.string.trash), true))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(8), px(16), px(32)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        render()
    }

    private fun render() {
        body.removeAllViews()
        val items = TrashStore.list(this)
        if (items.isEmpty()) {
            body.addView(text(getString(R.string.trash_empty), 16f, col(R.color.sub)).apply {
                gravity = Gravity.CENTER; setPadding(0, px(40), 0, 0)
            })
            return
        }
        body.addView(text(getString(R.string.trash_hint), 13f, col(R.color.sub)).apply { setPadding(px(4), 0, px(4), px(10)) })
        val topBtns = LinearLayout(this)
        topBtns.addView(Button(this).apply {
            text = getString(R.string.restore_all); typeface = font
            setOnClickListener {
                Thread {
                    for (x in items) TrashStore.restore(this@TrashActivity, x)
                    runOnUiThread { toast(R.string.restored); render() }
                }.start()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) })
        topBtns.addView(Button(this).apply {
            text = getString(R.string.empty_trash); typeface = font; setTextColor(col(R.color.danger))
            setOnClickListener { TrashStore.clear(this@TrashActivity); render() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(topBtns)

        val now = System.currentTimeMillis()
        for (item in items) {
            val daysLeft = (30L - (now - item.deletedAt) / 86_400_000L).coerceIn(1L, 30L).toInt()
            val c = card()
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(text(item.name.ifBlank { item.phones.firstOrNull()?.number ?: "" }, 16f, col(R.color.text), true))
            val sub = listOfNotNull(item.phones.firstOrNull()?.number, getString(R.string.days_left, daysLeft)).joinToString(" · ")
            texts.addView(text(sub, 12f, col(R.color.sub)))
            row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(text(getString(R.string.restore), 14f, col(R.color.emerald), true).apply {
                background = round(col(R.color.tonal), 14f); setPadding(px(12), px(8), px(12), px(8))
                setOnClickListener {
                    Thread {
                        val ok = TrashStore.restore(this@TrashActivity, item) != null
                        runOnUiThread { if (ok) toast(R.string.restored); render() }
                    }.start()
                }
            }.press(14f))
            c.addView(row)
            body.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        }
    }
}

object AutoBackup {
    private const val INTERVAL_MS = 7L * 86_400_000L

    fun enabled(c: Context) = Sahl.prefs(c).getBoolean("auto_backup_on", false)
    fun treeUri(c: Context): Uri? = Sahl.prefs(c).getString("auto_backup_uri", null)?.let { Uri.parse(it) }

    fun runIfDue(c: Context) {
        if (!enabled(c)) return
        val tree = treeUri(c) ?: return
        val p = Sahl.prefs(c)
        val last = p.getLong("auto_backup_last", 0L)
        if (System.currentTimeMillis() - last < INTERVAL_MS) return
        Thread {
            try {
                val docId = DocumentsContract.getTreeDocumentId(tree)
                val dirUri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                val name = "SahlContacts-" + java.time.LocalDate.now() + ".vcf"
                val outUri = DocumentsContract.createDocument(c.contentResolver, dirUri, "text/x-vcard", name) ?: return@Thread
                c.contentResolver.openOutputStream(outUri)?.use { out ->
                    for (person in Repo.list(c)) {
                        if (person.lookup.isEmpty()) continue
                        try {
                            c.contentResolver.openInputStream(Uri.withAppendedPath(
                                android.provider.ContactsContract.Contacts.CONTENT_VCARD_URI, person.lookup))?.use { it.copyTo(out) }
                        } catch (e: Exception) { }
                    }
                }
                p.edit().putLong("auto_backup_last", System.currentTimeMillis()).apply()
            } catch (e: Exception) { }
        }.start()
    }
}
