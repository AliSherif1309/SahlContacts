package com.sahl.contacts

import android.app.Dialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

class DetailActivity : SahlActivity() {
    private var id = 0L
    private var showAll = false
    private lateinit var root: LinearLayout
    private var currentStarred = false
    private var starBtnIcon: ImageView? = null

    private data class Loaded(
        val full: Full?,
        val photo: Bitmap?,
        val calls: List<Union.CallRow>,
        val texts: List<Union.MsgRow>,
        val groupNames: List<String>,
        val lastCalled: LastCalledMatcher.LastCalledMatch?
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getLongExtra("id", 0L).takeIf { it != 0L } ?: (intent.getStringExtra("id")?.toLongOrNull() ?: 0L)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        val photoReq = px(160)
        runBg(
            work = {
                val f = try { Repo.full(this, id, false) } catch (_: Exception) { null }
                val photo = if (f != null) Thumbs.decodeContactPhoto(this, id, photoReq) else null
                val calls = if (f == null) emptyList() else Union.history(this, f.phones.map { it.number }, 30)
                val texts = if (f == null) emptyList() else Union.messages(this, f.phones.map { it.number }, 30)
                val groupNames = try {
                    if (f == null || f.groupIds.isEmpty()) emptyList()
                    else Repo.groups(this).filter { (_, ids) -> ids.any { it in f.groupIds } }.keys.toList()
                } catch (_: Exception) { emptyList() }
                val lastCalled = if (f == null || f.phones.isEmpty()) null
                else LastCalledMatcher.findMostRecent(this, f.phones.map { it.number }, calls)
                Loaded(f, photo, calls, texts, groupNames, lastCalled)
            },
            onUi = { data ->
                if (data.full == null) finish()
                else build(data.full, data.photo, data.calls, data.texts, data.groupNames, data.lastCalled)
            }
        )
    }

    private fun build(
        f: Full,
        photo: Bitmap?,
        calls: List<Union.CallRow>,
        msgs: List<Union.MsgRow>,
        groupNames: List<String>,
        lastCalled: LastCalledMatcher.LastCalledMatch?
    ) {
        root.removeAllViews()
        currentStarred = f.starred
        val starBtn = iconButton(
            if (currentStarred) R.drawable.ic_star else R.drawable.ic_star_border,
            0, col(R.color.text), 44, 22
        ) {
            val next = !currentStarred
            currentStarred = next
            starBtnIcon?.setImageResource(if (next) R.drawable.ic_star else R.drawable.ic_star_border)
            runBg {
                Repo.setStar(this, f.id, next)
                FavWidget.refresh(this)
            }
        }
        starBtnIcon = starBtn.getChildAt(0) as? ImageView
        root.addView(header("", true, listOf(
            starBtn to {},
            R.drawable.ic_edit to { startActivity(Intent(this, EditActivity::class.java).putExtra("id", f.id)) },
            R.drawable.ic_more to { menu(f) }
        )))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(4), px(16), px(36))
        }
        root.addView(
            ScrollView(this).apply { addView(body); isVerticalScrollBarEnabled = false },
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        // ── Profile Header Card ──
        val heroCard = borderedCard().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(16), px(20), px(16), px(16))
        }

        // Avatar with subtle gold ring
        val ring = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0)
                setStroke(px(2), col(R.color.gold))
            }
            setPadding(px(3), px(3), px(3), px(3))
        }
        val (av, iv, letter) = avatar(104)
        av.background = oval(avatarColor(f.name))
        letter.text = Norm.section(f.name).let { if (it == "#") f.name.take(1) else it }
        if (photo != null) { iv.setImageBitmap(photo); letter.visibility = View.GONE }
        ring.addView(av, FrameLayout.LayoutParams(px(104), px(104), Gravity.CENTER))
        heroCard.addView(ring, LinearLayout.LayoutParams(px(110), px(110)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        // Name
        heroCard.addView(text(f.name, 25f, col(R.color.text), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(12), 0, px(4))
            setLineSpacing(px(4).toFloat(), 1f)
            if (Build.VERSION.SDK_INT >= 28) isFallbackLineSpacing = true
        })

        // Org / Job title subtitle
        val orgSub = listOfNotNull(
            f.jobTitle?.takeIf { it.isNotBlank() },
            f.company?.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        if (orgSub.isNotEmpty()) {
            heroCard.addView(text(orgSub, 14f, col(R.color.sub)).apply {
                gravity = Gravity.CENTER
                setPadding(0, px(2), 0, px(4))
            })
        }

        // Country & Hidden badges
        val first = f.phones.firstOrNull()?.number
        val primaryCountry = first?.let { Countries.of(it, Sahl.countryCode(this), rtl) }
        val isHidden = Vault.isHidden(this, f.lookup)
        if (primaryCountry != null || isHidden) {
            val badgeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, px(4), 0, px(2))
            }
            if (primaryCountry != null) {
                badgeRow.addView(badge(primaryCountry, col(R.color.emerald), col(R.color.tonal), col(R.color.line)),
                    LinearLayout.LayoutParams(-2, -2).apply { if (isHidden) marginEnd = px(6) })
            }
            if (isHidden) {
                badgeRow.addView(badge(getString(R.string.hidden_short), col(R.color.emerald), col(R.color.tonal), col(R.color.gold)))
            }
            heroCard.addView(badgeRow)
        }

        // Smart summary: how often you talk
        if (calls.isNotEmpty()) {
            heroCard.addView(text(getString(R.string.talk_summary, calls.size, relDay(calls.first().date)), 12.5f, col(R.color.emerald), true).apply {
                gravity = Gravity.CENTER
                setPadding(0, px(6), 0, 0)
            })
        }

        // Compact horizontal action bar: Call, SMS, WhatsApp, Email, Share
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, px(16), 0, px(2))
        }
        fun action(ic: Int, labelRes: Int, enabled: Boolean, go: () -> Unit) {
            val b = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                alpha = if (enabled) 1f else 0.38f
            }
            val btn = iconButton(ic, col(R.color.tonal), col(R.color.emerald), 48, 21) { if (enabled) go() }
            if (!enabled) { btn.isClickable = false; btn.isFocusable = false }
            b.addView(btn)
            b.addView(text(getString(labelRes), 11.5f, col(R.color.text)).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(px(2), px(5), px(2), 0)
            })
            actions.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val lastCalledLabel = lastCalled?.let { LastCalledMatcher.formatLabel(this, it.date) }
        fun heroPhoneAction(titleRes: Int, iconRes: Int, go: (String) -> Unit) {
            if (f.phones.size == 1) go(first!!)
            else numberSheet(
                title = getString(titleRes),
                iconRes = iconRes,
                items = f.phones.map { p -> "${p.number} · ${typeLabel(p.type)}" to { go(p.number) } },
                highlightedIndex = lastCalled?.index ?: -1,
                highlightLabel = lastCalledLabel
            )
        }
        action(R.drawable.ic_call, R.string.call, first != null) { heroPhoneAction(R.string.call, R.drawable.ic_call) { Union.call(this, it) } }
        action(R.drawable.ic_chat, R.string.message, first != null) { heroPhoneAction(R.string.message, R.drawable.ic_chat) { Union.sms(this, it) } }
        action(R.drawable.ic_whatsapp, R.string.whatsapp, first != null) { heroPhoneAction(R.string.whatsapp, R.drawable.ic_whatsapp) { Actions.whatsapp(this, it) } }
        action(R.drawable.ic_mail, R.string.email, f.emails.isNotEmpty()) {
            if (f.emails.size == 1) Actions.email(this, f.emails[0])
            else sheet(getString(R.string.email), f.emails.map { e ->
                Triple(R.drawable.ic_mail, e) { Actions.email(this, e) }
            })
        }
        action(R.drawable.ic_share, R.string.share, true) { Actions.share(this, f.lookup) }
        heroCard.addView(actions, LinearLayout.LayoutParams(-1, -2))
        body.addView(heroCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })

        // ── Numbers & Emails Card ──
        if (f.phones.isNotEmpty() || f.emails.isNotEmpty()) {
            val contactCard = section(body)
            var rowCount = 0
            f.phones.forEachIndexed { idx, p ->
                val isLastCalled = lastCalled?.index == idx
                if (rowCount++ > 0) contactCard.addView(divider())
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    if (isLastCalled) {
                        background = GradientDrawable().apply {
                            setColor(col(R.color.tonal))
                            cornerRadius = 16f * dp
                            setStroke((1.5f * dp).toInt().coerceAtLeast(1), col(R.color.gold))
                        }
                        setPadding(px(10), px(10), px(6), px(10))
                    } else {
                        setPadding(px(4), px(10), px(4), px(10))
                    }
                    setOnClickListener { Union.call(this@DetailActivity, p.number) }
                    setOnLongClickListener { Actions.copy(this@DetailActivity, p.number); true }
                }.press(if (isLastCalled) 16f else 14f)
                row.addView(icon(R.drawable.ic_call, col(R.color.emerald), 20))
                val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(px(14), 0, px(8), 0) }
                texts.addView(text(p.number, 16.5f, col(R.color.text), true).apply {
                    textDirection = View.TEXT_DIRECTION_LTR
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                })
                texts.addView(text(typeLabel(p.type) + countryOf(p.number), 12f, col(R.color.sub)))
                if (isLastCalled && lastCalledLabel != null) {
                    texts.addView(
                        text(lastCalledLabel, 11f, col(R.color.emerald), true).apply {
                            background = round(col(R.color.card), 10f, col(R.color.gold))
                            setPadding(px(8), px(2), px(8), px(2))
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        },
                        LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(4) }
                    )
                }
                row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(iconButton(R.drawable.ic_chat, 0, col(R.color.emerald), 40, 20) { Union.sms(this, p.number) })
                row.addView(iconButton(R.drawable.ic_whatsapp, 0, col(R.color.emerald), 40, 20) { Actions.whatsapp(this, p.number) })
                contactCard.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                    if (isLastCalled) { topMargin = px(4); bottomMargin = px(4) }
                })
            }
            for (e in f.emails) {
                if (rowCount++ > 0) contactCard.addView(divider())
                contactCard.addView(infoRow(R.drawable.ic_mail, e, getString(R.string.email)) { Actions.email(this, e) }
                    .apply { setOnLongClickListener { Actions.copy(this@DetailActivity, e); true } })
            }
        }

        // ── Birthday & Event Countdowns Card ──
        val dateEntries = ArrayList<Pair<String, String>>()
        val bday = f.birthday
        if (!bday.isNullOrBlank()) dateEntries.add(bday to getString(R.string.birthday))
        for (ev in f.events) {
            val lbl = if (ev.type == ContactsContract.CommonDataKinds.Event.TYPE_ANNIVERSARY) {
                getString(R.string.anniversary)
            } else {
                ev.label ?: getString(R.string.events)
            }
            dateEntries.add(ev.date to lbl)
        }
        if (dateEntries.isNotEmpty()) {
            val datesCard = section(body, getString(if (f.events.isNotEmpty()) R.string.events else R.string.birthday))
            dateEntries.forEachIndexed { i, (rawDate, lbl) ->
                if (i > 0) datesCard.addView(divider())
                datesCard.addView(dateCountdownRow(rawDate, lbl))
            }
        }

        // ── About / Details Card ──
        val info = ArrayList<View>()
        val nick = f.nickname
        if (!nick.isNullOrBlank()) info.add(infoRow(R.drawable.ic_person, nick, getString(R.string.nickname), null))
        if (orgSub.isNotEmpty()) info.add(infoRow(R.drawable.ic_work, orgSub, getString(R.string.company), null))
        val addr = f.address
        if (!addr.isNullOrBlank()) info.add(infoRow(R.drawable.ic_label, addr, getString(R.string.address)) {
            try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(addr)))) } catch (_: Exception) { }
        }.apply { setOnLongClickListener { Actions.copy(this@DetailActivity, addr); true } })
        val web = f.website
        if (!web.isNullOrBlank()) info.add(infoRow(R.drawable.ic_share, web, getString(R.string.website)) {
            val url = if (web.startsWith("http://") || web.startsWith("https://")) web else "https://$web"
            try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) } catch (_: Exception) { }
        }.apply { setOnLongClickListener { Actions.copy(this@DetailActivity, web); true } })
        if (groupNames.isNotEmpty()) info.add(infoRow(R.drawable.ic_label, groupNames.joinToString(" · "), getString(R.string.groups), null))
        val note = f.note
        if (!note.isNullOrBlank()) info.add(infoRow(R.drawable.ic_note, note, getString(R.string.note), null))
        if (info.isNotEmpty()) {
            val card = section(body)
            info.forEachIndexed { i, v -> if (i > 0) card.addView(divider()); card.addView(v) }
        }

        // ── Keep-in-Touch Cadence Card ──
        val kitDays = KeepInTouch.cadence(this, f.lookup, f.id)
        val kitLabel = getString(when (kitDays) {
            7 -> R.string.checkin_weekly
            14 -> R.string.checkin_biweekly
            30 -> R.string.checkin_monthly
            else -> R.string.checkin_off
        })
        val kitCard = section(body)
        val (kitRow, _) = pickerRow(getString(R.string.keep_in_touch), kitLabel) { pickKeepInTouch(f) }
        kitCard.addView(kitRow)
        if (kitDays > 0) {
            kitCard.addView(
                pillButton(getString(R.string.checked_in_today), PillStyle.TONAL, R.drawable.ic_check) {
                    KeepInTouch.checkInNow(this, f.lookup, f.id)
                    toast(R.string.checkin_saved)
                },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) }
            )
        }

        // ── Unified Sahl Phone + Messages Timeline Card ──
        data class Ev(val date: Long, val icon: Int, val color: Int, val title: String, val detail: String, val go: (() -> Unit)?)
        val events = ArrayList<Ev>()
        for (c in calls) {
            val (ic, color, lbl) = when (c.type) {
                CallLog.Calls.OUTGOING_TYPE -> Triple(R.drawable.ic_arrow_out, col(R.color.emerald), R.string.t_out_call)
                CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> Triple(R.drawable.ic_call_missed, col(R.color.danger), R.string.t_missed_call)
                else -> Triple(R.drawable.ic_arrow_in, col(R.color.ok), R.string.t_in_call)
            }
            events.add(Ev(c.date, ic, color, getString(lbl), if (c.duration > 0) dur(c.duration) else "", null))
        }
        for (m in msgs) {
            events.add(Ev(
                m.date,
                R.drawable.ic_chat,
                if (m.incoming) col(R.color.sub) else col(R.color.emerald),
                getString(if (m.incoming) R.string.t_in_msg else R.string.t_out_msg),
                m.body.replace('\n', ' ')
            ) { Union.sms(this, m.number) })
        }
        events.sortByDescending { it.date }
        if (events.isNotEmpty()) {
            val card = section(body, getString(R.string.timeline))
            var lastDay = ""
            for (e in events.take(if (showAll) 60 else 8)) {
                val day = relDay(e.date)
                if (day != lastDay) {
                    lastDay = day
                    card.addView(text(day, 12f, col(R.color.emerald), true).apply {
                        setPaddingRelative(px(4), px(8), 0, px(2))
                    })
                }
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(4), px(7), px(4), px(7))
                }
                if (e.go != null) { row.setOnClickListener { e.go.invoke() }; row.press(12f) }
                row.addView(icon(e.icon, e.color, 18))
                val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(px(14), 0, px(8), 0) }
                t.addView(text(e.title, 14f, col(R.color.text), true))
                if (e.detail.isNotEmpty() && e.go != null) {
                    t.addView(text(e.detail, 13f, col(R.color.sub)).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }
                row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
                val meta = listOf(
                    if (e.go == null) e.detail else "",
                    Instant.ofEpochMilli(e.date).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("HH:mm", loc()))
                ).filter { it.isNotEmpty() }.joinToString("  ·  ")
                row.addView(text(meta, 12f, col(R.color.sub)))
                card.addView(row)
            }
            if (events.size > 8) {
                card.addView(
                    pillButton(getString(if (showAll) R.string.show_less else R.string.show_all), PillStyle.TONAL) {
                        showAll = !showAll
                        build(f, photo, calls, msgs, groupNames, lastCalled)
                    },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) }
                )
            }
        } else if (!Union.hasPhone(this) && f.phones.isNotEmpty()) {
            body.addView(text(getString(R.string.get_phone_hint), 12.5f, col(R.color.sub)).apply {
                gravity = Gravity.CENTER
                setPadding(px(8), px(18), px(8), 0)
            })
        }
    }

    private fun borderedCard(): LinearLayout = card().apply {
        background = round(col(R.color.card), 22f, col(R.color.line))
    }

    private fun section(parent: LinearLayout, title: String? = null): LinearLayout {
        if (title != null) parent.addView(label(title).apply { setPaddingRelative(px(6), px(16), 0, px(4)) })
        val c = borderedCard()
        parent.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (title != null) px(4) else px(12) })
        return c
    }

    private fun badge(label: String, fg: Int, bg: Int, stroke: Int) = text(label, 12f, fg, true).apply {
        background = round(bg, 12f, stroke)
        setPadding(px(10), px(4), px(10), px(4))
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun dateCountdownRow(rawDate: String, caption: String): LinearLayout {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(4), px(10), px(4), px(10))
        }
        row.addView(icon(R.drawable.ic_cake, col(R.color.gold), 20))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(px(14), 0, px(8), 0) }
        texts.addView(text(prettyDate(rawDate), 15.5f, col(R.color.text), true))
        texts.addView(text(caption, 12f, col(R.color.sub)))
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        val days = daysUntil(rawDate)
        if (days != null) {
            val isToday = days == 0L
            val labelText = if (isToday) getString(R.string.today) else getString(R.string.in_days, days.toInt())
            row.addView(
                badge(
                    labelText,
                    if (isToday) 0xFFFFFFFF.toInt() else col(R.color.emerald),
                    if (isToday) col(R.color.emerald) else col(R.color.tonal),
                    if (isToday) col(R.color.gold) else col(R.color.line)
                )
            )
        }
        return row
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(col(R.color.line))
        layoutParams = LinearLayout.LayoutParams(-1, 1).apply { marginStart = px(38) }
    }

    private fun infoRow(ic: Int, value: String, caption: String, go: (() -> Unit)?): LinearLayout {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(4), px(10), px(4), px(10)) }
        if (go != null) { row.setOnClickListener { go() }; row.press(14f) }
        row.addView(icon(ic, col(R.color.sub), 20))
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(px(14), 0, 0, 0) }
        t.addView(text(value, 15.5f, col(R.color.text)))
        t.addView(text(caption, 12f, col(R.color.sub)))
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }

    private fun typeLabel(t: Int) = getString(when (t) {
        Phone.TYPE_MOBILE -> R.string.mobile
        Phone.TYPE_HOME -> R.string.home
        Phone.TYPE_WORK, Phone.TYPE_WORK_MOBILE -> R.string.work
        else -> R.string.other
    })

    private fun countryOf(n: String): String = Countries.of(n, Sahl.countryCode(this), rtl)?.let { " · $it" } ?: ""

    private fun loc() = resources.configuration.locales[0]

    private fun parseBirthday(s: String): LocalDate? {
        val parsed = Norm.parseDate(s) ?: return null
        return try { LocalDate.of(parsed.first ?: 2000, parsed.second, parsed.third) } catch (_: Exception) { null }
    }

    private fun prettyDate(s: String): String {
        val parsed = Norm.parseDate(s) ?: return s
        val d = try { LocalDate.of(parsed.first ?: 2000, parsed.second, parsed.third) } catch (_: Exception) { return s }
        return d.format(DateTimeFormatter.ofPattern(if (parsed.first == null) "d MMMM" else "d MMMM yyyy", loc()))
    }

    private fun daysUntil(s: String): Long? {
        val d = parseBirthday(s) ?: return null
        val today = LocalDate.now()
        var next = try { d.withYear(today.year) } catch (_: Exception) { return null }
        if (next.isBefore(today)) next = next.plusYears(1)
        return ChronoUnit.DAYS.between(today, next)
    }

    private fun relDay(t: Long): String {
        val d = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()
        val today = LocalDate.now()
        return when (d) {
            today -> getString(R.string.today)
            today.minusDays(1) -> getString(R.string.yesterday)
            else -> d.format(DateTimeFormatter.ofPattern("d MMM", loc()))
        }
    }

    private fun dur(s: Long) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)

    private fun menu(f: Full) {
        val hidden = Vault.isHidden(this, f.lookup)
        val items = mutableListOf(
            Triple(R.drawable.ic_share, getString(R.string.share)) { Actions.share(this, f.lookup) },
            Triple(R.drawable.ic_qr, getString(R.string.qr_code)) { showQr(f) },
            Triple(R.drawable.ic_bell, getString(R.string.keep_in_touch)) { pickKeepInTouch(f) },
            Triple(R.drawable.ic_visibility_off, getString(if (hidden) R.string.unhide else R.string.hide)) {
                Vault.set(this, f.lookup, !hidden)
                if (!hidden) Toast.makeText(this, R.string.hidden_note, Toast.LENGTH_LONG).show()
                FavWidget.refresh(this)
                load()
            }
        )
        if (Build.VERSION.SDK_INT >= 26) {
            items.add(Triple(R.drawable.ic_person_add, getString(R.string.pin_home)) { pinShortcut(f) })
        }
        val firstNum = f.phones.firstOrNull()?.number
        if (firstNum != null) {
            val isBlocked = try {
                android.provider.BlockedNumberContract.canCurrentUserBlockNumbers(this) &&
                    android.provider.BlockedNumberContract.isBlocked(this, firstNum)
            } catch (_: Exception) { false }
            items.add(Triple(R.drawable.ic_block, getString(if (isBlocked) R.string.unblock_number else R.string.block_number)) {
                toggleBlock(firstNum, isBlocked)
            })
        }
        items.add(Triple(R.drawable.ic_delete, getString(R.string.delete)) { confirmDelete(f) })
        sheet(f.name, items)
    }

    private fun toggleBlock(number: String, currentlyBlocked: Boolean) {
        try {
            if (android.provider.BlockedNumberContract.canCurrentUserBlockNumbers(this)) {
                if (currentlyBlocked) {
                    android.provider.BlockedNumberContract.unblock(this, number)
                } else {
                    val cv = android.content.ContentValues().apply {
                        put(android.provider.BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number)
                    }
                    contentResolver.insert(android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI, cv)
                }
                toast(R.string.saved)
                return
            }
        } catch (_: Exception) { }
        try {
            val tm = getSystemService(android.telecom.TelecomManager::class.java)
            tm?.createManageBlockedNumbersIntent()?.let { startActivity(it) }
        } catch (_: Exception) { }
    }

    private fun pickKeepInTouch(f: Full) {
        val opts = listOf(
            "0" to getString(R.string.checkin_off),
            "7" to getString(R.string.checkin_weekly),
            "14" to getString(R.string.checkin_biweekly),
            "30" to getString(R.string.checkin_monthly)
        )
        val cur = KeepInTouch.cadence(this, f.lookup, f.id).toString()
        choiceSheet(getString(R.string.keep_in_touch), opts, cur) { v, _ ->
            KeepInTouch.setCadence(this, f.lookup, f.id, v.toIntOrNull() ?: 0)
            load()
        }
    }

    private fun pinShortcut(f: Full) {
        if (Build.VERSION.SDK_INT < 26) return
        val sm = getSystemService(android.content.pm.ShortcutManager::class.java) ?: return
        if (!sm.isRequestPinShortcutSupported) return
        val launch = Intent(this, ShortcutTrampolineActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra("id", f.id)
        val ic = android.graphics.drawable.Icon.createWithResource(this, R.mipmap.ic_launcher)
        val info = android.content.pm.ShortcutInfo.Builder(this, "contact_${f.id}")
            .setShortLabel(f.name.take(20))
            .setIcon(ic)
            .setIntent(launch)
            .build()
        sm.requestPinShortcut(info, null)
        toast(R.string.pinned_done)
    }

    private fun showQr(f: Full) {
        val size = px(240)
        runBg(
            work = { try { Qr.bitmap(Qr.mecard(f), size) } catch (_: Exception) { null } },
            onUi = { bmp ->
                if (bmp == null) return@runBg
                val d = Dialog(this)
                d.requestWindowFeature(Window.FEATURE_NO_TITLE)
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = round(col(R.color.card), 26f, col(R.color.gold))
                    setPadding(px(22), px(20), px(22), px(18))
                    elevation = 8f * dp
                }
                box.addView(text(f.name, 19f, col(R.color.text), true).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, px(14))
                })
                // Bright white quiet-zone container for reliable scanning in dark mode
                val quietZone = FrameLayout(this).apply {
                    background = round(0xFFFFFFFF.toInt(), 20f, col(R.color.line))
                    setPadding(px(18), px(18), px(18), px(18))
                    addView(ImageView(this@DetailActivity).apply {
                        setImageBitmap(bmp)
                    }, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
                }
                box.addView(quietZone, LinearLayout.LayoutParams(-2, -2))
                box.addView(text(getString(R.string.qr_hint), 13f, col(R.color.sub)).apply {
                    gravity = Gravity.CENTER
                    setPadding(px(4), px(14), px(4), px(16))
                })
                box.addView(
                    pillButton(getString(android.R.string.ok), PillStyle.PRIMARY) { d.dismiss() },
                    LinearLayout.LayoutParams(-1, -2)
                )
                val wrap = FrameLayout(this).apply {
                    setPadding(px(20), px(20), px(20), px(20))
                    addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
                }
                d.setContentView(wrap)
                d.window?.let { w ->
                    w.setBackgroundDrawable(ColorDrawable(0))
                    w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    w.setGravity(Gravity.CENTER)
                }
                d.show()
            }
        )
    }

    private fun confirmDelete(f: Full) {
        sahlAlertDialog(
            title = getString(R.string.delete),
            message = getString(R.string.delete_confirm, f.name),
            positiveText = getString(R.string.delete),
            dangerPositive = true,
            onPositive = {
                runBg(
                    work = {
                        TrashStore.save(this, f)
                        Repo.delete(this, f.id, f.lookup)
                        Sahl.announce(this, Sahl.EVENT_CONTACTS_CHANGED)
                        FavWidget.refresh(this)
                    },
                    onUi = {
                        toast(R.string.moved_to_trash)
                        finish()
                    }
                )
            },
            negativeText = getString(R.string.cancel)
        )
    }
}
