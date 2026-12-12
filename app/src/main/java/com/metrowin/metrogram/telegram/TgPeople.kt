package com.metrowin.metrogram.telegram

import android.content.Context
import android.provider.ContactsContract
import org.drinkless.tdlib.TdApi

/** One line of the address book of the phone: only the name and the number, read when the person asks and never kept. */
data class PhoneEntry(val name: String, val phone: String)

/** Where the lines of the address book come from (the phone; a list made up in the tests). */
fun interface TgPhoneBook {
    fun read(): List<PhoneEntry>

    companion object {
        /** The address book of the phone, through the system (needs the permission READ_CONTACTS, asked by the screen at the touch and never at the start); empty without it. */
        fun system(context: Context) = TgPhoneBook {
            val rows = ArrayList<PhoneEntry>()
            runCatching {
                context.applicationContext.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null,
                )?.use { c -> while (c.moveToNext()) rows += PhoneEntry(c.getString(0).orEmpty(), c.getString(1).orEmpty()) }
            }
            rows.filter { it.name.isNotBlank() && TgPhones.digits(it.phone).length >= 6 }.distinctBy { TgPhones.key(it.phone) }
        }
    }
}

object TgPhones {
    fun digits(phone: String) = phone.filter { it.isDigit() }

    /** What two spellings of a number have in common: its last nine digits (the prefix of the country may or may not be written). */
    fun key(phone: String) = digits(phone).takeLast(9)
}

/** What the import of the address book gave: how many people are on Telegram, and the lines whose number is not (they can be invited). */
data class TgImport(val found: Int, val missing: List<PhoneEntry>)

/**
 * One person of the hub "People": a contact of Telegram ([userId] is not 0, with the last message of the chat), or a line of the address book that is not on Telegram ([userId] 0, to invite).
 * The address book itself is never kept: it is read for the page and let go.
 */
data class TgPeopleRow(val userId: Long, val name: String, val phone: String, val last: TgPreview?, val lastDate: Int, val face: TgFace?, val inBook: Boolean)

/** The merge of contacts, chats and the address book: those with a message first (the latest on top), then the others by name, then the ones to invite. */
fun mergePeople(contacts: List<TgContact>, chats: List<TgChatRow>, book: List<PhoneEntry>): List<TgPeopleRow> {
    val keys = book.associateBy { TgPhones.key(it.phone) }
    val known = contacts.map { c ->
        val chat = chats.firstOrNull { it.id == c.id && it.kind == TgChatKind.Private }
        TgPeopleRow(c.id, c.name, c.phone, chat?.preview, chat?.date ?: 0, c.face, c.phone.isNotBlank() && TgPhones.key(c.phone) in keys)
    }.sortedWith(compareByDescending<TgPeopleRow> { it.lastDate }.thenBy { it.name.lowercase() })
    val have = contacts.mapNotNull { c -> c.phone.takeIf { it.isNotBlank() }?.let(TgPhones::key) }.toSet()
    val invite = book.filter { TgPhones.key(it.phone) !in have }.sortedBy { it.name.lowercase() }.map { TgPeopleRow(0, it.name, it.phone, null, 0, null, true) }
    return known + invite
}

/** When a person was last seen, in seconds: Telegram tells only "recently" (3 days), "last week" or "last month" to those who hide it, so those get a time inside that range. 0 when nothing is known. */
fun seenOf(status: TdApi.UserStatus?, nowSec: Long): Long = when (status) {
    is TdApi.UserStatusOnline -> nowSec
    is TdApi.UserStatusOffline -> status.wasOnline.toLong()
    is TdApi.UserStatusRecently -> nowSec - 86_400
    is TdApi.UserStatusLastWeek -> nowSec - 4 * 86_400
    is TdApi.UserStatusLastMonth -> nowSec - 14 * 86_400
    else -> 0L
}

/** How the list of people is ordered: the latest chat first, by name, or by the last time the person was seen. The lines to invite stay at the end in every order. */
enum class TgPeopleSort { Chats, Name, Seen }

fun orderPeople(rows: List<TgPeopleRow>, sort: TgPeopleSort, seen: Map<Long, Long>): List<TgPeopleRow> = when (sort) {
    TgPeopleSort.Chats -> rows
    TgPeopleSort.Name -> rows.sortedWith(compareBy<TgPeopleRow> { it.inBook }.thenBy { it.name.lowercase() })
    TgPeopleSort.Seen -> rows.sortedWith(compareBy<TgPeopleRow> { it.inBook }.thenByDescending { seen[it.userId] ?: 0L }.thenBy { it.name.lowercase() })
}

/** Contacts, the profile link and the grid of favorites of the account (ideas 35, 52 and 88). Nothing of the address book is stored here. */
class TgPeople(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)

    /** Tells Telegram the numbers of [book] (the person confirmed it) in batches of 100, and says who is on Telegram; the contacts of the account are loaded again. Null when Telegram refused. */
    suspend fun importBook(book: List<PhoneEntry>): TgAnswer<TgImport> {
        val missing = ArrayList<PhoneEntry>()
        var found = 0
        for (batch in book.chunked(BATCH)) {
            val r = call(TdApi.ImportContacts(batch.map { e -> val (f, l) = split(e.name); TdApi.ImportedContact(e.phone, f, l, null) }.toTypedArray()))
            if (r is TdApi.Error) return TgAnswer(null, TgErrors.of(r))
            val ids = (r as? TdApi.ImportedContacts)?.userIds ?: LongArray(0)
            batch.forEachIndexed { i, e -> if (ids.getOrElse(i) { 0L } != 0L) found++ else missing += e }
        }
        store.loadContacts()
        return TgAnswer(TgImport(found, missing), null)
    }

    /** Makes the person with this public name a contact; the id on success. Only people: a bot, a channel or a name nobody has is [TgError.BadLink]. */
    suspend fun addByUsername(name: String, share: Boolean = false): TgAnswer<Long> {
        normalizePhone(name)?.let { return addByPhone(it, share) }
        val n = name.trim().removePrefix("@")
        if (n.isEmpty() || n.any { !(it.isLetterOrDigit() || it == '_') }) return TgAnswer(null, TgError.BadLink)
        val chat = call(TdApi.SearchPublicChat(n))
        if (chat is TdApi.Error) return TgAnswer(null, if (chat.code == 400 || chat.code == 404) TgError.BadLink else TgErrors.of(chat))
        val id = ((chat as? TdApi.Chat)?.type as? TdApi.ChatTypePrivate)?.userId ?: return TgAnswer(null, TgError.BadLink)
        val user = call(TdApi.GetUser(id)) as? TdApi.User
        if (user == null || user.type !is TdApi.UserTypeRegular) return TgAnswer(null, TgError.BadLink)
        return added(user, "", share)
    }

    /** The person who has this number (with the +), found as Telegram does: only when their privacy lets the number find them. [TgError.BadLink] when nobody is found. */
    private suspend fun addByPhone(phone: String, share: Boolean): TgAnswer<Long> {
        val r = call(TdApi.SearchUserByPhoneNumber(phone, false))
        if (r is TdApi.Error) return TgAnswer(null, if (r.code == 400 || r.code == 404) TgError.BadLink else TgErrors.of(r))
        val user = r as? TdApi.User
        if (user == null || user.type !is TdApi.UserTypeRegular) return TgAnswer(null, TgError.BadLink)
        return added(user, phone, share)
    }

    private suspend fun added(user: TdApi.User, phone: String, share: Boolean): TgAnswer<Long> {
        val r = call(TdApi.AddContact(user.id, TdApi.ImportedContact(phone, user.firstName, user.lastName, null), share))
        if (r is TdApi.Error) return TgAnswer(null, TgErrors.of(r))
        store.knowUser(user)
        store.loadContacts()
        return TgAnswer(user.id, null)
    }

    /** Gives the own number to a contact (Telegram says no when they are not one). */
    suspend fun sharePhone(userId: Long): TgError? = (call(TdApi.SharePhoneNumber(userId)) as? TdApi.Error)?.let(TgErrors::of)

    /** Takes these people out of the contacts of the account (the chats stay); the list is loaded again. */
    suspend fun remove(ids: Collection<Long>): TgError? {
        if (ids.isEmpty()) return null
        val e = (call(TdApi.RemoveContacts(ids.toLongArray())) as? TdApi.Error)?.let(TgErrors::of)
        store.loadContacts()
        return e
    }

    /** Telegram forgets the numbers that were taken from the phone book (the contacts stay as they are). */
    suspend fun forgetImported(): TgError? = (call(TdApi.ClearImportedContacts()) as? TdApi.Error)?.let(TgErrors::of)

    /** True while Telegram tells the person that somebody of the phone book joined (the option is kept by the account). */
    suspend fun joinedNotices(): Boolean = (call(TdApi.GetOption(JOINED)) as? TdApi.OptionValueBoolean)?.value != true

    suspend fun setJoinedNotices(on: Boolean): TgError? = (call(TdApi.SetOption(JOINED, TdApi.OptionValueBoolean(!on))) as? TdApi.Error)?.let(TgErrors::of)

    /** Adds the person to a group of the person (Telegram refuses when the rights or the privacy of the other side do not allow it). */
    suspend fun addToGroup(chatId: Long, userId: Long): TgError? = (call(TdApi.AddChatMember(chatId, userId, 0)) as? TdApi.Error)?.let(TgErrors::of)

    /** The link of the profile (`https://t.me/name`) to show as a QR code, or null when the account has no public name. */
    suspend fun profileLink(): String? {
        val me = call(TdApi.GetMe()) as? TdApi.User ?: return null
        return me.usernames?.activeUsernames?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { "https://t.me/$it" }
    }

    /** The grid of favorites: the people, in the order the person chose, as contacts of the account know them. */
    fun favorites(contacts: List<TgContact>, ids: List<Long> = store.local.data.value.favoritePeople): List<TgContact> = ids.mapNotNull { id -> contacts.firstOrNull { it.id == id } }

    fun setFavorite(id: Long, on: Boolean): Boolean = store.local.favoritePerson(id, on)

    private fun split(name: String): Pair<String, String> {
        val t = name.trim()
        val i = t.indexOf(' ')
        return if (i < 0) t to "" else t.substring(0, i) to t.substring(i + 1).trim()
    }

    companion object {
        const val BATCH = 100
        private const val JOINED = "disable_contact_registered_notifications"

        /** The words to send to someone who is not on Telegram, with the link to the page of the app (the person chooses how to send them: the system shares them). */
        fun inviteText(text: String, link: String?) = if (link.isNullOrBlank()) text else "$text $link"
    }
}
