package com.sahl.contacts

import android.app.DatePickerDialog
import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.time.LocalDate

class EditActivity : SahlActivity() {
    private var contactId = 0L
    private var rawId: Long? = null
    private var otherRawIds: List<Long> = emptyList()
    private var account = Account(null, null)
    private var accounts: List<Account> = emptyList()
    private var availableGroups: List<Group> = emptyList()
    private var birthday: String? = null
    private var groupIds = mutableSetOf<Long>()
    private var photo: ByteArray? = null
    private var removePhoto = false
    private var saving = false

    private lateinit var body: LinearLayout
    private lateinit var nameEt: EditText
    private lateinit var nicknameEt: EditText
    private lateinit var companyEt: EditText
    private lateinit var jobTitleEt: EditText
    private lateinit var addressEt: EditText
    private lateinit var websiteEt: EditText
    private lateinit var noteEt: EditText
    private lateinit var phonesBox: LinearLayout
    private lateinit var emailsBox: LinearLayout
    private lateinit var eventsBox: LinearLayout
    private lateinit var bdayLabel: TextView
    private lateinit var bdayClearBtn: View
    private lateinit var groupChipsRow: LinearLayout
    private lateinit var photoView: ImageView
    private lateinit var removePhotoBtn: View
    private lateinit var accountBox: LinearLayout
    private lateinit var savePill: TextView

    private data class PhoneRowHolder(val input: EditText, val getType: () -> Int)
    private data class EventRowHolder(val getDate: () -> String, val getType: () -> Int)
    private data class InitialLoad(val accounts: List<Account>, val full: Full?, val existingPhoto: Bitmap?)

    private val phoneTypes = listOf(Phone.TYPE_MOBILE, Phone.TYPE_HOME, Phone.TYPE_WORK, Phone.TYPE_OTHER)
    private val phoneOptions by lazy {
        listOf(
            Phone.TYPE_MOBILE.toString() to getString(R.string.mobile),
            Phone.TYPE_HOME.toString() to getString(R.string.home),
            Phone.TYPE_WORK.toString() to getString(R.string.work),
            Phone.TYPE_OTHER.toString() to getString(R.string.other)
        )
    }
    private val eventOptions by lazy {
        listOf(
            ContactsContract.CommonDataKinds.Event.TYPE_ANNIVERSARY.toString() to getString(R.string.anniversary),
            ContactsContract.CommonDataKinds.Event.TYPE_OTHER.toString() to getString(R.string.other)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        contactId = intent.getLongExtra("id", 0L).takeIf { it != 0L } ?: (intent.getStringExtra("id")?.toLongOrNull() ?: 0L)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        root.addView(header(
            getString(if (contactId > 0) R.string.edit_contact else R.string.new_contact),
            true,
            listOf(R.drawable.ic_check to { save() })
        ))

        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(8), px(16), px(24))
        }
        root.addView(
            ScrollView(this).apply { addView(body); isVerticalScrollBarEnabled = false },
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        // Sticky bottom Save bar (automatically lifted above IME and nav bar via SahlActivity WindowInsets)
        root.addView(View(this).apply { setBackgroundColor(col(R.color.line)) }, LinearLayout.LayoutParams(-1, 1))
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(col(R.color.bg))
            setPadding(px(16), px(10), px(16), px(12))
        }
        savePill = pillButton(getString(R.string.save), PillStyle.PRIMARY, R.drawable.ic_check) { save() }
        footer.addView(savePill, LinearLayout.LayoutParams(-1, -2))
        root.addView(footer)
        setContentView(root)

        // ── Photo Section ──
        val photoWrap = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0)
                setStroke(px(2), col(R.color.gold))
            }
            setPadding(px(3), px(3), px(3), px(3))
            setOnClickListener { pickPhoto() }
        }
        photoView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = oval(col(R.color.tonal))
            imageTintList = ColorStateList.valueOf(col(R.color.emerald))
            clipToOutline = true
            setImageResource(R.drawable.ic_person)
            setPadding(px(22), px(22), px(22), px(22))
        }
        photoWrap.addView(photoView, FrameLayout.LayoutParams(px(94), px(94), Gravity.CENTER))
        body.addView(photoWrap, LinearLayout.LayoutParams(px(100), px(100)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = px(4)
        })
        val photoActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        photoActions.addView(
            pillButton(getString(R.string.change_photo), PillStyle.TONAL) { pickPhoto() }.apply {
                minHeight = px(36)
                textSize = 13f
                setPadding(px(16), px(6), px(16), px(6))
            },
            LinearLayout.LayoutParams(-2, -2)
        )
        removePhotoBtn = pillButton(getString(R.string.remove_photo), PillStyle.OUTLINED, danger = true) {
            photo = null
            removePhoto = true
            clearPhotoUi()
        }.apply {
            minHeight = px(36)
            textSize = 13f
            setPadding(px(14), px(6), px(14), px(6))
            visibility = View.GONE
        }
        photoActions.addView(removePhotoBtn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8) })
        body.addView(
            photoActions,
            LinearLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = px(8)
                bottomMargin = px(8)
            }
        )

        accountBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(accountBox)

        // ── Identity Card ──
        val idCard = formCard()
        nameEt = fieldIn(idCard, R.string.name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS, first = true)
        nicknameEt = fieldIn(idCard, R.string.nickname, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)

        // ── Phones & Emails Card ──
        val contactCard = formCard()
        sectionLabel(contactCard, R.string.phone, first = true)
        phonesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contactCard.addView(phonesBox)
        contactCard.addView(
            pillButton(getString(R.string.add_phone), PillStyle.TONAL) { addPhone("", Phone.TYPE_MOBILE) }.apply {
                minHeight = px(38); textSize = 13.5f
            },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(4); bottomMargin = px(10) }
        )

        sectionLabel(contactCard, R.string.email)
        emailsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contactCard.addView(emailsBox)
        contactCard.addView(
            pillButton(getString(R.string.add_email), PillStyle.TONAL) { addEmail("") }.apply {
                minHeight = px(38); textSize = 13.5f
            },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(4) }
        )

        // ── Work & Web Card ──
        val workCard = formCard()
        companyEt = fieldIn(workCard, R.string.company, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS, first = true)
        jobTitleEt = fieldIn(workCard, R.string.job_title, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        addressEt = fieldIn(workCard, R.string.address, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        websiteEt = fieldIn(workCard, R.string.website, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)

        // ── Dates Card (Birthday & Important Dates) ──
        val datesCard = formCard()
        sectionLabel(datesCard, R.string.birthday, first = true)
        val bdayRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = round(col(R.color.tonal), 14f, col(R.color.line))
            setPadding(px(12), px(10), px(8), px(10))
            setOnClickListener { pickBirthday() }
        }.press(14f)
        bdayRow.addView(icon(R.drawable.ic_cake, col(R.color.gold), 20))
        bdayLabel = text(getString(R.string.set_birthday), 15f, col(R.color.sub)).apply {
            setPaddingRelative(px(12), 0, px(8), 0)
        }
        bdayRow.addView(bdayLabel, LinearLayout.LayoutParams(0, -2, 1f))
        bdayClearBtn = iconButton(R.drawable.ic_close, 0, col(R.color.sub), 34, 16) {
            birthday = null
            refreshBirthdayUi()
        }.apply { visibility = View.GONE }
        bdayRow.addView(bdayClearBtn)
        datesCard.addView(bdayRow, LinearLayout.LayoutParams(-1, -2))

        sectionLabel(datesCard, R.string.events)
        eventsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        datesCard.addView(eventsBox)
        datesCard.addView(
            pillButton(getString(R.string.add_event), PillStyle.TONAL) {
                addEvent(LocalDate.now().toString(), ContactsContract.CommonDataKinds.Event.TYPE_ANNIVERSARY)
            }.apply { minHeight = px(38); textSize = 13.5f },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(4) }
        )

        // ── Groups Card (Chips + Picker) ──
        val groupsCard = formCard()
        val groupsHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, px(8))
        }
        groupsHeader.addView(text(getString(R.string.groups), 13f, col(R.color.emerald), true), LinearLayout.LayoutParams(0, -2, 1f))
        groupsHeader.addView(text(getString(R.string.choose_groups), 12.5f, col(R.color.emerald), true).apply {
            setPadding(px(8), px(4), px(4), px(4))
            setOnClickListener { pickGroups() }
        }.press(10f))
        groupsCard.addView(groupsHeader)
        groupChipsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(2), 0, px(2)) }
        groupsCard.addView(
            HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(groupChipsRow) },
            LinearLayout.LayoutParams(-1, -2)
        )

        // ── Notes Card ──
        val notesCard = formCard()
        sectionLabel(notesCard, R.string.note, first = true)
        noteEt = input(getString(R.string.note), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply {
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
        }
        notesCard.addView(noteEt, LinearLayout.LayoutParams(-1, -2))

        val photoReq = px(120)
        runBg(
            work = {
                val acc = Repo.accounts(this)
                val f = if (contactId > 0) try { Repo.full(this, contactId, true) } catch (_: Exception) { null } else null
                val existing = if (f != null) Thumbs.decodeContactPhoto(this, f.id, photoReq) else null
                InitialLoad(acc, f, existing)
            },
            onUi = { fill(it.accounts, it.full, it.existingPhoto) }
        )
    }

    private fun formCard(): LinearLayout {
        val c = card().apply {
            background = round(col(R.color.card), 20f, col(R.color.line))
            setPadding(px(14), px(14), px(14), px(14))
        }
        body.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
        return c
    }

    private fun sectionLabel(parent: LinearLayout, id: Int, first: Boolean = false) {
        parent.addView(text(getString(id), 13f, col(R.color.emerald), true).apply {
            setPaddingRelative(px(4), if (first) 0 else px(12), 0, px(6))
        })
    }

    private fun input(hint: String, type: Int) = EditText(this).apply {
        this.hint = hint
        inputType = type
        textSize = 15.5f
        typeface = font
        setTextColor(col(R.color.text))
        setHintTextColor(col(R.color.sub))
        background = round(col(R.color.tonal), 14f, col(R.color.line))
        setPadding(px(14), px(11), px(14), px(11))
    }

    private fun fieldIn(parent: LinearLayout, hintId: Int, type: Int, first: Boolean = false): EditText {
        sectionLabel(parent, hintId, first)
        return input(getString(hintId), type).also { parent.addView(it, LinearLayout.LayoutParams(-1, -2)) }
    }

    private fun typeChip(label: String, onClick: () -> Unit): TextView = text(label, 13f, col(R.color.emerald), true).apply {
        background = round(col(R.color.tonal), 14f, col(R.color.line))
        setPadding(px(12), px(11), px(12), px(11))
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setOnClickListener { onClick() }
    }.press(14f)

    private fun fill(acc: List<Account>, f: Full?, existingPhoto: Bitmap?) {
        accounts = acc
        val incoming = InsertOrEditHelper.fromIntent(intent)
        if (f != null) {
            rawId = f.rawId; otherRawIds = f.otherRawIds; account = f.account
            nameEt.setText(f.name.ifBlank { incoming.name }); nicknameEt.setText(f.nickname ?: "")
            companyEt.setText(f.company ?: ""); jobTitleEt.setText(f.jobTitle ?: "")
            addressEt.setText(f.address ?: ""); websiteEt.setText(f.website ?: "")
            noteEt.setText(InsertOrEditHelper.mergeNote(f.note, incoming.notes))
            val cc = Sahl.countryCode(this)
            val alreadyHasIncoming = incoming.phone.isNotEmpty() && InsertOrEditHelper.containsPhone(f.phones, incoming.phone, cc)
            val mergedPhones = InsertOrEditHelper.appendPhoneIfMissing(f.phones, incoming.phone, Phone.TYPE_MOBILE, cc)
            val addedIndex = if (mergedPhones.size > f.phones.size) mergedPhones.lastIndex else -1
            mergedPhones.forEachIndexed { idx, p ->
                addPhone(p.number, p.type, highlightNew = idx == addedIndex)
            }
            if (alreadyHasIncoming && intent.getBooleanExtra(InsertOrEditHelper.EXTRA_APPEND_MODE, false)) {
                toast(R.string.number_already_saved)
            }
            val mergedEmails = InsertOrEditHelper.appendEmailIfMissing(f.emails, incoming.email)
            for (e in mergedEmails) addEmail(e)
            for (ev in f.events) addEvent(ev.date, ev.type)
            birthday = f.birthday; groupIds = f.groupIds.toMutableSet()
            if (existingPhoto != null) showPhoto(existingPhoto)
        } else {
            account = acc.firstOrNull() ?: Account(null, null)
            if (incoming.name.isNotEmpty()) nameEt.setText(incoming.name)
            addPhone(incoming.phone, Phone.TYPE_MOBILE)
            if (incoming.email.isNotEmpty()) addEmail(incoming.email)
            if (incoming.notes.isNotEmpty()) noteEt.setText(incoming.notes)
            buildAccountPicker()
        }
        refreshBirthdayUi()
        refreshGroups()
    }

    private fun accountLabel(a: Account) = a.name ?: getString(R.string.phone_only)

    private fun buildAccountPicker() {
        accountBox.removeAllViews()
        if (accounts.size < 2) return
        val c = card().apply {
            background = round(col(R.color.card), 20f, col(R.color.line))
            setPadding(px(14), px(6), px(14), px(6))
        }
        var valueView: TextView? = null
        val (row, vView) = pickerRow(getString(R.string.save_to), accountLabel(account)) {
            val opts = accounts.mapIndexed { idx, acc -> idx.toString() to accountLabel(acc) }
            val selIdx = accounts.indexOf(account).coerceAtLeast(0).toString()
            choiceSheet(getString(R.string.save_to), opts, selIdx) { picked, lbl ->
                val idx = picked.toIntOrNull() ?: return@choiceSheet
                val chosen = accounts.getOrNull(idx) ?: return@choiceSheet
                if (chosen != account) {
                    account = chosen
                    groupIds.clear()
                    valueView?.text = lbl
                    refreshGroups()
                }
            }
        }
        valueView = vView
        c.addView(row)
        accountBox.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
    }

    private fun phoneTypeLabel(type: Int) = getString(when (type) {
        Phone.TYPE_MOBILE -> R.string.mobile
        Phone.TYPE_HOME -> R.string.home
        Phone.TYPE_WORK, Phone.TYPE_WORK_MOBILE -> R.string.work
        else -> R.string.other
    })

    private fun eventTypeLabel(type: Int) = getString(
        if (type == ContactsContract.CommonDataKinds.Event.TYPE_ANNIVERSARY) R.string.anniversary else R.string.other
    )

    private fun addPhone(number: String, type: Int, highlightNew: Boolean = false) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, px(8))
        }
        var selectedType = if (type in phoneTypes) type else Phone.TYPE_OTHER
        val hintLabel = if (highlightNew) {
            text(getString(R.string.new_number_added), 12f, col(R.color.gold), true).apply {
                setPaddingRelative(px(4), 0, px(4), px(8))
            }
        } else null
        val et = input(getString(R.string.phone), InputType.TYPE_CLASS_PHONE).apply {
            setText(number)
            textDirection = View.TEXT_DIRECTION_LTR
            if (highlightNew) {
                background = GradientDrawable().apply {
                    setColor(col(R.color.tonal))
                    cornerRadius = 14f * dp
                    setStroke((1.5f * dp).toInt().coerceAtLeast(1), col(R.color.gold))
                }
            }
        }
        lateinit var chip: TextView
        chip = typeChip(phoneTypeLabel(selectedType)) {
            choiceSheet(getString(R.string.phone), phoneOptions, selectedType.toString()) { v, lbl ->
                selectedType = v.toIntOrNull() ?: Phone.TYPE_OTHER
                chip.text = lbl
            }
        }
        row.addView(et, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(6) })
        row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(2) })
        row.addView(iconButton(R.drawable.ic_close, 0, col(R.color.sub), 36, 18) {
            phonesBox.removeView(row)
            hintLabel?.let { phonesBox.removeView(it) }
        })
        row.tag = PhoneRowHolder(et) { selectedType }
        phonesBox.addView(row)
        if (hintLabel != null) {
            phonesBox.addView(hintLabel)
            et.post { et.requestFocus() }
        }
    }

    private fun addEmail(value: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, px(8))
        }
        val et = input(getString(R.string.email), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            .apply { setText(value) }
        row.addView(et, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(2) })
        row.addView(iconButton(R.drawable.ic_close, 0, col(R.color.sub), 36, 18) { emailsBox.removeView(row) })
        row.tag = et
        emailsBox.addView(row)
    }

    private fun addEvent(date: String, type: Int) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, px(8))
        }
        var curDate = date
        var selectedType = if (type == ContactsContract.CommonDataKinds.Event.TYPE_ANNIVERSARY) {
            ContactsContract.CommonDataKinds.Event.TYPE_ANNIVERSARY
        } else {
            ContactsContract.CommonDataKinds.Event.TYPE_OTHER
        }
        val dateBtn = text(curDate, 15f, col(R.color.text)).apply {
            background = round(col(R.color.tonal), 14f, col(R.color.line))
            setPadding(px(14), px(11), px(14), px(11))
            setOnClickListener {
                val parsed = Norm.parseDate(curDate)
                val d = try {
                    if (parsed != null) LocalDate.of(parsed.first ?: LocalDate.now().year, parsed.second, parsed.third)
                    else LocalDate.parse(curDate)
                } catch (_: Exception) { LocalDate.now() }
                DatePickerDialog(this@EditActivity, { _, y, m, day ->
                    curDate = LocalDate.of(y, m + 1, day).toString()
                    text = curDate
                }, d.year, d.monthValue - 1, d.dayOfMonth).show()
            }
        }.press(14f)
        lateinit var chip: TextView
        chip = typeChip(eventTypeLabel(selectedType)) {
            choiceSheet(getString(R.string.events), eventOptions, selectedType.toString()) { v, lbl ->
                selectedType = v.toIntOrNull() ?: ContactsContract.CommonDataKinds.Event.TYPE_OTHER
                chip.text = lbl
            }
        }
        row.addView(dateBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(6) })
        row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(2) })
        row.addView(iconButton(R.drawable.ic_close, 0, col(R.color.sub), 36, 18) { eventsBox.removeView(row) })
        row.tag = EventRowHolder({ curDate }, { selectedType })
        eventsBox.addView(row)
    }

    private fun refreshBirthdayUi() {
        val b = birthday
        if (b.isNullOrBlank()) {
            bdayLabel.text = getString(R.string.set_birthday)
            bdayLabel.setTextColor(col(R.color.sub))
            bdayClearBtn.visibility = View.GONE
        } else {
            val parsed = Norm.parseDate(b)
            bdayLabel.text = if (parsed != null) {
                try {
                    val d = LocalDate.of(parsed.first ?: 2000, parsed.second, parsed.third)
                    val pat = if (parsed.first == null) "d MMMM" else "d MMMM yyyy"
                    d.format(java.time.format.DateTimeFormatter.ofPattern(pat, resources.configuration.locales[0]))
                } catch (_: Exception) { b }
            } else b
            bdayLabel.setTextColor(col(R.color.text))
            bdayClearBtn.visibility = View.VISIBLE
        }
    }

    private fun refreshGroups() {
        val acc = account
        runBg(
            work = { try { Repo.groupsFor(this, acc) } catch (_: Exception) { emptyList() } },
            onUi = { gs ->
                availableGroups = gs
                renderGroupChips()
            }
        )
    }

    private fun renderGroupChips() {
        groupChipsRow.removeAllViews()
        for (g in availableGroups) {
            val active = g.id in groupIds
            val chip = text(if (active) "✓ ${g.title}" else g.title, 13f, if (active) 0xFFFFFFFF.toInt() else col(R.color.text), active).apply {
                background = round(
                    if (active) col(R.color.emerald) else col(R.color.tonal),
                    18f,
                    if (active) col(R.color.gold) else col(R.color.line)
                )
                setPadding(px(14), px(8), px(14), px(8))
                setOnClickListener {
                    if (g.id in groupIds) groupIds.remove(g.id) else groupIds.add(g.id)
                    renderGroupChips()
                }
            }.press(18f)
            groupChipsRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) })
        }
        val addChip = text("+ ${getString(R.string.new_group)}", 13f, col(R.color.emerald), true).apply {
            background = round(col(R.color.tonal), 18f, col(R.color.line))
            setPadding(px(14), px(8), px(14), px(8))
            setOnClickListener { newGroup() }
        }.press(18f)
        groupChipsRow.addView(addChip, LinearLayout.LayoutParams(-2, -2))
    }

    private fun pickBirthday() {
        val parsed: LocalDate? = try {
            birthday?.let { b ->
                val p = Norm.parseDate(b)
                if (p != null) LocalDate.of(p.first ?: 1990, p.second, p.third) else LocalDate.parse(b)
            }
        } catch (_: Exception) { null }
        val d = parsed ?: LocalDate.of(1990, 1, 1)
        DatePickerDialog(this, { _, y, m, day ->
            birthday = LocalDate.of(y, m + 1, day).toString()
            refreshBirthdayUi()
        }, d.year, d.monthValue - 1, d.dayOfMonth).apply {
            setButton(DatePickerDialog.BUTTON_NEUTRAL, getString(R.string.clear)) { _, _ ->
                birthday = null
                refreshBirthdayUi()
            }
        }.show()
    }

    private fun pickGroups() {
        val acc = account
        runBg(
            work = { try { Repo.groupsFor(this, acc) } catch (_: Exception) { emptyList() } },
            onUi = { gs ->
                availableGroups = gs
                val d = Dialog(this)
                d.requestWindowFeature(Window.FEATURE_NO_TITLE)
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = round(col(R.color.card), 26f, col(R.color.gold))
                    setPadding(px(20), px(18), px(20), px(18))
                    elevation = 8f * dp
                }
                box.addView(text(getString(R.string.choose_groups), 18.5f, col(R.color.text), true).apply {
                    setPadding(px(4), 0, px(4), px(12))
                })
                if (gs.isEmpty()) {
                    box.addView(text(getString(R.string.no_groups), 14.5f, col(R.color.sub)).apply {
                        setPadding(px(4), px(4), px(4), px(14))
                    })
                } else {
                    val scroll = ScrollView(this)
                    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    for (g in gs) {
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(px(14), px(12), px(14), px(12))
                        }.press(14f)
                        val titleTv = text(g.title, 15.5f, col(R.color.text), false)
                        val checkIv = icon(R.drawable.ic_check, col(R.color.emerald), 20)
                        fun renderRow() {
                            val on = g.id in groupIds
                            row.background = if (on) round(col(R.color.tonal), 14f, col(R.color.gold)) else null
                            titleTv.setTextColor(if (on) col(R.color.emerald) else col(R.color.text))
                            titleTv.typeface = android.graphics.Typeface.create(font, if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                            checkIv.visibility = if (on) View.VISIBLE else View.INVISIBLE
                        }
                        renderRow()
                        row.addView(titleTv, LinearLayout.LayoutParams(0, -2, 1f))
                        row.addView(checkIv)
                        row.setOnClickListener {
                            if (g.id in groupIds) groupIds.remove(g.id) else groupIds.add(g.id)
                            renderRow()
                        }
                        list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(4) })
                    }
                    scroll.addView(list)
                    box.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(12) })
                }
                val bar = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                }
                bar.addView(
                    pillButton(getString(R.string.new_group), PillStyle.TONAL) {
                        d.dismiss()
                        newGroup()
                    },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) }
                )
                bar.addView(
                    pillButton(getString(R.string.save), PillStyle.PRIMARY) {
                        d.dismiss()
                        renderGroupChips()
                    },
                    LinearLayout.LayoutParams(-2, -2)
                )
                box.addView(bar, LinearLayout.LayoutParams(-1, -2))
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

    private fun newGroup() {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(col(R.color.card), 26f, col(R.color.gold))
            setPadding(px(22), px(20), px(22), px(18))
            elevation = 8f * dp
        }
        box.addView(text(getString(R.string.new_group), 18.5f, col(R.color.text), true).apply {
            setPadding(0, 0, 0, px(12))
        })
        val et = input(getString(R.string.group_name), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        box.addView(et, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(16) })
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        bar.addView(
            pillButton(getString(R.string.cancel), PillStyle.OUTLINED) { d.dismiss() },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) }
        )
        bar.addView(
            pillButton(getString(R.string.save), PillStyle.PRIMARY) {
                val t = et.text.toString().trim()
                d.dismiss()
                if (t.isNotEmpty()) {
                    val acc = account
                    runBg(
                        work = { Repo.createGroup(this, acc, t) },
                        onUi = { newId ->
                            if (newId != null) groupIds.add(newId)
                            refreshGroups()
                        }
                    )
                }
            },
            LinearLayout.LayoutParams(-2, -2)
        )
        box.addView(bar, LinearLayout.LayoutParams(-1, -2))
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

    private fun pickPhoto() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 20)
        } catch (_: Exception) { }
    }

    @Deprecated("Activity result")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data ?: return
        if (req != 20 || res != RESULT_OK) return
        runBg(
            work = {
                try {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    var sample = 1
                    val maxSide = maxOf(opts.outWidth, opts.outHeight)
                    if (maxSide > 0) while (maxSide / sample > 1440) sample *= 2
                    val bmp = contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                    } ?: return@runBg null
                    val side = minOf(bmp.width, bmp.height)
                    val sq = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
                    val target = 720.coerceAtMost(side)
                    val small = Bitmap.createScaledBitmap(sq, target, target, true)
                    val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
                    bytes to small
                } catch (_: Exception) { null }
            },
            onUi = { result ->
                if (result != null) {
                    photo = result.first
                    removePhoto = false
                    showPhoto(result.second)
                }
            }
        )
    }

    private fun showPhoto(b: Bitmap) {
        photoView.setPadding(0, 0, 0, 0)
        photoView.imageTintList = null
        photoView.setImageBitmap(b)
        removePhotoBtn.visibility = View.VISIBLE
    }

    private fun clearPhotoUi() {
        photoView.setPadding(px(22), px(22), px(22), px(22))
        photoView.imageTintList = ColorStateList.valueOf(col(R.color.emerald))
        photoView.setImageResource(R.drawable.ic_person)
        removePhotoBtn.visibility = View.GONE
    }

    private fun save() {
        if (saving) return
        val name = nameEt.text.toString()
        val phones = (0 until phonesBox.childCount).mapNotNull {
            val h = phonesBox.getChildAt(it).tag as? PhoneRowHolder ?: return@mapNotNull null
            val n = h.input.text.toString().trim()
            if (n.isEmpty()) null else PhoneNum(n, h.getType())
        }
        val emails = (0 until emailsBox.childCount).mapNotNull {
            val et = emailsBox.getChildAt(it).tag as? EditText ?: return@mapNotNull null
            et.text.toString().trim().takeIf { s -> s.isNotEmpty() }
        }
        val events = (0 until eventsBox.childCount).mapNotNull {
            val h = eventsBox.getChildAt(it).tag as? EventRowHolder ?: return@mapNotNull null
            val d = h.getDate().trim()
            if (d.isEmpty()) null else CustomEvent(d, h.getType())
        }
        if (name.isBlank() && phones.isEmpty()) { toast(R.string.name_required); return }
        saving = true
        savePill.isEnabled = false
        val acc = account; val raw = rawId; val otherRaws = otherRawIds; val bd = birthday; val gids = groupIds.toSet()
        val ph = photo; val dropPhoto = removePhoto
        val company = companyEt.text.toString(); val note = noteEt.text.toString()
        val jobTitle = jobTitleEt.text.toString(); val nickname = nicknameEt.text.toString()
        val address = addressEt.text.toString(); val website = websiteEt.text.toString()
        runBg(
            work = {
                Repo.save(
                    this, raw, acc, name, phones, emails, bd, company, note, gids, ph, otherRaws,
                    jobTitle, nickname, address, website, events, removePhoto = dropPhoto
                )
            },
            onUi = { id ->
                saving = false
                savePill.isEnabled = true
                if (id == null) { toast(R.string.save_failed); return@runBg }
                toast(R.string.saved)
                val appendMode = intent.getBooleanExtra(InsertOrEditHelper.EXTRA_APPEND_MODE, false)
                setResult(RESULT_OK, Intent().putExtra("id", id))
                if (contactId == 0L && !appendMode) {
                    startActivity(Intent(this, DetailActivity::class.java).putExtra("id", id))
                }
                finish()
            }
        )
    }
}
