package com.genesis.app.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract

/**
 * Finds the WhatsApp number of a saved contact, so a message can open the chat directly
 * (click-to-chat link) instead of searching inside WhatsApp. Read only, on the phone, never sent
 * anywhere. Uses WhatsApp's own entry in the contacts (its number always has the country code).
 */
object ContactsLookup {

    private const val WHATSAPP_PROFILE = "vnd.android.cursor.item/vnd.com.whatsapp.profile"

    fun hasAccess(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** A saved contact whose WhatsApp chat can be opened by number. */
    data class Match(val name: String, val phone: String)

    /**
     * The one contact named [name] (exact name first, else a single contact whose name starts with
     * it) that has WhatsApp. Null when there is none, several, or no permission: the caller then
     * uses the usual search, which asks the person to choose.
     */
    fun whatsAppNumber(context: Context, name: String): Match? {
        if (!hasAccess(context)) return null
        val wanted = normalize(name)
        if (wanted.isEmpty()) return null
        val rows = runCatching { query(context) }.getOrNull() ?: return null
        return pickFrom(rows, wanted)
            // Arabic drops the alef after «ل»: «للحاج» is «ل + الحاج», so «لحاج» may really be «الحاج».
            ?: if (wanted.startsWith("ل")) pickFrom(rows, "ا$wanted") else null
    }

    /**
     * Saved WhatsApp contacts that share the first name of [name] when the full name was not found
     * ("مناهل القاسم" saved as "مناهل اختي"). Only offered as a choice, never used without the person's tap.
     */
    fun similarNames(context: Context, name: String, max: Int = 4): List<String> {
        if (!hasAccess(context)) return emptyList()
        val words = normalize(name).split(' ').filter { it.isNotEmpty() }
        if (words.size < 2) return emptyList()
        val first = words[0]
        val rows = runCatching { query(context) }.getOrNull() ?: return emptyList()
        return rows.map { it.name }.distinct()
            .filter { n -> normalize(n).split(' ').firstOrNull() == first }
            .take(max)
    }

    private fun pickFrom(rows: List<Match>, wanted: String): Match? {
        val exact = rows.filter { normalize(it.name) == wanted }
        val pick = exact.ifEmpty { rows.filter { normalize(it.name).startsWith("$wanted ") } }
        val byName = pick.groupBy { it.name }
        if (byName.size != 1) return null
        val numbers = byName.values.first().map { it.phone }.distinct()
        return if (numbers.size == 1) byName.values.first().first() else null
    }

    private fun query(context: Context): List<Match> {
        val out = mutableListOf<Match>()
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.DISPLAY_NAME, ContactsContract.Data.DATA1),
            "${ContactsContract.Data.MIMETYPE} = ?", arrayOf(WHATSAPP_PROFILE), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0) ?: continue
                val jid = c.getString(1) ?: continue
                if (!jid.endsWith("@s.whatsapp.net")) continue
                val digits = jid.substringBefore('@').filter { it.isDigit() }
                if (digits.length in 7..15) out += Match(n, digits)
            }
        }
        return out
    }

    /** Same spelling rules for typed and saved names (alef/yaa/taa marbuta, spaces, case). */
    fun normalize(s: String): String = s.trim().lowercase()
        .replace(Regex("[\u064B-\u0652\u0640]"), "")
        .replace(Regex("[أإآ]"), "ا").replace('ى', 'ي').replace('ة', 'ه')
        .replace(Regex("\\s+"), " ")
}
