package com.sahl.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog

/** Matches a contact's existing saved phone numbers against CallLog to identify the most recently called one. */
object LastCalledMatcher {
    data class CallEntry(val number: String, val date: Long)
    data class LastCalledMatch(val index: Int, val savedNumber: String, val date: Long)

    internal data class NormalizedPhone(
        val rawDigits: String,
        val explicitCc: String?,
        val detectedCc: String?,
        val national: String,
        val canonicalIntl: String?
    )

    private fun detectCountryCode(intlDigits: String): Pair<String, String>? {
        for (len in 3 downTo 1) {
            if (intlDigits.length <= len) continue
            val code = intlDigits.take(len)
            val range = Countries.localRules[code] ?: continue
            val rest = intlDigits.drop(len)
            if (rest.length in range) return code to rest
            if (rest.startsWith("0") && rest.drop(1).length in range) return code to rest.drop(1)
        }
        return null
    }

    internal fun normalize(raw: String, defaultCc: String): NormalizedPhone? {
        val trimmed = Norm.text(raw).trim()
        val hasPlus = trimmed.startsWith("+")
        val digits = Norm.digits(trimmed)
        if (digits.isEmpty()) return null
        val defCc = Norm.digits(defaultCc)

        if (hasPlus || (digits.startsWith("00") && digits.length > 4)) {
            val intlRaw = if (hasPlus) digits else digits.drop(2)
            if (intlRaw.isEmpty()) return null
            val detected = detectCountryCode(intlRaw)
            if (detected != null) {
                val (cc, nat) = detected
                return NormalizedPhone(digits, explicitCc = cc, detectedCc = cc, national = nat, canonicalIntl = cc + nat)
            }
            val nat = intlRaw.trimStart('0').ifEmpty { intlRaw }
            return NormalizedPhone(digits, explicitCc = null, detectedCc = null, national = nat, canonicalIntl = intlRaw)
        }

        if (!digits.startsWith("0")) {
            val detected = detectCountryCode(digits)
            if (detected != null) {
                val (cc, nat) = detected
                return NormalizedPhone(digits, explicitCc = null, detectedCc = cc, national = nat, canonicalIntl = cc + nat)
            }
        }

        val nat = digits.trimStart('0').ifEmpty { digits }
        val fitsDefault = defCc.isNotEmpty() && (Countries.localRules[defCc]?.let { nat.length in it } ?: (nat.length in 7..10))
        return NormalizedPhone(
            rawDigits = digits,
            explicitCc = null,
            detectedCc = null,
            national = nat,
            canonicalIntl = if (fitsDefault) defCc + nat else null
        )
    }

    internal fun matchScore(saved: NormalizedPhone, call: NormalizedPhone): Int {
        if (saved.canonicalIntl != null && call.canonicalIntl != null && saved.canonicalIntl == call.canonicalIntl) {
            return 3
        }
        if (saved.rawDigits == call.rawDigits && saved.rawDigits.length >= 3) {
            return 3
        }
        if (saved.detectedCc != null && call.detectedCc != null && saved.detectedCc != call.detectedCc) {
            return 0
        }
        if (saved.national.length >= 7 && saved.national == call.national) {
            return 2
        }
        if (saved.canonicalIntl != null && call.detectedCc == null && call.national.length >= 7 &&
            saved.canonicalIntl.endsWith(call.national)
        ) {
            val prefixLen = saved.canonicalIntl.length - call.national.length
            if (prefixLen in 1..3) return 1
        }
        if (call.canonicalIntl != null && saved.detectedCc == null && saved.national.length >= 7 &&
            call.canonicalIntl.endsWith(saved.national)
        ) {
            val prefixLen = call.canonicalIntl.length - saved.national.length
            if (prefixLen in 1..3) return 1
        }
        return 0
    }

    /**
     * Country-code-aware canonical key for deduplicating numbers without collapsing
     * two different countries that happen to share the same trailing 8 digits.
     */
    fun canonicalKey(raw: String, defaultCc: String = "974"): String {
        val n = normalize(raw, defaultCc) ?: return ""
        return n.canonicalIntl ?: n.rawDigits
    }

    fun numbersMatch(savedNumber: String, callNumber: String, defaultCc: String = "974"): Boolean {
        val a = normalize(savedNumber, defaultCc) ?: return false
        val b = normalize(callNumber, defaultCc) ?: return false
        return matchScore(a, b) > 0
    }

    /**
     * Finds which existing saved number in [savedNumbers] was called most recently in [callLog].
     * Operates strictly on [savedNumbers]; never invents or adds new phone numbers.
     */
    fun matchMostRecent(
        savedNumbers: List<String>,
        callLog: List<CallEntry>,
        defaultCc: String = "974"
    ): LastCalledMatch? {
        if (savedNumbers.isEmpty() || callLog.isEmpty()) return null
        val normalizedSaved = savedNumbers.mapIndexedNotNull { index, raw ->
            normalize(raw, defaultCc)?.let { Triple(index, raw, it) }
        }
        if (normalizedSaved.isEmpty()) return null

        var best: LastCalledMatch? = null
        var bestScore = 0

        for (entry in callLog) {
            if (entry.date < 0L) continue
            val normCall = normalize(entry.number, defaultCc) ?: continue
            var matchedIndex = -1
            var matchedSaved = ""
            var matchedScore = 0

            for ((index, rawSaved, normSaved) in normalizedSaved) {
                val score = matchScore(normSaved, normCall)
                if (score > matchedScore) {
                    matchedScore = score
                    matchedIndex = index
                    matchedSaved = rawSaved
                }
            }
            if (matchedIndex < 0) continue

            val currentBest = best
            if (currentBest == null ||
                entry.date > currentBest.date ||
                (entry.date == currentBest.date && matchedScore > bestScore)
            ) {
                best = LastCalledMatch(matchedIndex, matchedSaved, entry.date)
                bestScore = matchedScore
            }
        }
        return best
    }

    /** Reads recent CallLog entries when READ_CALL_LOG permission is granted. */
    fun queryCallLog(context: Context, limit: Int = 500): List<CallEntry> {
        if (context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val out = ArrayList<CallEntry>()
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE),
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                while (cursor.moveToNext() && out.size < limit) {
                    val number = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                    val date = cursor.getLong(1)
                    out.add(CallEntry(number, date))
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    /** Finds the most recently called existing number from CallLog and optional Sahl Phone Union history. */
    fun findMostRecent(
        context: Context,
        savedNumbers: List<String>,
        unionCalls: List<Union.CallRow> = emptyList()
    ): LastCalledMatch? {
        if (savedNumbers.isEmpty()) return null
        val combined = ArrayList<CallEntry>()
        combined.addAll(queryCallLog(context))
        for (row in unionCalls) {
            if (row.number.isNotBlank()) combined.add(CallEntry(row.number, row.date))
        }
        return matchMostRecent(savedNumbers, combined, Sahl.countryCode(context))
    }

    /** Formats a compact "Last called" label with relative day/date when available. */
    fun formatLabel(context: Context, date: Long): String {
        if (date <= 0L) return context.getString(R.string.last_called)
        val locale = context.resources.configuration.locales.let {
            if (it.isEmpty) java.util.Locale.getDefault() else it[0]
        }
        val day = java.time.Instant.ofEpochMilli(date).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val today = java.time.LocalDate.now()
        val rel = when (day) {
            today -> context.getString(R.string.today)
            today.minusDays(1) -> context.getString(R.string.yesterday)
            else -> day.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", locale))
        }
        return context.getString(R.string.last_called_with_time, rel)
    }
}
