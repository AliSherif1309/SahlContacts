package com.sahl.contacts

import android.content.Intent
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone

/** Pure helpers for ACTION_INSERT_OR_EDIT extra extraction, contact filtering, and non-destructive merging. */
object InsertOrEditHelper {
    const val ACTION_INSERT_OR_EDIT = "android.intent.action.INSERT_OR_EDIT"
    const val EXTRA_APPEND_MODE = "com.sahl.contacts.extra.APPEND_MODE"

    data class IncomingContactData(
        val phone: String = "",
        val name: String = "",
        val email: String = "",
        val notes: String = ""
    ) {
        val hasAny: Boolean
            get() = phone.isNotBlank() || name.isNotBlank() || email.isNotBlank() || notes.isNotBlank()
    }

    /** Trims and normalizes raw intent extra values into [IncomingContactData]. */
    fun extractExtras(
        phone: String?,
        name: String?,
        email: String?,
        notes: String?
    ): IncomingContactData = IncomingContactData(
        phone = phone?.trim().orEmpty(),
        name = name?.trim().orEmpty(),
        email = email?.trim().orEmpty(),
        notes = notes?.trim().orEmpty()
    )

    /** Extracts standard ContactsContract insert extras from an incoming [Intent]. */
    fun fromIntent(intent: Intent?): IncomingContactData {
        if (intent == null) return IncomingContactData()
        return extractExtras(
            phone = intent.getStringExtra(ContactsContract.Intents.Insert.PHONE),
            name = intent.getStringExtra(ContactsContract.Intents.Insert.NAME),
            email = intent.getStringExtra(ContactsContract.Intents.Insert.EMAIL),
            notes = intent.getStringExtra(ContactsContract.Intents.Insert.NOTES)
        )
    }

    /** Copies incoming extras onto an outgoing [Intent] targeting [EditActivity]. */
    fun applyExtras(target: Intent, data: IncomingContactData): Intent {
        if (data.phone.isNotEmpty()) target.putExtra(ContactsContract.Intents.Insert.PHONE, data.phone)
        if (data.name.isNotEmpty()) target.putExtra(ContactsContract.Intents.Insert.NAME, data.name)
        if (data.email.isNotEmpty()) target.putExtra(ContactsContract.Intents.Insert.EMAIL, data.email)
        if (data.notes.isNotEmpty()) target.putExtra(ContactsContract.Intents.Insert.NOTES, data.notes)
        return target
    }

    fun isInsertOrEditAction(action: String?): Boolean = action == ACTION_INSERT_OR_EDIT

    /**
     * Returns true when [incomingPhone] matches an entry already present in [existing],
     * using country-code-aware normalization so distinct international numbers are kept separate.
     */
    fun containsPhone(
        existing: List<PhoneNum>,
        incomingPhone: String,
        defaultCc: String = "974"
    ): Boolean {
        val candidate = incomingPhone.trim()
        if (candidate.isEmpty()) return false
        return existing.any { LastCalledMatcher.numbersMatch(it.number, candidate, defaultCc) }
    }

    /**
     * Non-destructively appends [incomingPhone] as a new [PhoneNum] row if it is non-blank
     * and not already present in [existing]. Existing entries are preserved untouched and in order.
     */
    fun appendPhoneIfMissing(
        existing: List<PhoneNum>,
        incomingPhone: String,
        type: Int = Phone.TYPE_MOBILE,
        defaultCc: String = "974"
    ): List<PhoneNum> {
        val candidate = incomingPhone.trim()
        if (candidate.isEmpty()) return existing.toList()
        if (containsPhone(existing, candidate, defaultCc)) return existing.toList()
        return existing + PhoneNum(candidate, type)
    }

    /** Non-destructively appends [incomingEmail] if non-blank and not already present (case-insensitive). */
    fun appendEmailIfMissing(
        existing: List<String>,
        incomingEmail: String
    ): List<String> {
        val candidate = incomingEmail.trim()
        if (candidate.isEmpty()) return existing.toList()
        if (existing.any { it.trim().equals(candidate, ignoreCase = true) }) return existing.toList()
        return existing + candidate
    }

    /** Non-destructively appends [incomingNote] to [existingNote] without duplicating identical text. */
    fun mergeNote(existingNote: String?, incomingNote: String): String {
        val existing = existingNote?.trim().orEmpty()
        val incoming = incomingNote.trim()
        if (incoming.isEmpty()) return existing
        if (existing.isEmpty()) return incoming
        if (existing.contains(incoming, ignoreCase = true)) return existing
        return "$existing\n$incoming"
    }

    /** Instant Arabic-aware and digit-aware contact filter for the picker screen. */
    fun filterContacts(contacts: List<Person>, query: String): List<Person> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return contacts
        val qNorm = Norm.text(trimmed)
        val qDigits = Norm.digits(trimmed)
        val words = qNorm.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return contacts.filter { p ->
            val textMatch = words.isNotEmpty() && words.all { p.key.contains(it) || p.searchBlob.contains(it) }
            val digitMatch = qDigits.isNotEmpty() && (p.digits.contains(qDigits) || p.numbers.any { n ->
                val nd = Norm.digits(n)
                nd.contains(qDigits)
            })
            textMatch || digitMatch
        }
    }
}
