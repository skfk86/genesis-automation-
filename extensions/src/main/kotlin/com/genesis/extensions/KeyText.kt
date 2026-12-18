package com.genesis.extensions

/** API keys are plain printable ASCII; anything else in a pasted key is noise. */
object KeyText {
    /** Drops spaces, line breaks and invisible or non-ASCII marks (RTL marks, zero-width spaces, NBSP). */
    fun clean(raw: String): String = raw.filter { it in '!'..'~' }
}
