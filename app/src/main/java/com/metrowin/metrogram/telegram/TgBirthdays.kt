package com.metrowin.metrogram.telegram

import java.time.LocalDate
import org.drinkless.tdlib.TdApi

/** A birthday that comes: [daysLeft] 0 is today; [turning] is the age they reach (null when the contact gave no year). */
data class TgUpcoming(val userId: Long, val name: String, val date: TgDate, val daysLeft: Int, val turning: Int?)

/**
 * The birthdays of the contacts (idea 98). The date is what the contact let Telegram show; it is read from Telegram while the app is open and kept on this phone, sealed, so that the
 * reminder of the day needs no network and no open account. A reminder is only a notification: nothing is written or sent by itself, the person sends the greeting.
 */
class TgBirthdays(private val store: TgStore) {
    /** Reads the birthday of up to [MAX_SCAN] contacts and keeps the ones that have one; the list of the contacts is loaded first if it is not. Returns how many were found. */
    suspend fun scan(): Int {
        val contacts = (store.contacts.value ?: run { store.loadContacts(); store.contacts.value }).orEmpty().take(MAX_SCAN)
        val found = HashMap<Long, TgBirthday>()
        for (c in contacts) {
            val b = (store.callTd(TdApi.GetUserFullInfo(c.id)) as? TdApi.UserFullInfo)?.birthdate ?: continue
            val d = TgDate(b.day, b.month, b.year)
            if (TgDates.valid(d)) found[c.id] = TgBirthday(b.day, b.month, b.year, c.name)
        }
        store.local.setBirthdays(found)
        return found.size
    }

    /**
     * The chat with [userId] with the ready greeting in its box, as a draft that nobody sent: if the chat already has a draft of the person's own it is left as it is. The id of the chat, or null.
     */
    suspend fun prepareGreeting(userId: Long, text: String): Long? {
        val chat = store.privateChat(userId) ?: return null
        if (store.main.value.firstOrNull { it.id == chat }?.draft.isNullOrEmpty()) store.saveDraft(chat, text)
        return chat
    }

    companion object {
        const val MAX_SCAN = 400

        /** The birthdays in the next [within] days (today first), by how soon. */
        fun upcoming(b: Map<Long, TgBirthday>, today: LocalDate, within: Int = 30): List<TgUpcoming> = b.mapNotNull { (id, v) ->
            val d = TgDate(v.day, v.month, v.year)
            if (!TgDates.valid(d, today.year + 1)) return@mapNotNull null
            val left = TgDates.daysUntil(d, today)
            if (left > within) null else TgUpcoming(id, v.name, d, left, if (v.year == 0) null else today.plusDays(left.toLong()).year - v.year)
        }.sortedWith(compareBy<TgUpcoming> { it.daysLeft }.thenBy { it.name.lowercase() })

        /** The ready greeting, made of the [template] (`%1$s` is the first name); the person may change it in the box before sending. */
        fun greeting(template: String, name: String) = template.format(name.trim().substringBefore(' '))
    }
}
