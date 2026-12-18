package com.genesis.automation.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PhoneAgentPartsTest {

    private fun ok(v: RiskVerdict) = assertIs<RiskVerdict.Ok>(v).risk

    @Test fun riskWordsOnlyRaise() {
        assertEquals(ActionRisk.PAY, ok(RiskGuard.assess(ActionRisk.NONE, "com.shop", "Buy now")))
        assertEquals(ActionRisk.DELETE, ok(RiskGuard.assess(ActionRisk.NONE, "com.android.deskclock", "حذف المنبه")))
        assertEquals(ActionRisk.SEND, ok(RiskGuard.assess(ActionRisk.NONE, "com.x", "إرسال")))
        assertEquals(ActionRisk.PAY, ok(RiskGuard.assess(ActionRisk.PAY, "com.x", "Next")), "model's own label kept")
        assertEquals(ActionRisk.NONE, ok(RiskGuard.assess(ActionRisk.NONE, "com.x", "Poster gallery")), "whole words only")
        assertEquals(ActionRisk.NONE, ok(RiskGuard.assess(ActionRisk.NONE, "com.android.settings", "Dark theme")))
        assertTrue(!ActionRisk.CHANGE.needsConfirm && ActionRisk.SEND.needsConfirm)
    }

    @Test fun neverTouchesPowerSettingsBanksOrItself() {
        assertIs<RiskVerdict.Blocked>(RiskGuard.assess(ActionRisk.NONE, "com.android.settings", "Accessibility"))
        assertIs<RiskVerdict.Blocked>(RiskGuard.assess(ActionRisk.NONE, "com.android.settings", "إعادة ضبط المصنع"))
        assertIs<RiskVerdict.Blocked>(RiskGuard.assess(ActionRisk.NONE, "com.genesis.app", "OK"))
        assertIs<RiskVerdict.Blocked>(RiskGuard.assess(ActionRisk.NONE, "sd.bankak.mobile", "OK"))
        assertIs<RiskVerdict.Blocked>(RiskGuard.assess(ActionRisk.NONE, "com.android.vending", "Install"))
    }

    @Test fun findsAppsByCommonNames() {
        val apps = listOf(AppEntry("الساعة", "com.android.deskclock"), AppEntry("YouTube", "com.google.android.youtube"),
            AppEntry("الإعدادات", "com.android.settings"), AppEntry("Chrome", "com.android.chrome"))
        assertEquals("com.android.deskclock", AppMatcher.find("المنبه", apps).first().packageName)
        assertEquals("com.google.android.youtube", AppMatcher.find("يوتيوب", apps).first().packageName)
        assertEquals("com.android.settings", AppMatcher.find("Settings", apps).first().packageName)
        assertEquals("com.android.chrome", AppMatcher.find("المتصفح", apps).first().packageName)
        assertEquals("com.google.android.youtube", AppMatcher.find("youtube", apps).first().packageName)
        assertTrue(AppMatcher.find("تيليجرام", apps).isEmpty())
    }

    @Test fun screenTextIsCompactAndPrivate() {
        val els = listOf(
            UiElement(0, Role.BUTTON, text = "Wi-Fi", bounds = Bounds(0, 100, 1080, 200), clickable = true),
            UiElement(1, Role.TEXT, text = "Wi-Fi", bounds = Bounds(20, 110, 500, 190)),
            UiElement(2, Role.SWITCH, description = "Dark theme", bounds = Bounds(900, 300, 1000, 360), clickable = true, checked = false),
            UiElement(3, Role.TEXT, text = "Your code is 482913", bounds = Bounds(0, 400, 1080, 450)),
            UiElement(4, Role.TEXT_FIELD, bounds = Bounds(0, 500, 1080, 560), editable = true, password = true),
            UiElement(5, Role.CONTAINER, bounds = Bounds(0, 0, 1080, 2000)),
        )
        val v = ScreenText.render(ScreenSnapshot("com.android.settings", els, 1080, 2000, 0))
        val lines = v.text.lines()
        assertEquals(4, lines.size, v.text)
        assertEquals("[1] button \"Wi-Fi\" @500,75", lines[0])
        assertTrue(lines[1].startsWith("[2] switch \"Dark theme\" off"))
        assertTrue("••••" in lines[2] && "482913" !in v.text)
        assertTrue("password-field" in lines[3])
        assertEquals(els[2], v.elements[2])
    }
}
