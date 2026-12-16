package com.genesis.automation.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class CommandParserTest {

    private fun send(c: String, m: String) = AgentCommand.SendMessage(c, m)

    @Test
    fun arabicSend() {
        assertEquals(send("أحمد", "سأتأخر ربع ساعة"), CommandParser.parse("أرسل لأحمد في واتساب: سأتأخر ربع ساعة"))
        assertEquals(send("أحمد علي", "مرحبا"), CommandParser.parse("ارسل رسالة إلى أحمد علي: مرحبا"))
        assertEquals(send("أحمد", "الاجتماع غداً"), CommandParser.parse("قل لأحمد أن الاجتماع غداً"))
        assertEquals(send("ليلى", "وصلت"), CommandParser.parse("ابعث لليلى على الواتساب، وصلت"))
        assertEquals(send("أمي", "أنا في الطريق"), CommandParser.parse("أرسل لـ أمي: أنا في الطريق"))
    }

    @Test
    fun englishSend() {
        assertEquals(send("Ahmed", "running late"), CommandParser.parse("send Ahmed: running late"))
        assertEquals(send("Ahmed Ali", "hi"), CommandParser.parse("Text Ahmed Ali on WhatsApp: hi"))
        assertEquals(send("Sara", "I'm on my way"), CommandParser.parse("tell Sara that I'm on my way"))
        assertEquals(send("Omar", "ok"), CommandParser.parse("send a message to Omar: ok"))
    }

    @Test
    fun readAndOpen() {
        assertEquals(AgentCommand.ReadChat("أحمد"), CommandParser.parse("اقرأ محادثة أحمد"))
        assertEquals(AgentCommand.ReadChat("أحمد علي"), CommandParser.parse("لخص رسائل أحمد علي"))
        assertEquals(AgentCommand.ReadChat("Ahmed"), CommandParser.parse("read chat with Ahmed"))
        assertEquals(AgentCommand.OpenWhatsApp, CommandParser.parse("افتح واتساب"))
        assertEquals(AgentCommand.OpenWhatsApp, CommandParser.parse("Open WhatsApp"))
    }

    @Test
    fun unclearIsUnknown() {
        assertEquals(AgentCommand.Unknown, CommandParser.parse("ما الطقس اليوم؟"))
        assertEquals(AgentCommand.Unknown, CommandParser.parse(""))
    }

    @Test
    fun withoutSeparatorTheFirstWordIsAGuessedName() {
        assertEquals(AgentCommand.SendMessage("أحمد", "سأتأخر", guessed = true), CommandParser.parse("أرسل لأحمد سأتأخر"))
        assertEquals(AgentCommand.SendMessage("محمد", "كيفك يا غالي", guessed = true), CommandParser.parse("ابعت لمحمد كيفك يا غالي"))
        assertEquals(AgentCommand.SendMessage("Sara", "see you soon", guessed = true), CommandParser.parse("text Sara see you soon"))
        assertEquals(AgentCommand.Unknown, CommandParser.parse("أرسل لأحمد"))
    }
}
