package com.metrowin.metrogram.telegram

/**
 * The automatic cleaning of the space: when the person chose a number of days, files not opened for that long go, at most once a day, and the favorite chats stay (unless the person
 * said otherwise). The files are only copies: Telegram keeps them and they come down again when opened.
 */
object TgSpace {
    const val DAY_S = 86_400L
    val DAYS = intArrayOf(0, 7, 30, 90)

    /** The next number of days of the rule (0: off), and round again. */
    fun nextDays(current: Int): Int = DAYS.firstOrNull { it > current } ?: 0

    fun due(d: TgMediaData, nowSeconds: Long): Boolean = d.spaceDays > 0 && nowSeconds - d.spaceRun >= DAY_S

    /** Runs the rule if it is due; true when it ran (and was marked as run only if Telegram accepted it). */
    suspend fun runIfDue(account: TgAccount, box: TgMediaBox, nowSeconds: Long): Boolean {
        val d = box.data.value
        if (!due(d, nowSeconds)) return false
        if (account.cleanOlderThan(d.spaceDays, if (d.keepFavorites) d.favorites else emptySet()) != null) return false
        box.spaceRan(nowSeconds)
        return true
    }
}
