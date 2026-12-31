package com.metrowin.metrogram.notify

/** Names shared by the notifications, the receiver and the shortcuts. */
object NotifyIds {
    const val ACTION_OPEN = "com.metrowin.metrogram.OPEN_CHAT"
    const val EXTRA_TOPIC = "topic"
    const val EXTRA_NOTIFICATIONS = "notifications"
    /** The tag of the notification of a chat, or of one topic of it (the number of the notification stays the group's). */
    fun tag(topic: Long) = if (topic == 0L) TAG else "$TAG:$topic"
    const val ACTION_SAVED = "com.metrowin.metrogram.SAVED_MESSAGES"
    const val ACTION_NEW = "com.metrowin.metrogram.NEW_MESSAGE"
    const val ACTION_REPLY = "com.metrowin.metrogram.notify.REPLY"
    const val ACTION_READ = "com.metrowin.metrogram.notify.READ"
    const val ACTION_SPEAK = "com.metrowin.metrogram.notify.SPEAK"
    const val ACTION_MUTE = "com.metrowin.metrogram.notify.MUTE"
    const val ACTION_DISMISS = "com.metrowin.metrogram.notify.DISMISS"
    const val EXTRA_CHAT = "chat"
    const val EXTRA_GREET = "greet"
    const val EXTRA_GROUP = "group"
    const val EXTRA_MAX = "max"
    const val EXTRA_MESSAGES = "messages"
    const val EXTRA_REPLY_TO = "replyTo"
    const val KEY_REPLY = "reply"
    const val EXTRA_CALL = "call"
    /** The account a notification belongs to, when it is not the one that was open. */
    const val EXTRA_SLOT = "account"
    const val ACTION_TONIGHT = "com.metrowin.metrogram.notify.TONIGHT"
    const val ACTION_SNOOZE = "com.metrowin.metrogram.notify.SNOOZE"
    const val TAG = "tg"
    const val TAG_SUMMARY = "tgs"
    const val BUNDLE = "metrogram"
    const val GROUPS_MAX = 10L
    const val GROUP_SIZE_MAX = 10L
}
