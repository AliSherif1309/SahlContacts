package com.sahl.contacts

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/**
 * Contact picker launched by ACTION_INSERT_OR_EDIT so other apps (such as SahlPhone)
 * can either create a new contact or non-destructively append a phone number to an existing one.
 */
class InsertOrEditActivity : SahlActivity() {
    companion object {
        private const val REQ_CONTACTS = 41
        private const val REQ_EDIT = 42

        // Sahl signature dark emerald & gold palette
        private const val COLOR_BG = 0xFF091E18.toInt()
        private const val COLOR_SURFACE = 0xFF0E2A22.toInt()
        private const val COLOR_TONAL = 0xFF153B30.toInt()
        private const val COLOR_LINE = 0xFF214A3E.toInt()
        private const val COLOR_GOLD = 0xFFE5BC54.toInt()
        private const val COLOR_TEXT = 0xFFF3F6F4.toInt()
        private const val COLOR_SUB = 0xFF9EB3AA.toInt()
        private const val COLOR_RIPPLE = 0x33E5BC54
    }

    private lateinit var incoming: InsertOrEditHelper.IncomingContactData
    private var allContacts: List<Person> = emptyList()
    private var shownContacts: List<Person> = emptyList()
    private var query = ""
    private var queryWords: List<String> = emptyList()

    private lateinit var listView: ListView
    private lateinit var adapter: PickerAdapter
    private lateinit var emptyBox: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var permBox: LinearLayout
    private lateinit var contentBox: LinearLayout

    private fun hasPermission() =
        checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun sahlRound(color: Int, radiusDp: Float = 18f, stroke: Int = 0, strokeDp: Float = 1f) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * dp
            if (stroke != 0) setStroke((strokeDp * dp).toInt().coerceAtLeast(1), stroke)
        }

    private fun sahlPress(v: View, radiusDp: Float = 18f) {
        v.foreground = RippleDrawable(
            ColorStateList.valueOf(COLOR_RIPPLE),
            null,
            sahlRound(0xFF000000.toInt(), radiusDp)
        )
        v.isClickable = true
        v.isFocusable = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        systemBars(COLOR_BG, false)

        incoming = InsertOrEditHelper.fromIntent(intent)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_BG)
        }

        // Top bar (vector icons only, zero Unicode chrome)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10), px(12), px(16), px(10))
        }
        topBar.addView(iconButton(R.drawable.ic_back, COLOR_SURFACE, COLOR_GOLD, 42, 20) {
            setResult(RESULT_CANCELED)
            finish()
        })
        topBar.addView(
            text(getString(R.string.insert_or_edit_title), 20f, COLOR_TEXT, true).apply {
                setPaddingRelative(px(12), 0, px(8), 0)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        root.addView(topBar)

        // Incoming contact preview card (only when extras are provided)
        if (incoming.hasAny) {
            root.addView(
                buildIncomingPreview(),
                LinearLayout.LayoutParams(-1, -2).apply {
                    setMargins(px(16), px(2), px(16), px(10))
                }
            )
        }

        // Prominent "Create new contact" action at the top
        root.addView(
            buildCreateNewRow(),
            LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(px(16), px(2), px(16), px(12))
            }
        )

        // Section label for existing contacts
        root.addView(
            text(getString(R.string.pick_existing_contact), 13f, COLOR_GOLD, true).apply {
                setPaddingRelative(px(20), px(2), px(20), px(8))
            }
        )

        // Search box
        root.addView(
            buildSearchBox(),
            LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(px(16), 0, px(16), px(10))
            }
        )

        // Permission fallback
        permBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(px(28), px(36), px(28), px(32))
            visibility = View.GONE
            addView(icon(R.drawable.ic_people, COLOR_GOLD, 52))
            addView(
                text(getString(R.string.need_permission), 15f, COLOR_TEXT).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, px(14), 0, px(18))
                }
            )
            val allowBtn = text(getString(R.string.allow), 14.5f, COLOR_BG, true).apply {
                gravity = Gravity.CENTER
                background = sahlRound(COLOR_GOLD, 24f)
                setPadding(px(24), px(12), px(24), px(12))
                setOnClickListener { askContactsPermission() }
            }
            sahlPress(allowBtn, 24f)
            addView(allowBtn)
        }
        root.addView(permBox, LinearLayout.LayoutParams(-1, -2))

        // Main contacts list area
        contentBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val body = FrameLayout(this)
        listView = ListView(this).apply {
            divider = null
            clipToPadding = false
            selector = ColorDrawable(0)
            setPadding(px(16), px(2), px(16), px(20))
            isVerticalScrollBarEnabled = false
        }
        adapter = PickerAdapter()
        listView.adapter = adapter
        body.addView(listView, FrameLayout.LayoutParams(-1, -1))

        emptyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(px(24), px(24), px(24), px(24))
            addView(icon(R.drawable.ic_search, COLOR_LINE, 52))
        }
        emptyText = text("", 15f, COLOR_SUB).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(10), 0, 0)
        }
        emptyBox.addView(emptyText)
        body.addView(emptyBox, FrameLayout.LayoutParams(-1, -1))

        contentBox.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(contentBox, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(root)
        systemBars(COLOR_BG, false)

        if (crashOpen) return
        if (hasPermission()) loadContacts() else showPermissionPrompt()
    }

    override fun onCrashClosed() {
        if (hasPermission()) loadContacts() else showPermissionPrompt()
    }

    private fun buildIncomingPreview(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sahlRound(COLOR_SURFACE, 18f, COLOR_LINE)
            setPadding(px(14), px(12), px(14), px(12))
        }
        if (incoming.phone.isNotEmpty()) {
            val phoneRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            phoneRow.addView(icon(R.drawable.ic_call, COLOR_GOLD, 18))
            val phoneCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(px(10), 0, 0, 0)
            }
            phoneCol.addView(text(getString(R.string.incoming_number_label), 11.5f, COLOR_SUB))
            phoneCol.addView(text(incoming.phone, 16.5f, COLOR_TEXT, true).apply {
                textDirection = View.TEXT_DIRECTION_LTR
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            })
            phoneRow.addView(phoneCol, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(phoneRow)
        }
        fun addMeta(iconRes: Int, value: String) {
            if (value.isEmpty()) return
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, if (card.childCount > 0) px(8) else 0, 0, 0)
            }
            row.addView(icon(iconRes, COLOR_SUB, 16))
            row.addView(
                text(value, 13.5f, COLOR_TEXT).apply {
                    setPaddingRelative(px(10), 0, 0, 0)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            card.addView(row)
        }
        addMeta(R.drawable.ic_person, incoming.name)
        addMeta(R.drawable.ic_mail, incoming.email)
        addMeta(R.drawable.ic_note, incoming.notes)
        return card
    }

    private fun buildCreateNewRow(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = sahlRound(COLOR_SURFACE, 18f, COLOR_GOLD, 1.5f)
            setPadding(px(14), px(14), px(14), px(14))
            setOnClickListener { openCreateNew() }
        }
        sahlPress(row, 18f)

        val badge = FrameLayout(this).apply {
            background = oval(COLOR_GOLD)
            addView(
                ImageView(this@InsertOrEditActivity).apply {
                    setImageResource(R.drawable.ic_person_add)
                    imageTintList = ColorStateList.valueOf(COLOR_BG)
                },
                FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER)
            )
        }
        row.addView(badge, LinearLayout.LayoutParams(px(44), px(44)))

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(px(14), 0, px(8), 0)
        }
        texts.addView(text(getString(R.string.create_new_contact), 16f, COLOR_TEXT, true))
        texts.addView(text(getString(R.string.create_new_contact_sub), 12.5f, COLOR_SUB).apply {
            setPadding(0, px(2), 0, 0)
        })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(icon(R.drawable.ic_add, COLOR_GOLD, 22))
        return row
    }

    private fun buildSearchBox(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = sahlRound(COLOR_SURFACE, 24f, COLOR_LINE)
            setPadding(px(14), 0, px(8), 0)
        }
        box.addView(icon(R.drawable.ic_search, COLOR_GOLD, 20))
        val et = EditText(this).apply {
            hint = getString(R.string.search)
            textSize = 15.5f
            typeface = font
            isSingleLine = true
            background = null
            setTextColor(COLOR_TEXT)
            setHintTextColor(COLOR_SUB)
            setPadding(px(10), px(12), px(10), px(12))
        }
        val clearBtn = iconButton(R.drawable.ic_close, 0, COLOR_SUB, 34, 18) {
            et.setText("")
        }.apply { visibility = View.GONE }

        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val value = s?.toString().orEmpty()
                clearBtn.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
                query = value
                applyFilter()
            }
        })
        box.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(clearBtn)
        return box
    }

    private fun showPermissionPrompt() {
        permBox.visibility = View.VISIBLE
        contentBox.visibility = View.GONE
    }

    private fun askContactsPermission() {
        val perms = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        requestPermissions(perms, REQ_CONTACTS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CONTACTS && hasPermission()) {
            loadContacts()
        } else {
            showPermissionPrompt()
        }
    }

    private fun loadContacts() {
        permBox.visibility = View.GONE
        contentBox.visibility = View.VISIBLE
        runBg(
            work = { try { Repo.list(this) } catch (_: Exception) { emptyList() } },
            onUi = { contacts ->
                allContacts = contacts
                applyFilter()
            }
        )
    }

    private fun applyFilter() {
        queryWords = Norm.text(query.trim()).split(Regex("\\s+")).filter { it.isNotEmpty() }
        shownContacts = InsertOrEditHelper.filterContacts(allContacts, query)
        adapter.notifyDataSetChanged()
        if (shownContacts.isEmpty()) {
            emptyBox.visibility = View.VISIBLE
            emptyText.text = getString(if (allContacts.isEmpty()) R.string.no_contacts else R.string.no_results)
        } else {
            emptyBox.visibility = View.GONE
        }
    }

    private fun openCreateNew() {
        val out = Intent(this, EditActivity::class.java)
            .putExtra(InsertOrEditHelper.EXTRA_APPEND_MODE, true)
        InsertOrEditHelper.applyExtras(out, incoming)
        @Suppress("DEPRECATION")
        startActivityForResult(out, REQ_EDIT)
    }

    private fun openExisting(person: Person) {
        val out = Intent(this, EditActivity::class.java)
            .putExtra("id", person.id)
            .putExtra(InsertOrEditHelper.EXTRA_APPEND_MODE, true)
        InsertOrEditHelper.applyExtras(out, incoming)
        @Suppress("DEPRECATION")
        startActivityForResult(out, REQ_EDIT)
    }

    @Deprecated("Activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_EDIT && resultCode == RESULT_OK) {
            setResult(RESULT_OK, data)
            finish()
        }
    }

    private inner class PickerAdapter : BaseAdapter() {
        override fun getCount() = shownContacts.size
        override fun getItem(position: Int) = shownContacts[position]
        override fun getItemId(position: Int) = shownContacts[position].id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val holder: RowHolder
            val rootView: LinearLayout
            if (convertView == null) {
                rootView = LinearLayout(this@InsertOrEditActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = sahlRound(COLOR_SURFACE, 16f, COLOR_LINE)
                    setPadding(px(12), px(10), px(12), px(10))
                }
                sahlPress(rootView, 16f)

                val (avFrame, avImage, avLetter) = avatar(44)
                rootView.addView(avFrame, LinearLayout.LayoutParams(px(44), px(44)))

                val col = LinearLayout(this@InsertOrEditActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPaddingRelative(px(12), 0, px(8), 0)
                }
                val nameTv = text("", 15.5f, COLOR_TEXT, true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                val subTv = text("", 13f, COLOR_SUB).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    textDirection = View.TEXT_DIRECTION_LTR
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                }
                val matchTv = text("", 12f, COLOR_GOLD).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    visibility = View.GONE
                }
                col.addView(nameTv)
                col.addView(subTv)
                col.addView(matchTv)
                rootView.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                rootView.addView(icon(R.drawable.ic_add, COLOR_GOLD, 20))

                val wrap = LinearLayout(this@InsertOrEditActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, 0, 0, px(8))
                    addView(rootView, LinearLayout.LayoutParams(-1, -2))
                }
                holder = RowHolder(rootView, avFrame, avImage, avLetter, nameTv, subTv, matchTv)
                wrap.tag = holder
                return bind(wrap, holder, shownContacts[position])
            } else {
                holder = convertView.tag as RowHolder
                return bind(convertView, holder, shownContacts[position])
            }
        }

        private fun bind(view: View, h: RowHolder, p: Person): View {
            h.card.setOnClickListener { openExisting(p) }
            h.avFrame.background = oval(COLOR_TONAL)
            h.avLetter.text = p.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: ""
            h.avLetter.setTextColor(COLOR_GOLD)
            Thumbs.load(this@InsertOrEditActivity, p.photo, h.avImage, h.avLetter)

            h.nameTv.text = p.name
            val firstNum = p.numbers.firstOrNull()
            if (firstNum != null) {
                h.subTv.visibility = View.VISIBLE
                h.subTv.text = firstNum
            } else {
                h.subTv.visibility = View.GONE
            }
            val reason = p.matchReason(queryWords, this@InsertOrEditActivity)
            if (reason != null) {
                h.matchTv.visibility = View.VISIBLE
                h.matchTv.text = reason
            } else {
                h.matchTv.visibility = View.GONE
            }
            return view
        }
    }

    private data class RowHolder(
        val card: LinearLayout,
        val avFrame: FrameLayout,
        val avImage: ImageView,
        val avLetter: TextView,
        val nameTv: TextView,
        val subTv: TextView,
        val matchTv: TextView
    )
}
