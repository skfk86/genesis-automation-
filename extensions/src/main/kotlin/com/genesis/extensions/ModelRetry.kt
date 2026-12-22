package com.genesis.extensions

/** Free plans answer 429 when the minute's budget is used: wait and try again a few times. */
internal suspend fun <T> retryWhenLimited(
    stopped: () -> Boolean, sleep: suspend (Long) -> Unit, onWait: (Long) -> Unit, block: suspend () -> T,
): T {
    var wait = 8_000L
    repeat(4) {
        try { return block() } catch (e: ModelException) {
            if (e.code != "429" || stopped()) throw e
            onWait(wait / 1000)
            sleep(wait)
            wait = (wait * 2).coerceAtMost(30_000)
        }
    }
    return block()
}
