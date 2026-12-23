package com.genesis.fixture.whatsapp

import com.whatsapp.R

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One message in a chat. [outgoing] = sent by the phone's owner. */
data class Msg(val text: String, val outgoing: Boolean)

/** A contact (saved name and phone number with country code) and the chat with them. */
data class Contact(val name: String, val phone: String)

/**
 * The fake WhatsApp's data: contacts, chats and a log of every message really sent (files/sent.log,
 * one line per message: name TAB text TAB how). The tests read the log with `run-as com.whatsapp`.
 * `pm clear com.whatsapp` resets everything to the seed below.
 */
object Store {

    /** The same look-alike names as the command test (two «مناهل», «أمي» and «الوالدة», …). */
    val contacts = listOf(
        Contact("عثمان محمد", "249912000001"),
        Contact("أمي", "249912000002"),
        Contact("أحمد سعيد", "249912000003"),
        Contact("مناهل اختي", "249912000004"),
        Contact("مناهل الزين", "249912000005"),
        Contact("سارة", "249912000006"),
        Contact("المدير", "249912000007"),
        Contact("ليلى", "249912000008"),
        Contact("الوالدة", "249912000009"),
        Contact("Osman", "249912000010"),
    )

    private val seed = mapOf(
        "عثمان محمد" to listOf(Msg("السلام عليكم يا زول", false), Msg("وعليكم السلام", true), Msg("الليلة في شنو؟", false)),
        "أمي" to listOf(Msg("وصلت ولا لسه؟", false)),
        "أحمد سعيد" to listOf(Msg("الاجتماع بكرة الساعة كم؟", false)),
        "مناهل اختي" to listOf(Msg("جيبي معاك الكيكة", true)),
        "مناهل الزين" to listOf(Msg("شكراً على المساعدة", false)),
        "سارة" to listOf(Msg("الحفلة الساعة كم؟", false)),
        "المدير" to listOf(Msg("أرسل التقرير قبل الظهر", false)),
        "ليلى" to listOf(Msg("كيفك؟", false)),
        "الوالدة" to listOf(Msg("ربنا يحفظك", true)),
        "Osman" to listOf(Msg("See you tomorrow", false)),
    )

    fun byPhone(digits: String): Contact? = contacts.firstOrNull { it.phone == digits.filter(Char::isDigit) }

    fun messages(c: Context, name: String): List<Msg> {
        val raw = prefs(c).getString("chat_$name", null) ?: return seed[name].orEmpty()
        val arr = JSONArray(raw)
        return (0 until arr.length()).map { i -> arr.getJSONObject(i).let { Msg(it.getString("t"), it.getBoolean("o")) } }
    }

    fun add(c: Context, name: String, msg: Msg, how: String? = null) {
        val list = messages(c, name) + msg
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("t", it.text).put("o", it.outgoing)) }
        prefs(c).edit().putString("chat_$name", arr.toString()).commit()
        if (msg.outgoing && how != null) {
            File(c.filesDir, "sent.log").appendText("$name\t${msg.text.replace('\n', ' ')}\t$how\n")
        }
    }

    private fun prefs(c: Context) = c.getSharedPreferences("fake_whatsapp", Context.MODE_PRIVATE)
}
