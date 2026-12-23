package com.genesis.automation.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OtherAppsTest {

    @Test fun messengerIsNeverWhatsApp() {
        assertEquals(AgentCommand.Unknown, CommandParser.parse("افتح تطبيق الماسنجر"))
        assertEquals(AgentCommand.Unknown, CommandParser.parse("أرسل لعثمان في الماسنجر: كويس"))
        assertEquals(AgentCommand.Unknown, CommandParser.parse("ابعت لأحمد بالتلغرام: وصلت"))
        assertEquals(AgentCommand.OpenWhatsApp, CommandParser.parse("افتح الواتساب"))
    }

    @Test fun findsTheAppInAnyForm() {
        assertEquals("Messenger", CommandParser.otherApp("ليس الواتساب الماسنجر"))
        assertEquals("Messenger", CommandParser.otherApp("Open Messenger"))
        assertEquals("Telegram", CommandParser.otherApp("شوف آخر رسالة في تيليجرام"))
        assertEquals("Facebook", CommandParser.otherApp("انشر في فيس بوك"))
        assertNull(CommandParser.otherApp("أرسل لأحمد: مرحبا"))
        assertNull(CommandParser.otherApp("أرسل لفيصل: تمام"))
    }

    @Test fun whatsappCommandIsRefusedWhenTheOwnerMeantAnotherApp() {
        assertEquals("Messenger", CommandParser.otherAppMeant("ليس الواتساب الماسنجر", "أرسل لعثمان: كويس"))
        assertEquals("Messenger", CommandParser.otherAppMeant("أرسل لعثمان في الماسنجر ورد له كويس", "أرسل لعثمان: كويس"))
        assertNull(CommandParser.otherAppMeant("أرسل لأحمد في الواتساب: ما شفت رسالتك في الماسنجر", "أرسل لأحمد: ما شفت رسالتك في الماسنجر"))
        assertNull(CommandParser.otherAppMeant("أرسل لأحمد: مرحبا", "أرسل لأحمد: مرحبا"))
    }

    @Test fun appNamesInArabicFindEnglishLabels() {
        val apps = listOf(AppEntry("Messenger", "com.facebook.orca"), AppEntry("WhatsApp", "com.whatsapp"))
        assertEquals("com.facebook.orca", AppMatcher.find("الماسنجر", apps).first().packageName)
        assertEquals("com.facebook.orca", AppMatcher.find("تطبيق ماسنجر", apps).first().packageName)
    }
}
