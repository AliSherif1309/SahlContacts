package com.sahl.contacts

import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentProviderOperation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.ContactsContract
import android.provider.ContactsContract.AggregationExceptions
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.view.View
import android.widget.RemoteViews
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Hidden contacts: only shown in Sahl Contacts after fingerprint / screen-lock check. */
object Vault {
    private var unlockedUntil = 0L

    fun hidden(c: Context): Set<String> = Sahl.prefs(c).getStringSet("hidden", null)?.toSet() ?: emptySet()
    fun isHidden(c: Context, lookup: String) = lookup.isNotEmpty() && lookup in hidden(c)
    fun set(c: Context, lookup: String, on: Boolean) {
        if (lookup.isEmpty()) return
        val s = hidden(c).toMutableSet()
        if (on) s.add(lookup) else s.remove(lookup)
        Sahl.prefs(c).edit().putStringSet("hidden", s).apply()
    }

    fun unlocked() = System.currentTimeMillis() < unlockedUntil
    fun lock() { unlockedUntil = 0L }

    fun unlock(a: Activity, ok: () -> Unit) {
        val grant = { unlockedUntil = System.currentTimeMillis() + 5 * 60_000L; ok() }
        if (Build.VERSION.SDK_INT < 28) { grant(); return }
        unlockApi28(a, grant)
    }

    @android.annotation.TargetApi(28)
    private fun unlockApi28(a: Activity, grant: () -> Unit) {
        val b = BiometricPrompt.Builder(a).setTitle(a.getString(R.string.unlock_hidden))
        if (Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else if (Build.VERSION.SDK_INT == 29) {
            @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        } else {
            b.setNegativeButton(a.getString(R.string.cancel), a.mainExecutor) { _, _ -> }
        }
        try {
            b.build().authenticate(CancellationSignal(), a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { grant() }
            })
        } catch (e: Exception) { }
    }
}

/** Daily birthday check at about 9 AM. */
object Birthdays {
    const val ACTION_DAILY_CHECK = "com.sahl.contacts.ACTION_DAILY_CHECK"

    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            c, 7,
            Intent(c, BirthdayReceiver::class.java).setAction(ACTION_DAILY_CHECK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        var t = ZonedDateTime.now().withHour(9).withMinute(0).withSecond(0)
        if (t.isBefore(ZonedDateTime.now())) t = t.plusDays(1)
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, t.toInstant().toEpochMilli(), AlarmManager.INTERVAL_DAY, pi)
    }

    fun enabled(c: Context) = Sahl.prefs(c).getBoolean("bday", true)

    /** contactId -> name for today's birthdays. */
    fun today(c: Context): Map<Long, String> {
        val now = LocalDate.now()
        val out = LinkedHashMap<Long, String>()
        c.contentResolver.query(Data.CONTENT_URI, arrayOf(Data.CONTACT_ID, Data.DISPLAY_NAME, Event.START_DATE),
            "${Data.MIMETYPE}=? AND ${Event.TYPE}=?", arrayOf(Event.CONTENT_ITEM_TYPE, Event.TYPE_BIRTHDAY.toString()), null)?.use {
            while (it.moveToNext()) {
                val parsed = Norm.parseDate(it.getString(2) ?: continue) ?: continue
                if (parsed.second == now.monthValue && parsed.third == now.dayOfMonth)
                    out[it.getLong(0)] = it.getString(1) ?: ""
            }
        }
        return out
    }
}

class BirthdayReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val action = intent.action
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Birthdays.schedule(ctx); FavWidget.refresh(ctx); return
        }
        if (action != Birthdays.ACTION_DAILY_CHECK) return
        Updater.dailyCheck(ctx)
        val pending = goAsync()
        Thread {
            try {
                try { AutoBackup.runIfDue(ctx, blocking = true) } catch (e: Exception) { }
                try { KeepInTouch.checkOverdue(ctx) } catch (e: Exception) { }
                if (!Birthdays.enabled(ctx)) return@Thread
                val c = Sahl.wrap(ctx)
                val list = try { Birthdays.today(ctx) } catch (e: Exception) { emptyMap() }
                if (list.isNotEmpty()) {
                    val nm = ctx.getSystemService(NotificationManager::class.java)
                    nm.createNotificationChannel(Sahl.chimeChannel(ctx, "birthdays_chime", c.getString(R.string.birthdays), NotificationManager.IMPORTANCE_DEFAULT))
                    val locales = c.resources.configuration.locales
                    val locale = if (locales.isEmpty) Locale.getDefault() else locales[0]
                    val todayLabel = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                        .withLocale(locale)
                        .format(LocalDate.now())
                    val pill = c.getString(R.string.birthday)
                    val wish = c.getString(R.string.birthday_wish)
                    for ((id, name) in list) {
                        val open = PendingIntent.getActivity(ctx, id.toInt(),
                            Intent(ctx, DetailActivity::class.java).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                        val title = c.getString(R.string.birthday_today, name)
                        nm.notify(10_000 + id.toInt(), SahlNotif.applyCard(
                            ctx,
                            Notification.Builder(ctx, "birthdays_chime"),
                            pill = pill,
                            title = title,
                            message = wish,
                            meta = todayLabel
                        )
                            .setContentTitle(title)
                            .setContentText(wish)
                            .setContentIntent(open).setAutoCancel(true).build())
                    }
                }
            } finally { pending.finish() }
        }.start()
    }
}

/** Home-screen widget: 4 to 8 favorites with photos, resizable, tap action configurable. */
class FavWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) { refresh(ctx) }
    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        refresh(ctx)
    }

    companion object {
        private val slots = intArrayOf(R.id.f0, R.id.f1, R.id.f2, R.id.f3, R.id.f4, R.id.f5, R.id.f6, R.id.f7)
        private val circles = intArrayOf(R.id.c0, R.id.c1, R.id.c2, R.id.c3, R.id.c4, R.id.c5, R.id.c6, R.id.c7)
        private val photos = intArrayOf(R.id.p0, R.id.p1, R.id.p2, R.id.p3, R.id.p4, R.id.p5, R.id.p6, R.id.p7)
        private val names = intArrayOf(R.id.n0, R.id.n1, R.id.n2, R.id.n3, R.id.n4, R.id.n5, R.id.n6, R.id.n7)

        private fun decodeAvatar(ctx: Context, uriStr: String): Bitmap? {
            return try {
                val uri = Uri.parse(uriStr)
                val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, opts)
                }
                var sample = 1
                val maxSide = maxOf(opts.outWidth, opts.outHeight)
                if (maxSide > 0) while (maxSide / sample > 160) sample *= 2
                val raw = ctx.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(
                        it,
                        null,
                        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                } ?: return null
                circleBitmap(raw, ctx.getColor(R.color.gold))
            } catch (_: Exception) { null }
        }

        private fun circleBitmap(src: Bitmap, ringColor: Int): Bitmap {
            val size = minOf(src.width, src.height)
            val x = (src.width - size) / 2
            val y = (src.height - size) / 2
            val sq = Bitmap.createBitmap(src, x, y, size, size)
            val target = 128.coerceAtMost(size)
            val scaled = if (size > target) Bitmap.createScaledBitmap(sq, target, target, true) else sq
            val out = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(out)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            val half = target / 2f
            canvas.drawCircle(half, half, half, paint)
            paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(scaled, 0f, 0f, paint)
            val ringPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = target * 0.04f
                color = ringColor
            }
            canvas.drawCircle(half, half, half - ringPaint.strokeWidth / 2f, ringPaint)
            return out
        }

        fun refresh(ctx: Context) {
            val app = ctx.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(ComponentName(app, FavWidget::class.java))
            if (ids.isEmpty()) return
            Sahl.bg {
                val hidden = if (Vault.unlocked()) emptySet() else Vault.hidden(app)
                val favs = try { Repo.favorites(app, hidden, limit = 8) }
                catch (_: Exception) { emptyList() }
                val action = Sahl.prefs(app).getString("widget_action", "call") ?: "call"
                val cc = Sahl.countryCode(app)
                val piFlags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

                for (wid in ids) {
                    val opts = mgr.getAppWidgetOptions(wid)
                    val tall = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) >= 110
                    val maxSlots = if (tall) 8 else 4
                    val rv = RemoteViews(app.packageName, R.layout.widget_fav)
                    val hasFavs = favs.isNotEmpty()
                    rv.setViewVisibility(R.id.row1, if (hasFavs) View.VISIBLE else View.GONE)
                    rv.setViewVisibility(R.id.row2, if (tall && favs.size > 4) View.VISIBLE else View.GONE)
                    rv.setViewVisibility(R.id.empty, if (hasFavs) View.GONE else View.VISIBLE)

                    for (i in 0 until 8) {
                        val p = if (i < maxSlots) favs.getOrNull(i) else null
                        if (p == null) {
                            rv.setViewVisibility(slots[i], View.INVISIBLE)
                            continue
                        }
                        rv.setViewVisibility(slots[i], View.VISIBLE)
                        rv.setTextViewText(names[i], p.name.substringBefore(' '))
                        val bmp = p.photo?.let { decodeAvatar(app, it) }
                        if (bmp != null) {
                            rv.setImageViewBitmap(photos[i], bmp)
                            rv.setViewVisibility(photos[i], View.VISIBLE)
                            rv.setViewVisibility(circles[i], View.GONE)
                        } else {
                            rv.setViewVisibility(photos[i], View.GONE)
                            rv.setViewVisibility(circles[i], View.VISIBLE)
                            rv.setTextViewText(circles[i], p.section.let { s -> if (s == "#") p.name.take(1) else s })
                        }
                        val num = p.numbers.firstOrNull()
                        val tapIntent = when {
                            action == "whatsapp" && num != null -> Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${Norm.international(num, cc)}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            action == "call" && num != null -> if (Union.hasPhone(app))
                                Intent("com.sahl.phone.action.CALL").setPackage("com.sahl.phone").putExtra("number", num).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                else Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(num))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            else -> Intent(app, DetailActivity::class.java).putExtra("id", p.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        rv.setOnClickPendingIntent(
                            slots[i],
                            PendingIntent.getActivity(app, wid * 16 + i, tapIntent, piFlags)
                        )
                    }
                    val openApp = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    rv.setOnClickPendingIntent(
                        R.id.empty,
                        PendingIntent.getActivity(app, wid * 16 + 15, openApp, piFlags)
                    )
                    mgr.updateAppWidget(wid, rv)
                }
            }
        }
    }
}

/** Finds and links duplicate contacts (Android's own non-destructive "link" merge). */
object Dupes {
    fun find(people: List<Person>, defaultCc: String = "974"): List<List<Person>> {
        val parent = IntArray(people.size) { it }
        fun root(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        fun join(a: Int, b: Int) { parent[root(a)] = root(b) }
        val byKey = HashMap<String, Int>()
        people.forEachIndexed { i, p ->
            val keys = p.numbers.map { "t" + LastCalledMatcher.canonicalKey(it, defaultCc) }.filter { it.length >= 8 } +
                (if (p.key.any { ch -> ch.isLetter() }) listOf("n" + p.key.trim()) else emptyList())
            for (k in keys) { val j = byKey[k]; if (j == null) byKey[k] = i else join(i, j) }
        }
        return people.indices.groupBy { root(it) }.values.filter { it.size > 1 }.map { g -> g.map { people[it] } }
    }

    private fun rawIds(c: Context, contactId: Long): List<Long> {
        val out = ArrayList<Long>()
        c.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID),
            "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0", arrayOf(contactId.toString()), null)?.use {
            while (it.moveToNext()) out.add(it.getLong(0))
        }
        return out
    }

    fun merge(c: Context, group: List<Person>): Boolean {
        val raws = group.flatMap { rawIds(c, it.id) }
        if (raws.size < 2) return false
        val ops = ArrayList<ContentProviderOperation>()
        for (r in raws.drop(1)) ops.add(ContentProviderOperation.newUpdate(AggregationExceptions.CONTENT_URI)
            .withValue(AggregationExceptions.TYPE, AggregationExceptions.TYPE_KEEP_TOGETHER)
            .withValue(AggregationExceptions.RAW_CONTACT_ID1, raws[0])
            .withValue(AggregationExceptions.RAW_CONTACT_ID2, r).build())
        return try {
            c.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            Sahl.announce(c, Sahl.EVENT_CONTACTS_CHANGED); true
        } catch (e: Exception) { false }
    }
}

/** QR code of a contact (MECARD) — any phone camera can scan it to add the contact. */
object Qr {
    private fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(":", "\\:").replace(",", "\\,")

    fun mecard(f: Full): String = buildString {
        append("MECARD:N:").append(esc(f.name)).append(';')
        for (p in f.phones) append("TEL:").append(esc(p.number)).append(';')
        for (e in f.emails) append("EMAIL:").append(esc(e)).append(';')
        if (!f.company.isNullOrBlank()) append("ORG:").append(esc(f.company)).append(';')
        append(';')
    }

    fun bitmap(text: String, size: Int): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
            mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (m[x, y]) 0xFF0A231D.toInt() else 0xFFFFFFFF.toInt()
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }
}
