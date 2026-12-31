package com.metrowin.metrogram.telegram

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import com.metrowin.metrogram.R

/**
 * The name and the icon of the app in the launcher of the phone. Each choice is an `activity-alias` of the manifest that opens the same screen; exactly one is on at a time
 * ([plan] switches the new one on before the others go off, so that the app never lacks an icon). What the system draws elsewhere (the header of a notification, the list of apps in
 * its settings) is the name of the app itself and stays "MetroGram".
 */
enum class TgDisguise(val alias: String, @param:StringRes val label: Int, val onByDefault: Boolean = false, /** The accent of the plain icon in this colour (an index of the 21), or -1. */ val colour: Int = -1) {
    Plain("AliasPlain", R.string.app_name, true),
    Notes("AliasNotes", R.string.tg_l7_dis_notes),
    Calculator("AliasCalc", R.string.tg_l7_dis_calc),
    Clock("AliasClock", R.string.tg_l7_dis_clock),
    Colour0("AliasColour0", R.string.app_name, colour = 0),
    Colour1("AliasColour1", R.string.app_name, colour = 1),
    Colour2("AliasColour2", R.string.app_name, colour = 2),
    Colour3("AliasColour3", R.string.app_name, colour = 3),
    Colour5("AliasColour5", R.string.app_name, colour = 5),
    Colour6("AliasColour6", R.string.app_name, colour = 6),
    Colour7("AliasColour7", R.string.app_name, colour = 7),
    Colour8("AliasColour8", R.string.app_name, colour = 8),
    Colour9("AliasColour9", R.string.app_name, colour = 9),
    Colour10("AliasColour10", R.string.app_name, colour = 10),
    Colour11("AliasColour11", R.string.app_name, colour = 11),
    Colour12("AliasColour12", R.string.app_name, colour = 12),
    Colour13("AliasColour13", R.string.app_name, colour = 13),
    Colour14("AliasColour14", R.string.app_name, colour = 14),
    Colour15("AliasColour15", R.string.app_name, colour = 15),
    Colour16("AliasColour16", R.string.app_name, colour = 16),
    Colour17("AliasColour17", R.string.app_name, colour = 17),
    Colour18("AliasColour18", R.string.app_name, colour = 18),
    Colour19("AliasColour19", R.string.app_name, colour = 19),
    Colour20("AliasColour20", R.string.app_name, colour = 20);

    fun component(context: Context) = ComponentName(context.packageName, "com.metrowin.metrogram.telegram.$alias")
}

object TgDisguises {
    /** Which aliases are on, from what the system says for each ([PackageManager.COMPONENT_ENABLED_STATE_DEFAULT] is what the manifest says). */
    fun states(context: Context): Map<TgDisguise, Boolean> = TgDisguise.entries.associateWith { d ->
        when (context.packageManager.getComponentEnabledSetting(d.component(context))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> false
            else -> d.onByDefault
        }
    }

    /** The disguise that is on; [TgDisguise.Plain] when none is or more than one is (a change that was cut short). */
    fun current(states: Map<TgDisguise, Boolean>): TgDisguise = states.filterValues { it }.keys.singleOrNull() ?: TgDisguise.Plain

    /** The steps to make [want] the only one on: first it is switched on (if it is not), then each other that is on is switched off. */
    fun plan(states: Map<TgDisguise, Boolean>, want: TgDisguise): List<Pair<TgDisguise, Boolean>> =
        (if (states[want] == true) emptyList() else listOf(want to true)) + TgDisguise.entries.filter { it != want && states[it] == true }.map { it to false }

    /** Makes [want] the icon and the name of the app. The app is not stopped; the launcher may take a few seconds (some a minute) to show the change. */
    fun apply(context: Context, want: TgDisguise) {
        val pm = context.packageManager
        plan(states(context), want).forEach { (d, on) ->
            pm.setComponentEnabledSetting(
                d.component(context),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    /** At the start: if no icon is on, or more than one, the one that is current (the plain one when none) is made the only one. */
    fun repair(context: Context) {
        val s = states(context)
        if (s.count { it.value } != 1) runCatching { apply(context, current(s)) }
    }
}
