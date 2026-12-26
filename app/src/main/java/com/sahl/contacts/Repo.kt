package com.sahl.contacts

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts

data class CustomEvent(val date: String, val type: Int, val label: String? = null)

data class Person(
    val id: Long, val lookup: String, val name: String, val photo: String?,
    val starred: Boolean, val numbers: List<String>,
    val key: String, val section: String, val digits: String,
    val company: String? = null, val title: String? = null, val note: String? = null,
    val email: String? = null, val nickname: String? = null, val searchBlob: String = ""
) {
    /** Returns a human-readable match reason when the query matched a non-name field. */
    fun matchReason(words: List<String>, c: Context): String? {
        if (words.isEmpty() || words.all { key.contains(it) }) return null
        val fields = listOf(
            R.string.match_company to company,
            R.string.match_title to title,
            R.string.match_nick to nickname,
            R.string.match_email to email,
            R.string.match_note to note
        )
        for ((lbl, raw) in fields) {
            if (raw.isNullOrBlank()) continue
            val norm = Norm.text(raw)
            if (words.all { norm.contains(it) }) return "${c.getString(lbl)}: ${raw.trim().replace('\n', ' ')}"
        }
        return null
    }
}

data class Account(val type: String?, val name: String?)
data class Group(val id: Long, val title: String)
data class PhoneNum(val number: String, val type: Int)

/** Everything shown/edited for one contact. */
data class Full(
    val id: Long, val lookup: String, val rawId: Long, val account: Account,
    val name: String, val starred: Boolean,
    val phones: List<PhoneNum>, val emails: List<String>,
    val birthday: String?, val company: String?, val note: String?,
    val groupIds: Set<Long>,
    val otherRawIds: List<Long> = emptyList(),
    val jobTitle: String? = null, val nickname: String? = null,
    val address: String? = null, val website: String? = null,
    val events: List<CustomEvent> = emptyList()
)

/** Reads and writes Android's shared contacts database. */
object Repo {
    /** Messaging apps add their own copies of contacts — never edit those. */
    private val foreign = listOf("whatsapp", "telegram", "thoughtcrime", "viber", "signal", "skype", "duo", "meet")
    private fun isForeign(type: String?) = type != null && foreign.any { type.contains(it, true) }

    fun list(c: Context): List<Person> {
        val cr = c.contentResolver
        val cc = Sahl.countryCode(c)
        val nums = HashMap<Long, MutableList<String>>()
        cr.query(Phone.CONTENT_URI, arrayOf(Phone.CONTACT_ID, Phone.NUMBER), null, null, null)?.use {
            while (it.moveToNext()) {
                val n = it.getString(1) ?: continue
                val l = nums.getOrPut(it.getLong(0)) { mutableListOf() }
                val key = LastCalledMatcher.canonicalKey(n, cc)
                if (l.none { x -> LastCalledMatcher.canonicalKey(x, cc) == key }) l.add(n)
            }
        }
        val companies = HashMap<Long, String>()
        val titles = HashMap<Long, String>()
        val notes = HashMap<Long, String>()
        val emails = HashMap<Long, String>()
        val nicks = HashMap<Long, String>()
        cr.query(Data.CONTENT_URI, arrayOf(Data.CONTACT_ID, Data.MIMETYPE, Data.DATA1, Data.DATA4),
            "${Data.MIMETYPE} IN (?,?,?,?)",
            arrayOf(Organization.CONTENT_ITEM_TYPE, Note.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE, Nickname.CONTENT_ITEM_TYPE), null)?.use {
            while (it.moveToNext()) {
                val cid = it.getLong(0)
                val v1 = it.getString(2)?.takeIf { s -> s.isNotBlank() }
                when (it.getString(1)) {
                    Organization.CONTENT_ITEM_TYPE -> {
                        if (v1 != null && cid !in companies) companies[cid] = v1
                        it.getString(3)?.takeIf { s -> s.isNotBlank() }?.let { t -> if (cid !in titles) titles[cid] = t }
                    }
                    Note.CONTENT_ITEM_TYPE -> if (v1 != null && cid !in notes) notes[cid] = v1
                    Email.CONTENT_ITEM_TYPE -> if (v1 != null) emails[cid] = emails[cid]?.let { prev -> "$prev, $v1" } ?: v1
                    Nickname.CONTENT_ITEM_TYPE -> if (v1 != null && cid !in nicks) nicks[cid] = v1
                }
            }
        }
        val out = ArrayList<Person>()
        cr.query(Contacts.CONTENT_URI,
            arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_THUMBNAIL_URI, Contacts.STARRED),
            null, null, null)?.use {
            while (it.moveToNext()) {
                val id = it.getLong(0)
                val n = nums[id] ?: emptyList()
                val name = it.getString(2)?.takeIf { s -> s.isNotBlank() } ?: n.firstOrNull() ?: continue
                val sec = Norm.section(name)
                val dig = n.joinToString(" ") { x -> Norm.digits(x) + " " + Norm.phoneKey(x) }
                val comp = companies[id]; val tit = titles[id]; val nt = notes[id]; val em = emails[id]; val nk = nicks[id]
                val blob = Norm.text(listOfNotNull(comp, tit, nt, em, nk).joinToString(" "))
                out.add(Person(id, it.getString(1) ?: "", name, it.getString(3), it.getInt(4) == 1, n,
                    Norm.text(name), sec, dig, comp, tit, nt, em, nk, blob))
            }
        }
        out.sortWith(compareBy<Person>({ Norm.group(it.section) }, { it.key }))
        return out
    }

    /** Groups merged by title (same group can exist in several accounts). */
    fun groups(c: Context): Map<String, Set<Long>> {
        val byTitle = LinkedHashMap<String, MutableSet<Long>>()
        c.contentResolver.query(Groups.CONTENT_URI, arrayOf(Groups._ID, Groups.TITLE),
            "${Groups.DELETED}=0", null, Groups.TITLE)?.use {
            while (it.moveToNext()) {
                val t = it.getString(1)?.trim() ?: continue
                if (t.isEmpty() || t.startsWith("System Group") || t.startsWith("Starred in") || t == "My Contacts") continue
                if (t.startsWith("Restored from") || t.startsWith("تمت الاستعادة")) continue
                byTitle.getOrPut(t) { mutableSetOf() }.add(it.getLong(0))
            }
        }
        return byTitle
    }

    /** groupId -> contact ids */
    fun members(c: Context): Map<Long, Set<Long>> {
        val m = HashMap<Long, MutableSet<Long>>()
        c.contentResolver.query(Data.CONTENT_URI, arrayOf(Data.CONTACT_ID, GroupMembership.GROUP_ROW_ID),
            "${Data.MIMETYPE}=?", arrayOf(GroupMembership.CONTENT_ITEM_TYPE), null)?.use {
            while (it.moveToNext()) m.getOrPut(it.getLong(1)) { mutableSetOf() }.add(it.getLong(0))
        }
        return m
    }

    fun groupsFor(c: Context, a: Account): List<Group> {
        val out = ArrayList<Group>()
        val sel = if (a.type == null) "${Groups.DELETED}=0 AND ${Groups.ACCOUNT_TYPE} IS NULL"
        else "${Groups.DELETED}=0 AND ${Groups.ACCOUNT_TYPE}=? AND ${Groups.ACCOUNT_NAME}=?"
        val args = if (a.type == null) null else arrayOf(a.type, a.name ?: "")
        c.contentResolver.query(Groups.CONTENT_URI, arrayOf(Groups._ID, Groups.TITLE), sel, args, Groups.TITLE)?.use {
            while (it.moveToNext()) {
                val t = it.getString(1)?.trim() ?: continue
                if (t.isEmpty() || t.startsWith("System Group") || t.startsWith("Starred in") || t == "My Contacts") continue
                out.add(Group(it.getLong(0), t))
            }
        }
        return out
    }

    fun createGroup(c: Context, a: Account, title: String): Long? {
        val v = ContentValues().apply {
            put(Groups.TITLE, title); put(Groups.GROUP_VISIBLE, 1)
            put(Groups.ACCOUNT_TYPE, a.type); put(Groups.ACCOUNT_NAME, a.name)
        }
        return c.contentResolver.insert(Groups.CONTENT_URI, v)?.let { ContentUris.parseId(it) }
    }

    /** Accounts you can save new contacts to (Google, phone, SIM…). */
    fun accounts(c: Context): List<Account> {
        val set = LinkedHashSet<Account>()
        c.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
            "${RawContacts.DELETED}=0", null, null)?.use {
            while (it.moveToNext()) {
                val t = it.getString(0)
                if (t != null && !isForeign(t)) set.add(Account(t, it.getString(1)))
            }
        }
        val list = set.sortedBy { if (it.type == "com.google") 0 else 1 }.toMutableList()
        list.add(Account(null, null))
        return list
    }

    /** Editable raw contacts for this contact: the user's own copies (never WhatsApp's), primary first. */
    private fun editableRaws(c: Context, contactId: Long): List<Pair<Long, Account>> {
        val editable = ArrayList<Pair<Long, Account>>()
        val fallback = ArrayList<Pair<Long, Account>>()
        c.contentResolver.query(RawContacts.CONTENT_URI,
            arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
            "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0", arrayOf(contactId.toString()), null)?.use {
            while (it.moveToNext()) {
                val t = it.getString(1)
                val cand = it.getLong(0) to Account(t, it.getString(2))
                if (!isForeign(t)) editable.add(cand)
                else if (fallback.isEmpty()) fallback.add(cand)
            }
        }
        val list = if (editable.isNotEmpty()) editable else fallback
        return list.sortedBy { if (it.second.type == "com.google") 0 else 1 }
    }

    /** Fast query returning only starred contacts without scanning the entire Data table. */
    fun favorites(c: Context, hidden: Set<String> = emptySet(), limit: Int = Int.MAX_VALUE): List<Person> {
        val cr = c.contentResolver
        val cc = Sahl.countryCode(c)
        val starredRows = ArrayList<Triple<Long, String, Pair<String, String?>>>()
        val ids = ArrayList<Long>()
        cr.query(
            Contacts.CONTENT_URI,
            arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_THUMBNAIL_URI),
            "${Contacts.STARRED}=1",
            null,
            Contacts.DISPLAY_NAME_PRIMARY
        )?.use {
            while (it.moveToNext()) {
                val id = it.getLong(0)
                val lookup = it.getString(1) ?: ""
                if (lookup in hidden) continue
                val name = it.getString(2) ?: ""
                val photo = it.getString(3)
                starredRows.add(Triple(id, lookup, name to photo))
                ids.add(id)
            }
        }
        if (starredRows.isEmpty()) return emptyList()
        val nums = HashMap<Long, MutableList<String>>()
        for (chunk in ids.chunked(200)) {
            val ph = chunk.joinToString(",") { "?" }
            cr.query(
                Phone.CONTENT_URI,
                arrayOf(Phone.CONTACT_ID, Phone.NUMBER),
                "${Phone.CONTACT_ID} IN ($ph)",
                chunk.map { it.toString() }.toTypedArray(),
                null
            )?.use {
                while (it.moveToNext()) {
                    val n = it.getString(1) ?: continue
                    val l = nums.getOrPut(it.getLong(0)) { mutableListOf() }
                    val key = LastCalledMatcher.canonicalKey(n, cc)
                    if (l.none { x -> LastCalledMatcher.canonicalKey(x, cc) == key }) l.add(n)
                }
            }
        }
        val out = ArrayList<Person>(starredRows.size)
        for ((id, lookup, meta) in starredRows) {
            val n = nums[id] ?: emptyList()
            val name = meta.first.takeIf { it.isNotBlank() } ?: n.firstOrNull() ?: continue
            val sec = Norm.section(name)
            val dig = n.joinToString(" ") { x -> Norm.digits(x) + " " + Norm.phoneKey(x) }
            out.add(Person(id, lookup, name, meta.second, true, n, Norm.text(name), sec, dig))
            if (out.size >= limit) break
        }
        return out
    }

    /** Loads a contact. editOnly = only the editable raw contacts' rows. */
    fun full(c: Context, contactId: Long, editOnly: Boolean): Full? {
        val cr = c.contentResolver
        val cc = Sahl.countryCode(c)
        var lookup = ""; var starred = false; var display = ""
        cr.query(ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId),
            arrayOf(Contacts.LOOKUP_KEY, Contacts.STARRED, Contacts.DISPLAY_NAME_PRIMARY), null, null, null)?.use {
            if (!it.moveToFirst()) return null
            lookup = it.getString(0) ?: ""; starred = it.getInt(1) == 1; display = it.getString(2) ?: ""
        } ?: return null
        val raws = editableRaws(c, contactId)
        val raw = raws.firstOrNull() ?: return null
        val editIds = raws.map { it.first }
        val sel = if (editOnly) "${Data.RAW_CONTACT_ID} IN (${editIds.joinToString(",")})" else "${Data.CONTACT_ID}=?"
        val arg = if (editOnly) null else arrayOf(contactId.toString())
        val phones = ArrayList<PhoneNum>(); val emails = ArrayList<String>(); val groups = HashSet<Long>()
        val events = ArrayList<CustomEvent>()
        var name: String? = null; var bday: String? = null; var company: String? = null; var note: String? = null
        var jobTitle: String? = null; var nickname: String? = null; var address: String? = null; var website: String? = null
        cr.query(Data.CONTENT_URI, arrayOf(Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.RAW_CONTACT_ID, Data.DATA3, Data.DATA4), sel, arg, null)?.use {
            while (it.moveToNext()) {
                val mime = it.getString(0) ?: continue
                val v = it.getString(1)
                val d2 = it.getInt(2)
                val rowRawId = it.getLong(3)
                val d3 = it.getString(4)
                val d4 = it.getString(5)
                when (mime) {
                    StructuredName.CONTENT_ITEM_TYPE -> if (v != null && (name == null || rowRawId == raw.first)) name = v
                    Phone.CONTENT_ITEM_TYPE -> if (v != null) {
                        val key = LastCalledMatcher.canonicalKey(v, cc)
                        if (phones.none { p -> LastCalledMatcher.canonicalKey(p.number, cc) == key }) phones.add(PhoneNum(v, d2))
                    }
                    Email.CONTENT_ITEM_TYPE -> if (v != null && v !in emails) emails.add(v)
                    Event.CONTENT_ITEM_TYPE -> if (v != null) {
                        if (d2 == Event.TYPE_BIRTHDAY) bday = v
                        else events.add(CustomEvent(v, d2, d3))
                    }
                    Organization.CONTENT_ITEM_TYPE -> {
                        if (!v.isNullOrBlank()) company = v
                        if (!d4.isNullOrBlank()) jobTitle = d4
                    }
                    Note.CONTENT_ITEM_TYPE -> if (!v.isNullOrBlank()) note = v
                    Nickname.CONTENT_ITEM_TYPE -> if (!v.isNullOrBlank()) nickname = v
                    StructuredPostal.CONTENT_ITEM_TYPE -> if (!v.isNullOrBlank()) address = v
                    Website.CONTENT_ITEM_TYPE -> if (!v.isNullOrBlank()) website = v
                    GroupMembership.CONTENT_ITEM_TYPE -> if (v != null && (!editOnly || rowRawId == raw.first)) v.toLongOrNull()?.let { g -> groups.add(g) }
                }
            }
        }
        return Full(contactId, lookup, raw.first, raw.second, name ?: (if (editOnly) "" else display), starred,
            phones, emails, bday, company, note, groups, editIds.drop(1), jobTitle, nickname, address, website, events)
    }

    /** Contact ids whose birthday falls in this month. */
    fun birthdaysThisMonth(c: Context): Set<Long> {
        val m = java.time.LocalDate.now().monthValue
        val out = HashSet<Long>()
        c.contentResolver.query(Data.CONTENT_URI, arrayOf(Data.CONTACT_ID, Event.START_DATE),
            "${Data.MIMETYPE}=? AND ${Event.TYPE}=?", arrayOf(Event.CONTENT_ITEM_TYPE, Event.TYPE_BIRTHDAY.toString()), null)?.use {
            while (it.moveToNext()) {
                val parsed = Norm.parseDate(it.getString(1) ?: continue) ?: continue
                if (parsed.second == m) out.add(it.getLong(0))
            }
        }
        return out
    }

    data class Fix(val dataId: Long, val name: String, val from: String, val to: String)

    /** Numbers saved inconsistently (00974…, 974…, 5555 1234) → one clean international form (+974…). */
    fun numberFixes(c: Context): List<Fix> {
        val cc = Sahl.countryCode(c)
        val out = ArrayList<Fix>()
        c.contentResolver.query(Data.CONTENT_URI, arrayOf(Data._ID, Data.DISPLAY_NAME, Phone.NUMBER, RawContacts.ACCOUNT_TYPE),
            "${Data.MIMETYPE}=?", arrayOf(Phone.CONTENT_ITEM_TYPE), null)?.use {
            while (it.moveToNext()) {
                if (isForeign(it.getString(3))) continue
                val n = it.getString(2) ?: continue
                val clean = cleanNumber(n, cc) ?: continue
                if (clean != n) out.add(Fix(it.getLong(0), it.getString(1) ?: "", n, clean))
            }
        }
        return out
    }

    /** null = leave as is (short codes, service numbers, unknown formats). */
    fun cleanNumber(n: String, cc: String): String? {
        val t = Norm.text(n).trim()
        if (t.contains('*') || t.contains('#') || t.contains(',') || t.contains(';')) return null
        val d = Norm.digits(t)
        if (d.isEmpty()) return null
        if (t.startsWith("+") && d.length >= 8) return "+$d"
        if (d.startsWith("00") && d.length >= 10) return "+" + d.drop(2)
        val rule = Countries.localRules[cc] ?: return null
        return when {
            d.startsWith("0") && (d.length - 1) in rule -> "+$cc${d.drop(1)}"
            d.length in rule -> "+$cc$d"
            d.startsWith(cc) && (d.length - cc.length) in rule -> "+$d"
            else -> null
        }
    }

    fun applyFixes(c: Context, fixes: List<Fix>): Int {
        val ops = ArrayList<ContentProviderOperation>()
        for (f in fixes) ops.add(ContentProviderOperation.newUpdate(Data.CONTENT_URI)
            .withSelection("${Data._ID}=?", arrayOf(f.dataId.toString())).withValue(Phone.NUMBER, f.to).build())
        return try {
            var done = 0
            for (chunk in ops.chunked(200)) { c.contentResolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(chunk)); done += chunk.size }
            Sahl.announce(c, Sahl.EVENT_CONTACTS_CHANGED); done
        } catch (e: Exception) { 0 }
    }

    fun setStar(c: Context, id: Long, on: Boolean) {
        c.contentResolver.update(ContentUris.withAppendedId(Contacts.CONTENT_URI, id),
            ContentValues().apply { put(Contacts.STARRED, if (on) 1 else 0) }, null, null)
        Sahl.announce(c, Sahl.EVENT_CONTACTS_CHANGED)
    }

    /** Appends text ONLY to the contact's Note row on its primary raw contact without touching any other field. */
    fun appendNote(c: Context, contactId: Long, noteText: String): Boolean {
        val added = noteText.trim()
        if (added.isEmpty()) return false
        val raw = editableRaws(c, contactId).firstOrNull() ?: return false
        val rawId = raw.first
        var noteDataId: Long? = null
        var existingNote: String? = null
        c.contentResolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID, Data.DATA1),
            "${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE}=?",
            arrayOf(rawId.toString(), Note.CONTENT_ITEM_TYPE),
            "${Data._ID} ASC"
        )?.use {
            if (it.moveToFirst()) {
                noteDataId = it.getLong(0)
                existingNote = it.getString(1)
            }
        }
        val merged = listOfNotNull(existingNote?.trim()?.takeIf { it.isNotEmpty() }, added).joinToString("\n")
        return try {
            val op = if (noteDataId != null) {
                ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                    .withSelection("${Data._ID}=?", arrayOf(noteDataId.toString()))
                    .withValue(Note.NOTE, merged)
                    .build()
            } else {
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValue(Data.RAW_CONTACT_ID, rawId)
                    .withValue(Data.MIMETYPE, Note.CONTENT_ITEM_TYPE)
                    .withValue(Note.NOTE, merged)
                    .build()
            }
            c.contentResolver.applyBatch(ContactsContract.AUTHORITY, arrayListOf(op))
            Sahl.announce(c, Sahl.EVENT_CONTACTS_CHANGED)
            true
        } catch (_: Exception) { false }
    }

    /** Returns the account of a specific raw contact row, or null. */
    fun accountOfGroup(c: Context, groupId: Long): Account? {
        c.contentResolver.query(
            ContentUris.withAppendedId(Groups.CONTENT_URI, groupId),
            arrayOf(Groups.ACCOUNT_TYPE, Groups.ACCOUNT_NAME),
            null, null, null
        )?.use {
            if (it.moveToFirst()) return Account(it.getString(0), it.getString(1))
        }
        return null
    }

    fun delete(c: Context, id: Long, lookup: String) {
        val uri = if (lookup.isNotEmpty()) Uri.withAppendedPath(Contacts.CONTENT_LOOKUP_URI, lookup)
        else ContentUris.withAppendedId(Contacts.CONTENT_URI, id)
        c.contentResolver.delete(uri, null, null)
    }

    private data class ExistingDataRow(
        val id: Long,
        val mime: String,
        val d1: String?,
        val d2: Int,
        val d3: String?,
        val d4: String?
    )

    /**
     * Saves a contact non-destructively. rawId == null creates a new one in [account].
     * When updating an existing rawId, only changed rows are modified — untouched fields,
     * custom labels, structured name parts, secondary rows, and otherRawIds are preserved.
     * Returns the contact id, or null on failure.
     */
    fun save(
        c: Context, rawId: Long?, account: Account, name: String, phones: List<PhoneNum>, emails: List<String>,
        birthday: String?, company: String?, note: String?, groupIds: Set<Long>, photo: ByteArray?,
        otherRawIds: List<Long> = emptyList(),
        jobTitle: String? = null, nickname: String? = null, address: String? = null, website: String? = null,
        events: List<CustomEvent> = emptyList(),
        removePhoto: Boolean = false
    ): Long? {
        val ops = ArrayList<ContentProviderOperation>()
        val cleanName = name.trim()
        val cleanCompany = company?.trim().orEmpty()
        val cleanJobTitle = jobTitle?.trim().orEmpty()
        val cleanNote = note?.trim().orEmpty()
        val cleanNick = nickname?.trim().orEmpty()
        val cleanAddr = address?.trim().orEmpty()
        val cleanWeb = website?.trim().orEmpty()
        val cleanBday = birthday?.trim().orEmpty()

        fun insertRow(mime: String): ContentProviderOperation.Builder {
            val b = ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue(Data.MIMETYPE, mime)
            return if (rawId == null) b.withValueBackReference(Data.RAW_CONTACT_ID, 0) else b.withValue(Data.RAW_CONTACT_ID, rawId)
        }
        fun deleteRow(id: Long) = ContentProviderOperation.newDelete(Data.CONTENT_URI)
            .withSelection("${Data._ID}=?", arrayOf(id.toString())).build()
        fun updateRow(id: Long) = ContentProviderOperation.newUpdate(Data.CONTENT_URI)
            .withSelection("${Data._ID}=?", arrayOf(id.toString()))

        if (rawId == null) {
            ops.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_TYPE, account.type)
                .withValue(RawContacts.ACCOUNT_NAME, account.name).build())
            if (cleanName.isNotEmpty()) ops.add(insertRow(StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, cleanName).build())
            for (p in phones) if (p.number.isNotBlank())
                ops.add(insertRow(Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, p.number.trim()).withValue(Phone.TYPE, p.type).build())
            for (e in emails) if (e.isNotBlank())
                ops.add(insertRow(Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, e.trim()).withValue(Email.TYPE, Email.TYPE_OTHER).build())
            if (cleanBday.isNotEmpty())
                ops.add(insertRow(Event.CONTENT_ITEM_TYPE).withValue(Event.START_DATE, cleanBday).withValue(Event.TYPE, Event.TYPE_BIRTHDAY).build())
            for (ev in events) if (ev.date.isNotBlank()) {
                val b = insertRow(Event.CONTENT_ITEM_TYPE).withValue(Event.START_DATE, ev.date.trim()).withValue(Event.TYPE, ev.type)
                if (!ev.label.isNullOrBlank()) b.withValue(Event.LABEL, ev.label)
                ops.add(b.build())
            }
            if (cleanCompany.isNotEmpty() || cleanJobTitle.isNotEmpty()) {
                val b = insertRow(Organization.CONTENT_ITEM_TYPE)
                if (cleanCompany.isNotEmpty()) b.withValue(Organization.COMPANY, cleanCompany)
                if (cleanJobTitle.isNotEmpty()) b.withValue(Organization.TITLE, cleanJobTitle)
                ops.add(b.build())
            }
            if (cleanNote.isNotEmpty()) ops.add(insertRow(Note.CONTENT_ITEM_TYPE).withValue(Note.NOTE, cleanNote).build())
            if (cleanNick.isNotEmpty()) ops.add(insertRow(Nickname.CONTENT_ITEM_TYPE).withValue(Nickname.NAME, cleanNick).build())
            if (cleanAddr.isNotEmpty()) ops.add(insertRow(StructuredPostal.CONTENT_ITEM_TYPE).withValue(StructuredPostal.FORMATTED_ADDRESS, cleanAddr).build())
            if (cleanWeb.isNotEmpty()) ops.add(insertRow(Website.CONTENT_ITEM_TYPE).withValue(Website.URL, cleanWeb).build())
            for (g in groupIds) ops.add(insertRow(GroupMembership.CONTENT_ITEM_TYPE).withValue(GroupMembership.GROUP_ROW_ID, g).build())
            if (photo != null) ops.add(insertRow(Photo.CONTENT_ITEM_TYPE).withValue(Photo.PHOTO, photo).build())
        } else {
            val existing = HashMap<String, MutableList<ExistingDataRow>>()
            c.contentResolver.query(
                Data.CONTENT_URI,
                arrayOf(Data._ID, Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3, Data.DATA4),
                "${Data.RAW_CONTACT_ID}=?",
                arrayOf(rawId.toString()),
                "${Data._ID} ASC"
            )?.use {
                while (it.moveToNext()) {
                    val row = ExistingDataRow(
                        id = it.getLong(0),
                        mime = it.getString(1) ?: continue,
                        d1 = it.getString(2),
                        d2 = it.getInt(3),
                        d3 = it.getString(4),
                        d4 = it.getString(5)
                    )
                    existing.getOrPut(row.mime) { mutableListOf() }.add(row)
                }
            }

            // StructuredName: preserve given/family/prefix/suffix/phonetic when unchanged
            val nameRows = existing[StructuredName.CONTENT_ITEM_TYPE].orEmpty()
            val firstName = nameRows.firstOrNull()
            if (firstName == null) {
                if (cleanName.isNotEmpty()) ops.add(insertRow(StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, cleanName).build())
            } else if (cleanName.isEmpty()) {
                ops.add(deleteRow(firstName.id))
            } else if ((firstName.d1 ?: "").trim() != cleanName) {
                ops.add(updateRow(firstName.id).withValue(StructuredName.DISPLAY_NAME, cleanName).build())
            }

            // Phone: diff by canonical key, preserve custom labels & untouched rows
            val cc = Sahl.countryCode(c)
            val oldPhones = existing[Phone.CONTENT_ITEM_TYPE].orEmpty().toMutableList()
            for (p in phones) {
                val num = p.number.trim()
                if (num.isEmpty()) continue
                val key = LastCalledMatcher.canonicalKey(num, cc)
                val matchIdx = oldPhones.indexOfFirst { (it.d1 ?: "").trim() == num }
                    .takeIf { it >= 0 }
                    ?: oldPhones.indexOfFirst { key.isNotEmpty() && LastCalledMatcher.canonicalKey(it.d1 ?: "", cc) == key }
                if (matchIdx >= 0) {
                    val old = oldPhones.removeAt(matchIdx)
                    val sameNum = (old.d1 ?: "").trim() == num
                    val sameType = old.d2 == p.type
                    if (!sameNum || !sameType) {
                        val b = updateRow(old.id).withValue(Phone.NUMBER, num).withValue(Phone.TYPE, p.type)
                        if (sameType && !old.d3.isNullOrBlank()) b.withValue(Phone.LABEL, old.d3)
                        ops.add(b.build())
                    }
                } else {
                    ops.add(insertRow(Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, num).withValue(Phone.TYPE, p.type).build())
                }
            }
            for (old in oldPhones) ops.add(deleteRow(old.id))

            // Email: diff by address, preserve existing type & custom label
            val oldEmails = existing[Email.CONTENT_ITEM_TYPE].orEmpty().toMutableList()
            for (rawEmail in emails) {
                val addr = rawEmail.trim()
                if (addr.isEmpty()) continue
                val matchIdx = oldEmails.indexOfFirst { (it.d1 ?: "").trim().equals(addr, ignoreCase = true) }
                if (matchIdx >= 0) {
                    val old = oldEmails.removeAt(matchIdx)
                    if ((old.d1 ?: "").trim() != addr) {
                        ops.add(updateRow(old.id).withValue(Email.ADDRESS, addr).build())
                    }
                } else {
                    ops.add(insertRow(Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, addr).withValue(Email.TYPE, Email.TYPE_OTHER).build())
                }
            }
            for (old in oldEmails) ops.add(deleteRow(old.id))

            // Events: preserve birthday & custom event labels
            val oldEvents = existing[Event.CONTENT_ITEM_TYPE].orEmpty().toMutableList()
            val oldBdays = oldEvents.filter { it.d2 == Event.TYPE_BIRTHDAY }
            val oldOtherEvents = oldEvents.filter { it.d2 != Event.TYPE_BIRTHDAY }.toMutableList()
            val firstBday = oldBdays.firstOrNull()
            if (cleanBday.isEmpty()) {
                for (b in oldBdays) ops.add(deleteRow(b.id))
            } else if (firstBday == null) {
                ops.add(insertRow(Event.CONTENT_ITEM_TYPE).withValue(Event.START_DATE, cleanBday).withValue(Event.TYPE, Event.TYPE_BIRTHDAY).build())
            } else if ((firstBday.d1 ?: "").trim() != cleanBday) {
                ops.add(updateRow(firstBday.id).withValue(Event.START_DATE, cleanBday).build())
            }
            for (ev in events) {
                val dt = ev.date.trim()
                if (dt.isEmpty()) continue
                val matchIdx = oldOtherEvents.indexOfFirst { (it.d1 ?: "").trim() == dt && it.d2 == ev.type }
                if (matchIdx >= 0) {
                    val old = oldOtherEvents.removeAt(matchIdx)
                    if (!ev.label.isNullOrBlank() && ev.label != old.d3) {
                        ops.add(updateRow(old.id).withValue(Event.LABEL, ev.label).build())
                    }
                } else {
                    val b = insertRow(Event.CONTENT_ITEM_TYPE).withValue(Event.START_DATE, dt).withValue(Event.TYPE, ev.type)
                    if (!ev.label.isNullOrBlank()) b.withValue(Event.LABEL, ev.label)
                    ops.add(b.build())
                }
            }
            for (old in oldOtherEvents) ops.add(deleteRow(old.id))

            // Organization: update first row only so secondary orgs & extra columns are preserved
            val firstOrg = existing[Organization.CONTENT_ITEM_TYPE]?.firstOrNull()
            if (cleanCompany.isEmpty() && cleanJobTitle.isEmpty()) {
                if (firstOrg != null) ops.add(deleteRow(firstOrg.id))
            } else if (firstOrg == null) {
                val b = insertRow(Organization.CONTENT_ITEM_TYPE)
                if (cleanCompany.isNotEmpty()) b.withValue(Organization.COMPANY, cleanCompany)
                if (cleanJobTitle.isNotEmpty()) b.withValue(Organization.TITLE, cleanJobTitle)
                ops.add(b.build())
            } else if ((firstOrg.d1 ?: "").trim() != cleanCompany || (firstOrg.d4 ?: "").trim() != cleanJobTitle) {
                ops.add(updateRow(firstOrg.id)
                    .withValue(Organization.COMPANY, cleanCompany.ifEmpty { null })
                    .withValue(Organization.TITLE, cleanJobTitle.ifEmpty { null })
                    .build())
            }

            // Single-value fields: update first row only so secondary rows are preserved
            fun syncSingle(mime: String, colName: String, value: String) {
                val first = existing[mime]?.firstOrNull()
                if (value.isEmpty()) {
                    if (first != null) ops.add(deleteRow(first.id))
                } else if (first == null) {
                    ops.add(insertRow(mime).withValue(colName, value).build())
                } else if ((first.d1 ?: "").trim() != value) {
                    ops.add(updateRow(first.id).withValue(colName, value).build())
                }
            }
            syncSingle(Note.CONTENT_ITEM_TYPE, Note.NOTE, cleanNote)
            syncSingle(Nickname.CONTENT_ITEM_TYPE, Nickname.NAME, cleanNick)
            syncSingle(StructuredPostal.CONTENT_ITEM_TYPE, StructuredPostal.FORMATTED_ADDRESS, cleanAddr)
            syncSingle(Website.CONTENT_ITEM_TYPE, Website.URL, cleanWeb)

            // Groups: diff by group row id
            val oldGroups = existing[GroupMembership.CONTENT_ITEM_TYPE].orEmpty()
            val oldGroupIds = HashSet<Long>()
            for (g in oldGroups) {
                val gid = g.d1?.toLongOrNull()
                if (gid != null && gid in groupIds) oldGroupIds.add(gid)
                else ops.add(deleteRow(g.id))
            }
            for (gid in groupIds) if (gid !in oldGroupIds) {
                ops.add(insertRow(GroupMembership.CONTENT_ITEM_TYPE).withValue(GroupMembership.GROUP_ROW_ID, gid).build())
            }

            // Photo: replace if provided, delete if removePhoto requested, otherwise leave untouched
            val oldPhotos = existing[Photo.CONTENT_ITEM_TYPE].orEmpty()
            if (photo != null) {
                val firstPhoto = oldPhotos.firstOrNull()
                if (firstPhoto != null) {
                    ops.add(updateRow(firstPhoto.id).withValue(Photo.PHOTO, photo).build())
                } else {
                    ops.add(insertRow(Photo.CONTENT_ITEM_TYPE).withValue(Photo.PHOTO, photo).build())
                }
            } else if (removePhoto) {
                for (p in oldPhotos) ops.add(deleteRow(p.id))
            }
        }

        // Never delete rows from otherRawIds — preserving secondary raw contacts prevents silent data loss.
        return try {
            val res = if (ops.isNotEmpty()) {
                c.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            } else emptyArray()
            val raw = rawId ?: ContentUris.parseId(res[0].uri!!)
            var cid: Long? = null
            c.contentResolver.query(ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw),
                arrayOf(RawContacts.CONTACT_ID), null, null, null)?.use { if (it.moveToFirst()) cid = it.getLong(0) }
            Sahl.announce(c, Sahl.EVENT_CONTACTS_CHANGED)
            cid
        } catch (e: Exception) { null }
    }
}
