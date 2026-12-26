package com.sahl.contacts

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract.Contacts
import org.json.JSONObject

/** "Keep in touch" reminders (صلة الرحم / VIP check-ins), keyed by stable lookup key. */
object KeepInTouch {
    private const val DAY_MS = 86_400_000L
    private const val COOLDOWN_MS = 3L * DAY_MS

    data class VipRow(
        val lookup: String,
        val name: String,
        val phone: String,
        val cadenceDays: Int,
        val lastContactMs: Long,
        val enabledAtMs: Long
    )

    private fun prefs(c: Context) = Sahl.prefs(c)

    private fun map(c: Context, key: String): JSONObject =
        try { JSONObject(prefs(c).getString(key, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }

    /** Migrates legacy contactId-keyed preferences to stable lookup keys once. */
    @Synchronized
    fun migrateIfNeeded(c: Context) {
        val p = prefs(c)
        if (p.getBoolean("kit_migrated_v2", false)) return
        val oldDays = map(c, "kit_days")
        val oldSent = map(c, "kit_sent")
        if (oldDays.length() > 0) {
            val newDays = map(c, "kit_lookup_days")
            val newSent = map(c, "kit_lookup_sent")
            val newEnabled = map(c, "kit_lookup_enabled_at")
            val now = System.currentTimeMillis()
            val keys = oldDays.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val id = k.toLongOrNull() ?: continue
                val d = oldDays.optInt(k, 0)
                if (d <= 0) continue
                val f = try { Repo.full(c, id, false) } catch (_: Exception) { null } ?: continue
                val lk = f.lookup.takeIf { it.isNotEmpty() } ?: f.phones.firstOrNull()?.number ?: continue
                if (!newDays.has(lk)) newDays.put(lk, d)
                if (oldSent.has(k) && !newSent.has(lk)) newSent.put(lk, oldSent.optLong(k, 0L))
                if (!newEnabled.has(lk)) newEnabled.put(lk, now)
            }
            p.edit()
                .putString("kit_lookup_days", newDays.toString())
                .putString("kit_lookup_sent", newSent.toString())
                .putString("kit_lookup_enabled_at", newEnabled.toString())
                .putBoolean("kit_migrated_v2", true)
                .apply()
        } else {
            p.edit().putBoolean("kit_migrated_v2", true).apply()
        }
    }

    /** Pure logic determining whether a VIP check-in reminder should fire. */
    fun isOverdue(
        nowMs: Long,
        cadenceDays: Int,
        lastContactMs: Long,
        enabledAtMs: Long,
        lastNotifMs: Long
    ): Boolean {
        if (cadenceDays <= 0) return false
        if (lastNotifMs > 0L && nowMs - lastNotifMs < COOLDOWN_MS) return false
        val windowMs = cadenceDays.toLong() * DAY_MS
        if (lastContactMs > 0L) return nowMs - lastContactMs > windowMs
        // Never spam immediately when a reminder is first enabled with no recorded contact history
        if (enabledAtMs > 0L && nowMs - enabledAtMs < windowMs) return false
        return true
    }

    private fun stableKey(lookup: String, fallbackId: Long): String =
        lookup.takeIf { it.isNotBlank() } ?: "id:$fallbackId"

    fun cadence(c: Context, lookup: String, fallbackId: Long = 0L): Int {
        migrateIfNeeded(c)
        val daysMap = map(c, "kit_lookup_days")
        val k = stableKey(lookup, fallbackId)
        return daysMap.optInt(k, if (fallbackId > 0L) daysMap.optInt("id:$fallbackId", 0) else 0)
    }

    fun cadence(c: Context, contactId: Long): Int = cadence(c, "", contactId)

    fun setCadence(c: Context, lookup: String, fallbackId: Long, days: Int) {
        migrateIfNeeded(c)
        val k = stableKey(lookup, fallbackId)
        val daysMap = map(c, "kit_lookup_days")
        val enabledMap = map(c, "kit_lookup_enabled_at")
        val sentMap = map(c, "kit_lookup_sent")
        if (days <= 0) {
            daysMap.remove(k)
            enabledMap.remove(k)
            sentMap.remove(k)
        } else {
            daysMap.put(k, days)
            enabledMap.put(k, System.currentTimeMillis())
        }
        prefs(c).edit()
            .putString("kit_lookup_days", daysMap.toString())
            .putString("kit_lookup_enabled_at", enabledMap.toString())
            .putString("kit_lookup_sent", sentMap.toString())
            .apply()
    }

    fun setCadence(c: Context, contactId: Long, days: Int) = setCadence(c, "", contactId, days)

    /** Records a manual check-in (e.g. WhatsApp or in-person visit) right now. */
    fun checkInNow(c: Context, lookup: String, fallbackId: Long = 0L) {
        migrateIfNeeded(c)
        val k = stableKey(lookup, fallbackId)
        val checkins = map(c, "kit_lookup_checkin")
        checkins.put(k, System.currentTimeMillis())
        val sentMap = map(c, "kit_lookup_sent")
        sentMap.remove(k)
        prefs(c).edit()
            .putString("kit_lookup_checkin", checkins.toString())
            .putString("kit_lookup_sent", sentMap.toString())
            .apply()
    }

    private fun resolveContactId(c: Context, key: String): Long? {
        if (key.startsWith("id:")) return key.removePrefix("id:").toLongOrNull()
        return try {
            c.contentResolver.query(
                Uri.withAppendedPath(Contacts.CONTENT_LOOKUP_URI, key),
                arrayOf(Contacts._ID),
                null, null, null
            )?.use { if (it.moveToFirst()) it.getLong(0) else null }
        } catch (_: Exception) { null }
    }

    fun listVips(c: Context): List<VipRow> {
        migrateIfNeeded(c)
        val daysMap = map(c, "kit_lookup_days")
        if (daysMap.length() == 0) return emptyList()
        val enabledMap = map(c, "kit_lookup_enabled_at")
        val checkinMap = map(c, "kit_lookup_checkin")
        val out = ArrayList<VipRow>()
        val keys = daysMap.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val days = daysMap.optInt(k, 0)
            if (days <= 0) continue
            val cid = resolveContactId(c, k) ?: continue
            val f = try { Repo.full(c, cid, false) } catch (_: Exception) { null } ?: continue
            val nums = f.phones.map { it.number }
            val lastCall = Union.history(c, nums, 1).maxOfOrNull { it.date } ?: 0L
            val lastMsg = Union.messages(c, nums, 1).maxOfOrNull { it.date } ?: 0L
            val manualCheckin = checkinMap.optLong(k, 0L)
            val lastContact = maxOf(lastCall, lastMsg, manualCheckin)
            out.add(VipRow(f.lookup.ifEmpty { k }, f.name, nums.firstOrNull().orEmpty(), days, lastContact, enabledMap.optLong(k, 0L)))
        }
        return out
    }

    fun checkOverdue(c: Context) {
        migrateIfNeeded(c)
        val daysMap = map(c, "kit_lookup_days")
        if (daysMap.length() == 0) return
        val sentMap = map(c, "kit_lookup_sent")
        val enabledMap = map(c, "kit_lookup_enabled_at")
        val checkinMap = map(c, "kit_lookup_checkin")
        val now = System.currentTimeMillis()
        val w = Sahl.wrap(c)
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        var channelReady = false

        val keys = daysMap.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val days = daysMap.optInt(k, 0)
            if (days <= 0) continue
            val cid = resolveContactId(c, k) ?: continue
            val f = try { Repo.full(c, cid, false) } catch (_: Exception) { null } ?: continue
            val nums = f.phones.map { it.number }
            val lastCall = if (nums.isEmpty()) 0L else (Union.history(c, nums, 1).maxOfOrNull { it.date } ?: 0L)
            val lastMsg = if (nums.isEmpty()) 0L else (Union.messages(c, nums, 1).maxOfOrNull { it.date } ?: 0L)
            val manualCheckin = checkinMap.optLong(k, 0L)
            val lastContact = maxOf(lastCall, lastMsg, manualCheckin)
            val enabledAt = enabledMap.optLong(k, 0L)
            val lastNotif = sentMap.optLong(k, 0L)

            if (!isOverdue(now, days, lastContact, enabledAt, lastNotif)) continue

            if (!channelReady) {
                nm.createNotificationChannel(Sahl.chimeChannel(c, "keep_in_touch_chime", w.getString(R.string.keep_in_touch), NotificationManager.IMPORTANCE_DEFAULT))
                channelReady = true
            }
            val open = PendingIntent.getActivity(c, (40_000 + cid).toInt(),
                Intent(c, DetailActivity::class.java).putExtra("id", cid).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val title = w.getString(R.string.checkin_overdue, f.name)
            val sub = w.getString(R.string.checkin_overdue_sub, days)
            nm.notify((40_000 + cid).toInt(), SahlNotif.applyCard(
                c,
                Notification.Builder(c, "keep_in_touch_chime"),
                pill = w.getString(R.string.keep_in_touch),
                title = title,
                message = sub
            )
                .setContentTitle(title)
                .setContentText(sub)
                .setContentIntent(open).setAutoCancel(true).build())
            sentMap.put(k, now)
        }
        prefs(c).edit().putString("kit_lookup_sent", sentMap.toString()).apply()
    }
}
