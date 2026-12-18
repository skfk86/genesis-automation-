package com.genesis.extensions

/** How a connector signs in. */
enum class AuthKind { NONE, KEY, OAUTH }

/** A ready connector in the library. [auth] lists the ways it can sign in, best first. */
data class ConnectorEntry(
    val id: String,
    val label: String,
    val url: String,
    val auth: List<AuthKind>,
    val category: String,
    val about: String,
    val monogram: String,
    val color: Long,
    val keyLabel: String? = null,
    val keyUrl: String? = null,
    val keyHint: String? = null,
)

/** A ready skill: its SKILL.md is shipped inside the app. */
data class SkillEntry(
    val id: String,
    val label: String,
    val category: String,
    val about: String,
    val monogram: String,
    val color: Long,
    val markdown: String,
)

/** A bundle (plugin): several connectors and skills installed together. */
data class BundleEntry(
    val id: String,
    val label: String,
    val about: String,
    val monogram: String,
    val color: Long,
    val connectors: List<String>,
    val skills: List<String>,
)

/**
 * The library of connectors, skills and bundles shown in the app. Connectors are the services'
 * own official remote MCP servers; GENESIS adds nothing in between.
 */
object Catalog {

    /**
     * Client ID of GENESIS's GitHub OAuth App (public, not a secret), with Device Flow enabled.
     * Empty until the owner registers the app; GitHub then falls back to a personal access token.
     */
    val GITHUB_CLIENT_ID: String = ""

    /** True when GitHub can sign in with one tap (device flow) instead of a pasted token. */
    val githubOneTap: Boolean get() = GITHUB_CLIENT_ID.isNotBlank()

    val connectors = listOf(
        ConnectorEntry("github", "GitHub", "https://api.githubcopilot.com/mcp/", if (githubOneTap) listOf(AuthKind.OAUTH, AuthKind.KEY) else listOf(AuthKind.KEY), "تطوير",
            "المستودعات، الـ Issues، طلبات الدمج، والبحث في الكود", "GH", 0xFF8B949E,
            keyLabel = "مفتاح وصول شخصي (Personal Access Token)", keyUrl = "https://github.com/settings/personal-access-tokens/new",
            keyHint = "اختر المستودعات، وامنح صلاحية القراءة، وContents وIssues وPull requests للكتابة إن أردت أن يعدّل."),
        ConnectorEntry("notion", "Notion", "https://mcp.notion.com/mcp", listOf(AuthKind.OAUTH), "إنتاجية",
            "صفحاتك وقواعد بياناتك: بحث، قراءة، وإنشاء صفحات", "N", 0xFFE6E6E6),
        ConnectorEntry("linear", "Linear", "https://mcp.linear.app/mcp", listOf(AuthKind.OAUTH), "إدارة مشاريع",
            "المهام والمشاريع: عرض، إنشاء، وتحديث الحالة", "L", 0xFF8E95F2),
        ConnectorEntry("atlassian", "Jira وConfluence", "https://mcp.atlassian.com/v1/mcp", listOf(AuthKind.OAUTH), "إدارة مشاريع",
            "تذاكر Jira وصفحات Confluence", "J", 0xFF4C9AFF),
        ConnectorEntry("sentry", "Sentry", "https://mcp.sentry.dev/mcp", listOf(AuthKind.OAUTH), "تطوير",
            "أخطاء تطبيقاتك وتفاصيلها لحظة حدوثها", "S", 0xFFB59CF2),
        ConnectorEntry("canva", "Canva", "https://mcp.canva.com/mcp", listOf(AuthKind.OAUTH), "تصميم",
            "تصاميمك: بحث، إنشاء، وتصدير", "C", 0xFF5ED3E6),
        ConnectorEntry("stripe", "Stripe", "https://mcp.stripe.com", listOf(AuthKind.OAUTH, AuthKind.KEY), "مبيعات",
            "المدفوعات والعملاء والفواتير", "St", 0xFF9C8CFF,
            keyLabel = "مفتاح مقيّد (Restricted key)", keyUrl = "https://dashboard.stripe.com/apikeys",
            keyHint = "استخدم مفتاحاً مقيّداً بصلاحيات القراءة فقط إن أمكن، وليس المفتاح السري الكامل."),
        ConnectorEntry("supabase", "Supabase", "https://mcp.supabase.com/mcp", listOf(AuthKind.OAUTH), "تطوير",
            "قواعد البيانات والجداول والمشاريع", "Sb", 0xFF5EDBA6),
        ConnectorEntry("vercel", "Vercel", "https://mcp.vercel.com", listOf(AuthKind.OAUTH), "تطوير",
            "مشاريعك ونشرها وسجلاتها", "V", 0xFFF4F1EC),
        ConnectorEntry("huggingface", "Hugging Face", "https://huggingface.co/mcp", listOf(AuthKind.NONE, AuthKind.OAUTH), "ذكاء اصطناعي",
            "ابحث في النماذج وقواعد البيانات والأبحاث", "HF", 0xFFF5C26B),
        ConnectorEntry("deepwiki", "DeepWiki", "https://mcp.deepwiki.com/mcp", listOf(AuthKind.NONE), "معرفة",
            "اسأل عن أي مستودع مفتوح المصدر على GitHub. مجاني بلا حساب", "DW", 0xFF7FB2F0),
        ConnectorEntry("context7", "Context7", "https://mcp.context7.com/mcp", listOf(AuthKind.NONE), "معرفة",
            "توثيق محدّث لآلاف المكتبات البرمجية. مجاني بلا حساب", "C7", 0xFF5EDBA6),
        ConnectorEntry("cloudflare-docs", "Cloudflare Docs", "https://docs.mcp.cloudflare.com/mcp", listOf(AuthKind.NONE), "معرفة",
            "توثيق Cloudflare كاملاً. مجاني بلا حساب", "CF", 0xFFF59E5B),
    )

    val skills = listOf(
        SkillEntry("pro-replies", "الردود المهنية", "تواصل", "يكتب رداً مهذباً ومختصراً بالعربية الفصحى أو بلهجتك", "رد", 0xFF5EDBA6, """
---
name: pro-replies
description: Write a polite, professional reply (Arabic or English) to a message, email or comment when the user asks to answer someone formally, apologise, decline, follow up or confirm.
---
# الردود المهنية
1. افهم من الطرف الآخر وما المطلوب منك بالضبط (سؤال، طلب، شكوى، موعد).
2. اكتب الرد بلغة الطرف الآخر. الفصحى المبسطة للعمل، واللهجة إن طلبها المستخدم.
3. البنية: تحية قصيرة، جواب مباشر على المطلوب، الخطوة التالية بوضوح، ختام لطيف. ثلاث إلى خمس جمل.
4. لا تخترع وعداً أو موعداً أو مبلغاً أو معلومة لم يذكرها المستخدم. إن نقصت معلومة اكتب [..] مكانها واسأله.
5. اعرض النص على المستخدم أولاً. لا ترسله عبر أي أداة قبل موافقته.
""".trimIndent()),
        SkillEntry("chat-summary", "ملخص المحادثات والاجتماعات", "تواصل", "يحوّل محادثة طويلة إلى قرارات ومهام ومن ينتظر رداً", "ملخص", 0xFF7FB2F0, """
---
name: chat-summary
description: Summarise a long chat, meeting notes, an email thread or an issue discussion into decisions, tasks with owners, open questions and who is waiting for a reply.
---
# ملخص المحادثات والاجتماعات
اكتب بالعربية، بهذا الترتيب وبعناوين قصيرة:
- **الخلاصة:** جملتان عن موضوع المحادثة ونتيجتها.
- **القرارات:** ما اتُّفق عليه فعلاً، نقطة لكل قرار.
- **المهام:** المهمة، ومن يقوم بها، والموعد إن ذُكر.
- **أسئلة مفتوحة:** ما لم يُحسم.
- **ينتظر رداً منك:** الأشخاص الذين سألوا المستخدم ولم يجبهم.
لا تضف شيئاً غير موجود في النص. إن كانت المحادثة في واتساب استخدم أداة الهاتف «اقرأ محادثة <الاسم>» أولاً.
""".trimIndent()),
        SkillEntry("daily-brief", "الموجز اليومي", "إنتاجية", "ما فاتك في الرسائل والإيميل، وما ينتظرك في GitHub، في رسالة واحدة", "يوم", 0xFFF5C26B, """
---
name: daily-brief
description: Give the user one morning brief when they ask what is new today, what they missed, or for a daily summary across messages, email and connected work tools.
---
# الموجز اليومي
1. استخدم أداة الهاتف بالأمر «ماذا فاتني؟» لمعرفة الرسائل والإيميلات غير المقروءة.
2. إن كان GitHub موصولاً: اعرض الـ Issues وطلبات الدمج المسندة للمستخدم أو التي تنتظر مراجعته (قراءة فقط).
3. إن كان Linear أو Jira موصولاً: المهام المسندة له والمستحقة اليوم.
4. اكتب موجزاً واحداً: «عاجل»، ثم «رسائل»، ثم «عمل»، ثم سطر أخير: «تحتاج رداً منك: ...».
5. هذا موجز للقراءة فقط: لا ترسل ولا تعدّل شيئاً.
""".trimIndent()),
        SkillEntry("translator", "المترجم الذكي", "تواصل", "يترجم بين العربية والإنجليزية مع الحفاظ على النبرة", "ترجم", 0xFFB59CF2, """
---
name: translator
description: Translate a message or text between Arabic (any dialect) and English, keeping tone and intent, when the user asks to translate or to reply to someone in another language.
---
# المترجم الذكي
- ترجم المعنى لا الكلمات، واحفظ النبرة (رسمي، ودي، حازم).
- اللهجات العربية: افهمها وترجمها إلى إنجليزية طبيعية. ومن الإنجليزية: إلى فصحى بسيطة ما لم يطلب المستخدم لهجة.
- الأسماء والأرقام والروابط تبقى كما هي.
- إن طلب المستخدم الرد على شخص بلغة أخرى: اكتب الرد بلغة الشخص، وتحته ترجمته للمستخدم بين قوسين، ثم انتظر موافقته قبل الإرسال.
""".trimIndent()),
        SkillEntry("github-triage", "فرز الـ Issues", "تطوير", "يرتب الـ Issues المفتوحة حسب الأولوية ويقترح الخطوة التالية", "فرز", 0xFF8B949E, """
---
name: github-triage
description: Triage open GitHub issues of a repository (needs the GitHub connector) when the user asks what to work on, which issues are urgent, or to organise or label issues.
---
# فرز الـ Issues
1. إن لم يحدد المستخدم المستودع فاسأله سؤالاً واحداً.
2. اقرأ الـ Issues المفتوحة (الأحدث أولاً، حتى 30).
3. صنّفها: «عاجل» (أعطال تمنع الاستخدام، أمان)، «مهم» (ميزات مطلوبة كثيراً)، «لاحقاً»، و«مكرر/غير واضح».
4. اكتب جدولاً قصيراً: الرقم، العنوان، التصنيف، والسبب في نصف سطر.
5. اقترح أهم 3 للبدء. لا تضف تسميات (labels) ولا تعليقات ولا تغلق شيئاً إلا إذا طلب المستخدم ذلك صراحة، وكل خطوة كتابة تحتاج موافقته.
""".trimIndent()),
        SkillEntry("pr-review", "مراجعة طلبات الدمج", "تطوير", "يقرأ تغييرات طلب الدمج ويكتب مراجعة واضحة بالعربية", "مراجعة", 0xFF8E95F2, """
---
name: pr-review
description: Review a GitHub pull request (needs the GitHub connector) when the user asks to review, check or summarise a PR: what it changes, risks, bugs and a verdict.
---
# مراجعة طلبات الدمج
1. اقرأ وصف طلب الدمج وقائمة الملفات والتغييرات.
2. اكتب بالعربية: «ماذا يغيّر» (3 نقاط)، «مخاطر وأخطاء محتملة» مع اسم الملف والسطر إن أمكن، «اختبارات ناقصة»، ثم «الحكم»: جاهز / يحتاج تعديلات بسيطة / يحتاج تعديلات كبيرة.
3. كن محدداً: لا تقل «حسّن الكود» بل قل ماذا ولماذا.
4. لا تنشر تعليقاً ولا توافق ولا تدمج إلا إذا طلب المستخدم، ومع موافقته على النص.
""".trimIndent()),
        SkillEntry("store-replies", "ردود العملاء للمتاجر", "مبيعات", "ردود سريعة ولطيفة على أسئلة العملاء عن الطلبات والأسعار", "عملاء", 0xFFF59E8B, """
---
name: store-replies
description: Answer shop customers (orders, prices, delivery, returns, complaints) on WhatsApp or email in the owner's name, when the user asks to reply to a customer.
---
# ردود العملاء للمتاجر
- رد بلهجة العميل، بلطف واختصار، وابدأ بشكره أو الاعتذار له إن كانت شكوى.
- إن كان Stripe موصولاً وسأل العميل عن دفعة: ابحث عنها (قراءة فقط) واذكر حالتها.
- لا تعِد بخصم أو استرجاع مبلغ أو موعد توصيل لم يحدده صاحب المتجر؛ قل إنك ستتأكد وترد.
- اعرض الرد على المستخدم، وأرسله عبر أداة الهاتف فقط بعد موافقته.
""".trimIndent()),
    )

    val bundles = listOf(
        BundleEntry("developer", "حزمة المطوّر", "GitHub وتوثيق المكتبات والمستودعات، مع مهارات الفرز ومراجعة الكود",
            "</>", 0xFF8E95F2, listOf("github", "deepwiki", "context7"), listOf("github-triage", "pr-review")),
        BundleEntry("communication", "حزمة التواصل", "ردود مهنية، ترجمة، ملخصات، وموجز يومي لرسائلك",
            "💬", 0xFF5EDBA6, emptyList(), listOf("pro-replies", "translator", "chat-summary", "daily-brief")),
        BundleEntry("store", "حزمة المتجر", "Stripe للمدفوعات وردود العملاء الجاهزة",
            "🛍", 0xFFF59E8B, listOf("stripe"), listOf("store-replies", "pro-replies")),
        BundleEntry("projects", "حزمة إدارة المشاريع", "Linear وNotion وJira مع الموجز اليومي والملخصات",
            "▦", 0xFF7FB2F0, listOf("linear", "notion", "atlassian"), listOf("daily-brief", "chat-summary")),
    )

    fun connector(id: String?) = connectors.firstOrNull { it.id == id }
    fun skill(id: String?) = skills.firstOrNull { it.id == id }
}
