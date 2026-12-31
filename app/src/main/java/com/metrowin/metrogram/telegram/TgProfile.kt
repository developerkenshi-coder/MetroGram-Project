package com.metrowin.metrogram.telegram

import java.time.LocalDate
import org.drinkless.tdlib.TdApi

/** A day of the year, [year] 0 when it is not given. */
data class TgDate(val day: Int, val month: Int, val year: Int = 0)

object TgDates {
    /** A real day: February 29 is allowed without a year or in a leap year; a year, when given, is between 1900 and this year. */
    fun valid(d: TgDate, thisYear: Int = LocalDate.now().year): Boolean {
        if (d.month !in 1..12 || d.day < 1) return false
        if (d.year != 0 && d.year !in 1900..thisYear) return false
        val longest = if (d.year == 0 && d.month == 2) 29 else LocalDate.of(if (d.year == 0) 2000 else d.year, d.month, 1).lengthOfMonth()
        return d.day <= longest
    }

    /** Days from [today] to the next [d] (0 is today); the day of a leap year that is not one this year is looked at as March 1. */
    fun daysUntil(d: TgDate, today: LocalDate): Int {
        fun at(year: Int) = if (d.month == 2 && d.day == 29 && !java.time.Year.isLeap(year.toLong())) LocalDate.of(year, 3, 1) else LocalDate.of(year, d.month, d.day)
        val this_ = at(today.year)
        val next = if (this_.isBefore(today)) at(today.year + 1) else this_
        return java.time.temporal.ChronoUnit.DAYS.between(today, next).toInt()
    }
}

/** The own profile as the page shows it: [photos] are those of Telegram, the newest (the one everybody sees) first. */
data class TgMyProfile(val first: String, val last: String, val bio: String, val birthdate: TgDate?, val username: String, val photos: List<TdApi.ChatPhoto>, val names: TdApi.Usernames? = null)

/** What the person may change of the own profile (idea 36): name, bio, birthday, public name and the photos. Telegram checks every change again and says no with a reason. */
class TgProfile(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)
    private suspend fun done(f: TdApi.Function<*>): TgError? = (call(f) as? TdApi.Error)?.let(TgErrors::of)

    suspend fun load(): TgAnswer<TgMyProfile> {
        val me = call(TdApi.GetMe())
        if (me is TdApi.Error) return TgAnswer(null, TgErrors.of(me))
        val u = me as? TdApi.User ?: return TgAnswer(null, TgError.Other)
        val full = call(TdApi.GetUserFullInfo(u.id)) as? TdApi.UserFullInfo
        val photos = (call(TdApi.GetUserProfilePhotos(u.id, 0, MAX_PHOTOS)) as? TdApi.ChatPhotos)?.photos?.toList().orEmpty()
        val b = full?.birthdate?.let { TgDate(it.day, it.month, it.year) }
        return TgAnswer(TgMyProfile(u.firstName, u.lastName, full?.bio?.text.orEmpty(), b, u.usernames?.editableUsername.orEmpty(), photos, u.usernames), null)
    }

    /** The public names of the account: the active ones in the order people see them, and the ones switched off. */
    suspend fun usernames(): TdApi.Usernames? = (call(TdApi.GetMe()) as? TdApi.User)?.usernames

    suspend fun setUsernameActive(name: String, on: Boolean): TgError? = done(TdApi.ToggleUsernameIsActive(name, on))

    /** The active names in a new order (all of them, as Telegram asks). */
    suspend fun reorderUsernames(names: List<String>): TgError? = done(TdApi.ReorderActiveUsernames(names.toTypedArray()))

    /** A first name is needed (up to 64 letters); the last one may be empty. */
    suspend fun setName(first: String, last: String): TgError? {
        val f = first.trim()
        if (f.isEmpty() || f.length > 64 || last.trim().length > 64) return TgError.Other
        return done(TdApi.SetName(f, last.trim()))
    }

    suspend fun setBio(text: String): TgError? = if (text.trim().length > MAX_BIO) TgError.Other else done(TdApi.SetBio(text.trim()))

    /** Puts the birthday, or takes it away with null; a day that does not exist is not sent. */
    suspend fun setBirthdate(d: TgDate?): TgError? {
        if (d != null && !TgDates.valid(d)) return TgError.Other
        return done(TdApi.SetBirthdate(d?.let { TdApi.Birthdate(it.day, it.month, it.year) }))
    }

    /** Puts the public name (5 to 32 letters, digits and underscores, starting with a letter), or takes it away when empty. A name that is taken is [TgError.BadLink]. */
    suspend fun setUsername(name: String): TgError? {
        val n = name.trim().removePrefix("@")
        if (n.isNotEmpty() && !USERNAME.matches(n)) return TgError.BadLink
        return done(TdApi.SetUsername(n))
    }

    /** A new photo from a file of this phone: it becomes the one shown first and the older ones stay below it. */
    suspend fun addPhoto(path: String): TgError? = done(TdApi.SetProfilePhoto(TdApi.InputChatPhotoStatic(TdApi.InputFileLocal(path)), false))

    /** An older photo becomes the one everybody sees, first in the line. */
    suspend fun setCurrent(id: Long): TgError? = done(TdApi.SetProfilePhoto(TdApi.InputChatPhotoPrevious(id), false))

    /**
     * Moves the photo at [from] of [ids] (newest first, as Telegram lists them) to [to]. Telegram has no order to set, only "make this one the current": so every photo that
     * has to end up before the last one moved is made current, from the last to the first. Stops at the first refusal.
     */
    suspend fun movePhoto(ids: List<Long>, from: Int, to: Int): TgError? {
        if (from !in ids.indices || to !in ids.indices || from == to) return null
        val order = ids.toMutableList().also { it.add(to, it.removeAt(from)) }
        for (i in maxOf(from, to) - 1 downTo 0) setCurrent(order[i])?.let { return it }
        return null
    }

    suspend fun deletePhoto(id: Long): TgError? = done(TdApi.DeleteProfilePhoto(id))

    companion object {
        const val MAX_PHOTOS = 20
        @Volatile var MAX_BIO = 70
        val USERNAME = Regex("[A-Za-z][A-Za-z0-9_]{4,31}")
    }
}
