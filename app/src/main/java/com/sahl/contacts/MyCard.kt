package com.sahl.contacts

import android.app.AlertDialog
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.text.InputType
import android.view.Gravity
import android.view.View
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

    fun vcard(d: MyCardData): String = buildString {
        appendLine("BEGIN:VCARD")
        appendLine("VERSION:3.0")
        appendLine("FN:${d.name.ifBlank { "My Card" }}")
        if (d.sCompany && d.company.isNotBlank()) appendLine("ORG:${d.company}")
        if (d.sCompany && d.jobTitle.isNotBlank()) appendLine("TITLE:${d.jobTitle}")
        if (d.sPersonal && d.personal.isNotBlank()) appendLine("TEL;TYPE=CELL:${d.personal}")
        if (d.sWork && d.work.isNotBlank()) appendLine("TEL;TYPE=WORK:${d.work}")
        if (d.sEmail && d.email.isNotBlank()) appendLine("EMAIL:${d.email}")
        if (d.sWebsite && d.website.isNotBlank()) appendLine("URL:${d.website}")
        if (d.sAddress && d.address.isNotBlank()) appendLine("ADR:;;${d.address};;;;")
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
            val emptyCard = card().apply { gravity = Gravity.CENTER_HORIZONTAL }
            emptyCard.addView(icon(R.drawable.ic_qr, col(R.color.emerald), 52))
            emptyCard.addView(text(getString(R.string.my_card_hint), 14f, col(R.color.sub)).apply {
                gravity = Gravity.CENTER; setPadding(0, px(12), 0, px(12))
            })
            emptyCard.addView(Button(this).apply {
                text = getString(R.string.edit_my_card); typeface = font
                setOnClickListener { editCard() }
            })
            body.addView(emptyCard)
            return
        }

        val qrCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = round(col(R.color.card), 24f, col(R.color.gold))
            setPadding(px(20), px(20), px(20), px(20))
        }
        qrCard.addView(text(d.name.ifBlank { getString(R.string.my_card) }, 22f, col(R.color.text), true).apply { gravity = Gravity.CENTER })
        val sub = if (d.sCompany) listOfNotNull(d.jobTitle.takeIf { it.isNotBlank() }, d.company.takeIf { it.isNotBlank() }).joinToString(" · ") else ""
        if (sub.isNotBlank()) qrCard.addView(text(sub, 14f, col(R.color.emerald), true).apply { gravity = Gravity.CENTER; setPadding(0, px(2), 0, 0) })

        val size = px(220)
        val bmp = try { Qr.bitmap(MyCardStore.vcard(d), size) } catch (e: Exception) { null }
        if (bmp != null) {
            qrCard.addView(ImageView(this).apply {
                setImageBitmap(bmp); background = round(0xFFFFFFFF.toInt(), 18f); setPadding(px(12), px(12), px(12), px(12))
            }, LinearLayout.LayoutParams(size + px(24), size + px(24)).apply { topMargin = px(16); bottomMargin = px(12) })
        }
        qrCard.addView(text(MyCardStore.formattedText(d).substringAfter('\n', ""), 13f, col(R.color.sub)).apply {
            gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR
        })
        body.addView(qrCard)

        body.addView(text(getString(R.string.my_card_hint), 12f, col(R.color.sub)).apply {
            gravity = Gravity.CENTER; setPadding(px(8), px(14), px(8), px(8))
        })

        // Selective field toggle chips
        val chips = LinearLayout(this).apply { setPadding(px(4), px(4), px(4), px(4)) }
        fun chip(label: Int, present: Boolean, on: Boolean, toggle: (MyCardData) -> MyCardData) {
            if (!present) return
            chips.addView(text(getString(label), 13f, if (on) 0xFFFFFFFF.toInt() else col(R.color.text), on).apply {
                background = round(if (on) col(R.color.emerald) else col(R.color.tonal), 18f)
                setPadding(px(14), px(8), px(14), px(8))
                setOnClickListener { MyCardStore.save(this@MyCardActivity, toggle(d)); render() }
            }.press(18f), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) })
        }
        chip(R.string.personal_phone, d.personal.isNotBlank(), d.sPersonal) { it.copy(sPersonal = !it.sPersonal) }
        chip(R.string.work_phone, d.work.isNotBlank(), d.sWork) { it.copy(sWork = !it.sWork) }
        chip(R.string.email, d.email.isNotBlank(), d.sEmail) { it.copy(sEmail = !it.sEmail) }
        chip(R.string.company, d.company.isNotBlank() || d.jobTitle.isNotBlank(), d.sCompany) { it.copy(sCompany = !it.sCompany) }
        chip(R.string.website, d.website.isNotBlank(), d.sWebsite) { it.copy(sWebsite = !it.sWebsite) }
        chip(R.string.address, d.address.isNotBlank(), d.sAddress) { it.copy(sAddress = !it.sAddress) }
        body.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })

        val btns = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, px(18), 0, 0) }
        btns.addView(text(getString(R.string.share_vcf), 14f, 0xFFFFFFFF.toInt(), true).apply {
            gravity = Gravity.CENTER; background = round(col(R.color.emerald), 20f); setPadding(px(18), px(12), px(18), px(12))
            setOnClickListener { shareVcf(d) }
        }.press(20f), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) })
        btns.addView(text(getString(R.string.share_text), 14f, col(R.color.emerald), true).apply {
            gravity = Gravity.CENTER; background = round(col(R.color.tonal), 20f); setPadding(px(18), px(12), px(18), px(12))
            setOnClickListener {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, MyCardStore.formattedText(d))
                try { startActivity(Intent.createChooser(i, getString(R.string.share))) } catch (e: Exception) { }
            }
        }.press(20f), LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(btns)
    }

    private fun shareVcf(d: MyCardData) {
        try {
            val dir = File(cacheDir, "vcf").apply { mkdirs() }
            val file = File(dir, "MyCard.vcf")
            file.writeText(MyCardStore.vcard(d))
            val uri = Uri.parse("content://com.sahl.contacts.vcf/MyCard.vcf")
            val i = Intent(Intent.ACTION_SEND).setType("text/x-vcard").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, getString(R.string.share_vcf)))
        } catch (e: Exception) { }
    }

    private fun editCard() {
        val d = MyCardStore.load(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(8), px(16), px(8)) }
        fun field(hint: Int, v: String, type: Int = InputType.TYPE_CLASS_TEXT): EditText {
            val et = EditText(this).apply {
                setHint(hint); setText(v); inputType = type; typeface = font; textSize = 15f
            }
            box.addView(et)
            return et
        }
        val nameEt = field(R.string.name, d.name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val companyEt = field(R.string.company, d.company, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val titleEt = field(R.string.job_title, d.jobTitle, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val personalEt = field(R.string.personal_phone, d.personal, InputType.TYPE_CLASS_PHONE)
        val workEt = field(R.string.work_phone, d.work, InputType.TYPE_CLASS_PHONE)
        val emailEt = field(R.string.email, d.email, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val webEt = field(R.string.website, d.website, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val addrEt = field(R.string.address, d.address)
        AlertDialog.Builder(this).setTitle(R.string.edit_my_card)
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(R.string.save) { _, _ ->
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
                render()
            }
            .setNegativeButton(R.string.cancel, null).show()
    }
}

/** Serves generated .vcf files from cacheDir/vcf/ for sharing. */
class VcfProvider : ContentProvider() {
    override fun onCreate() = true
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val c = context ?: return null
        val name = uri.lastPathSegment?.takeIf { it.endsWith(".vcf") && !it.contains('/') && !it.contains("..") } ?: return null
        val f = File(File(c.cacheDir, "vcf"), name)
        return if (f.exists()) ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY) else null
    }
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String = "text/x-vcard"
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
