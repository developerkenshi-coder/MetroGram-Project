package com.metrowin.metrogram.telegram

import android.content.Context
import com.metrowin.metrogram.R

/** The words of a service message (somebody joined, changed the name, pinned a message…), in the language of the phone: [of] gets what happened and the names involved. */
object TgServiceText {
    fun of(context: Context, code: String, args: List<String>): String {
        val id = when (code) {
            "registered" -> R.string.tg_sv_registered
            "created" -> R.string.tg_sv_created
            "title" -> R.string.tg_sv_title
            "joined" -> R.string.tg_sv_joined
            "added" -> R.string.tg_sv_added
            "joined_link" -> R.string.tg_sv_joined_link
            "joined_request" -> R.string.tg_sv_joined_request
            "left" -> R.string.tg_sv_left
            "removed" -> R.string.tg_sv_removed
            "pinned" -> R.string.tg_sv_pinned
            "photo" -> R.string.tg_sv_photo
            "photo_del" -> R.string.tg_sv_photo_del
            "screenshot" -> R.string.tg_sv_screenshot
            "autodel_on" -> R.string.tg_sv_autodel_on
            "autodel_off" -> R.string.tg_sv_autodel_off
            "vc_start" -> R.string.tg_sv_vc_start
            "vc_end" -> R.string.tg_sv_vc_end
            "upgrade" -> R.string.tg_sv_upgrade
            "topic_new" -> R.string.tg_l19_topic_new
            "topic_edit" -> R.string.tg_l19_topic_edit
            "topic_closed" -> R.string.tg_l19_topic_closed
            "topic_open" -> R.string.tg_l19_topic_open
            "topic_hidden" -> R.string.tg_l19_topic_hidden
            "topic_shown" -> R.string.tg_l19_topic_shown
            "theme" -> R.string.tg_l19_theme
            "background" -> R.string.tg_l19_background
            "protect_on" -> R.string.tg_l19_protect_on
            "protect_off" -> R.string.tg_l19_protect_off
            "shared" -> R.string.tg_l19_shared
            "bot_write" -> R.string.tg_l19_bot_write
            "webapp_data" -> R.string.tg_l19_webapp_data
            "poll_option" -> R.string.tg_l19_poll_option
            "vc_sched" -> R.string.tg_l19_vc_sched
            "vc_invite" -> R.string.tg_l19_vc_invite
            "owner" -> R.string.tg_l19_owner
            "boost" -> R.string.tg_l19_boost
            "expired" -> R.string.tg_l19_expired
            "game" -> R.string.tg_l19_game
            "invoice" -> R.string.tg_l19_invoice
            "story" -> R.string.tg_l19_story
            "paid" -> R.string.tg_l19_paid
            "gift" -> R.string.tg_l19_gift
            "giveaway" -> R.string.tg_l19_giveaway
            "unsupported" -> R.string.tg_l19_unsupported
            else -> return (listOf(code) + args).joinToString(" ")
        }
        return context.getString(id, *args.toTypedArray())
    }
}
