package com.genesis.app

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.genesis.app.agent.Agent
import com.genesis.app.agent.ChatItem
import com.genesis.app.agent.PeopleStore
import com.genesis.app.ui.MainActivity
import com.genesis.extensions.Gender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The people memory through the real agent on a real Android, without an AI key and without WhatsApp. */
@RunWith(AndroidJUnit4::class)
class MemoryOnDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext.applicationContext
    private lateinit var agent: Agent

    private fun say(text: String): ChatItem {
        inst.runOnMainSync { agent.submit(text) }
        repeat(100) { if (agent.busy) Thread.sleep(100) }
        inst.waitForIdleSync()
        return agent.items.last { !it.fromUser }
    }

    @Before fun fresh() {
        File(context.filesDir, "people.json").writeText("[]")
        inst.runOnMainSync { agent = Agent.get(context); agent.newChat() }
    }

    @Test fun theAppOpensOnTheChat() {
        val a = inst.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        inst.waitForIdleSync()
        assertTrue(!a.isFinishing)
        inst.runOnMainSync { a.finish() }
    }

    @Test fun laHaIsTheSisterHeTalkedAboutNotTheLastMan() {
        assertTrue(say("سناء أختي").text.contains("حفظتُ"))
        PeopleStore.all(context).single().let { assertEquals("أخت", it.relation); assertEquals(Gender.FEMALE, it.gender) }

        say("أرسل لأحمد: مرحبا")
        val her = say("أرسل لها: وصلت")
        assertTrue(her.trace.lines().joinToString("\n"), her.trace.lines().any { "resolved" in it && "contact=سناء" in it })
        val sister = say("أرسل لأختي: وصلت")
        assertTrue(sister.trace.lines().joinToString("\n"), sister.trace.lines().any { "resolved" in it && "contact=سناء" in it })
    }

    @Test fun twoWomenAtOnceIsAQuestionWithNames() {
        PeopleStore.note(context, listOf("سناء", "سارة"), worked = true)
        val r = say("أرسل ليها: وصلت")
        assertEquals(setOf("سناء", "سارة"), r.choices.map { it.first }.toSet())
        assertTrue(r.choices.all { it.second.endsWith(": وصلت") })
    }
}
