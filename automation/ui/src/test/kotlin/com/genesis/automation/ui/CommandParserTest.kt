package com.genesis.automation.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CommandParserTest {

    private fun send(c: String, m: String) = AgentCommand.SendMessage(c, m)

    @Test
    fun arabicSend() {
        assertEquals(send("أحمد", "سأتأخر ربع ساعة"), CommandParser.parse("أرسل لأحمد في واتساب: سأتأخر ربع ساعة"))
        assertEquals(send("أحمد علي", "مرحبا"), CommandParser.parse("ارسل رسالة إلى أحمد علي: مرحبا"))
        assertEquals(send("أحمد", "الاجتماع غداً"), CommandParser.parse("قل لأحمد أن الاجتماع غداً"))
        assertEquals(send("ليلى", "وصلت"), CommandParser.parse("ابعث لليلى على الواتساب، وصلت"))
        assertEquals(send("أمي", "أنا في الطريق"), CommandParser.parse("أرسل لـ أمي: أنا في الطريق"))
        // «لي» (to me) is not the start of a name: ليوسف is «ل + يوسف».
        assertEquals(send("يوسف", "مرحبا"), CommandParser.parse("أرسل ليوسف: مرحبا"))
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

    @Test
    fun autoReply() {
        assertEquals(AgentCommand.AutoReply("أحمد", 60), CommandParser.parse("رد على أحمد لمدة ساعة"))
        assertEquals(AgentCommand.AutoReply("أحمد علي", 120), CommandParser.parse("رد على أحمد علي ساعتين"))
        assertEquals(AgentCommand.AutoReply("أبوي", 30), CommandParser.parse("رد تلقائي على أبوي لمدة 30 دقيقة"))
        assertEquals(AgentCommand.AutoReply("أمي", 60), CommandParser.parse("رد على أمي"))
        assertEquals(AgentCommand.AutoReply("Ahmed", 90), CommandParser.parse("auto reply to Ahmed for 90 minutes"))
        assertEquals(AgentCommand.StopAutoReply, CommandParser.parse("أوقف الرد التلقائي"))
        assertEquals(AgentCommand.StopAutoReply, CommandParser.parse("stop auto reply"))
        assertEquals(AgentCommand.StopAutoReplyFor("سناء"), CommandParser.parse("أوقف الرد التلقائي على سناء"))
        assertEquals(AgentCommand.StopAutoReplyFor("أحمد علي"), CommandParser.parse("وقف الرد لأحمد علي"))
        assertEquals(AgentCommand.StopAutoReplyFor("Sana"), CommandParser.parse("stop auto reply to Sana"))
        assertEquals(AgentCommand.StopAutoReply, CommandParser.parse("أوقف الردود"))
        // Only what to say, no style word: may be a one-off reply, so the agent decides when it can.
        assertEquals(AgentCommand.AutoReplyStyle("رد على سناء بأني جاي بعد المغرب", guessed = true), CommandParser.parse("رد على سناء بأني جاي بعد المغرب"))
        assertEquals(AgentCommand.AutoReply("سناء", 60), CommandParser.parse("رد على سناء لمدة ساعة"))
        assertEquals(AgentCommand.Unknown, CommandParser.parse("رد على أحمد لمدة شهر"))
        assertEquals(AgentCommand.SendMessage("أحمد", "تمام، أشوفك بكرة"), CommandParser.parse("رد على أحمد: تمام، أشوفك بكرة"))
    }

    @Test
    fun newCommands() {
        assertEquals(AgentCommand.Missed, CommandParser.parse("ماذا فاتني؟"))
        assertEquals(AgentCommand.Missed, CommandParser.parse("وش فاتني"))
        assertEquals(AgentCommand.Missed, CommandParser.parse("لخص الرسائل الجديدة"))
        assertEquals(AgentCommand.Missed, CommandParser.parse("what did I miss?"))
        assertEquals(AgentCommand.SaveAlias("أبوي", "الوالد الغالي"), CommandParser.parse("اختصار: أبوي = الوالد الغالي"))
        assertEquals(AgentCommand.SuggestReplies("أحمد"), CommandParser.parse("اقترح رد على أحمد"))
        assertEquals(AgentCommand.SendMany(listOf("أحمد", "محمد", "سارة"), "الاجتماع الساعة 5"), CommandParser.parse("أرسل لأحمد، محمد و سارة: الاجتماع الساعة 5"))
        assertEquals(AgentCommand.SendMany(listOf("Ahmed", "Sara"), "hi"), CommandParser.parse("send Ahmed, Sara: hi"))
        // One name with a colon stays a single send; a name like «وداعة» is not split.
        // One name or two people ("لأبوي وأمي")? Offline it still tries the one contact; with an AI key the
        // agent checks the contacts first.
        assertEquals(AgentCommand.SendMessage("أحمد وداعة", "مرحبا", guessed = true), CommandParser.parse("أرسل لأحمد وداعة: مرحبا"))
        assertEquals(AgentCommand.Unknown, CommandParser.parse("أرسل لـ أ، ب، ج، د، هـ، و1: كثير"))
    }

    @Test
    fun email() {
        assertEquals(AgentCommand.ReplyEmail("أحمد", "شكراً، وصلني"), CommandParser.parse("رد على إيميل أحمد: شكراً، وصلني"))
        assertEquals(AgentCommand.ReplyEmail("الشركة", "تمام"), CommandParser.parse("رد على الايميل من الشركة: تمام"))
        assertEquals(AgentCommand.ReplyEmail("John", "Thanks"), CommandParser.parse("reply to email from John: Thanks"))
    }

    @Test
    fun replyStyle() {
        val t = "رد لها بشكل طبيعي وكانك اي شخص تكلم بصفتي انا"
        assertEquals(AgentCommand.AutoReplyStyle(t), CommandParser.parse(t))
        assertEquals(AgentCommand.AutoReplyStyle("خلي الردود بلهجتي"), CommandParser.parse("خلي الردود بلهجتي"))
        // A message with ":" is still a send, and a timed session is still a session.
        assertEquals(AgentCommand.AutoReply("أحمد", 60), CommandParser.parse("رد على أحمد لمدة ساعة"))
        assertTrue(CommandParser.parse("رد على أحمد: بشكل طبيعي") is AgentCommand.SendMessage)
    }

    @Test
    fun followups() {
        val again = CommandParser.parse("ارسل لها مرة أخرى")
        assertEquals(send("سناء القاسم", "مرحبا").copy(guessed = false),
            (Followups.resolve(again, "سناء القاسم", "مرحبا") as AgentCommand.SendMessage).copy(guessed = false))
        val toHer = Followups.resolve(CommandParser.parse("أرسل لها: وصلت"), "سناء القاسم", "مرحبا") as AgentCommand.SendMessage
        assertEquals("سناء القاسم", toHer.contact); assertEquals("وصلت", toHer.message)
        assertEquals(null, Followups.resolve(again, null, null))
        // A choice or a scheduled task written with the name is read back as the same command.
        listOf(send("ها", "وصلت البيت"), AgentCommand.ReadChat("ها"), AgentCommand.AutoReply("ها", 45), AgentCommand.SuggestReplies("ها"),
            AgentCommand.StopAutoReplyFor("ها"), AgentCommand.SendVoice("ها", "تصبحي على خير"), AgentCommand.SendMedia("ها", MediaKind.PHOTO, 3, "من الرحلة"),
            AgentCommand.SendMedia("ها", MediaKind.SCREENSHOT, 1)).forEach { c ->
            assertEquals(Followups.resolve(c, "سناء القاسم", null), CommandParser.parse(Followups.say(c, "سناء القاسم")!!))
        }
        val normal = CommandParser.parse("أرسل لأحمد: مرة أخرى سأتأخر")
        assertEquals(normal, Followups.resolve(normal, "سناء", "مرحبا"))
    }

    @Test
    fun sudaneseRead() {
        assertEquals(AgentCommand.ReadChat("ميتا"), CommandParser.parse("شوف لي اخر رسائل ميتا"))
        assertEquals(AgentCommand.ReadChat("أحمد"), CommandParser.parse("خش لي محادثة أحمد"))
    }

    @Test fun voiceMessages() {
        val v = { c: String, t: String -> AgentCommand.SendVoice(c, t) }
        assertEquals(v("عثمان اخوي", "سأتأخر ربع ساعة"), CommandParser.parse("أرسل رسالة صوتية لعثمان اخوي: سأتأخر ربع ساعة"))
        assertEquals(v("أحمد", "وصلت البيت"), CommandParser.parse("ابعث لأحمد فويس: وصلت البيت"))
        assertEquals(v("سناء", "كل سنة وانتي طيبة"), CommandParser.parse("ارسل فويس الى سناء في واتساب: كل سنة وانتي طيبة"))
        assertEquals(v("Ahmed", "on my way"), CommandParser.parse("send a voice message to Ahmed: on my way"))
        // A written message stays written.
        assertTrue(CommandParser.parse("أرسل لأحمد: رسالة صوتية بعدين") is AgentCommand.SendMessage)
    }

    private fun media(c: String, k: MediaKind, n: Int = 1, cap: String? = null) = AgentCommand.SendMedia(c, k, n, cap)

    @Test
    fun sendLatestMedia() {
        assertEquals(media("أحمد", MediaKind.PHOTO), CommandParser.parse("أرسل آخر صورة لأحمد"))
        assertEquals(media("أحمد", MediaKind.PHOTO, 3, "من الرحلة"), CommandParser.parse("ابعث لأحمد آخر 3 صور: من الرحلة"))
        assertEquals(media("أمي", MediaKind.PHOTO, 2), CommandParser.parse("ارسل اخر صورتين لأمي في واتساب"))
        assertEquals(media("أحمد علي", MediaKind.SCREENSHOT), CommandParser.parse("أرسل آخر لقطة شاشة إلى أحمد علي"))
        assertEquals(media("سارة", MediaKind.SCREENSHOT), CommandParser.parse("أرسل لقطة الشاشة لسارة"))
        assertEquals(media("سارة", MediaKind.VIDEO, 2), CommandParser.parse("ابعت لسارة آخر ٢ فيديو"))
        assertEquals(media("خالد", MediaKind.PHOTO, 3), CommandParser.parse("أرسل آخر ثلاث صور التقطتها لخالد"))
        assertEquals(media("Ahmed", MediaKind.PHOTO, 2), CommandParser.parse("send the last 2 photos to Ahmed"))
        assertEquals(media("Sara", MediaKind.SCREENSHOT, 1, "look"), CommandParser.parse("send my latest screenshot to Sara on WhatsApp: look"))
        assertEquals(AgentCommand.Unknown, CommandParser.parse("أرسل آخر 40 صورة لأحمد"))
    }

    @Test
    fun messageAboutAPictureStaysAMessage() {
        assertEquals(send("أحمد", "الصورة حلوة"), CommandParser.parse("أرسل لأحمد: الصورة حلوة"))
        assertEquals(send("أحمد", "آخر صورة وصلت"), CommandParser.parse("أرسل لأحمد: آخر صورة وصلت"))
    }

    @Test
    fun mediaToLastPerson() {
        val c = CommandParser.parse("أرسل آخر صورة لها")
        assertEquals(media("ها", MediaKind.PHOTO), c)
        assertEquals(media("سارة", MediaKind.PHOTO), Followups.resolve(c, "سارة", null))
        assertTrue(AgentGuard.needsApprovalFromLoop(c))
    }
}
