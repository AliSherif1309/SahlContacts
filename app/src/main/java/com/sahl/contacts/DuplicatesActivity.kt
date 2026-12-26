package com.sahl.contacts

import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

class DuplicatesActivity : SahlActivity() {
    private lateinit var summaryBox: LinearLayout
    private lateinit var listView: ListView
    private lateinit var loadingView: TextView
    private lateinit var emptyView: LinearLayout
    private lateinit var adapter: DupesAdapter

    private sealed class Row {
        data class GroupRow(val group: List<Person>, val combined: String) : Row()
        data class SectionHeader(val title: String) : Row()
        data class NoNumRow(val person: Person) : Row()
    }

    private data class ScanResult(
        val groups: List<List<Person>>,
        val safeGroups: List<List<Person>>,
        val noNum: List<Person>
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        root.addView(header(getString(R.string.duplicates), true))

        summaryBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), px(4), px(16), px(8))
            visibility = View.GONE
        }
        root.addView(summaryBox, LinearLayout.LayoutParams(-1, -2))

        val content = FrameLayout(this)
        adapter = DupesAdapter()
        listView = ListView(this).apply {
            divider = null
            dividerHeight = 0
            selector = ColorDrawable(0)
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            setPadding(px(16), px(4), px(16), px(28))
            this.adapter = this@DuplicatesActivity.adapter
        }
        content.addView(listView, FrameLayout.LayoutParams(-1, -1))

        loadingView = text(getString(R.string.checking), 15f, col(R.color.sub)).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        content.addView(loadingView, FrameLayout.LayoutParams(-1, -1))

        emptyView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(px(32), px(32), px(32), px(32))
            visibility = View.GONE
            val icWrap = FrameLayout(this@DuplicatesActivity).apply {
                background = oval(col(R.color.tonal))
                addView(icon(R.drawable.ic_people, col(R.color.emerald), 32), FrameLayout.LayoutParams(px(32), px(32), Gravity.CENTER))
            }
            addView(icWrap, LinearLayout.LayoutParams(px(72), px(72)))
            addView(text(getString(R.string.no_duplicates), 17f, col(R.color.text), true).apply {
                gravity = Gravity.CENTER
                setPadding(0, px(16), 0, 0)
            })
        }
        content.addView(emptyView, FrameLayout.LayoutParams(-1, -1))

        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun isSafeGroup(g: List<Person>, cc: String): Boolean {
        val seen = HashMap<String, Int>()
        for (p in g) for (n in p.numbers) {
            val k = LastCalledMatcher.canonicalKey(n, cc)
            if (k.length >= 7) {
                val c = (seen[k] ?: 0) + 1
                if (c >= 2) return true
                seen[k] = c
            }
        }
        return false
    }

    private fun load() {
        summaryBox.visibility = View.GONE
        listView.visibility = View.GONE
        emptyView.visibility = View.GONE
        loadingView.visibility = View.VISIBLE
        val cc = Sahl.countryCode(this)
        runBg(
            work = {
                val hidden = if (Vault.unlocked()) emptySet() else Vault.hidden(this)
                val all = try { Repo.list(this).filter { it.lookup !in hidden } } catch (_: Exception) { emptyList() }
                val groups = try { Dupes.find(all, cc) } catch (_: Exception) { emptyList() }
                val safe = groups.filter { isSafeGroup(it, cc) }
                val noNum = all.filter { it.numbers.isEmpty() }
                ScanResult(groups, safe, noNum)
            },
            onUi = { show(it) }
        )
    }

    private fun show(res: ScanResult) {
        loadingView.visibility = View.GONE
        if (res.groups.isEmpty() && res.noNum.isEmpty()) {
            summaryBox.visibility = View.GONE
            listView.visibility = View.GONE
            emptyView.visibility = View.VISIBLE
            adapter.submit(emptyList())
            return
        }

        // Compact top summary header
        summaryBox.removeAllViews()
        val hasSafe = res.safeGroups.isNotEmpty()
        val hasNoNum = res.noNum.isNotEmpty()
        if (hasSafe || hasNoNum) {
            summaryBox.visibility = View.VISIBLE
            if (hasSafe) {
                val mergeSafeBtn = pillButton(getString(R.string.merge_all_safe, res.safeGroups.size), PillStyle.PRIMARY) {
                    confirmMergeAllSafe(res.safeGroups)
                }
                summaryBox.addView(mergeSafeBtn, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (hasNoNum) marginEnd = px(8)
                })
            }
            if (hasNoNum) {
                val cleanNoNumBtn = pillButton(
                    "${getString(R.string.no_number_contacts)} (${res.noNum.size})",
                    PillStyle.TONAL,
                    R.drawable.ic_delete
                ) {
                    confirmDeleteAllNoNumber(res.noNum)
                }.apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                summaryBox.addView(cleanNoNumBtn, LinearLayout.LayoutParams(0, -2, 1f))
            }
        } else {
            summaryBox.visibility = View.GONE
        }

        val rows = ArrayList<Row>()
        val cc = Sahl.countryCode(this)
        for (g in res.groups) {
            val combined = g.flatMap { it.numbers }.distinctBy { LastCalledMatcher.canonicalKey(it, cc) }.joinToString("  ·  ")
            rows.add(Row.GroupRow(g, combined))
        }
        if (res.noNum.isNotEmpty()) {
            rows.add(Row.SectionHeader(getString(R.string.no_number_contacts)))
            for (p in res.noNum) rows.add(Row.NoNumRow(p))
        }

        emptyView.visibility = View.GONE
        listView.visibility = View.VISIBLE
        adapter.submit(rows)
    }

    private fun confirmMergeAllSafe(safeGroups: List<List<Person>>) {
        sahlAlertDialog(
            title = getString(R.string.merge_all_safe, safeGroups.size),
            message = safeGroups.take(5).joinToString("\n") { g -> g.joinToString(" + ") { it.name } },
            positiveText = getString(R.string.merge),
            onPositive = {
                loadingView.visibility = View.VISIBLE
                listView.visibility = View.GONE
                summaryBox.visibility = View.GONE
                runBg(
                    work = {
                        var ok = 0
                        for (g in safeGroups) if (Dupes.merge(this, g)) ok++
                        ok
                    },
                    onUi = { ok ->
                        toast(if (ok > 0) R.string.merged else R.string.merge_failed)
                        load()
                    }
                )
            },
            negativeText = getString(R.string.cancel)
        )
    }

    private fun confirmMergeGroup(g: List<Person>, triggerBtn: View) {
        sahlAlertDialog(
            title = getString(R.string.merge),
            message = g.joinToString("\n") { p ->
                if (p.numbers.isEmpty()) p.name else "${p.name} (${p.numbers.joinToString(", ")})"
            },
            positiveText = getString(R.string.merge),
            onPositive = {
                triggerBtn.isEnabled = false
                runBg(
                    work = { Dupes.merge(this, g) },
                    onUi = { ok ->
                        toast(if (ok) R.string.merged else R.string.merge_failed)
                        load()
                    }
                )
            },
            negativeText = getString(R.string.cancel)
        )
    }

    private fun confirmDeleteNoNumber(p: Person) {
        sahlAlertDialog(
            title = getString(R.string.delete),
            message = getString(R.string.delete_confirm, p.name),
            positiveText = getString(R.string.delete),
            dangerPositive = true,
            onPositive = {
                runBg(
                    work = {
                        Repo.full(this, p.id, true)?.let { TrashStore.save(this, it) }
                        Repo.delete(this, p.id, p.lookup)
                        Sahl.announce(this, Sahl.EVENT_CONTACTS_CHANGED)
                        FavWidget.refresh(this)
                    },
                    onUi = {
                        toast(R.string.moved_to_trash)
                        load()
                    }
                )
            },
            negativeText = getString(R.string.cancel)
        )
    }

    private fun confirmDeleteAllNoNumber(people: List<Person>) {
        sahlAlertDialog(
            title = "${getString(R.string.no_number_contacts)} (${people.size})",
            message = people.take(6).joinToString("\n") { it.name },
            positiveText = getString(R.string.delete),
            dangerPositive = true,
            onPositive = {
                loadingView.visibility = View.VISIBLE
                listView.visibility = View.GONE
                summaryBox.visibility = View.GONE
                runBg(
                    work = {
                        for (p in people) {
                            Repo.full(this, p.id, true)?.let { TrashStore.save(this, it) }
                            Repo.delete(this, p.id, p.lookup)
                        }
                        Sahl.announce(this, Sahl.EVENT_CONTACTS_CHANGED)
                        FavWidget.refresh(this)
                    },
                    onUi = {
                        toast(R.string.moved_to_trash)
                        load()
                    }
                )
            },
            negativeText = getString(R.string.cancel)
        )
    }

    private inner class DupesAdapter : BaseAdapter() {
        private var items: List<Row> = emptyList()

        fun submit(rows: List<Row>) {
            items = rows
            notifyDataSetChanged()
        }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 3
        override fun getItemViewType(position: Int) = when (items[position]) {
            is Row.GroupRow -> 0
            is Row.SectionHeader -> 1
            is Row.NoNumRow -> 2
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            return when (val row = items[position]) {
                is Row.GroupRow -> bindGroup(row, convertView)
                is Row.SectionHeader -> bindHeader(row, convertView)
                is Row.NoNumRow -> bindNoNum(row, convertView)
            }
        }

        private inner class GroupHolder(
            val membersBox: LinearLayout,
            val combinedTv: TextView,
            val mergeBtn: TextView
        )

        private fun bindGroup(row: Row.GroupRow, convertView: View?): View {
            val wrap: FrameLayout
            val holder: GroupHolder
            if (convertView == null) {
                val c = card().apply {
                    background = round(col(R.color.card), 22f, col(R.color.line))
                    setPadding(px(16), px(14), px(16), px(14))
                }
                val membersBox = LinearLayout(this@DuplicatesActivity).apply { orientation = LinearLayout.VERTICAL }
                val combinedTv = text("", 12.5f, col(R.color.emerald), true).apply {
                    textDirection = View.TEXT_DIRECTION_LTR
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                    setPadding(0, px(2), 0, px(10))
                }
                val mergeBtn = pillButton(getString(R.string.merge), PillStyle.PRIMARY) {}
                c.addView(membersBox, LinearLayout.LayoutParams(-1, -2))
                c.addView(combinedTv, LinearLayout.LayoutParams(-1, -2))
                c.addView(mergeBtn, LinearLayout.LayoutParams(-1, -2))
                wrap = FrameLayout(this@DuplicatesActivity).apply {
                    setPadding(0, px(6), 0, px(6))
                    addView(c, FrameLayout.LayoutParams(-1, -2))
                }
                holder = GroupHolder(membersBox, combinedTv, mergeBtn)
                wrap.tag = holder
            } else {
                wrap = convertView as FrameLayout
                holder = wrap.tag as GroupHolder
            }

            holder.membersBox.removeAllViews()
            row.group.forEachIndexed { idx, p ->
                if (idx > 0) {
                    holder.membersBox.addView(View(this@DuplicatesActivity).apply {
                        setBackgroundColor(col(R.color.line))
                    }, LinearLayout.LayoutParams(-1, 1).apply { topMargin = px(4); bottomMargin = px(6) })
                }
                holder.membersBox.addView(text(p.name, 16f, col(R.color.text), true))
                if (p.numbers.isNotEmpty()) {
                    holder.membersBox.addView(text(p.numbers.joinToString("  ·  "), 13f, col(R.color.sub)).apply {
                        textDirection = View.TEXT_DIRECTION_LTR
                        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                        setPadding(0, px(2), 0, px(4))
                    })
                }
            }
            if (row.combined.isNotEmpty()) {
                holder.combinedTv.visibility = View.VISIBLE
                holder.combinedTv.text = "→ ${row.combined}"
            } else {
                holder.combinedTv.visibility = View.GONE
            }
            holder.mergeBtn.isEnabled = true
            holder.mergeBtn.setOnClickListener { confirmMergeGroup(row.group, holder.mergeBtn) }
            return wrap
        }

        private fun bindHeader(row: Row.SectionHeader, convertView: View?): View {
            val tv = (convertView as? TextView) ?: label(row.title).apply {
                setPaddingRelative(px(4), px(16), px(4), px(6))
            }
            tv.text = row.title
            return tv
        }

        private inner class NoNumHolder(
            val avatarTv: TextView,
            val nameTv: TextView,
            val deleteBtn: FrameLayout
        )

        private fun bindNoNum(row: Row.NoNumRow, convertView: View?): View {
            val wrap: FrameLayout
            val holder: NoNumHolder
            if (convertView == null) {
                val c = card().apply {
                    background = round(col(R.color.card), 18f, col(R.color.line))
                    setPadding(px(14), px(10), px(10), px(10))
                }
                val line = LinearLayout(this@DuplicatesActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val avatarTv = text("", 15f, 0xFFFFFFFF.toInt(), true).apply { gravity = Gravity.CENTER }
                val nameTv = text("", 15.5f, col(R.color.text), true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPaddingRelative(px(12), 0, px(8), 0)
                }
                val deleteBtn = iconButton(R.drawable.ic_delete, col(R.color.tonal), col(R.color.danger), 38, 18) {}
                line.addView(avatarTv, LinearLayout.LayoutParams(px(38), px(38)))
                line.addView(nameTv, LinearLayout.LayoutParams(0, -2, 1f))
                line.addView(deleteBtn)
                c.addView(line)
                wrap = FrameLayout(this@DuplicatesActivity).apply {
                    setPadding(0, px(4), 0, px(4))
                    addView(c, FrameLayout.LayoutParams(-1, -2))
                }
                holder = NoNumHolder(avatarTv, nameTv, deleteBtn)
                wrap.tag = holder
            } else {
                wrap = convertView as FrameLayout
                holder = wrap.tag as NoNumHolder
            }

            val p = row.person
            holder.avatarTv.background = oval(avatarColor(p.name))
            holder.avatarTv.text = Norm.section(p.name).let { if (it == "#") p.name.take(1) else it }
            holder.nameTv.text = p.name
            holder.deleteBtn.setOnClickListener { confirmDeleteNoNumber(p) }
            return wrap
        }
    }
}
