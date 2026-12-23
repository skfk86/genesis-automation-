package com.genesis.extensions

/**
 * Arabic counted nouns: 1 خطوة، 2 خطوتان، 3–10 خطوات، 11 وما فوق خطوة. Numbers are written with
 * Arabic-Indic digits so a line never mixes ٣ and 3.
 */
object ArabicCount {
    data class Noun(val one: String, val two: String, val few: String, val many: String)

    val STEP = Noun("خطوة واحدة", "خطوتان", "خطوات", "خطوة")
    val TIME = Noun("مرة واحدة", "مرتان", "مرات", "مرة")
    val TASK = Noun("مهمة واحدة", "مهمتان", "مهام", "مهمة")
    val MESSAGE = Noun("رسالة واحدة", "رسالتان", "رسائل", "رسالة")
    val CHAT = Noun("دردشة واحدة", "دردشتان", "دردشات", "دردشة")

    fun of(n: Long, noun: Noun): String = when {
        n == 1L -> noun.one
        n == 2L -> noun.two
        n % 100 in 3..10 -> "${digits(n)} ${noun.few}"
        else -> "${digits(n)} ${noun.many}"
    }

    fun of(n: Int, noun: Noun): String = of(n.toLong(), noun)

    fun digits(n: Long): String = n.toString().map { if (it in '0'..'9') '٠' + (it - '0') else it }.joinToString("")
}
