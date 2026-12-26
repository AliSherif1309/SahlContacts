package com.sahl.contacts

import android.app.Dialog
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.*
import org.json.JSONObject
import java.io.File

data class MyCardData(
    val name: String = "", val company: String = "", val jobTitle: String = "",
    val personal: String = "", val work: String = "", val email: String = "",
    val website: String = "", val address: String = "",
    val sPersonal: Boolean = true, val sWork: Boolean = true, val sEmail: Boolean = true,
    val sCompany: Boolean = true, val sWebsite: Boolean = true, val sAddress: Boolean = false
)

object MyCardStore {
    fun load(c: Context): MyCardData = try {
        val j = JSONObject(Sahl.prefs(c).getString("my_card", "{}") ?: "{}")
        MyCardData(
            j.optString("name"), j.optString("company"), j.optString("jobTitle"),
            j.optString("personal"), j.optString("work"), j.optString("email"),
            j.optString("website"), j.optString("address"),
            j.optBoolean("sPersonal", true), j.optBoolean("sWork", true), j.optBoolean("sEmail", true),
            j.optBoolean("sCompany", true), j.optBoolean("sWebsite", true), j.optBoolean("sAddress", false)
        )
    } catch (e: Exception) { MyCardData() }

    fun save(c: Context, d: MyCardData) {
        val j = JSONObject()
            .put("name", d.name).put("company", d.company).put("jobTitle", d.jobTitle)
            .put("personal", d.personal).put("work", d.work).put("email", d.email)
            .put("website", d.website).put("address", d.address)
            .put("sPersonal", d.sPersonal).put("sWork", d.sWork).put("sEmail", d.sEmail)
            .put("sCompany", d.sCompany).put("sWebsite", d.sWebsite).put("sAddress", d.sAddress)
        Sahl.prefs(c).edit().putString("my_card", j.toString()).apply()
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\r\n", "\\n")
        .replace("\r", "\\n")
        .replace("\n", "\\n")
        .replace(";", "\\;")
        .replace(",", "\\,")

    fun vcard(d: MyCardData): String = buildString {
        val fn = d.name.trim().ifBlank { "My Card" }
        val parts = fn.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val nField = if (parts.size >= 2) {
            "${esc(parts.last())};${esc(parts.dropLast(1).joinToString(" "))};;;"
        } else {
            ";${esc(fn)};;;"
        }
        appendLine("BEGIN:VCARD")
        appendLine("VERSION:3.0")
        appendLine("N:$nField")
        appendLine("FN:${esc(fn)}")
        if (d.sCompany && d.company.isNotBlank()) appendLine("ORG:${esc(d.company.trim())}")
        if (d.sCompany && d.jobTitle.isNotBlank()) appendLine("TITLE:${esc(d.jobTitle.trim())}")
        if (d.sPersonal && d.personal.isNotBlank()) appendLine("TEL;TYPE=CELL:${esc(d.personal.trim())}")
        if (d.sWork && d.work.isNotBlank()) appendLine("TEL;TYPE=WORK:${esc(d.work.trim())}")
        if (d.sEmail && d.email.isNotBlank()) appendLine("EMAIL:${esc(d.email.trim())}")
        if (d.sWebsite && d.website.isNotBlank()) appendLine("URL:${esc(d.website.trim())}")
        if (d.sAddress && d.address.isNotBlank()) appendLine("ADR:;;${esc(d.address.trim())};;;;")
        append("END:VCARD")
    }

    fun formattedText(d: MyCardData): String = buildList {
        if (d.name.isNotBlank()) add(d.name)
        if (d.sCompany) listOfNotNull(d.jobTitle.takeIf { it.isNotBlank() }, d.company.takeIf { it.isNotBlank() }).takeIf { it.isNotEmpty() }?.let { add(it.joinToString(" · ")) }
        if (d.sPersonal && d.personal.isNotBlank()) add(d.personal)
        if (d.sWork && d.work.isNotBlank()) add(d.work)
        if (d.sEmail && d.email.isNotBlank()) add(d.email)
        if (d.sWebsite && d.website.isNotBlank()) add(d.website)
        if (d.sAddress && d.address.isNotBlank()) add(d.address)
    }.joinToString("\n")
}

class MyCardActivity : SahlActivity() {
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        root.addView(header(getString(R.string.my_card), true, listOf(R.drawable.ic_edit to { editCard() })))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(8), px(16), px(32)) }
        root.addView(ScrollView(this).apply { addView(body); isVerticalScrollBarEnabled = false }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        render()
    }

    private fun render() {
        body.removeAllViews()
        val d = MyCardStore.load(this)
        if (d.name.isBlank() && d.personal.isBlank() && d.work.isBlank() && d.email.isBlank()) {
            val emptyCard = card().apply {
                background = round(col(R.color.card), 24f, col(R.color.gold))
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(px(24), px(28), px(24), px(24))
            }
            val icWrap = FrameLayout(this).apply {
                background = oval(col(R.color.tonal))
                addView(icon(R.drawable.ic_qr, col(R.color.emerald), 36), FrameLayout.LayoutParams(px(36), px(36), Gravity.CENTER))
            }
            emptyCard.addView(icWrap, LinearLayout.LayoutParams(px(76), px(76)))
            emptyCard.addView(text(getString(R.string.my_card_hint), 14.5f, col(R.color.sub)).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.2f)
                setPadding(0, px(16), 0, px(18))
            })
            emptyCard.addView(
                pillButton(getString(R.string.edit_my_card), PillStyle.PRIMARY, R.drawable.ic_edit) { editCard() },
                LinearLayout.LayoutParams(-1, -2)
            )
            body.addView(emptyCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
            return
        }

        // ── Personal QR Card ──
        val qrCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = round(col(R.color.card), 24f, col(R.color.gold))
            setPadding(px(20), px(22), px(20), px(20))
            elevation = 2f * dp
        }
        qrCard.addView(text(d.name.ifBlank { getString(R.string.my_card) }, 22f, col(R.color.text), true).apply {
            gravity = Gravity.CENTER
        })
        val sub = if (d.sCompany) listOfNotNull(
            d.jobTitle.takeIf { it.isNotBlank() },
            d.company.takeIf { it.isNotBlank() }
        ).joinToString(" · ") else ""
        if (sub.isNotBlank()) {
            qrCard.addView(text(sub, 14f, col(R.color.emerald), true).apply {
                gravity = Gravity.CENTER
                setPadding(0, px(4), 0, 0)
            })
        }

        // Crisp white quiet-zone framing behind QR for reliable dark-mode scanning
        val qrSize = px(220)
        val qrIv = ImageView(this)
        val quietZone = FrameLayout(this).apply {
            background = round(0xFFFFFFFF.toInt(), 20f, col(R.color.line))
            setPadding(px(18), px(18), px(18), px(18))
            addView(qrIv, FrameLayout.LayoutParams(qrSize, qrSize, Gravity.CENTER))
        }
        qrCard.addView(quietZone, LinearLayout.LayoutParams(-2, -2).apply {
            topMargin = px(18)
            bottomMargin = px(14)
        })
        val vcardText = MyCardStore.vcard(d)
        runBg(
            work = { try { Qr.bitmap(vcardText, qrSize) } catch (_: Exception) { null } },
            onUi = { bmp -> if (bmp != null) qrIv.setImageBitmap(bmp) }
        )

        val preview = MyCardStore.formattedText(d).substringAfter('\n', "")
        if (preview.isNotBlank()) {
            qrCard.addView(text(preview, 13.5f, col(R.color.sub)).apply {
                gravity = Gravity.CENTER
                textDirection = View.TEXT_DIRECTION_LTR
                setLineSpacing(0f, 1.2f)
            })
        }
        body.addView(qrCard, LinearLayout.LayoutParams(-1, -2))

        // ── Selectable Emerald & Gold Field-Visibility Chips ──
        body.addView(text(getString(R.string.my_card_hint), 12.5f, col(R.color.sub)).apply {
            gravity = Gravity.CENTER
            setPadding(px(8), px(16), px(8), px(10))
        })

        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(2), px(4), px(2), px(4))
        }
        fun chip(labelRes: Int, present: Boolean, on: Boolean, toggle: (MyCardData) -> MyCardData) {
            if (!present) return
            val labelText = if (on) "✓ ${getString(labelRes)}" else getString(labelRes)
            chips.addView(text(labelText, 13f, if (on) 0xFFFFFFFF.toInt() else col(R.color.text), on).apply {
                background = round(
                    if (on) col(R.color.emerald) else col(R.color.tonal),
                    18f,
                    if (on) col(R.color.gold) else col(R.color.line)
                )
                setPadding(px(14), px(9), px(14), px(9))
                setOnClickListener {
                    MyCardStore.save(this@MyCardActivity, toggle(d))
                    render()
                }
            }.press(18f), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) })
        }
        chip(R.string.personal_phone, d.personal.isNotBlank(), d.sPersonal) { it.copy(sPersonal = !it.sPersonal) }
        chip(R.string.work_phone, d.work.isNotBlank(), d.sWork) { it.copy(sWork = !it.sWork) }
        chip(R.string.email, d.email.isNotBlank(), d.sEmail) { it.copy(sEmail = !it.sEmail) }
        chip(R.string.company, d.company.isNotBlank() || d.jobTitle.isNotBlank(), d.sCompany) { it.copy(sCompany = !it.sCompany) }
        chip(R.string.website, d.website.isNotBlank(), d.sWebsite) { it.copy(sWebsite = !it.sWebsite) }
        chip(R.string.address, d.address.isNotBlank(), d.sAddress) { it.copy(sAddress = !it.sAddress) }
        if (chips.childCount > 0) {
            body.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            }, LinearLayout.LayoutParams(-1, -2))
        }

        // ── Styled Pill Actions: Share VCF, Share Text, Edit ──
        val shareRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, px(18), 0, 0)
        }
        shareRow.addView(
            pillButton(getString(R.string.share_vcf), PillStyle.PRIMARY, R.drawable.ic_share) { shareVcf(d) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) }
        )
        shareRow.addView(
            pillButton(getString(R.string.share_text), PillStyle.TONAL, R.drawable.ic_chat) {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, MyCardStore.formattedText(d))
                try { startActivity(Intent.createChooser(i, getString(R.string.share))) } catch (_: Exception) { }
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        body.addView(shareRow, LinearLayout.LayoutParams(-1, -2))

        body.addView(
            pillButton(getString(R.string.edit_my_card), PillStyle.OUTLINED, R.drawable.ic_edit) { editCard() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) }
        )
    }

    private fun shareVcf(d: MyCardData) {
        val vcard = MyCardStore.vcard(d)
        runBg(
            work = {
                try {
                    val dir = File(cacheDir, "vcf").apply { mkdirs() }
                    File(dir, "MyCard.vcf").writeText(vcard)
                    true
                } catch (_: Exception) { false }
            },
            onUi = { ok ->
                if (!ok) return@runBg
                try {
                    val uri = Uri.parse("content://com.sahl.contacts.vcf/MyCard.vcf")
                    val i = Intent(Intent.ACTION_SEND).setType("text/x-vcard")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(i, getString(R.string.share_vcf)))
                } catch (_: Exception) { }
            }
        )
    }

    private fun editCard() {
        val d = MyCardStore.load(this)
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(col(R.color.card), 26f, col(R.color.gold))
            setPadding(px(20), px(18), px(20), px(18))
            elevation = 8f * dp
        }
        box.addView(text(getString(R.string.edit_my_card), 18.5f, col(R.color.text), true).apply {
            setPadding(px(2), 0, px(2), px(10))
        })

        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun field(hint: Int, v: String, type: Int = InputType.TYPE_CLASS_TEXT): EditText {
            fields.addView(text(getString(hint), 12.5f, col(R.color.emerald), true).apply {
                setPaddingRelative(px(4), px(8), 0, px(4))
            })
            val et = EditText(this).apply {
                setHint(hint)
                setText(v)
                inputType = type
                typeface = font
                textSize = 15f
                setTextColor(col(R.color.text))
                setHintTextColor(col(R.color.sub))
                background = round(col(R.color.tonal), 14f, col(R.color.line))
                setPadding(px(12), px(10), px(12), px(10))
            }
            fields.addView(et, LinearLayout.LayoutParams(-1, -2))
            return et
        }
        val nameEt = field(R.string.name, d.name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val companyEt = field(R.string.company, d.company, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val titleEt = field(R.string.job_title, d.jobTitle, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val personalEt = field(R.string.personal_phone, d.personal, InputType.TYPE_CLASS_PHONE).apply { textDirection = View.TEXT_DIRECTION_LTR }
        val workEt = field(R.string.work_phone, d.work, InputType.TYPE_CLASS_PHONE).apply { textDirection = View.TEXT_DIRECTION_LTR }
        val emailEt = field(R.string.email, d.email, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val webEt = field(R.string.website, d.website, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val addrEt = field(R.string.address, d.address)

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(fields)
        }
        box.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = px(14) })

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        bar.addView(
            pillButton(getString(R.string.cancel), PillStyle.OUTLINED) { dialog.dismiss() },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) }
        )
        bar.addView(
            pillButton(getString(R.string.save), PillStyle.PRIMARY) {
                MyCardStore.save(this, d.copy(
                    name = nameEt.text.toString().trim(),
                    company = companyEt.text.toString().trim(),
                    jobTitle = titleEt.text.toString().trim(),
                    personal = personalEt.text.toString().trim(),
                    work = workEt.text.toString().trim(),
                    email = emailEt.text.toString().trim(),
                    website = webEt.text.toString().trim(),
                    address = addrEt.text.toString().trim()
                ))
                dialog.dismiss()
                render()
            },
            LinearLayout.LayoutParams(-2, -2)
        )
        box.addView(bar, LinearLayout.LayoutParams(-1, -2))

        val wrap = FrameLayout(this).apply {
            setPadding(px(18), px(24), px(18), px(24))
            addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        }
        val basePadL = wrap.paddingLeft
        val basePadT = wrap.paddingTop
        val basePadR = wrap.paddingRight
        val basePadB = wrap.paddingBottom
        wrap.setOnApplyWindowInsetsListener { v, insets ->
            val (il, it, ir, ib) = if (android.os.Build.VERSION.SDK_INT >= 30) {
                val ins = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars() or
                        android.view.WindowInsets.Type.displayCutout() or
                        android.view.WindowInsets.Type.ime()
                )
                intArrayOf(ins.left, ins.top, ins.right, ins.bottom)
            } else {
                @Suppress("DEPRECATION")
                intArrayOf(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            v.setPadding(basePadL + il, basePadT + it, basePadR + ir, basePadB + ib)
            insets
        }
        dialog.setContentView(wrap)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(0))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            w.setGravity(Gravity.CENTER)
            @Suppress("DEPRECATION")
            w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if (android.os.Build.VERSION.SDK_INT in 30..34) {
                @Suppress("DEPRECATION")
                w.setDecorFitsSystemWindows(false)
            }
        }
        dialog.show()
        wrap.requestApplyInsets()
    }
}

/** Serves generated .vcf files from cacheDir/vcf/ for sharing. */
class VcfProvider : ContentProvider() {
    override fun onCreate() = true
    private fun resolveFile(uri: Uri): File? {
        val c = context ?: return null
        val name = uri.lastPathSegment?.takeIf { it.endsWith(".vcf") && !it.contains('/') && !it.contains("..") } ?: return null
        val f = File(File(c.cacheDir, "vcf"), name)
        return if (f.exists()) f else null
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val f = resolveFile(uri) ?: return null
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? {
        val f = resolveFile(u) ?: return null
        val cols = p ?: arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE)
        val cursor = android.database.MatrixCursor(cols, 1)
        val row = cols.map { col ->
            when (col) {
                android.provider.OpenableColumns.DISPLAY_NAME -> f.name
                android.provider.OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }.toTypedArray()
        cursor.addRow(row)
        return cursor
    }
    override fun getType(u: Uri): String = "text/x-vcard"
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
