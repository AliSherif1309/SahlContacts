package com.sahl.contacts

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Phone
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Lightweight pure-Kotlin vCard (2.1 / 3.0 / 4.0) parser and importer. */
object VcfImporter {
    data class ParsedCard(
        val name: String = "",
        val phones: List<PhoneNum> = emptyList(),
        val emails: List<String> = emptyList(),
        val company: String? = null,
        val jobTitle: String? = null,
        val nickname: String? = null,
        val address: String? = null,
        val website: String? = null,
        val birthday: String? = null,
        val note: String? = null
    )

    internal fun unfold(raw: String): List<String> {
        val out = ArrayList<String>()
        val lines = raw.replace("\r\n", "\n").replace("\r", "\n").split('\n')
        for (line in lines) {
            if ((line.startsWith(' ') || line.startsWith('\t')) && out.isNotEmpty()) {
                out[out.lastIndex] = out.last() + line.substring(1)
            } else if (out.isNotEmpty() && out.last().endsWith("=") && out.last().contains("QUOTED-PRINTABLE", ignoreCase = true)) {
                out[out.lastIndex] = out.last().dropLast(1) + line
            } else {
                out.add(line)
            }
        }
        return out
    }

    internal fun decodeQuotedPrintable(input: String): String {
        val bytes = ByteArrayOutputStream()
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '=' && i + 2 < input.length) {
                val hi = input[i + 1].digitToIntOrNull(16)
                val lo = input[i + 2].digitToIntOrNull(16)
                if (hi != null && lo != null) {
                    bytes.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            bytes.write(ch.code and 0xFF)
            i++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    internal fun splitUnescaped(s: String, delim: Char): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                cur.append(ch).append(s[i + 1])
                i += 2
            } else if (ch == delim) {
                out.add(cur.toString())
                cur.setLength(0)
                i++
            } else {
                cur.append(ch)
                i++
            }
        }
        out.add(cur.toString())
        return out
    }

    internal fun unescape(s: String): String = buildString(s.length) {
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                val next = s[i + 1]
                when (next) {
                    'n', 'N' -> append('\n')
                    '\\', ';', ',' -> append(next)
                    else -> append(next)
                }
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }

    fun parse(raw: String): List<ParsedCard> {
        val cards = ArrayList<ParsedCard>()
        var inCard = false
        var fn = ""
        var structuredName = ""
        val phones = ArrayList<PhoneNum>()
        val emails = ArrayList<String>()
        var company: String? = null
        var jobTitle: String? = null
        var nickname: String? = null
        var address: String? = null
        var website: String? = null
        var birthday: String? = null
        var note: String? = null

        fun reset() {
            fn = ""; structuredName = ""; phones.clear(); emails.clear()
            company = null; jobTitle = null; nickname = null; address = null
            website = null; birthday = null; note = null
        }

        for (line in unfold(raw)) {
            val trimmed = line.trim()
            if (trimmed.equals("BEGIN:VCARD", ignoreCase = true)) {
                inCard = true; reset(); continue
            }
            if (trimmed.equals("END:VCARD", ignoreCase = true)) {
                if (inCard) {
                    val display = fn.ifBlank { structuredName }.trim()
                    if (display.isNotEmpty() || phones.isNotEmpty()) {
                        cards.add(
                            ParsedCard(
                                name = display,
                                phones = phones.toList(),
                                emails = emails.toList(),
                                company = company,
                                jobTitle = jobTitle,
                                nickname = nickname,
                                address = address,
                                website = website,
                                birthday = birthday,
                                note = note
                            )
                        )
                    }
                }
                inCard = false; continue
            }
            if (!inCard) continue
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val header = line.substring(0, colon).uppercase()
            var value = line.substring(colon + 1)
            val isQp = header.contains("QUOTED-PRINTABLE")
            if (isQp) value = decodeQuotedPrintable(value)
            val propName = header.substringBefore(';').substringAfter('.')

            when (propName) {
                "FN" -> fn = unescape(value).trim()
                "N" -> {
                    val parts = splitUnescaped(value, ';').map { unescape(it).trim() }
                    val last = parts.getOrNull(0).orEmpty()
                    val first = parts.getOrNull(1).orEmpty()
                    val middle = parts.getOrNull(2).orEmpty()
                    structuredName = listOf(first, middle, last).filter { it.isNotEmpty() }.joinToString(" ")
                }
                "TEL" -> {
                    val num = unescape(value).trim()
                    if (num.isNotEmpty()) {
                        val t = when {
                            header.contains("WORK") -> Phone.TYPE_WORK
                            header.contains("HOME") -> Phone.TYPE_HOME
                            header.contains("CELL") || header.contains("MOBILE") -> Phone.TYPE_MOBILE
                            else -> Phone.TYPE_OTHER
                        }
                        if (phones.none { it.number == num }) phones.add(PhoneNum(num, t))
                    }
                }
                "EMAIL" -> {
                    val e = unescape(value).trim()
                    if (e.isNotEmpty() && e !in emails) emails.add(e)
                }
                "ORG" -> {
                    val org = splitUnescaped(value, ';').firstOrNull()?.let { unescape(it).trim() }
                    if (!org.isNullOrEmpty() && company == null) company = org
                }
                "TITLE" -> unescape(value).trim().takeIf { it.isNotEmpty() }?.let { if (jobTitle == null) jobTitle = it }
                "NICKNAME" -> unescape(value).trim().takeIf { it.isNotEmpty() }?.let { if (nickname == null) nickname = it }
                "ADR" -> {
                    val addr = splitUnescaped(value, ';').map { unescape(it).trim() }.filter { it.isNotEmpty() }.joinToString(", ")
                    if (addr.isNotEmpty() && address == null) address = addr
                }
                "URL" -> unescape(value).trim().takeIf { it.isNotEmpty() }?.let { if (website == null) website = it }
                "BDAY" -> {
                    val rawDate = unescape(value).trim()
                    val parsed = Norm.parseDate(rawDate)
                    if (parsed != null) {
                        val (y, m, d) = parsed
                        birthday = if (y != null) "%04d-%02d-%02d".format(y, m, d) else "--%02d-%02d".format(m, d)
                    } else if (rawDate.isNotEmpty()) {
                        birthday = rawDate
                    }
                }
                "NOTE" -> {
                    val n = unescape(value).trim()
                    if (n.isNotEmpty()) note = listOfNotNull(note, n).joinToString("\n")
                }
            }
        }
        return cards
    }

    /** Parses and inserts contacts into the primary writable account. Returns imported count. */
    fun importStream(c: Context, input: InputStream): Int {
        val raw = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val parsed = parse(raw)
        if (parsed.isEmpty()) return 0
        val targetAccount = Repo.accounts(c).firstOrNull() ?: Account(null, null)
        var imported = 0
        for (card in parsed) {
            val savedId = Repo.save(
                c = c,
                rawId = null,
                account = targetAccount,
                name = card.name,
                phones = card.phones,
                emails = card.emails,
                birthday = card.birthday,
                company = card.company,
                note = card.note,
                groupIds = emptySet(),
                photo = null,
                jobTitle = card.jobTitle,
                nickname = card.nickname,
                address = card.address,
                website = card.website
            )
            if (savedId != null) imported++
        }
        return imported
    }
}
