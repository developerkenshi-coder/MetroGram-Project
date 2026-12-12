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
            else -> return (listOf(code) + args).joinToString(" ")
        }
        return context.getString(id, *args.toTypedArray())
    }
}
