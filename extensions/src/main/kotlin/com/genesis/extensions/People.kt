package com.genesis.extensions

import com.genesis.automation.ui.CommandParser
import com.genesis.automation.ui.AgentCommand
import com.genesis.automation.ui.NameMatch
import kotlinx.serialization.Serializable

@Serializable
enum class Gender { FEMALE, MALE }

/**
 * Someone the owner deals with. Kept on the phone only; what reaches the AI is the name, relation,
 * app and time (see [PeopleBook.lines]), never the message.
 */
@Serializable
data class Person(
    /** The name as the owner writes it (it is what WhatsApp is searched for). */
    val name: String,
    /** Null while nothing says it. */
    val gender: Gender? = null,
    /** Canonical relation ("أخت"), from the owner's own words or the saved name ("مناهل اختي"). */
    val relation: String? = null,
    /** Where they last talked: "WhatsApp", "Messenger"… */
    val app: String? = null,
    /** Last time the owner asked for something with this person. */
    val lastAt: Long = 0,
    /** Requests with this person that worked. 0 = only asked for so far. */
    val times: Int = 0,
    /** The last message sent to them, for "أرسل لها مرة أخرى". */
    val lastMessage: String? = null,
)

/** Who a pronoun means. */
sealed interface Who {
    /** [certain]: safe for "send without asking"; otherwise the send always shows its card. */
    data class One(val person: Person, val certain: Boolean) : Who
    /** Two or more fit: ask, never guess. */
    data class Which(val people: List<Person>) : Who
    data object Nobody : Who
}

/** Family and work words, with the gender they imply. */
object Relations {
    class Kind(val label: String, val gender: Gender, val arabicOwner: String, vararg forms: String) {
        /** How the owner says it: "أختي". */
        val said: String = forms.first()
        val forms: Set<String> = forms.map { NameMatch.normalize(it) }.toSet()
    }

    val ALL = listOf(
        Kind("أم", Gender.FEMALE, "أمك", "أمي", "ماما", "الوالدة", "والدتي", "يمه"),
        Kind("أب", Gender.MALE, "أبوك", "أبوي", "أبي", "بابا", "الوالد", "والدي", "ابويا"),
        Kind("أخت", Gender.FEMALE, "أختك", "أختي"),
        Kind("أخ", Gender.MALE, "أخوك", "أخوي", "أخي", "اخويا"),
        Kind("زوجة", Gender.FEMALE, "زوجتك", "زوجتي", "مرتي", "مراتي"),
        Kind("زوج", Gender.MALE, "زوجك", "زوجي", "راجلي"),
        Kind("بنت", Gender.FEMALE, "بنتك", "بنتي", "ابنتي"),
        Kind("ابن", Gender.MALE, "ابنك", "ابني", "ولدي"),
        Kind("خالة", Gender.FEMALE, "خالتك", "خالتي"),
        Kind("خال", Gender.MALE, "خالك", "خالي"),
        Kind("عمة", Gender.FEMALE, "عمتك", "عمتي"),
        Kind("عم", Gender.MALE, "عمك", "عمي"),
        Kind("جدة", Gender.FEMALE, "جدتك", "جدتي", "حبوبتي"),
        Kind("جد", Gender.MALE, "جدك", "جدي"),
        Kind("خطيبة", Gender.FEMALE, "خطيبتك", "خطيبتي"),
        Kind("خطيب", Gender.MALE, "خطيبك", "خطيبي"),
        Kind("صديقة", Gender.FEMALE, "صديقتك", "صديقتي", "صاحبتي"),
        Kind("صديق", Gender.MALE, "صديقك", "صديقي", "صاحبي"),
        Kind("مديرة", Gender.FEMALE, "مديرتك", "مديرتي"),
        Kind("مدير", Gender.MALE, "مديرك", "مديري"),
        Kind("زميلة", Gender.FEMALE, "زميلتك", "زميلتي"),
        Kind("زميل", Gender.MALE, "زميلك", "زميلي"),
        Kind("جارة", Gender.FEMALE, "جارتك", "جارتي"),
        Kind("جار", Gender.MALE, "جارك", "جاري"),
    )

    /** The relation [word] names ("أختي", "الوالدة"), or null. */
    fun of(word: String): Kind? = NameMatch.normalize(word).let { w -> ALL.firstOrNull { w in it.forms } }
    fun labelled(label: String?): Kind? = ALL.firstOrNull { it.label == label }

    /** A saved name that carries the relation: "مناهل اختي". */
    fun inName(name: String): Kind? = name.trim().split(Regex("\\s+")).takeIf { it.size > 1 }?.last()?.let { of(it) } ?: of(name)

    class Stated(val name: String, val kind: Kind)

    private const val LEAD = "^(?:(?:تذكّر|تذكر|اعرف|احفظ|خليك\\s+عارف)\\s+(?:أن|ان|إن|إنو|انو)?\\s*)?"
    private val NAME_FIRST = Regex("$LEAD(\\S+(?:\\s+\\S+){0,2}?)\\s+(?:(هو|هي|دي|ده|تكون|يكون|تبقى|يبقى)\\s+)?(\\S+?)[\\s.!،]*$")
    private val RELATION_FIRST = Regex("$LEAD(\\S+)\\s+(?:اسمها|اسمه|إسمها|إسمه|هي|هو)\\s+(\\S+(?:\\s+\\S+){0,2}?)[\\s.!]*$")
    private val NOT_A_NAME = setOf("انا", "انت", "وين", "اين", "هل", "ما", "من", "منو", "مين", "كيف", "متي", "ليه", "ليش", "شنو", "رقم", "عيد", "ميلاد", "اسم",
        "بيت", "هذا", "هذه", "دي", "ده", "يا", "كلم", "كلمي", "اتصل", "ارسل", "ابعت", "قول", "رد", "اقرا", "افتح", "شوف", "لا", "نعم", "مع", "عن", "في", "على", 
        "صوره", "رساله", "محادثه", "سلم", "بحب", "احب", "قصدي", "اقصد", "تذكر", "احفظ", "ليست", "مش")

    /**
     * The owner states who someone is: "سناء هي أختي", "أختي اسمها سناء", "سناء أختي". Without a joining
     * word the first part must be a name [known] already (else "بحب أختي" would read as one). Not questions.
     */
    fun stated(text: String, known: (String) -> Boolean): Stated? {
        val t = text.trim()
        if (t.contains('؟') || t.contains('?') || t.contains(':') || t.length > 70) return null
        RELATION_FIRST.find(t)?.let { m ->
            val kind = of(m.groupValues[1])
            if (kind != null && isName(m.groupValues[2])) return Stated(m.groupValues[2].trim(), kind)
        }
        NAME_FIRST.find(t)?.let { m ->
            val kind = of(m.groupValues[3]) ?: return null
            val name = m.groupValues[1].trim()
            if (!isName(name) || of(name) != null) return null
            if (m.groupValues[2].isNotEmpty() || known(name) || Genders.sureName(name)) return Stated(name, kind)
        }
        return null
    }

    private fun isName(s: String) = s.split(Regex("\\s+")).none { NameMatch.normalize(it) in NOT_A_NAME } && s.any { it.isLetter() } && s.none { it.isDigit() }
}

/** Man or woman, from the name. A guess that steers «له/لها»; the send card always shows the name. */
object Genders {
    private fun set(s: String) = s.split(' ', '\n').filter { it.isNotBlank() }.map { NameMatch.normalize(it) }.toSet()

    private val FEMALE = set("سناء مريم زينب سعاد هند رباب إيمان ايمان نور هدى منى سلمى ليلى نجوى سلوى رحاب مناهل إسراء آلاء دعاء هناء وفاء صفاء شيماء أسماء اسماء " +
        "رجاء ولاء علياء نجلاء لمياء غيداء ميساء حنان أحلام احلام ابتسام انتصار إخلاص اخلاص تهاني أماني اماني أمل رؤى ضحى ندى لينا دينا رنا رانيا داليا سارا هبة مي ريم رشا سارة فاطمة عائشة خديجة آمنة حليمة سمية هالة نادية سامية " +
        "نهى سهى لبنى بشرى يسرى ذكرى تقوى تسنيم سهام نوال آمال امال منال جيهان شيرين نسرين ياسمين سوسن فردوس عفاف شروق إشراق اشراق إلهام الهام ازدهار اعتدال " +
        "sara sarah sana mona huda fatima fatma aisha maryam mariam mary zainab nour hind salma laila layla amal reem rania dina heba amina khadija")
    private val MALE = set("محمد أحمد احمد محمود مصطفى مصطفي علي عمر عثمان خالد يوسف إبراهيم ابراهيم إسماعيل اسماعيل حسن حسين سعيد كريم طارق ياسر وليد هشام عماد عصام أمين امين " +
        "صالح صلاح جمال كمال عادل فيصل ماجد سامي رامي هاني مازن أيمن ايمن أنس انس بكري الطيب الأمين الصادق المهدي موسى عيسى يحيى زكريا آدم ادم إدريس ادريس حامد حمد " +
        "الفاضل معتز مجدي مجاهد مؤمن مهند زياد علوش أسامة اسامة حمزة طلحة معاوية عبيدة خليفة عطية جمعة عروة قتادة حذيفة عكرمة علاء بهاء ضياء البراء براء عطاء زهير " +
        "المدير الدكتور الاستاذ الأستاذ الحاج الشيخ الخال العم السواق المعلم " +
        "ahmed ahmad mohamed mohammed muhammad ali omar osman othman khalid youssef yousif ibrahim hassan hussein mustafa mahmoud tarig tariq yasir waleed")
    /** Names that are everyday words too: never picked out of a sentence as a person. */
    private val ALSO_WORDS = set("نور هدى أمل ايمان إيمان سعيد كريم أمين امين صالح صلاح جمال كمال عادل حسن علي ذكرى بشرى تقوى رجاء دعاء وفاء صفاء أحلام احلام " +
        "انتصار إخلاص اخلاص أماني اماني تهاني ندى ضحى آمال امال منال نوال عطاء ضياء جمعة عطية خليفة مي حمد مؤمن مجاهد شروق إشراق اشراق إلهام الهام اعتدال ازدهار الأمين الصادق " +
        "المدير الدكتور الاستاذ الأستاذ الحاج الشيخ الخال العم السواق المعلم حنان ابتسام سهام فردوس ياسمين الطيب الفاضل المهدي نجوى سلوى")
    private val GROUP = set("قروب مجموعة شركة عائلة جماعة الجماعة العيلة الأسرة الاسرة الشغل فريق شلة دفعة group family team")

    fun guess(name: String): Gender? {
        val words = NameMatch.normalize(name).split(' ').filter { it.isNotEmpty() }
        val first = words.firstOrNull() ?: return null
        if (words.any { it in GROUP }) return null
        Relations.inName(name)?.let { return it.gender }
        return when {
            first in MALE || first.startsWith("عبد") || first == "ابو" -> Gender.MALE
            first in FEMALE || first == "ام" -> Gender.FEMALE
            // The usual feminine endings; the men's names that share them are in MALE.
            first.length >= 4 && first.first() in '\u0600'..'\u06FF' && (first.endsWith("ه") || first.endsWith("اء")) -> Gender.FEMALE
            else -> null
        }
    }

    fun alsoWord(name: String): Boolean = NameMatch.normalize(name) in ALSO_WORDS

    /** A person's name and nothing else (safe to notice inside a sentence). */
    fun sureName(word: String): Boolean = NameMatch.normalize(word).split(' ').first().let { (it in FEMALE || it in MALE) && it !in ALSO_WORDS }
}

/** The owner's people, and what «له / لها / أختي» mean. Pure logic: the app keeps the list in a file. */
object PeopleBook {
    const val MAX = 200
    private const val MINUTE = 60_000L
    /** An unproven name (the request failed or was refused) counts only this long. */
    private const val UNPROVEN_KEEP = 15 * MINUTE
    /** After this long, «لها» with two possible women is a question. */
    private const val FRESH = 12 * 60 * MINUTE
    private const val SURE = 2 * 60 * MINUTE
    private const val REMEMBER = 30 * 24 * 60 * MINUTE

    /** What a pronoun says: FEMALE, MALE, or null for «هم» and the like. */
    fun genderOf(pronoun: String): Gender? = when (pronoun.trim().removePrefix("ـ").lowercase()) {
        "ها", "هاا", "هي", "يها", "ليها", "her" -> Gender.FEMALE
        "ه", "هـ", "هو", "يه", "يهو", "ليه", "ليهو", "him" -> Gender.MALE
        else -> null
    }

    private fun gender(p: Person): Gender? = p.gender ?: Genders.guess(p.name)

    /** Adds or updates [name] after a request with them. [worked]: it finished, so the person is real. */
    fun note(people: List<Person>, name: String, now: Long, worked: Boolean, app: String? = null, message: String? = null, gender: Gender? = null): List<Person> {
        val clean = name.trim().take(60)
        if (clean.length < 2 || clean.none { it.isLetterOrDigit() }) return people
        val old = people.firstOrNull { NameMatch.same(it.name, clean) }
        val p = (old ?: Person(clean, relation = Relations.inName(clean)?.label)).let {
            it.copy(
                gender = gender ?: it.gender ?: Genders.guess(clean),
                app = app ?: it.app, lastAt = maxOf(now, it.lastAt), times = it.times + if (worked) 1 else 0,
                lastMessage = message?.take(1_000) ?: it.lastMessage,
            )
        }
        return trim(people.filterNot { it === old } + p)
    }

    /** The owner said who [name] is. */
    fun relate(people: List<Person>, name: String, kind: Relations.Kind): List<Person> {
        val old = people.firstOrNull { NameMatch.same(it.name, name) }
        val p = (old ?: Person(name.trim().take(60))).copy(relation = kind.label, gender = kind.gender)
        return trim(people.filterNot { it === old } + p)
    }

    /** The owner refused: whoever «لها» was taken for goes back to how they were in [before]. */
    fun undo(people: List<Person>, before: List<Person>, names: List<String>): List<Person> {
        fun hit(p: Person) = names.any { NameMatch.same(it, p.name) }
        return people.filterNot(::hit) + before.filter(::hit)
    }

    private fun trim(l: List<Person>): List<Person> =
        if (l.size <= MAX) l else l.sortedWith(compareByDescending<Person> { it.relation != null }.thenByDescending { it.lastAt }).take(MAX)

    /** Everyone with this relation ("أختي"): one = that person, several = ask. */
    fun related(people: List<Person>, word: String): List<Person> =
        Relations.of(word)?.let { k -> people.filter { it.relation == k.label } }.orEmpty()

    /**
     * People named in [texts] (the owner's own latest messages, newest first), the last named first:
     * from the book by full name or first name, plus clear first names never handled before.
     * Each entry is everyone that one mention could be.
     */
    fun mentioned(people: List<Person>, texts: List<String>): List<List<Person>> = texts.flatMap { text ->
        val words = Regex("[\\p{L}\\p{M}]+").findAll(text).map { NameMatch.normalize(it.value) }.toList()
        val hits = mutableListOf<List<Person>>()
        var i = 0
        while (i < words.size) {
            val forms = bare(words[i])
            val full = people.filter { p ->
                val n = NameMatch.normalize(p.name).split(' ')
                n.first() in forms && n.size <= words.size - i && (1 until n.size).all { words[i + it] == n[it] }
            }.maxByOrNull { it.name.length }
            if (full != null && (full.name.contains(' ') || !commonWord(full.name))) {
                val more = if (full.name.contains(' ')) emptyList() else people.filter { it !== full && NameMatch.startsWithWord(it.name, full.name) }
                hits += listOf(full) + more
                i += full.name.trim().split(Regex("\\s+")).size
                continue
            }
            val byFirst = people.filter { NameMatch.normalize(it.name).split(' ').first() in forms && !commonWord(it.name.trim().split(' ').first()) }
            if (byFirst.isNotEmpty()) hits += byFirst
            else forms.firstOrNull { Genders.sureName(it) }?.let { f -> hits += listOf(Person(f, Genders.guess(f))) }
            i++
        }
        hits.asReversed()
    }

    private fun commonWord(name: String) = !name.contains(' ') && Genders.alsoWord(name)

    /** The word, and the word without the letters Arabic glues to a name (لسناء، وسناء، بسناء). */
    private fun bare(w: String): Set<String> = buildSet {
        add(w)
        if (w.length >= 4) { if (w[0] in "ولبف") add(w.drop(1)); if (w.length >= 5 && w[0] == 'و' && w[1] in "لب") add(w.drop(2)) }
    }

    /**
     * Who [pronoun] means. First the people the owner just talked about ([mentions]), then the last
     * person of that gender they dealt with.
     */
    fun resolve(people: List<Person>, pronoun: String, now: Long, mentions: List<List<Person>> = emptyList()): Who {
        val want = genderOf(pronoun)
        fun fits(p: Person) = want == null || gender(p) == null || gender(p) == want
        val recent = people.filter { it.lastAt > 0 && now - it.lastAt < (if (it.times == 0 && it.relation == null) UNPROVEN_KEEP else REMEMBER) && fits(it) }
            .sortedByDescending { it.lastAt }
        for (group in mentions) {
            val m = group.filter(::fits)
            if (m.isEmpty()) continue
            if (m.size > 1) return Who.Which(m.take(4))
            return Who.One(m[0], certain = want != null && gender(m[0]) == want && m[0].times > 0 && now - m[0].lastAt < SURE)
        }
        val first = recent.firstOrNull() ?: return Who.Nobody
        val second = recent.getOrNull(1)
        if (second != null) {
            val together = first.lastAt - second.lastAt < 1_000
            val stale = now - first.lastAt > FRESH
            // The newest one's gender is unknown while an older one clearly fits.
            val unclear = want != null && gender(first) == null && recent.any { gender(it) == want }
            if (together || stale) return Who.Which(recent.filter { stale || first.lastAt - it.lastAt < 1_000 }.take(4))
            if (unclear) return Who.Which(listOf(first, recent.first { gender(it) == want }))
        }
        return Who.One(first, certain = want != null && gender(first) == want && now - first.lastAt < SURE)
    }

    /** The person a phone-operator goal was about ("افتح ماسنجر وأرسل لسناء: وصلت"), when it says so clearly. */
    fun inGoal(goal: String): Pair<String, String>? {
        val m = GOAL_SEND.find(goal) ?: return null
        val c = CommandParser.parse(m.groupValues[1].replace(IN_APP, "")) as? AgentCommand.SendMessage ?: return null
        return if (c.guessed || !c.contact.any { it.isLetter() }) null else c.contact to c.message
    }

    private val GOAL_SEND = Regex("(?:^|[\\s،,.])(?:و|ثم\\s+|وبعدين\\s+)?((?:أرسل|ارسل|ابعث|ابعت|اكتب|راسل)\\s.+)$", RegexOption.DOT_MATCHES_ALL)
    private val IN_APP = Regex("\\s+(?:في|على|عبر|من)\\s+(?:ال)?(?:ماسنجر|مسنجر|تلغرام|تليجرام|تيليجرام|انستغرام|انستقرام|انستا|فيسبوك|ايمو|إيمو|سناب(?:شات)?|فايبر|سيجنال|messenger|telegram|instagram|facebook|imo)", RegexOption.IGNORE_CASE)

    /**
     * What the AI is told, few and short: people named in [request], then family, then the most
     * recent. No message text.
     */
    fun lines(people: List<Person>, request: String, now: Long, max: Int = 6): List<String> {
        val named = mentioned(people, listOf(request)).flatten().filter { m -> people.any { it === m } }
        val known = people.filter { it.times > 0 || it.relation != null }
        val pick = (named + known.filter { it.lastAt > 0 && now - it.lastAt < REMEMBER }.sortedByDescending { it.lastAt }.take(3) +
            known.filter { it.relation != null }.sortedByDescending { it.lastAt }).distinctBy { it.name }.take(max)
        return pick.map { p ->
            listOfNotNull(
                p.name,
                Relations.labelled(p.relation)?.let { "the owner's ${it.label}" },
                when (gender(p)) { Gender.FEMALE -> "she"; Gender.MALE -> "he"; null -> null },
                p.app,
                p.lastAt.takeIf { it > 0 }?.let { "last " + ago(now - it) },
            ).joinToString(", ")
        }
    }

    internal fun ago(ms: Long): String = when {
        ms < 2 * MINUTE -> "just now"
        ms < 60 * MINUTE -> "${ms / MINUTE} min ago"
        ms < 24 * 60 * MINUTE -> "${ms / (60 * MINUTE)} h ago"
        else -> "${ms / (24 * 60 * MINUTE)} days ago"
    }
}

/** An earlier request, from the task history. */
class PastRequest(val at: Long, val request: String, val status: String)

/** What the owner asked before, so a new chat does not start from nothing. */
object Recall {
    private val POINTS_BACK = Regex("(?:^|[\\s،,.])(?:و)?(?:أمس|امس|امبارح|أمبارح|البارح|البارحة|قبل|قبيل|زمان|نفس|تاني|ثاني|كمان|آخر|اخر|كمّل|كمل|أكمل|اكمل|واصل|رجع|القلت|قلت|طلبت|اللي|yesterday|again|continue|earlier|last)(?:[\\s،,.؟?!]|$)", RegexOption.IGNORE_CASE)
    private const val DAYS = 3 * 24 * 60 * 60_000L

    /** The request leans on something said before. */
    fun pointsBack(request: String): Boolean = POINTS_BACK.containsMatchIn(request)

    /**
     * The owner's own earlier requests, newest first, one line each. Only their words and how it
     * ended: results can quote other people, so those are read with the search_history tool as data.
     */
    fun lines(past: List<PastRequest>, now: Long, skip: Set<String> = emptySet(), max: Int = 5): List<String> = past
        .filter { now - it.at in 0..DAYS && it.request !in skip && it.request.length >= 4 && it.request != "الرد التلقائي" }
        .distinctBy { it.request }.take(max)
        .map { "- ${PeopleBook.ago(now - it.at)}: «${it.request.replace('\n', ' ').take(110)}» (${it.status.lowercase()})" }

    /** Entries that match [query]'s words, best first. */
    fun <T> search(query: String, all: List<T>, max: Int = 6, text: (T) -> String): List<T> {
        val words = MemoryRank.tokens(query)
        if (words.isEmpty()) return all.take(max)
        return all.map { it to MemoryRank.tokens(text(it)).let { t -> words.count { w -> t.any { x -> x == w || (w.length >= 4 && x.endsWith(w)) } } } }
            .filter { it.second > 0 }.sortedByDescending { it.second }.take(max).map { it.first }
    }
}

/** Is a fact the AI wants to remember really in the owner's own message? */
object Grounded {
    fun inOwnersWords(fact: String, ownerText: String): Boolean {
        val f = MemoryRank.tokens(fact)
        if (f.isEmpty()) return false
        val o = MemoryRank.tokens(ownerText).map(::stem).toSet()
        return f.count { stem(it) in o } * 10 >= f.size * 8
    }
    /** Light: أخي/أخوه, سيارتي/سيارته keep their start. */
    private fun stem(w: String) = w.take(4)
}
