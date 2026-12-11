package com.metrowin.metrogram.notify

/** Names shared by the notifications, the receiver and the shortcuts. */
object NotifyIds {
    const val ACTION_OPEN = "com.metrowin.metrogram.OPEN_CHAT"
    const val ACTION_SAVED = "com.metrowin.metrogram.SAVED_MESSAGES"
    const val ACTION_NEW = "com.metrowin.metrogram.NEW_MESSAGE"
    const val ACTION_REPLY = "com.metrowin.metrogram.notify.REPLY"
    const val ACTION_READ = "com.metrowin.metrogram.notify.READ"
    const val ACTION_SPEAK = "com.metrowin.metrogram.notify.SPEAK"
    const val ACTION_DISMISS = "com.metrowin.metrogram.notify.DISMISS"
    const val EXTRA_CHAT = "chat"
    const val EXTRA_GREET = "greet"
    const val EXTRA_GROUP = "group"
    const val EXTRA_MAX = "max"
    const val EXTRA_MESSAGES = "messages"
    const val EXTRA_REPLY_TO = "replyTo"
    const val KEY_REPLY = "reply"
    const val TAG = "tg"
    const val TAG_SUMMARY = "tgs"
    const val BUNDLE = "metrogram"
    const val GROUPS_MAX = 10L
    const val GROUP_SIZE_MAX = 10L
}
