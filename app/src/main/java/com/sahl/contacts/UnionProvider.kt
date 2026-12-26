package com.sahl.contacts

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup

/**
 * Sahl Union — lets other Sahl apps (same signing key only) ask Sahl Contacts:
 *   content://com.sahl.contacts.union/lookup/<number>  -> name, lookup, photo, starred
 *   content://com.sahl.contacts.union/favorites          -> id, name, number, photo
 *   content://com.sahl.contacts.union/vips               -> lookup, name, phone, cadence_days, last_contact_ms, enabled_at_ms
 */
class UnionProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       args: Array<out String>?, sort: String?): Cursor? {
        val c = context ?: return null
        val seg = uri.pathSegments
        return try {
            when (seg.firstOrNull()) {
                "lookup" -> {
                    val out = MatrixCursor(arrayOf("name", "lookup", "photo", "starred"))
                    val number = seg.getOrNull(1) ?: return out
                    c.contentResolver.query(Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                        arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.LOOKUP_KEY, PhoneLookup.PHOTO_THUMBNAIL_URI, PhoneLookup.STARRED),
                        null, null, null)?.use {
                        if (it.moveToFirst()) out.addRow(arrayOf(it.getString(0), it.getString(1), it.getString(2), it.getInt(3)))
                    }
                    out
                }
                "favorites" -> {
                    val out = MatrixCursor(arrayOf("id", "name", "number", "photo"))
                    val hidden = if (Vault.unlocked()) emptySet() else Vault.hidden(c)
                    for (p in Repo.favorites(c, hidden)) out.addRow(arrayOf(p.id, p.name, p.numbers.firstOrNull(), p.photo))
                    out
                }
                "vips" -> {
                    val out = MatrixCursor(arrayOf("lookup", "name", "phone", "cadence_days", "last_contact_ms", "enabled_at_ms"))
                    val hidden = if (Vault.unlocked()) emptySet() else Vault.hidden(c)
                    for (v in KeepInTouch.listVips(c)) {
                        if (v.lookup in hidden) continue
                        out.addRow(arrayOf<Any?>(v.lookup, v.name, v.phone, v.cadenceDays, v.lastContactMs, v.enabledAtMs))
                    }
                    out
                }
                "hidden" -> {
                    val out = MatrixCursor(arrayOf("lookup"))
                    if (!Vault.unlocked()) for (k in Vault.hidden(c)) out.addRow(arrayOf(k))
                    out
                }
                // Sahl Search: content://com.sahl.contacts.union/search?q=...
                "search" -> {
                    val out = MatrixCursor(arrayOf("kind", "title", "subtitle", "date", "action", "key", "value", "package"))
                    val q = uri.getQueryParameter("q") ?: return out
                    val words = Norm.text(q).split(' ').filter { it.isNotBlank() }
                    val dq = Norm.digits(q)
                    if (words.isEmpty()) return out
                    val hidden = if (Vault.unlocked()) emptySet() else Vault.hidden(c)
                    for (p in Repo.list(c)) {
                        if (out.count >= 15) break
                        if (p.lookup in hidden) continue
                        val matchedText = words.all { w -> p.key.contains(w) || p.searchBlob.contains(w) }
                        if (matchedText || (dq.length >= 3 && p.digits.contains(dq)))
                            out.addRow(arrayOf<Any>("contact", p.name, p.numbers.firstOrNull() ?: "", 0L, "com.sahl.contacts.action.OPEN", "id", p.id.toString(), c.packageName))
                    }
                    out
                }
                else -> null
            }
        } catch (e: Exception) { null }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int {
        val c = context ?: return 0
        return try {
            when (uri.pathSegments.firstOrNull()) {
                "star" -> {
                    val id = uri.pathSegments.getOrNull(1)?.toLongOrNull() ?: return 0
                    val on = (values?.getAsInteger("starred") ?: 0) == 1
                    Repo.setStar(c, id, on)
                    FavWidget.refresh(c)
                    Sahl.announce(c, Sahl.EVENT_CONTACTS_CHANGED)
                    1
                }
                "append_note" -> {
                    val id = uri.pathSegments.getOrNull(1)?.toLongOrNull() ?: return 0
                    val added = values?.getAsString("note")?.trim()?.takeIf { it.isNotEmpty() } ?: return 0
                    if (Repo.appendNote(c, id, added)) 1 else 0
                }
                else -> 0
            }
        } catch (e: Exception) { 0 }
    }
}
