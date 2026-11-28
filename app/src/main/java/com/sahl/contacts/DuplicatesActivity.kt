package com.sahl.contacts

import android.os.Bundle
import android.view.Gravity
import android.widget.*

class DuplicatesActivity : SahlActivity() {
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        root.addView(header(getString(R.string.duplicates), true))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(8), px(16), px(32)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun isSafeGroup(g: List<Person>): Boolean {
        val seen = HashMap<String, Int>()
        for (p in g) for (n in p.numbers) {
            val k = Norm.phoneKey(n)
            if (k.length >= 8) {
                val c = (seen[k] ?: 0) + 1
                if (c >= 2) return true
                seen[k] = c
            }
        }
        return false
    }

    private fun load() {
        body.removeAllViews()
        body.addView(text(getString(R.string.checking), 15f, col(R.color.sub)).apply { setPadding(0, px(24), 0, 0); gravity = Gravity.CENTER })
        Thread {
            val hidden = Vault.hidden(this)
            val all = try { Repo.list(this).filter { it.lookup !in hidden } } catch (e: Exception) { emptyList() }
            val groups = try { Dupes.find(all) } catch (e: Exception) { emptyList() }
            val noNum = all.filter { it.numbers.isEmpty() }
            runOnUiThread { show(groups, noNum) }
        }.start()
    }

    private fun show(groups: List<List<Person>>, noNum: List<Person>) {
        body.removeAllViews()
        if (groups.isEmpty() && noNum.isEmpty()) {
            body.addView(text(getString(R.string.no_duplicates), 16f, col(R.color.sub)).apply { setPadding(0, px(32), 0, 0); gravity = Gravity.CENTER })
            return
        }
        val safeGroups = groups.filter { isSafeGroup(it) }
        if (safeGroups.size >= 2) {
            body.addView(text(getString(R.string.merge_all_safe, safeGroups.size), 14f, 0xFFFFFFFF.toInt(), true).apply {
                gravity = Gravity.CENTER; background = round(col(R.color.emerald), 18f); setPadding(px(16), px(12), px(16), px(12))
                setOnClickListener {
                    isEnabled = false
                    Thread {
                        var ok = 0
                        for (g in safeGroups) if (Dupes.merge(this@DuplicatesActivity, g)) ok++
                        runOnUiThread { toast(if (ok > 0) R.string.merged else R.string.merge_failed); load() }
                    }.start()
                }
            }.press(18f), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(8) })
        }

        for (g in groups) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = round(col(R.color.card), 22f)
                setPadding(px(16), px(12), px(16), px(12))
            }
            for (p in g) {
                card.addView(text(p.name, 16f, col(R.color.text), true))
                if (p.numbers.isNotEmpty()) card.addView(text(p.numbers.joinToString("  ·  "), 13f, col(R.color.sub)).apply {
                    textDirection = android.view.View.TEXT_DIRECTION_LTR; setPadding(0, 0, 0, px(6))
                })
            }
            val combined = g.flatMap { it.numbers }.distinctBy { Norm.phoneKey(it) }
            if (combined.isNotEmpty()) {
                card.addView(text("→ " + combined.joinToString("  ·  "), 12f, col(R.color.emerald)).apply {
                    textDirection = android.view.View.TEXT_DIRECTION_LTR; setPadding(0, 0, 0, px(6))
                })
            }
            card.addView(Button(this).apply {
                text = getString(R.string.merge); typeface = font
                setOnClickListener {
                    isEnabled = false
                    Thread {
                        val ok = Dupes.merge(this@DuplicatesActivity, g)
                        runOnUiThread { toast(if (ok) R.string.merged else R.string.merge_failed); load() }
                    }.start()
                }
            })
            body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
        }

        if (noNum.isNotEmpty()) {
            body.addView(label(getString(R.string.no_number_contacts)).apply { setPadding(px(4), px(20), 0, px(4)) })
            for (p in noNum) {
                val c = card()
                val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
                row.addView(text(p.name, 15f, col(R.color.text), true), LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(iconButton(R.drawable.ic_delete, 0, col(R.color.danger), 38, 20) {
                    Thread {
                        Repo.full(this@DuplicatesActivity, p.id, true)?.let { TrashStore.save(this@DuplicatesActivity, it) }
                        Repo.delete(this@DuplicatesActivity, p.id, p.lookup)
                        Sahl.announce(this@DuplicatesActivity, Sahl.EVENT_CONTACTS_CHANGED)
                        runOnUiThread { toast(R.string.moved_to_trash); load() }
                    }.start()
                })
                c.addView(row)
                body.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
            }
        }
    }
}
