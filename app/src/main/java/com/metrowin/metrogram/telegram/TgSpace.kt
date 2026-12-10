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

    /** The choices of the page "forget on this phone" (idea 66): the same rule, with one day as well. */
    val FORGET_DAYS = intArrayOf(0, 1, 7, 30, 90)

    /**
     * Runs the rule if it is due; true when it ran (and was marked as run only if Telegram accepted it). The copies the app itself made in [cache] (pictures to send, shared files) go
     * with the files of TDLib, by the same number of days. Messages are not touched: their text stays in the database, and on Telegram.
     */
    suspend fun runIfDue(account: TgAccount, box: TgMediaBox, nowSeconds: Long, cache: java.io.File? = null): Boolean {
        val d = box.data.value
        if (!due(d, nowSeconds)) return false
        if (account.cleanOlderThan(d.spaceDays, if (d.keepFavorites) d.favorites else emptySet()) != null) return false
        TgForget.cleanCache(cache, d.spaceDays, nowSeconds * 1000)
        box.spaceRan(nowSeconds)
        return true
    }
}
