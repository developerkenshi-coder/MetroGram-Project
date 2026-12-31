package com.metrowin.metrogram.notify

import androidx.core.content.edit
import android.content.Context
import com.metrowin.metrogram.telegram.TgKind
import org.drinkless.tdlib.TdApi

/** How messages reach the phone while the screen is closed. No Google service is used in any of them (FCM is not free software). */
enum class RecvMode {
    /** Nothing runs in the background: messages come when the app is open. The default: the most sober one. */
    OpenOnly,

    /** About every 15 minutes the system starts a short job that opens TDLib, lets the new messages come and closes it. */
    Periodic,

    /** A foreground service with a fixed, discreet notification keeps TDLib connected. */
    Realtime,
}

/** What a notification may say of a message: [Never] nothing (only "new message"), [Unlocked] the words only when the phone is unlocked (the default), [Always] the words on the lock screen too. */
enum class Reveal { Never, Unlocked, Always }

/** The channels of Android: the sound and the vibration are chosen for each. */
enum class NKind { Private, Group, Channel, Other }

/** What the user chose about the notifications: only numbers and flags, never a word of a chat. */
data class NotifyOptions(
    val mode: RecvMode = RecvMode.OpenOnly,
    val reveal: Reveal = Reveal.Unlocked,
    /** With the words hidden, the notification still says who wrote (the name of the chat); off by default. */
    val names: Boolean = false,
    val sound: Set<NKind> = NKind.entries.toSet(),
    val vibration: Set<NKind> = NKind.entries.toSet(),
    /** Epoch milliseconds up to which nothing makes a sound (the notifications still come, quietly); 0 for none. */
    val muteUntil: Long = 0,
    /** Real time only: a foreground service with its fixed notification, the most Android gives against being stopped. Off by default. */
    val keep: Boolean = false,
)

/** What a notification shows of one message. */
enum class Detail { Full, Private, Hidden }

/** What a mode needs to run (the choice of the mode, as logic that does not touch Android). */
data class Plan(val service: Boolean, val job: Boolean)

/** The rules, pure so that they are tested without a phone. */
object NotifyRules {
    const val PERIOD_MS = 15 * 60 * 1000L

    fun plan(mode: RecvMode) = Plan(service = mode == RecvMode.Realtime, job = mode == RecvMode.Periodic)

    /** A secret chat, or a chat for which Telegram says "no preview", never shows its words, and neither does any chat while an app lock is set and the person did not allow it ([lockHides]); the rest follows the choice of the user. */
    fun detail(o: NotifyOptions, secret: Boolean, telegramPreview: Boolean, lockHides: Boolean = false, pref: Int = 0): Detail = when {
        secret || !telegramPreview || lockHides || pref == 2 -> Detail.Hidden
        // The exception of one chat ("show the words") lifts the choice "never" but not the lock screen: the words stay private there.
        pref == 1 -> if (o.reveal == Reveal.Always) Detail.Full else Detail.Private
        o.reveal == Reveal.Never -> Detail.Hidden
        o.reveal == Reveal.Always -> Detail.Full
        else -> Detail.Private
    }

    fun muted(o: NotifyOptions, now: Long) = o.muteUntil > now

    /** The title: the name of the chat when the words are shown or the user lets the name be shown, else only the name of the app. */
    fun showName(o: NotifyOptions, detail: Detail) = detail != Detail.Hidden || o.names

    fun kindOf(type: TdApi.ChatType?, group: TdApi.NotificationGroupType?): NKind = when {
        group is TdApi.NotificationGroupTypeCalls -> NKind.Other
        type is TdApi.ChatTypePrivate || type is TdApi.ChatTypeSecret -> NKind.Private
        type is TdApi.ChatTypeBasicGroup -> NKind.Group
        type is TdApi.ChatTypeSupergroup -> if (type.isChannel) NKind.Channel else NKind.Group
        else -> NKind.Other
    }

    /** A sound only when the user wants it for this kind, Telegram has one (sound id 0 means none), the notification is not silent and the user did not mute everything. */
    fun sound(o: NotifyOptions, kind: NKind, telegramSoundId: Long, silent: Boolean, now: Long) =
        kind in o.sound && telegramSoundId != 0L && !silent && !muted(o, now)

    fun vibration(o: NotifyOptions, kind: NKind, silent: Boolean, now: Long) = kind in o.vibration && !silent && !muted(o, now)

    /** The exception of one chat for a sound or a vibration: 1 on (still quiet while everything is silenced), 2 off, 0 as [default] says. */
    fun exception(pref: Int, default: Boolean, o: NotifyOptions, now: Long) = when (pref) { 1 -> !muted(o, now); 2 -> false; else -> default }

    /** The dynamic shortcuts carry the names of chats: not when the user asked for no names anywhere. */
    fun shortcutsAllowed(o: NotifyOptions) = o.reveal != Reveal.Never || o.names

    /** "Photo · the caption", or the words themselves; one line. */
    fun line(kind: TgKind, text: String, label: String): String {
        val one = text.replace('\n', ' ').trim().take(300)
        return if (kind == TgKind.Text && one.isNotEmpty()) one else label + if (one.isEmpty()) "" else " · $one"
    }

    /** What goes to the launcher: only the number (no title, no text: nothing of a message leaves the app). 0 means "clear". */
    data class Tile(val count: Int)

    fun tile(unreadUnmuted: Int, markedUnmuted: Int) = Tile((unreadUnmuted.coerceAtLeast(0) + markedUnmuted.coerceAtLeast(0)).coerceAtMost(99_999))
}

/** The choices, kept in preferences (numbers and flags only). */
object NotifyPrefs {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("tgnotify", Context.MODE_PRIVATE)

    private fun set(bits: Int) = NKind.entries.filter { bits and (1 shl it.ordinal) != 0 }.toSet()
    private fun bits(s: Set<NKind>) = s.fold(0) { a, k -> a or (1 shl k.ordinal) }
    private val all = (1 shl NKind.entries.size) - 1

    fun load(context: Context): NotifyOptions {
        val p = prefs(context)
        return NotifyOptions(
            mode = RecvMode.entries.getOrNull(p.getInt("mode", 0)) ?: RecvMode.OpenOnly,
            reveal = Reveal.entries.getOrNull(p.getInt("reveal", Reveal.Unlocked.ordinal)) ?: Reveal.Unlocked,
            names = p.getBoolean("names", false),
            sound = set(p.getInt("sound", all)),
            vibration = set(p.getInt("vibration", all)),
            muteUntil = p.getLong("muteUntil", 0),
            keep = p.getBoolean("keep", false),
        )
    }

    fun save(context: Context, o: NotifyOptions) {
        prefs(context).edit { putInt("mode", o.mode.ordinal); putInt("reveal", o.reveal.ordinal); putBoolean("names", o.names); putInt("sound", bits(o.sound)); putInt("vibration", bits(o.vibration)); putLong("muteUntil", o.muteUntil); putBoolean("keep", o.keep) }
    }

    /** The permission to notify was asked once (Android 13 and later): never again by the app itself. */
    fun asked(context: Context) = prefs(context).getBoolean("asked", false)
    fun markAsked(context: Context) { prefs(context).edit { putBoolean("asked", true) } }
}
