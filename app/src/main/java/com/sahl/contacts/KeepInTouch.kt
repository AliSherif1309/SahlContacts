package com.sahl.contacts

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONObject

/** "Keep in touch" reminders (صلة الرحم / VIP check-ins). */
object KeepInTouch {
    private fun prefs(c: Context) = Sahl.prefs(c)

    private fun map(c: Context, key: String): JSONObject =
        try { JSONObject(prefs(c).getString(key, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    fun cadence(c: Context, contactId: Long): Int = map(c, "kit_days").optInt(contactId.toString(), 0)

    fun setCadence(c: Context, contactId: Long, days: Int) {
        val j = map(c, "kit_days")
        if (days <= 0) j.remove(contactId.toString()) else j.put(contactId.toString(), days)
        prefs(c).edit().putString("kit_days", j.toString()).apply()
    }

    fun checkOverdue(c: Context) {
        val daysMap = map(c, "kit_days")
        if (daysMap.length() == 0) return
        val sentMap = map(c, "kit_sent")
        val now = System.currentTimeMillis()
        val w = Sahl.wrap(c)
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        var channelReady = false

        val keys = daysMap.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = k.toLongOrNull() ?: continue
            val days = daysMap.optInt(k, 0)
            if (days <= 0) continue
            val lastNotif = sentMap.optLong(k, 0L)
            if (now - lastNotif < 3L * 86_400_000L) continue
            val f = try { Repo.full(c, id, false) } catch (e: Exception) { null } ?: continue
            val nums = f.phones.map { it.number }
            if (nums.isEmpty()) continue
            val lastCall = Union.history(c, nums, 1).maxOfOrNull { it.date } ?: 0L
            val lastMsg = Union.messages(c, nums, 1).maxOfOrNull { it.date } ?: 0L
            val lastContact = maxOf(lastCall, lastMsg)
            if (lastContact > 0L && now - lastContact <= days.toLong() * 86_400_000L) continue

            if (!channelReady) {
                nm.createNotificationChannel(Sahl.chimeChannel(c, "keep_in_touch_chime", w.getString(R.string.keep_in_touch), NotificationManager.IMPORTANCE_DEFAULT))
                channelReady = true
            }
            val open = PendingIntent.getActivity(c, (40_000 + id).toInt(),
                Intent(c, DetailActivity::class.java).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val title = w.getString(R.string.checkin_overdue, f.name)
            val sub = w.getString(R.string.checkin_overdue_sub, days)
            nm.notify((40_000 + id).toInt(), SahlNotif.applyCard(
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
        prefs(c).edit().putString("kit_sent", sentMap.toString()).apply()
    }
}
