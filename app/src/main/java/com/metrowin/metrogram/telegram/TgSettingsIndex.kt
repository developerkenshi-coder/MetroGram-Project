package com.metrowin.metrogram.telegram

import androidx.annotation.StringRes
import com.metrowin.metrogram.R
import java.text.Normalizer

/**
 * One thing the person can find in the settings: its [label], the [page] it lives on and the [route] of that page (null: it is on the main page of the settings, already in front).
 * [keys] is a string of words that name it in other ways ("vpn" for the proxy); the words are in the language of the app, like the labels.
 */
internal class TgSetting(@param:StringRes val label: Int, @param:StringRes val page: Int, val route: TgRoute?, @param:StringRes val keys: Int = 0)

/** A [TgSetting] with its words read in the language of the app: what the search compares the person's words with. */
internal class TgSettingText(val setting: TgSetting, val label: String, val page: String, val keys: String)

/** Lower case without accents, so that "e" finds "è" and "ü" is found by "u". */
internal fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")

private val MARKS = Regex("\\p{Mn}+")

/** [q] is somewhere in this text, capitals and accents apart. */
internal fun String.has(q: String): Boolean = fold(this).contains(fold(q))

/** The entries that match every word of [query] (in the label, the page or the other names), the ones that start with it first, then the label hits, then the rest. Nothing for a blank query. */
internal fun matchSettings(query: String, all: List<TgSettingText>): List<TgSettingText> {
    val words = fold(query).split(' ', '\t').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    return all.mapNotNull { e ->
        val label = fold(e.label)
        val haystack = label + " " + fold(e.page) + " " + fold(e.keys)
        if (!words.all { it in haystack }) return@mapNotNull null
        val rank = when {
            label.startsWith(words.first()) -> 0
            words.all { it in label } -> 1
            else -> 2
        }
        rank to e
    }.sortedBy { it.first }.map { it.second }
}

/** Every page of the settings and the choices on them that a person may look for; the strings are the ones the pages themselves show, so that the words are the same. */
internal val TG_SETTINGS: List<TgSetting> = listOf(
    // the pages
    TgSetting(R.string.tg_pf_title, R.string.tg_l28_here, TgRoute.Profile),
    TgSetting(R.string.tg_bd_title, R.string.tg_l28_here, TgRoute.Birthdays),
    TgSetting(R.string.tg_lk_title, R.string.tg_sec_title, TgRoute.LinkDevice),
    TgSetting(R.string.tg_l7_title, R.string.tg_l28_here, TgRoute.Look),
    TgSetting(R.string.tg_o_organize_title, R.string.tg_l28_here, TgRoute.Organize),
    TgSetting(R.string.tg_o_folders, R.string.tg_o_organize_title, TgRoute.Folders),
    TgSetting(R.string.tg_o_labels, R.string.tg_o_organize_title, TgRoute.Labels),
    TgSetting(R.string.tg_o_later, R.string.tg_o_organize_title, TgRoute.Later),
    TgSetting(R.string.tg_m_title, R.string.tg_l28_here, TgRoute.Media),
    TgSetting(R.string.tg_m_rules, R.string.tg_m_title, TgRoute.MediaRules, R.string.tg_l28_kw_auto),
    TgSetting(R.string.tg_m_transfers, R.string.tg_m_title, TgRoute.Transfers),
    TgSetting(R.string.tg_m_gallery, R.string.tg_m_title, TgRoute.Gallery),
    TgSetting(R.string.tg_m_space, R.string.tg_m_title, TgRoute.Space),
    TgSetting(R.string.tg_m_data, R.string.tg_m_title, TgRoute.Data),
    TgSetting(R.string.tg_r_title, R.string.tg_l28_here, TgRoute.Rich),
    TgSetting(R.string.tg_r_off_title, R.string.tg_r_title, TgRoute.Offline),
    TgSetting(R.string.tg_r_sg_title, R.string.tg_r_title, TgRoute.Stickers),
    TgSetting(R.string.tg_n_title, R.string.tg_l28_here, TgRoute.Notify, R.string.tg_l28_kw_notify),
    TgSetting(R.string.tg_l14_title, R.string.tg_n_title, TgRoute.NotifyMore),
    TgSetting(R.string.tg_l9_title, R.string.tg_n_title, TgRoute.Calm),
    TgSetting(R.string.tg_l10_title, R.string.tg_l28_here, TgRoute.Tools),
    TgSetting(R.string.tg_l10_backup_title, R.string.tg_l10_title, TgRoute.Backup),
    TgSetting(R.string.tg_l10_int_title, R.string.tg_l10_title, TgRoute.Integrations),
    TgSetting(R.string.tg_l10_diag_title, R.string.tg_l10_title, TgRoute.Diag),
    TgSetting(R.string.tg_d_mine, R.string.tg_l10_title, TgRoute.MyData),
    TgSetting(R.string.tg_l10_act_title, R.string.tg_l10_title, TgRoute.Activity),
    TgSetting(R.string.upd_check, R.string.tg_l28_here, null, R.string.kw_update),
    TgSetting(R.string.sec_bug, R.string.tg_l28_here, TgRoute.BugReport, R.string.kw_bug),
    TgSetting(R.string.sec_projects, R.string.tg_l28_here, TgRoute.Projects, R.string.kw_projects),
    TgSetting(R.string.sec_tip, R.string.tg_l28_here, TgRoute.Tip, R.string.kw_tip),
    TgSetting(R.string.tg_sec_title, R.string.tg_sec_open, TgRoute.Security, R.string.tg_l28_kw_lock),
    TgSetting(R.string.tg_sec_sessions, R.string.tg_sec_open, TgRoute.Sessions),
    TgSetting(R.string.tg_sec_twostep, R.string.tg_sec_open, TgRoute.TwoStep),
    TgSetting(R.string.tg_sec_privacy, R.string.tg_sec_open, TgRoute.Privacy),
    TgSetting(R.string.tg_sec_blocked, R.string.tg_sec_open, TgRoute.Blocked),
    TgSetting(R.string.tg_sec_proxy, R.string.tg_sec_open, TgRoute.Proxy, R.string.tg_l28_kw_proxy),
    TgSetting(R.string.tg_sec_storage, R.string.tg_sec_open, TgRoute.Storage),
    TgSetting(R.string.tg_l8_title, R.string.tg_sec_open, TgRoute.Guard),
    // on the main page
    TgSetting(R.string.tg_auto, R.string.tg_l28_here, null, R.string.tg_l28_kw_auto),
    TgSetting(R.string.ui_theme, R.string.tg_l28_here, null, R.string.tg_l28_kw_theme),
    // look and gestures
    TgSetting(R.string.tg_l7_bg, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l7_text, R.string.tg_l7_title, TgRoute.Look, R.string.tg_l28_kw_text),
    TgSetting(R.string.tg_l7_corners, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l7_emoji, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l7_links, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l7_motion, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l7_g_shake, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l7_g_double, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l26_sounds, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l26_buzz, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l7_g_volume, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l7_keys, R.string.tg_l7_title, TgRoute.Look),
    TgSetting(R.string.tg_l7_dis, R.string.tg_l7_title, TgRoute.Look),
    // safety and fraud
    TgSetting(R.string.tg_l8_priv_h, R.string.tg_l8_title, TgRoute.Guard),
    TgSetting(R.string.tg_l8_link_h, R.string.tg_l8_title, TgRoute.Guard),
    TgSetting(R.string.tg_l8_file_h, R.string.tg_l8_title, TgRoute.Guard),
    TgSetting(R.string.tg_l8_scam_h, R.string.tg_l8_title, TgRoute.Guard),
    TgSetting(R.string.tg_l8_req_h, R.string.tg_l8_title, TgRoute.Guard),
    TgSetting(R.string.tg_l8_sens_h, R.string.tg_l8_title, TgRoute.Guard),
    TgSetting(R.string.tg_l8_clip_h, R.string.tg_l8_title, TgRoute.Guard),
    TgSetting(R.string.tg_l8_forget_h, R.string.tg_l8_title, TgRoute.Guard),
    TgSetting(R.string.tg_l8_panic_h, R.string.tg_l8_title, TgRoute.Guard, R.string.tg_l28_kw_panic),
    // lock
    TgSetting(R.string.tg_sec_lock, R.string.tg_sec_title, TgRoute.Security, R.string.tg_l28_kw_lock),
    TgSetting(R.string.tg_sec_bio, R.string.tg_sec_title, TgRoute.Security),
    TgSetting(R.string.tg_sec_auto, R.string.tg_sec_title, TgRoute.Security),
    TgSetting(R.string.tg_sec_notify_content, R.string.tg_sec_title, TgRoute.Security),
    TgSetting(R.string.tg_sec_quick_reply, R.string.tg_sec_title, TgRoute.Security),
    // notifications
    TgSetting(R.string.tg_n_mode, R.string.tg_n_title, TgRoute.Notify),
    TgSetting(R.string.tg_n_sound, R.string.tg_n_title, TgRoute.Notify),
    TgSetting(R.string.tg_n_vib, R.string.tg_n_title, TgRoute.Notify),
    TgSetting(R.string.tg_n_mute, R.string.tg_n_title, TgRoute.Notify),
    TgSetting(R.string.tg_n_reveal, R.string.tg_n_title, TgRoute.Notify),
    TgSetting(R.string.tg_n_names, R.string.tg_n_title, TgRoute.Notify),
    TgSetting(R.string.tg_n_battery_btn, R.string.tg_n_title, TgRoute.Notify),
)
