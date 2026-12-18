package com.genesis.automation.ui

import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Real commands, the way the owner types them (Sudanese Arabic, plus some English), with what
 * GENESIS must do with each one. Runs with every build in CI and writes a score to
 * build/reports/command-eval.md, so a version that understands less than the one before cannot
 * slip through.
 *
 * Each case says where the command must go:
 *  - [Off]: understood offline, exactly this command (no AI needed, works without a key);
 *  - [Agent]: not for the offline parser (too free or too unclear): it must go to the AI agent
 *    loop, never be guessed into a wrong send;
 *  - [Later]: a scheduled command, with what runs at that time.
 * A send that is understood offline is then run on a simulated WhatsApp with look-alike contacts
 * (two «مناهل»): it must reach exactly the right person, or stop before typing when the name
 * fits two people.
 *
 * [Case.gap] marks a command GENESIS does not handle the right way yet: it is counted and listed,
 * but does not fail the build. When a gap starts passing, the test says so (remove the mark).
 */
class CommandEvalTest {

    private sealed interface Expect
    private data class Off(val command: AgentCommand, val reaches: String? = null, val stopsAmbiguous: Boolean = false) : Expect
    private data object Agent : Expect
    private data class Later(val runs: String, val repeatDays: Int = 0) : Expect

    private data class Case(val text: String, val expect: Expect, val gap: String? = null)

    private val contacts = listOf("عثمان محمد", "أمي", "أحمد سعيد", "مناهل اختي", "مناهل الزين", "سارة", "المدير", "ليلى", "الوالدة", "Osman")

    private val cases = listOf(
        // Messages
        Case("رسل لعثمان: أنا في الطريق", Off(AgentCommand.SendMessage("عثمان", "أنا في الطريق"), reaches = "عثمان محمد")),
        Case("ابعت لأمي: وصلت البيت الحمد لله", Off(AgentCommand.SendMessage("أمي", "وصلت البيت الحمد لله"), reaches = "أمي")),
        Case("قول لأحمد إنو الاجتماع اتأجل لبكرة", Off(AgentCommand.SendMessage("أحمد", "الاجتماع اتأجل لبكرة"), reaches = "أحمد سعيد")),
        Case("اكتب لسارة بانو الحفلة الساعة 8", Off(AgentCommand.SendMessage("سارة", "الحفلة الساعة 8"), reaches = "سارة")),
        Case("أرسل لمناهل اختي: كيفك يا حلوة", Off(AgentCommand.SendMessage("مناهل اختي", "كيفك يا حلوة"), reaches = "مناهل اختي")),
        Case("رسل لمناهل: الغدا جاهز", Off(AgentCommand.SendMessage("مناهل", "الغدا جاهز"), stopsAmbiguous = true)),
        Case("رسل للمدير: ح أتأخر نص ساعة", Off(AgentCommand.SendMessage("المدير", "ح أتأخر نص ساعة"), reaches = "المدير")),
        Case("رسل للوالدة: ربنا يحفظك", Off(AgentCommand.SendMessage("الوالدة", "ربنا يحفظك"), reaches = "الوالدة")),
        Case("رسل لليلى: وصلتي؟", Off(AgentCommand.SendMessage("ليلى", "وصلتي؟"), reaches = "ليلى")),
        Case("رد على عثمان: تمام يا زول", Off(AgentCommand.SendMessage("عثمان", "تمام يا زول"), reaches = "عثمان محمد")),
        Case("send a message to Osman: on my way", Off(AgentCommand.SendMessage("Osman", "on my way"), reaches = "Osman")),
        Case("أرسل لأحمد، سارة و عثمان: الاجتماع اتأجل", Off(AgentCommand.SendMany(listOf("أحمد", "سارة", "عثمان"), "الاجتماع اتأجل"))),
        // Names joined with «و» stuck to the next name: never one wrong contact.
        Case("ابعت لأبوي وأمي: وصلنا الخرطوم", Agent),
        Case("أرسل لأحمد وسارة ومحمد: الاجتماع اتأجل", Agent),
        // No separator: where the name ends is a guess, so the AI decides (and the send asks).
        Case("أرسل لأحمد سأتأخر", Agent),
        Case("رسل لعثمان انا جاي", Agent),
        Case("قول لأمي إني جاي الليلة", Agent),
        Case("كلم سارة قول ليها الحفلة الساعة 8", Agent),
        Case("رد عليهو قول ليهو تمام", Agent),
        // Media and voice
        Case("أرسل آخر صورة لعثمان", Off(AgentCommand.SendMedia("عثمان", MediaKind.PHOTO, 1))),
        Case("ابعت آخر 3 صور لأمي: من العرس", Off(AgentCommand.SendMedia("أمي", MediaKind.PHOTO, 3, "من العرس"))),
        Case("رسل لسارة سكرين شوت", Off(AgentCommand.SendMedia("سارة", MediaKind.SCREENSHOT, 1))),
        Case("ابعت لعثمان آخر فيديو", Off(AgentCommand.SendMedia("عثمان", MediaKind.VIDEO, 1))),
        Case("send the last 2 photos to Sara", Off(AgentCommand.SendMedia("Sara", MediaKind.PHOTO, 2))),
        Case("ابعت لي آخر صورة", Agent),
        Case("أرسل رسالة صوتية لعثمان: أنا جاي بعد شوية", Off(AgentCommand.SendVoice("عثمان", "أنا جاي بعد شوية"))),
        Case("ابعت لأمي فويس: تصبحي على خير", Off(AgentCommand.SendVoice("أمي", "تصبحي على خير"))),
        // Reply agent
        Case("رد على عثمان لمدة ساعة", Off(AgentCommand.AutoReply("عثمان", 60))),
        Case("رد على مناهل اختي ساعتين", Off(AgentCommand.AutoReply("مناهل اختي", 120))),
        Case("رد على أحمد نص ساعة", Off(AgentCommand.AutoReply("أحمد", 30))),
        Case("رد على أحمد لمدة ساعة ونص", Off(AgentCommand.AutoReply("أحمد", 90))),
        Case("أوقف الرد التلقائي", Off(AgentCommand.StopAutoReply)),
        Case("وقف الرد على عثمان", Off(AgentCommand.StopAutoReplyFor("عثمان"))),
        Case("رد ليها بشكل طبيعي كأنك أنا", Off(AgentCommand.AutoReplyStyle("رد ليها بشكل طبيعي كأنك أنا"))),
        Case("خلي الردود بلهجتي السودانية", Off(AgentCommand.AutoReplyStyle("خلي الردود بلهجتي السودانية"))),
        Case("خليك معاهو لو كتب", Agent),
        // Reading
        Case("شوف محادثة سارة", Off(AgentCommand.ReadChat("سارة"))),
        Case("خش على رسايل عثمان", Off(AgentCommand.ReadChat("عثمان"))),
        Case("شنو الفاتني؟", Off(AgentCommand.Missed)),
        Case("منو الراسلني؟", Off(AgentCommand.Missed)),
        Case("الرسائل الجديدة", Off(AgentCommand.Missed)),
        Case("افتح الواتساب", Off(AgentCommand.OpenWhatsApp)),
        Case("اقترح لي رد على سارة", Off(AgentCommand.SuggestReplies("سارة"))),
        Case("رد على إيميل أحمد: موافق، نتلاقى الخميس", Off(AgentCommand.ReplyEmail("أحمد", "موافق، نتلاقى الخميس"))),
        Case("اختصار: أمي = مها عبدالله", Off(AgentCommand.SaveAlias("أمي", "مها عبدالله"))),
        // Later
        Case("بعد ساعة رسل لأمي: أنا جيت", Later("رسل لأمي: أنا جيت")),
        Case("بعد نص ساعة ذكرني أكلم عثمان", Later("ذكرني أكلم عثمان")),
        Case("بكرة الساعة 8 الصباح رسل لأمي: صباح الخير", Later("رسل لأمي: صباح الخير")),
        Case("كل يوم الساعة 10 بالليل شغل روتين النوم", Later("شغل روتين النوم", repeatDays = 1)),
        // Everything else is the AI's: phone tools, questions, chat
        Case("شغل منبه الساعة 6 الصباح", Agent),
        Case("افتح يوتيوب وشغل سورة البقرة", Agent),
        Case("ورّيني الطريق لمطار الخرطوم", Agent),
        Case("كم الساعة هسه؟", Agent),
        Case("احجز لي موعد مع الدكتور يوم الخميس", Agent),
    )

    private val now = ZonedDateTime.of(2026, 12, 18, 19, 0, 0, 0, ZoneId.of("Africa/Khartoum"))

    /** Where GENESIS sends the text, the way Agent.handle decides (schedule, then offline-sure, else the AI loop). */
    private fun route(text: String): Expect {
        ScheduleParser.extract(text, now)?.let { return Later(it.command, it.repeatDays) }
        val c = CommandParser.parse(text)
        if (!CommandParser.sure(c)) return Agent
        return Off(c)
    }

    /** Runs an offline send on the simulated WhatsApp: who got it (null = nothing sent). */
    private suspend fun deliver(c: AgentCommand.SendMessage): String? {
        val app = FakeWhatsApp(contacts, lastOpen = "مناهل اختي")
        val clock = FakeClock()
        val runner = UiRunner(app, clock, MutableStopSignal(), ApprovalGate { ApprovalDecision.Approved },
            EffectLedger(InMemoryEffectStore(), clock), Pacer(clock, random = { 0.0 }))
        runner.run(WhatsAppRecipes.sendMessage("eval", c.contact, c.message, "eval-${c.contact}"))
        check(app.sent.size <= 1) { "sent ${app.sent.size} times" }
        return app.sent.singleOrNull()?.also { check(it.second == c.message) { "sent «${it.second}», not «${c.message}»" } }?.first
    }

    private suspend fun check(case: Case): String? {
        val got = route(case.text)
        val want = case.expect
        when (want) {
            is Agent -> if (got != Agent) return "should go to the AI, got $got"
            is Later -> {
                if (got !is Later) return "should be scheduled, got $got"
                if (got.runs != want.runs || got.repeatDays != want.repeatDays) return "scheduled «${got.runs}» every ${got.repeatDays}d, want «${want.runs}» every ${want.repeatDays}d"
            }
            is Off -> {
                if (got !is Off || got.command != want.command) return "want ${want.command}, got ${(got as? Off)?.command ?: got}"
                val send = want.command as? AgentCommand.SendMessage ?: return null
                val to = runCatching { deliver(send) }.getOrElse { return "WhatsApp: ${it.message}" }
                if (want.stopsAmbiguous && to != null) return "name fits two people, but it sent to $to"
                if (want.reaches != null && to != want.reaches) return "should reach ${want.reaches}, reached ${to ?: "no one"}"
            }
        }
        return null
    }

    @Test
    fun `real commands go where they should`() = runTest {
        val rows = cases.map { it to check(it) }
        val passed = rows.count { it.second == null }
        val broken = rows.filter { (c, err) -> err != null && c.gap == null }
        val gaps = rows.filter { (c, err) -> err != null && c.gap != null }
        val healed = rows.filter { (c, err) -> err == null && c.gap != null }
        val report = buildString {
            appendLine("## GENESIS command test: $passed of ${cases.size} pass (${passed * 100 / cases.size}%)")
            appendLine()
            appendLine("| | Command | Result |")
            appendLine("|---|---|---|")
            rows.forEach { (c, err) ->
                val mark = if (err == null) "✅" else if (c.gap != null) "🟡" else "❌"
                appendLine("| $mark | ${c.text.replace("|", "/")} | ${(err ?: "ok").replace("|", "/")}${c.gap?.let { " (known: $it)" }.orEmpty()} |")
            }
        }
        val out = File("build/reports/command-eval.md")
        out.parentFile.mkdirs()
        out.writeText(report)
        println(report)
        assertTrue(cases.size >= 50, "keep at least 50 commands")
        if (healed.isNotEmpty()) println("Now passing, remove their gap mark: " + healed.joinToString { it.first.text })
        if (broken.isNotEmpty()) fail("${broken.size} commands went wrong:\n" + broken.joinToString("\n") { "• ${it.first.text} → ${it.second}" } +
            if (gaps.isEmpty()) "" else "\n(${gaps.size} known gaps not counted)")
    }
}
