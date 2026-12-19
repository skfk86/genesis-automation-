package com.genesis.automation.ui

/** One app the person can open from the launcher. */
data class AppEntry(val label: String, val packageName: String)

/**
 * Finds an installed app by the name a person or the AI uses ("يوتيوب", "الإعدادات", "the clock"),
 * in Arabic or English, whatever language the phone shows its app names in.
 */
object AppMatcher {

    /** Best matches first; empty when nothing is close. */
    fun find(query: String, apps: List<AppEntry>): List<AppEntry> {
        val q = clean(query)
        if (q.isEmpty()) return emptyList()
        apps.firstOrNull { it.packageName == query.trim() }?.let { return listOf(it) }
        val wanted = (listOf(q) + ALIASES.filter { (names, _) -> names.any { clean(it) == q } }.flatMap { it.second }).map(::clean)
        val pkgHints = ALIASES.filter { (names, _) -> names.any { clean(it) == q } }.flatMap { it.third }
        fun score(a: AppEntry): Int {
            val l = clean(a.label)
            return when {
                pkgHints.any { a.packageName == it } -> 100
                wanted.any { it == l } -> 90
                pkgHints.any { a.packageName.startsWith(it) } -> 80
                wanted.any { l.startsWith(it) || it.startsWith(l) && l.length >= 3 } -> 60
                wanted.any { it.length >= 3 && l.contains(it) } -> 40
                q.length >= 4 && a.packageName.lowercase().contains(q.replace(" ", "")) -> 30
                else -> 0
            }
        }
        return apps.map { it to score(it) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }.distinctBy { it.packageName }
    }

    private fun clean(s: String): String = s.normalizedForMatch()
        .removePrefix("تطبيق ").removePrefix("برنامج ").removePrefix("the ").removeSuffix(" app")
        .trim()

    /** Common names → label words and package names. */
    private val ALIASES: List<Triple<List<String>, List<String>, List<String>>> = listOf(
        Triple(listOf("الإعدادات", "الاعدادات", "اعدادات", "إعدادات", "settings", "ضبط"), listOf("Settings", "الإعدادات"), listOf("com.android.settings")),
        Triple(listOf("المنبه", "منبه", "الساعة", "ساعة", "المنبّه", "clock", "alarm", "المؤقت", "timer"), listOf("Clock", "الساعة"),
            listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage")),
        Triple(listOf("يوتيوب", "اليوتيوب", "youtube"), listOf("YouTube", "يوتيوب"), listOf("com.google.android.youtube")),
        Triple(listOf("كروم", "المتصفح", "متصفح", "chrome", "browser", "جوجل كروم"), listOf("Chrome", "كروم"), listOf("com.android.chrome", "com.mi.globalbrowser", "com.android.browser")),
        Triple(listOf("جوجل", "google", "قوقل"), listOf("Google"), listOf("com.google.android.googlequicksearchbox")),
        Triple(listOf("الخرائط", "خرائط", "خرائط جوجل", "maps", "google maps"), listOf("Maps", "خرائط"), listOf("com.google.android.apps.maps")),
        Triple(listOf("الكاميرا", "كاميرا", "camera"), listOf("Camera", "الكاميرا"), listOf("com.android.camera", "com.google.android.GoogleCamera", "com.sec.android.app.camera")),
        Triple(listOf("الصور", "المعرض", "الاستوديو", "gallery", "photos"), listOf("Gallery", "المعرض", "Photos", "صور"),
            listOf("com.miui.gallery", "com.google.android.apps.photos", "com.sec.android.gallery3d")),
        Triple(listOf("التقويم", "تقويم", "calendar", "الرزنامة"), listOf("Calendar", "التقويم"), listOf("com.google.android.calendar", "com.android.calendar")),
        Triple(listOf("الآلة الحاسبة", "الالة الحاسبة", "الحاسبة", "حاسبة", "calculator"), listOf("Calculator", "الآلة الحاسبة"), listOf("com.miui.calculator", "com.google.android.calculator", "com.android.calculator2")),
        Triple(listOf("جيميل", "الجيميل", "gmail", "البريد", "الإيميل", "الايميل"), listOf("Gmail"), listOf("com.google.android.gm")),
        Triple(listOf("واتساب", "واتس", "الواتساب", "whatsapp"), listOf("WhatsApp", "واتساب"), listOf("com.whatsapp")),
        Triple(listOf("فيسبوك", "فيس", "الفيس", "facebook"), listOf("Facebook", "فيسبوك"), listOf("com.facebook.katana", "com.facebook.lite")),
        Triple(listOf("ماسنجر", "الماسنجر", "مسنجر", "المسنجر", "ماسينجر", "messenger", "فيسبوك ماسنجر", "facebook messenger"), listOf("Messenger", "ماسنجر"), listOf("com.facebook.orca", "com.facebook.mlite")),
        Triple(listOf("ايمو", "إيمو", "imo"), listOf("imo"), listOf("com.imo.android.imoim", "com.imo.android.imoimbeta")),
        Triple(listOf("سناب", "سناب شات", "snapchat"), listOf("Snapchat"), listOf("com.snapchat.android")),
        Triple(listOf("تيليجرام", "تلغرام", "تليجرام", "telegram"), listOf("Telegram", "تيليجرام"), listOf("org.telegram.messenger")),
        Triple(listOf("انستغرام", "انستقرام", "انستا", "instagram"), listOf("Instagram"), listOf("com.instagram.android")),
        Triple(listOf("تيك توك", "تيكتوك", "tiktok"), listOf("TikTok"), listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")),
        Triple(listOf("الرسائل", "رسائل", "الرسائل النصية", "sms", "messages"), listOf("Messages", "الرسائل", "رسائل"), listOf("com.google.android.apps.messaging", "com.android.mms")),
        Triple(listOf("الهاتف", "الاتصال", "المكالمات", "phone", "dialer"), listOf("Phone", "الهاتف"), listOf("com.google.android.dialer", "com.android.dialer")),
        Triple(listOf("جهات الاتصال", "الأسماء", "contacts"), listOf("Contacts", "جهات الاتصال"), listOf("com.google.android.contacts", "com.android.contacts")),
        Triple(listOf("الملفات", "مدير الملفات", "files"), listOf("Files", "الملفات"), listOf("com.google.android.apps.nbu.files", "com.mi.android.globalFileexplorer")),
        Triple(listOf("الملاحظات", "ملاحظات", "notes", "keep"), listOf("Notes", "ملاحظات", "Keep"), listOf("com.miui.notes", "com.google.android.keep")),
        Triple(listOf("بلاي", "متجر بلاي", "play store"), listOf("Play Store"), listOf("com.android.vending")),
    )
}
