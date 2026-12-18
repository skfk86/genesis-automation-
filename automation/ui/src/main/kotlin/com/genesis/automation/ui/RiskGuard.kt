package com.genesis.automation.ui

/** What an action on screen can do, from harmless to never automated. Higher is riskier. */
enum class ActionRisk(val arabic: String) {
    NONE(""),
    CHANGE("تغيير إعداد"),
    SEND("إرسال أو نشر"),
    DELETE("حذف"),
    SECURITY("الأمان والحساب"),
    PAY("دفع أو شراء"),
    ;

    /** The person is asked before this runs (always, whatever the AI says). */
    val needsConfirm: Boolean get() = this >= SEND

    companion object {
        fun parse(s: String?): ActionRisk = when (s?.trim()?.lowercase()) {
            "change", "setting" -> CHANGE
            "send", "post", "publish", "message" -> SEND
            "delete", "remove" -> DELETE
            "security", "account", "password" -> SECURITY
            "pay", "money", "payment", "buy", "purchase" -> PAY
            else -> NONE
        }
    }
}

sealed interface RiskVerdict {
    data class Ok(val risk: ActionRisk) : RiskVerdict
    /** Never done by the agent, not even with the person's approval. */
    data class Blocked(val reason: String) : RiskVerdict
}

/**
 * Decides how risky one tap or typed text is. The AI labels each action itself; these word lists
 * back it up and can only raise the risk, never lower it, so a wrong or tricked model cannot make
 * a payment or a deletion pass without the person's tap.
 */
object RiskGuard {

    fun assess(modelRisk: ActionRisk, packageName: String, label: String?, typed: String? = null, ownPackage: String = "com.genesis.app"): RiskVerdict {
        if (packageName == ownPackage) return RiskVerdict.Blocked("GENESIS لا يتحكم في نفسه")
        if (packageName in SafetyPolicy.ALWAYS_BLOCKED || SafetyPolicy.BLOCKED_PREFIXES.any { packageName.startsWith(it) } ||
            BLOCKED_APP_HINTS.any { packageName.contains(it) }) {
            return RiskVerdict.Blocked("هذا التطبيق محمي (متجر، مدير كلمات مرور، بنك أو محفظة)")
        }
        val words = listOfNotNull(label, typed).joinToString(" ").normalizedForMatch()
        if (NEVER.any { words.contains(it.normalizedForMatch()) }) {
            return RiskVerdict.Blocked("إعدادات الصلاحيات (إمكانية الوصول ومشرف الجهاز) لا يغيّرها الوكيل أبداً")
        }
        var risk = modelRisk
        fun raise(to: ActionRisk, list: List<String>) {
            if (risk < to && list.any { words.containsWord(it.normalizedForMatch()) }) risk = to
        }
        raise(ActionRisk.PAY, PAY)
        raise(ActionRisk.SECURITY, SECURITY)
        raise(ActionRisk.DELETE, DELETE)
        raise(ActionRisk.SEND, SEND)
        return RiskVerdict.Ok(risk)
    }

    /** Whole word (or the start of an Arabic word with its attached letters), so "post" never matches "poster". */
    private fun String.containsWord(w: String): Boolean {
        if (w.isBlank()) return false
        var i = indexOf(w)
        while (i >= 0) {
            val before = if (i == 0) ' ' else this[i - 1]
            val after = if (i + w.length >= length) ' ' else this[i + w.length]
            val arabic = w.first() in '\u0600'..'\u06FF'
            val startOk = !before.isLetterOrDigit() || (arabic && before in "وفبلك")
            if (startOk && (arabic || !after.isLetterOrDigit())) return true
            i = indexOf(w, i + 1)
        }
        return false
    }

    private val BLOCKED_APP_HINTS = listOf("bank", "wallet", "authenticator", ".pay", "paypal", "binance", "bankak", "mbok", "fawry")

    private val NEVER = listOf(
        "accessibility", "إمكانية الوصول", "تسهيل الاستخدام", "device admin", "مشرف الجهاز", "factory reset", "إعادة ضبط المصنع",
        "إعادة تعيين بيانات المصنع", "erase all data", "مسح كل البيانات",
    )
    private val PAY = listOf(
        "pay", "buy", "purchase", "checkout", "place order", "subscribe", "transfer", "send money", "top up",
        "دفع", "ادفع", "شراء", "اشتر", "اشتري", "إتمام الطلب", "اتمام الطلب", "اطلب الآن", "اشترك", "تحويل", "حول", "شحن الرصيد",
    )
    private val SECURITY = listOf(
        "password", "sign out", "log out", "logout", "remove account", "delete account", "two-step", "2fa", "uninstall",
        "change pin", "screen lock", "permission", "allow",
        "كلمة المرور", "كلمة السر", "تسجيل الخروج", "خروج من الحساب", "حذف الحساب", "إزالة الحساب", "التحقق بخطوتين",
        "إلغاء التثبيت", "قفل الشاشة", "رمز PIN", "الأذونات", "إذن", "سماح", "السماح",
    )
    private val DELETE = listOf(
        "delete", "remove", "erase", "clear data", "clear all", "clear history", "empty trash", "block", "report", "unfriend", "leave group",
        "حذف", "احذف", "إزالة", "ازالة", "مسح البيانات", "مسح الكل", "مسح السجل", "امسح", "إفراغ", "حظر", "إبلاغ", "ابلاغ", "إلغاء الصداقة", "مغادرة المجموعة", "خروج من المجموعة",
    )
    private val SEND = listOf(
        "send", "post", "publish", "share", "reply", "tweet", "comment", "call", "message",
        "إرسال", "ارسال", "أرسل", "ارسل", "نشر", "انشر", "مشاركة", "شارك", "رد", "تعليق", "اتصال", "اتصل", "رسالة", "اكتب رسالة",
    )
}
