package com.sahl.contacts

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
    val account: Account,
    val starred: Boolean = false
)

object TrashStore {
    private const val MAX_AGE_MS = 30L * 86_400_000L
    private fun file(c: Context) = File(c.filesDir, "trash.json")
    private fun photosDir(c: Context) = File(c.filesDir, "trash_photos").apply { mkdirs() }
    private fun photoFile(c: Context, uid: String) = File(photosDir(c), "$uid.jpg")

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
                val uid = j.getString("uid")
                if (now - ts > MAX_AGE_MS) {
                    photoFile(c, uid).delete()
                    continue
                }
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
                    uid, ts, j.optString("name"),
                    phones, emails,
                    j.optString("birthday").ifEmpty { null },
                    j.optString("company").ifEmpty { null },
                    j.optString("jobTitle").ifEmpty { null },
                    j.optString("nickname").ifEmpty { null },
                    j.optString("address").ifEmpty { null },
                    j.optString("website").ifEmpty { null },
                    j.optString("note").ifEmpty { null },
                    gids, evs,
                    Account(j.optString("accType").ifEmpty { null }, j.optString("accName").ifEmpty { null }),
                    j.optBoolean("starred", false)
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
                .put("accType", x.account.type ?: "").put("accName", x.account.name ?: "")
                .put("starred", x.starred))
        }
        try { file(c).writeText(arr.toString()) } catch (e: Exception) { }
    }

    fun save(c: Context, f: Full): TrashItem {
        val uid = "${f.id}_${System.currentTimeMillis()}"
        try {
            val bmp = Thumbs.decodeContactPhoto(c, f.id, 512)
            if (bmp != null) {
                photoFile(c, uid).outputStream().use { out ->
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out)
                }
            }
        } catch (_: Exception) { }
        val item = TrashItem(
            uid, System.currentTimeMillis(),
            f.name, f.phones, f.emails, f.birthday, f.company, f.jobTitle, f.nickname,
            f.address, f.website, f.note, f.groupIds, f.events, f.account, f.starred
        )
        write(c, listOf(item) + list(c))
        return item
    }

    fun restore(c: Context, item: TrashItem): Long? {
        val pf = photoFile(c, item.uid)
        val photoBytes = try { if (pf.exists()) pf.readBytes() else null } catch (_: Exception) { null }
        val id = Repo.save(
            c, null, item.account, item.name, item.phones, item.emails,
            item.birthday, item.company, item.note, item.groupIds, photoBytes,
            emptyList(), item.jobTitle, item.nickname, item.address, item.website, item.events
        )
        if (id != null) {
            if (item.starred) Repo.setStar(c, id, true)
            pf.delete()
            write(c, list(c).filter { it.uid != item.uid })
        }
        return id
    }

    fun clear(c: Context) {
        try { photosDir(c).listFiles()?.forEach { it.delete() } } catch (_: Exception) { }
        write(c, emptyList())
    }
}

class TrashActivity : SahlActivity() {
    private lateinit var headerCard: LinearLayout
    private lateinit var listView: ListView
    private lateinit var emptyView: LinearLayout
    private lateinit var adapter: TrashAdapter
    private var currentItems: List<TrashItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        root.addView(header(getString(R.string.trash), true))

        // 30-day retention header card with bulk Restore All / Empty Trash pills
        headerCard = card().apply {
            background = round(col(R.color.card), 20f, col(R.color.line))
            setPadding(px(16), px(14), px(16), px(14))
            visibility = View.GONE
            addView(text(getString(R.string.trash_hint), 13f, col(R.color.sub)).apply {
                setLineSpacing(0f, 1.15f)
                setPadding(0, 0, 0, px(12))
            })
            val topBtns = LinearLayout(this@TrashActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topBtns.addView(
                pillButton(getString(R.string.restore_all), PillStyle.PRIMARY) { confirmRestoreAll() },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) }
            )
            topBtns.addView(
                pillButton(getString(R.string.empty_trash), PillStyle.OUTLINED, danger = true) { confirmEmptyTrash() },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            addView(topBtns, LinearLayout.LayoutParams(-1, -2))
        }
        root.addView(headerCard, LinearLayout.LayoutParams(-1, -2).apply {
            marginStart = px(16); marginEnd = px(16); topMargin = px(4); bottomMargin = px(6)
        })

        val content = FrameLayout(this)
        adapter = TrashAdapter()
        listView = ListView(this).apply {
            divider = null
            dividerHeight = 0
            selector = ColorDrawable(0)
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            setPadding(px(16), px(4), px(16), px(28))
            this.adapter = this@TrashActivity.adapter
        }
        content.addView(listView, FrameLayout.LayoutParams(-1, -1))

        emptyView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(px(32), px(32), px(32), px(32))
            visibility = View.GONE
            val icWrap = FrameLayout(this@TrashActivity).apply {
                background = oval(col(R.color.tonal))
                addView(icon(R.drawable.ic_delete, col(R.color.emerald), 30), FrameLayout.LayoutParams(px(30), px(30), Gravity.CENTER))
            }
            addView(icWrap, LinearLayout.LayoutParams(px(72), px(72)))
            addView(text(getString(R.string.trash_empty), 17f, col(R.color.text), true).apply {
                gravity = Gravity.CENTER
                setPadding(0, px(16), 0, px(6))
            })
            addView(text(getString(R.string.trash_hint), 13.5f, col(R.color.sub)).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.2f)
            })
        }
        content.addView(emptyView, FrameLayout.LayoutParams(-1, -1))

        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun load() {
        runBg(
            work = { TrashStore.list(this) },
            onUi = { items ->
                currentItems = items
                if (items.isEmpty()) {
                    headerCard.visibility = View.GONE
                    listView.visibility = View.GONE
                    emptyView.visibility = View.VISIBLE
                    adapter.submit(emptyList())
                } else {
                    headerCard.visibility = View.VISIBLE
                    emptyView.visibility = View.GONE
                    listView.visibility = View.VISIBLE
                    adapter.submit(items)
                }
            }
        )
    }

    private fun confirmRestoreAll() {
        val snapshot = currentItems
        if (snapshot.isEmpty()) return
        sahlAlertDialog(
            title = getString(R.string.restore_all),
            message = snapshot.take(6).joinToString("\n") { it.name.ifBlank { it.phones.firstOrNull()?.number ?: "" } },
            positiveText = getString(R.string.restore_all),
            onPositive = {
                runBg(
                    work = {
                        for (x in snapshot) TrashStore.restore(this, x)
                        Sahl.announce(this, Sahl.EVENT_CONTACTS_CHANGED)
                        FavWidget.refresh(this)
                    },
                    onUi = {
                        toast(R.string.restored)
                        load()
                    }
                )
            },
            negativeText = getString(R.string.cancel)
        )
    }

    private fun confirmEmptyTrash() {
        if (currentItems.isEmpty()) return
        sahlAlertDialog(
            title = getString(R.string.empty_trash),
            message = getString(R.string.trash_hint),
            positiveText = getString(R.string.empty_trash),
            dangerPositive = true,
            onPositive = {
                runBg(
                    work = { TrashStore.clear(this) },
                    onUi = { load() }
                )
            },
            negativeText = getString(R.string.cancel)
        )
    }

    private fun restoreOne(item: TrashItem, btn: View) {
        btn.isEnabled = false
        runBg(
            work = {
                val ok = TrashStore.restore(this, item) != null
                if (ok) {
                    Sahl.announce(this, Sahl.EVENT_CONTACTS_CHANGED)
                    FavWidget.refresh(this)
                }
                ok
            },
            onUi = { ok ->
                if (ok) toast(R.string.restored)
                load()
            }
        )
    }

    private inner class TrashAdapter : BaseAdapter() {
        private var items: List<TrashItem> = emptyList()
        private var nowMs: Long = System.currentTimeMillis()

        fun submit(list: List<TrashItem>) {
            items = list
            nowMs = System.currentTimeMillis()
            notifyDataSetChanged()
        }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = items[position].uid.hashCode().toLong()

        private inner class Holder(
            val avatarTv: TextView,
            val nameTv: TextView,
            val subTv: TextView,
            val restoreBtn: TextView
        )

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val wrap: FrameLayout
            val holder: Holder
            if (convertView == null) {
                val c = card().apply {
                    background = round(col(R.color.card), 20f, col(R.color.line))
                    setPadding(px(14), px(12), px(12), px(12))
                }
                val row = LinearLayout(this@TrashActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val avatarTv = text("", 15f, 0xFFFFFFFF.toInt(), true).apply { gravity = Gravity.CENTER }
                val texts = LinearLayout(this@TrashActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPaddingRelative(px(12), 0, px(8), 0)
                }
                val nameTv = text("", 15.5f, col(R.color.text), true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                val subTv = text("", 12.5f, col(R.color.sub)).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, px(2), 0, 0)
                }
                texts.addView(nameTv)
                texts.addView(subTv)
                val restoreBtn = pillButton(getString(R.string.restore), PillStyle.TONAL) {}.apply {
                    minHeight = px(38)
                    textSize = 13.5f
                    setPadding(px(14), px(6), px(14), px(6))
                }
                row.addView(avatarTv, LinearLayout.LayoutParams(px(40), px(40)))
                row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(restoreBtn, LinearLayout.LayoutParams(-2, -2))
                c.addView(row)
                wrap = FrameLayout(this@TrashActivity).apply {
                    setPadding(0, px(5), 0, px(5))
                    addView(c, FrameLayout.LayoutParams(-1, -2))
                }
                holder = Holder(avatarTv, nameTv, subTv, restoreBtn)
                wrap.tag = holder
            } else {
                wrap = convertView as FrameLayout
                holder = wrap.tag as Holder
            }

            val item = items[position]
            val displayName = item.name.ifBlank { item.phones.firstOrNull()?.number ?: "" }
            val daysLeft = (30L - (nowMs - item.deletedAt) / 86_400_000L).coerceIn(1L, 30L).toInt()
            holder.avatarTv.background = oval(avatarColor(displayName))
            holder.avatarTv.text = Norm.section(displayName).let { if (it == "#") displayName.take(1) else it }
            holder.nameTv.text = displayName
            holder.subTv.text = listOfNotNull(
                item.phones.firstOrNull()?.number,
                getString(R.string.days_left, daysLeft)
            ).joinToString(" · ")
            holder.restoreBtn.isEnabled = true
            holder.restoreBtn.setOnClickListener { restoreOne(item, holder.restoreBtn) }
            return wrap
        }
    }
}

object AutoBackup {
    private const val INTERVAL_MS = 7L * 86_400_000L
    private const val KEEP_LAST = 5
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)

    fun enabled(c: Context) = Sahl.prefs(c).getBoolean("auto_backup_on", false)
    fun treeUri(c: Context): Uri? = Sahl.prefs(c).getString("auto_backup_uri", null)?.let { Uri.parse(it) }

    fun runIfDue(c: Context, blocking: Boolean = false) {
        if (!enabled(c)) return
        val tree = treeUri(c) ?: return
        val p = Sahl.prefs(c)
        val last = p.getLong("auto_backup_last", 0L)
        if (System.currentTimeMillis() - last < INTERVAL_MS) return
        val work = Runnable {
            if (!running.compareAndSet(false, true)) return@Runnable
            try {
                val docId = DocumentsContract.getTreeDocumentId(tree)
                val dirUri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                val name = "SahlContacts-" + java.time.LocalDate.now() + ".vcf"
                val outUri = DocumentsContract.createDocument(c.contentResolver, dirUri, "text/x-vcard", name) ?: return@Runnable
                val lookups = Repo.list(c).mapNotNull { it.lookup.takeIf { k -> k.isNotEmpty() } }
                c.contentResolver.openOutputStream(outUri)?.use { out ->
                    for (chunk in lookups.chunked(50)) {
                        val batchOk = try {
                            val multiUri = Uri.withAppendedPath(
                                android.provider.ContactsContract.Contacts.CONTENT_MULTI_VCARD_URI,
                                Uri.encode(chunk.joinToString(":"))
                            )
                            c.contentResolver.openInputStream(multiUri)?.use { it.copyTo(out); true } ?: false
                        } catch (_: Exception) { false }
                        if (!batchOk) {
                            for (lk in chunk) {
                                try {
                                    c.contentResolver.openInputStream(Uri.withAppendedPath(
                                        android.provider.ContactsContract.Contacts.CONTENT_VCARD_URI, lk
                                    ))?.use { it.copyTo(out) }
                                } catch (_: Exception) { }
                            }
                        }
                    }
                }
                p.edit().putLong("auto_backup_last", System.currentTimeMillis()).apply()
                pruneOldBackups(c, tree, docId)
            } catch (_: Exception) {
            } finally {
                running.set(false)
            }
        }
        if (blocking) work.run() else Sahl.bgExecutor.execute(work)
    }

    private fun pruneOldBackups(c: Context, tree: Uri, docId: String) {
        try {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val found = ArrayList<Pair<String, String>>()
            c.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use {
                while (it.moveToNext()) {
                    val id = it.getString(0) ?: continue
                    val name = it.getString(1) ?: continue
                    if (name.startsWith("SahlContacts-") && name.endsWith(".vcf")) {
                        found.add(name to id)
                    }
                }
            }
            val toDelete = found.sortedByDescending { it.first }.drop(KEEP_LAST)
            for ((_, id) in toDelete) {
                try {
                    DocumentsContract.deleteDocument(c.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, id))
                } catch (_: Exception) { }
            }
        } catch (_: Exception) { }
    }
}
