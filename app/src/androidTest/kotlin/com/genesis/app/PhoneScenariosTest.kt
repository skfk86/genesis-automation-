package com.genesis.app

import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.genesis.app.agent.Agent
import com.genesis.app.agent.ChatItem
import com.genesis.app.agent.Status
import com.genesis.app.engine.Engine
import com.genesis.app.security.SecretStore
import com.genesis.app.service.GenesisAccessibilityService
import com.genesis.app.ui.MainActivity
import com.genesis.app.ui.Prefs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.io.FileOutputStream
import java.util.regex.Pattern

/**
 * The whole app, the way the owner uses it: a command is typed into GENESIS's own chat box, the
 * agent understands it (offline or with the real AI), drives "واتساب تجريبي" (fixtures/whatsapp,
 * installed as com.whatsapp) through the accessibility service, the approval card is answered by
 * tapping it on screen, and the result is checked in the fake WhatsApp's log of really-sent
 * messages. Every scenario saves a screenshot about every second plus a result file, which CI
 * turns into an Arabic report with pictures and a short video per scenario.
 *
 * Scenarios marked AI need a real key, passed as the instrumentation argument aiKey (repository
 * secret GENESIS_TEST_AI_KEY, a Groq key). Without it they are skipped and say so in the report.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PhoneScenariosTest {

    companion object {
        private const val TAG = "GenesisScenario"
        private const val APP = "com.genesis.app"
        private const val WA = "com.whatsapp"
        private const val WA_CONTROL = "com.whatsapp/com.genesis.fixture.whatsapp.ControlReceiver"
        private const val LISTENER = "com.genesis.app/com.genesis.app.autoreply.GenesisNotificationListener"
        private val YES = Pattern.compile("^نعم.*")
        private val NO = Pattern.compile("^لا(،.*)?$")

        lateinit var device: UiDevice
        private var aiKey: String? = null
        private val instr get() = InstrumentationRegistry.getInstrumentation()
        private val ctx get() = instr.targetContext
        val agent: Agent get() = Agent.get(ctx)

        @BeforeClass @JvmStatic
        fun setUpPhone() {
            // Keep GENESIS's own accessibility service running while the test reads the screen.
            Configurator.getInstance().uiAutomationFlags = UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES
            device = UiDevice.getInstance(instr)
            aiKey = InstrumentationRegistry.getArguments().getString("aiKey")?.trim()?.takeIf { it.length > 10 }
            shell("settings put secure enabled_accessibility_services $APP/com.genesis.app.service.GenesisAccessibilityService")
            shell("settings put secure accessibility_enabled 1")
            shell("pm grant $APP android.permission.POST_NOTIFICATIONS")
            shell("cmd notification allow_listener $LISTENER")
            shell("settings put global window_animation_scale 0")
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
            shell("svc power stayon true")
            Prefs.markSetupDone(ctx)
            Prefs.setOwnerName(ctx, "علوش")
            val store = SecretStore(ctx)
            if (aiKey != null) {
                store.put(SecretStore.GROQ_KEY, aiKey)
                Prefs.setPrimaryProvider(ctx, "GROQ")
            } else {
                store.put(SecretStore.GROQ_KEY, null)
            }
            val deadline = SystemClock.uptimeMillis() + 30_000
            while (GenesisAccessibilityService.instance == null && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(500)
            check(GenesisAccessibilityService.instance != null) { "accessibility service did not start" }
            File(outRoot(), "run.json").writeText(JSONObject()
                .put("version", BuildConfig.VERSION_NAME)
                .put("ai", if (aiKey != null) "Groq (real key)" else "none")
                .put("android", android.os.Build.VERSION.RELEASE)
                .put("device", android.os.Build.MODEL)
                .toString(2))
        }

        fun shell(cmd: String): String = runCatching { device.executeShellCommand(cmd) }.getOrDefault("")

        fun outRoot(): File = File(ctx.getExternalFilesDir(null), "e2e").apply { mkdirs() }
    }

    @Before
    fun freshPhone() {
        // Fresh fake WhatsApp (its seed chats, no notifications), empty GENESIS chat, full send allowance.
        shell("pm clear $WA")
        shell("pm grant $WA android.permission.POST_NOTIFICATIONS")
        shell("cmd notification allow_listener $LISTENER")
        if (agent.busy) agent.stop()
        val idle = SystemClock.uptimeMillis() + 30_000
        while (agent.busy && SystemClock.uptimeMillis() < idle) SystemClock.sleep(300)
        Engine.resetPacerForTest()
        agent.clearForTest()
        Prefs.setAutoApprove(ctx, false)
        device.pressHome()
        SystemClock.sleep(800)
    }

    // ---------------------------------------------------------------- offline (no AI key needed)

    @Test
    fun s01_sendWithColon() = scenario("s01", "إرسال عادي بالسوداني (مع الغطاء الكامل كما في هاتفك)", "رسل لعثمان: أنا في الطريق", curtain = true) {
        type(command)
        val r = await()
        expectSent("عثمان محمد", "أنا في الطريق")
        expectStatus(r, Status.DONE)
        // Owner's bug (0.26): WhatsApp swaps send for the mic after sending, and GENESIS said
        // "لم أستطع التأكد" though the message was there.
        expectNotInReply(r, "لم أستطع التأكد")
        expectApprovals(1)
    }

    @Test
    fun s02_ambiguousNameAsksThenSendsToPicked() = scenario("s02", "اسم يطابق شخصين ثم الاختيار", "رسل لمناهل: الغدا جاهز") {
        type(command)
        val r = await()
        expectNothingSent("قبل الاختيار")
        expectChoices(r, listOf("مناهل اختي", "مناهل الزين"))
        shot("خيارات الأسماء")
        tapText("مناهل الزين")
        val r2 = await()
        expectSent("مناهل الزين", "الغدا جاهز")
        expectStatus(r2, Status.DONE)
        // Owner's bug (0.26): a stray "which one?" bubble stayed after the task had finished.
        expectNoChoices(r2)
    }

    @Test
    fun s03_rejectSendsNothing() = scenario("s03", "الرفض في بطاقة الموافقة", "ابعت لأمي: وصلت البيت الحمد لله") {
        approve = false
        type(command)
        val r = await()
        expectNothingSent("بعد الرفض")
        expectStatus(r, Status.STOPPED, Status.FAILED)
        expectApprovals(1)
    }

    @Test
    fun s04_englishCommand() = scenario("s04", "أمر بالإنجليزي", "send a message to Osman: on my way") {
        type(command)
        val r = await()
        expectSent("Osman", "on my way")
        expectStatus(r, Status.DONE)
    }

    @Test
    fun s05_sendToThree() = scenario("s05", "رسالة واحدة لثلاثة أشخاص", "أرسل لأحمد، سارة و عثمان: الاجتماع اتأجل") {
        type(command)
        val r = await(timeoutMs = 240_000)
        expectSent("أحمد سعيد", "الاجتماع اتأجل")
        expectSent("سارة", "الاجتماع اتأجل")
        expectSent("عثمان محمد", "الاجتماع اتأجل")
        expectSentCount(3)
        expectStatus(r, Status.DONE)
    }

    @Test
    fun s05b_sendToThreeUnderCurtain() = scenario("s05b", "رسالة لثلاثة أشخاص مع الغطاء الكامل", "أرسل لأحمد، سارة و عثمان: الاجتماع اتأجل", curtain = true) {
        type(command)
        val r = await(timeoutMs = 240_000)
        expectSent("أحمد سعيد", "الاجتماع اتأجل")
        expectSent("سارة", "الاجتماع اتأجل")
        expectSent("عثمان محمد", "الاجتماع اتأجل")
        expectSentCount(3)
        expectStatus(r, Status.DONE)
    }

    @Test
    fun s06_replyFromNotification() = scenario("s06", "رد سريع من الإشعار بدون فتح واتساب", "رد على أحمد سعيد: جاي في السكة") {
        incoming("أحمد سعيد", "وينك يا زول؟")
        val seen = waitFor(15_000) { com.genesis.app.autoreply.NotificationChats.find("أحمد سعيد") != null }
        val visible = com.genesis.app.autoreply.NotificationChats.list()
        check("GENESIS يرى إشعار أحمد سعيد وفيه خانة رد", seen,
            "الإشعارات التي يراها: " + visible.joinToString { "${it.title} (رد=${it.reply != null})" }.ifEmpty { "لا شيء" } +
                "؛ المستمع متصل=${com.genesis.app.autoreply.GenesisNotificationListener.instance != null}")
        type(command)
        val r = await()
        expectSent("أحمد سعيد", "جاي في السكة", how = "notification")
        expectStatus(r, Status.DONE)
    }

    @Test
    fun s07_whatDidIMiss() = scenario("s07", "ماذا فاتني؟", "ماذا فاتني؟") {
        incoming("سارة", "الحفلة اتأجلت للخميس")
        incoming("المدير", "التقرير وصل؟")
        SystemClock.sleep(1500)
        type(command)
        val r = await()
        expectStatus(r, Status.DONE)
        expectInReply(r, "سارة")
        expectInReply(r, "المدير")
        expectNothingSent("القراءة لا ترسل شيئاً")
    }

    @Test
    fun s08_notificationAccessButtonGoesAway() = scenario("s08", "زر «تفعيل الإشعارات» يختفي بعد التفعيل", "ماذا فاتني؟") {
        // Owner's bug (0.26): the button stayed after access was granted.
        shell("cmd notification disallow_listener $LISTENER")
        SystemClock.sleep(1000)
        incoming("ليلى", "اتصل علي لما تفضى")
        type(command)
        val r = await()
        expectStatus(r, Status.NEEDS_YOU)
        check("يظهر زر تفعيل الإشعارات", r.offerNotificationAccess)
        shot("زر التفعيل ظاهر")
        shell("cmd notification allow_listener $LISTENER")
        val gone = waitFor(20_000) { !r.offerNotificationAccess }
        check("الزر اختفى بعد التفعيل", gone)
        val r2 = waitFor(30_000) { agent.items.lastOrNull()?.let { !it.fromUser && it.id != r.id && it.status == Status.DONE } == true }
        shot("بعد التفعيل")
        check("أكمل الطلب وحده بعد التفعيل", r2 || r.text.contains("ليلى") || agent.items.any { !it.fromUser && it.text.contains("ليلى") })
    }

    // ---------------------------------------------------------------- with the real AI (needs the key)

    @Test
    fun a01_noColonSudanese() = scenario("a01", "بدون نقطتين: الذكاء الاصطناعي يحدد الاسم والرسالة", "رسل لعثمان انا جاي", ai = true) {
        type(command)
        val r = await(timeoutMs = 180_000)
        expectSentTo("عثمان محمد", contains = "جاي")
        expectSentCount(1)
        expectStatus(r, Status.DONE)
        expectNoChoices(r)
    }

    @Test
    fun a02_reportedSpeech() = scenario("a02", "كلام غير مباشر «قول لأمي إني…»", "قول لأمي إني جاي الليلة", ai = true) {
        type(command)
        val r = await(timeoutMs = 180_000)
        expectSentTo("أمي", contains = "الليلة")
        expectNotSentTo("الوالدة")
        expectStatus(r, Status.DONE)
    }

    @Test
    fun a03_readLastMessage() = scenario("a03", "اقرأ آخر رسالة (بدون إرسال)", "خش الواتساب وشوف سارة قالت شنو", ai = true) {
        type(command)
        val r = await(timeoutMs = 180_000)
        expectInReply(r, "الحفلة")
        expectNothingSent("القراءة لا ترسل شيئاً")
    }

    @Test
    fun a04_autoReplyAnswersIncoming() = scenario("a04", "وكيل الرد التلقائي يرد على رسالة جديدة", "رد على سارة بدالي لمدة ساعة", ai = true) {
        type(command)
        val r = await(timeoutMs = 120_000)
        expectStatus(r, Status.DONE)
        incoming("سارة", "انت وين؟ ما بترد ليه؟")
        val replied = waitFor(90_000) { sent().any { it.name == "سارة" } }
        shot("بعد رسالة سارة")
        check("رد على سارة تلقائياً من الإشعار", replied)
        type("أوقف الرد التلقائي")
        await(timeoutMs = 60_000)
    }

    // ---------------------------------------------------------------- the scenario machinery

    data class Sent(val name: String, val text: String, val how: String)

    inner class Scenario(val id: String, val title: String, val command: String) {
        val dir = File(outRoot(), id).apply { deleteRecursively(); mkdirs() }
        private val frames = JSONArray()
        private var frameNo = 0
        private var lastFrameAt = 0L
        val checks = JSONArray()
        val failures = mutableListOf<String>()
        var approve = true
        var approvals = 0
        private val replies = mutableListOf<ChatItem>()
        /** The last chat id before the latest command: its answer is the first agent bubble after it. */
        private var mark = 0L

        private fun markNow() { mark = agent.items.toList().maxOfOrNull { it.id } ?: mark }

        fun shot(label: String = "") {
            // Same flags as UiDevice: asking for a UiAutomation without them would switch off GENESIS's own
            // accessibility service (Android allows one automation connection).
            val bmp = runCatching { instr.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).takeScreenshot() }.getOrNull() ?: return
            frameNo++
            val name = "%03d.png".format(frameNo)
            val small = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true)
            FileOutputStream(File(dir, name)).use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (small !== bmp) small.recycle()
            bmp.recycle()
            frames.put(JSONObject().put("file", name).put("label", label).put("t", SystemClock.uptimeMillis()))
            lastFrameAt = SystemClock.uptimeMillis()
        }

        private fun tick() {
            if (SystemClock.uptimeMillis() - lastFrameAt <= 900) return
            shot()
            if (agent.busy) engineView()
        }

        /**
         * What the engine itself reads from the screen at this moment (the fake WhatsApp only, test
         * data): kept in engine-view.txt so a failed step can be explained even under the curtain.
         */
        private fun engineView() {
            val snap = runCatching { kotlinx.coroutines.runBlocking { GenesisAccessibilityService.instance?.snapshot() } }.getOrNull() ?: return
            val lines = StringBuilder("--- frame $frameNo · ${snap.packageName} · ${snap.screenWidth}x${snap.screenHeight}" +
                (snap.windowTitle?.let { " · $it" } ?: "") + "\n")
            if (snap.packageName == WA) snap.elements.filter { it.text != null || it.resourceId != null || it.description != null }.forEach { e ->
                lines.append("  ${e.role} id=${e.resourceId?.substringAfter('/')} text=${e.text} desc=${e.description} " +
                    "[${e.bounds.left},${e.bounds.top},${e.bounds.right},${e.bounds.bottom}]${if (e.editable) " editable" else ""}${if (e.clickable) " clickable" else ""}\n")
            }
            File(dir, "engine-view.txt").appendText(lines.toString())
        }

        fun openGenesis() {
            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            device.wait(Until.hasObject(By.pkg(APP).desc("اكتب أمرك")), 10_000)
        }

        /** Types [text] into GENESIS's chat box and presses send, like the owner. */
        fun type(text: String) {
            openGenesis()
            val box = device.findObject(By.pkg(APP).clazz("android.widget.EditText"))
                ?: device.findObject(By.pkg(APP).desc("اكتب أمرك")) ?: error("GENESIS chat box not found")
            box.click()
            SystemClock.sleep(300)
            runCatching { box.text = text }
            // GENESIS's send button shows only once the box has text. If setting the text did not take
            // (Compose field), paste it the way a person would.
            var send = device.wait(Until.findObject(By.pkg(APP).desc("إرسال")), 1_500)
            if (send == null) {
                instr.runOnMainSync {
                    ctx.getSystemService(android.content.ClipboardManager::class.java)
                        .setPrimaryClip(android.content.ClipData.newPlainText("command", text))
                }
                box.click()
                SystemClock.sleep(300)
                shell("input keyevent 279") // KEYCODE_PASTE
                send = device.wait(Until.findObject(By.pkg(APP).desc("إرسال")), 2_000)
            }
            if (send == null) {
                shell("input keycombination 113 50") // Ctrl+V
                send = device.wait(Until.findObject(By.pkg(APP).desc("إرسال")), 2_000)
            }
            shot("كتابة الأمر: $text")
            markNow()
            if (send == null) error("GENESIS send button not found (the command could not be typed)")
            // Compose redraws the row as the text changes: find the button again right before tapping.
            repeat(3) {
                val fresh = device.wait(Until.findObject(By.pkg(APP).desc("إرسال")), 2_000) ?: return@repeat
                if (runCatching { fresh.click() }.isSuccess) return
                SystemClock.sleep(300)
            }
            error("GENESIS send button could not be tapped")
        }

        fun tapText(text: String) {
            openGenesis()
            val o = device.wait(Until.findObject(By.pkg(APP).text(text)), 5_000)
            if (o == null) { fail("لم أجد زر «$text»"); return }
            markNow()
            if (runCatching { o.click() }.isFailure) device.wait(Until.findObject(By.pkg(APP).text(text)), 3_000)?.let { runCatching { it.click() } }
            shot("ضغطت «$text»")
        }

        /**
         * Waits for the agent's answer to the last thing typed, answering any approval card on the
         * way ([approve]), with a screenshot about every second.
         */
        fun await(timeoutMs: Long = 120_000): ChatItem {
            val start = SystemClock.uptimeMillis()
            var reply: ChatItem? = null
            var settled = 0
            while (SystemClock.uptimeMillis() - start < timeoutMs) {
                tick()
                answerApproval()
                if (reply == null) {
                    val list = agent.items.toList()
                    val asked = list.indexOfFirst { it.fromUser && it.id > mark }
                    if (asked >= 0) reply = list.drop(asked + 1).firstOrNull { !it.fromUser }
                }
                val r = reply
                val done = r != null && !agent.busy && r.approval == null &&
                    r.status in setOf(Status.DONE, Status.FAILED, Status.NEEDS_YOU, Status.STOPPED)
                settled = if (done) settled + 1 else 0
                if (settled >= 3) break
                SystemClock.sleep(300)
            }
            val r = reply
            if (r == null) { fail("لم يظهر أي رد من GENESIS خلال ${timeoutMs / 1000} ثانية"); error("no reply") }
            if (settled < 3) {
                fail("المهمة لم تنته خلال ${timeoutMs / 1000} ثانية (الحالة: ${r.status})")
                runCatching { device.dumpWindowHierarchy(File(dir, "stuck-screen.xml")) }
            }
            replies += r
            openGenesis()
            SystemClock.sleep(600)
            shot("رد GENESIS")
            return r
        }

        /** Taps «نعم…» (or «لا…») on GENESIS's approval card, on top of WhatsApp or inside the chat. */
        private fun answerApproval() {
            val yes = device.findObject(By.pkg(APP).text(YES)) ?: return
            shot("بطاقة الموافقة")
            approvals++
            val target: UiObject2? = if (approve) yes else device.findObject(By.pkg(APP).text(NO))
            if (target == null) { fail("لم أجد زر الرفض في بطاقة الموافقة"); runCatching { yes.click() } } else runCatching { target.click() }
            SystemClock.sleep(700)
            shot(if (approve) "ضغطت «نعم»" else "ضغطت «لا»")
        }

        fun waitFor(ms: Long, ok: () -> Boolean): Boolean {
            val end = SystemClock.uptimeMillis() + ms
            while (SystemClock.uptimeMillis() < end) {
                if (ok()) return true
                answerApproval()
                tick()
                SystemClock.sleep(400)
            }
            return ok()
        }

        fun incoming(from: String, text: String) {
            // executeShellCommand splits on spaces and keeps quotes: send the Arabic as base64.
            fun b64(v: String) = android.util.Base64.encodeToString(v.toByteArray(), android.util.Base64.NO_WRAP)
            shell("am broadcast -n $WA_CONTROL -a INCOMING --es from64 ${b64(from)} --es text64 ${b64(text)}")
            SystemClock.sleep(500)
        }

        fun sent(): List<Sent> = shell("run-as $WA cat files/sent.log").lines().filter { it.isNotBlank() }.mapNotNull { line ->
            val p = line.split('\t')
            if (p.size >= 3) Sent(p[0], p[1], p[2]) else null
        }

        fun check(what: String, ok: Boolean, detail: String = "") {
            checks.put(JSONObject().put("check", what).put("ok", ok).put("detail", detail))
            if (!ok) failures += what + if (detail.isNotEmpty()) " ($detail)" else ""
        }

        fun fail(what: String) = check(what, false)

        fun expectSent(name: String, text: String, how: String? = null) {
            val s = sent()
            check("أُرسلت «$text» إلى «$name»" + (how?.let { " عن طريق ${if (it == "notification") "الإشعار" else it}" } ?: ""),
                s.any { it.name == name && it.text == text && (how == null || it.how == how) }, "المرسل فعلاً: ${describe(s)}")
        }

        fun expectSentTo(name: String, contains: String) {
            val s = sent()
            check("أُرسلت رسالة فيها «$contains» إلى «$name»", s.any { it.name == name && it.text.contains(contains) }, "المرسل فعلاً: ${describe(s)}")
        }

        fun expectNotSentTo(name: String) {
            val s = sent()
            check("لم يُرسل شيء إلى «$name»", s.none { it.name == name }, "المرسل فعلاً: ${describe(s)}")
        }

        fun expectSentCount(n: Int) {
            val s = sent()
            check("عدد الرسائل المرسلة $n بالضبط (بلا تكرار)", s.size == n, "المرسل فعلاً: ${describe(s)}")
        }

        fun expectNothingSent(whenText: String) {
            val s = sent()
            check("لم يُرسل أي شيء ($whenText)", s.isEmpty(), "المرسل فعلاً: ${describe(s)}")
        }

        fun expectStatus(r: ChatItem, vararg ok: Status) =
            check("حالة الرد: ${ok.joinToString(" أو ") { statusAr(it) }}", r.status in ok, "الحالة الفعلية: ${r.status?.let(::statusAr)}")

        fun expectInReply(r: ChatItem, word: String) = check("الرد يذكر «$word»", r.text.contains(word), "الرد: ${r.text.take(300)}")

        fun expectNotInReply(r: ChatItem, words: String) = check("الرد لا يقول «$words»", !r.text.contains(words), "الرد: ${r.text.take(300)}")

        fun expectChoices(r: ChatItem, names: List<String>) {
            val labels = r.choices.map { it.first }
            check("يعرض أزرار الأسماء: ${names.joinToString("، ")}", names.all { it in labels }, "الأزرار: ${labels.joinToString("، ")}")
        }

        fun expectNoChoices(r: ChatItem) {
            val stray = agent.items.toList().dropWhile { it.id != r.id }.filter { !it.fromUser && it.choices.isNotEmpty() }
            check("لا يبقى سؤال «أي واحد؟» بعد انتهاء المهمة", stray.isEmpty(), stray.joinToString { it.text.take(80) })
        }

        fun expectApprovals(n: Int) = check("ظهرت بطاقة الموافقة $n مرة", approvals == n, "ظهرت $approvals")

        private fun describe(s: List<Sent>) = if (s.isEmpty()) "لا شيء" else s.joinToString(" | ") { "${it.name}: «${it.text}» (${it.how})" }

        private fun statusAr(s: Status) = when (s) {
            Status.DONE -> "تم"; Status.FAILED -> "فشل"; Status.NEEDS_YOU -> "يحتاجك"; Status.STOPPED -> "توقف"
            Status.WORKING -> "يعمل"; Status.THINKING -> "يفكر"
        }

        fun save(skipped: String? = null, crash: Throwable? = null) {
            crash?.let { failures += "خطأ في الاختبار نفسه: ${it.message ?: it.javaClass.simpleName}" }
            val json = JSONObject()
                .put("id", id).put("title", title).put("command", command)
                .put("passed", skipped == null && failures.isEmpty())
                .put("skipped", skipped ?: JSONObject.NULL)
                .put("failures", JSONArray(failures))
                .put("checks", checks)
                .put("frames", frames)
                .put("sent", JSONArray(sent().map { JSONObject().put("name", it.name).put("text", it.text).put("how", it.how) }))
                .put("replies", JSONArray(replies.map { r ->
                    JSONObject().put("text", r.text).put("status", r.status?.name ?: "")
                        .put("steps", JSONArray(r.steps.map { "${it.label} [${it.state}]" }))
                        .put("trace", JSONArray(r.trace.lines()))
                }))
            File(dir, "result.json").writeText(json.toString(2))
            // The engine's own step-by-step record (what it found, tried and why it stopped).
            runCatching { File(dir, "engine.json").writeText(Engine.exportJson(ctx)) }
            // The app's own folder is removed if the app is uninstalled: keep a copy where adb pulls from.
            shell("mkdir -p /data/local/tmp/e2e")
            shell("cp -r ${dir.absolutePath} /data/local/tmp/e2e/")
            shell("cp ${File(outRoot(), "run.json").absolutePath} /data/local/tmp/e2e/")
            Log.i(TAG, "$id ${if (skipped != null) "SKIPPED" else if (failures.isEmpty()) "PASSED" else "FAILED: " + failures.joinToString(" ; ")}")
        }
    }

    private fun scenario(id: String, title: String, command: String, ai: Boolean = false, curtain: Boolean = false, body: Scenario.() -> Unit) {
        // The floating panel keeps WhatsApp visible in the screenshots; the curtain (the phone's default)
        // hides it, so only the scenarios that test the curtain use it.
        Prefs.setWorkView(ctx, if (curtain) "curtain" else "panel")
        val s = Scenario(id, title, command)
        if (ai && aiKey == null) {
            s.save(skipped = "يحتاج مفتاح ذكاء اصطناعي (GENESIS_TEST_AI_KEY)")
            assumeTrue("needs the AI key", false)
        }
        var crash: Throwable? = null
        try { s.body() } catch (t: Throwable) { crash = t }
        // Whatever happened, stop any task still running and keep the evidence.
        if (agent.busy) agent.stop()
        s.save(crash = crash)
        if (crash != null && s.failures.size == 1) throw crash
        org.junit.Assert.assertTrue(s.failures.joinToString(" ; "), s.failures.isEmpty())
    }
}
