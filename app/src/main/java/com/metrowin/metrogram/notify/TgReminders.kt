package com.metrowin.metrogram.notify

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.lock.SecurityPrefs
import com.metrowin.metrogram.telegram.TelegramActivity
import com.metrowin.metrogram.telegram.TgLater
import com.metrowin.metrogram.telegram.TgLocalBook

/**
 * The reminders of "read later": one alarm of the system for each, no Google service and no permission to ask (the alarm is inexact: it may come a few minutes late, and also
 * when the phone sleeps). The words of the reminder never say what the message said; they say the name of the chat only when a notification may (see [showsTitle]).
 */
object TgReminders {
    const val ACTION = "com.metrowin.metrogram.notify.LATER"
    const val EXTRA_ID = "later"
    const val CHANNEL = "tg_later"
    private const val TAG = "tgl"

    /** The name of the chat goes in the reminder unless the person chose notifications without names, or an app lock hides them. */
    fun showsTitle(o: NotifyOptions, lockHides: Boolean) = !lockHides && (o.reveal != Reveal.Never || o.names)

    private fun intent(context: Context, id: Int) =
        PendingIntent.getBroadcast(
            context, id, Intent(context, ReminderReceiver::class.java).setAction(ACTION).setData(Uri.parse("metrogram-later://$id")).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Sets the alarm of [l] (at once when its time is past: a phone that was off). */
    fun schedule(context: Context, l: TgLater, now: Long = System.currentTimeMillis()) {
        val at = maxOf(l.at * 1000, now + 3_000)
        runCatching { context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(context, l.id)) }
    }

    fun cancel(context: Context, id: Int) {
        runCatching { context.getSystemService(AlarmManager::class.java).cancel(intent(context, id)) }
        runCatching { NotificationManagerCompat.from(context).cancel(TAG, id) }
    }

    /** Every alarm that is set goes away (the data of the app are wiped). */
    fun cancelAll(context: Context) {
        val app = context.applicationContext
        runCatching { TgLocalBook.of(app).data.value.later.forEach { cancel(app, it.id) } }
    }

    /** After a restart or an update of the app the alarms are set again (the system forgets them). */
    fun rearm(context: Context) {
        val app = context.applicationContext
        TgLocalBook.of(app).data.value.later.forEach { schedule(app, it) }
    }

    @SuppressLint("MissingPermission")
    internal fun show(context: Context, id: Int) {
        val l = TgLocalBook.of(context).data.value.later.firstOrNull { it.id == id } ?: return
        val app = context.getString(R.string.app_name)
        val named = showsTitle(NotifyPrefs.load(context), AppLock.enabled(context) && !SecurityPrefs.notifyContent(context)) && l.title.isNotBlank()
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.tg_o_later_channel), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context, id, Intent(context, TelegramActivity::class.java).setAction(NotifyIds.ACTION_OPEN).setData(Uri.parse("metrogram-open://later/$id")).putExtra(NotifyIds.EXTRA_CHAT, l.chatId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(if (named) l.title else app).setContentText(context.getString(R.string.tg_o_later_notice))
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setLocalOnly(true).setAutoCancel(true).setContentIntent(open).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(app).setContentText(context.getString(R.string.tg_o_later_notice)).build()).build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG, id, n) }
    }
}

/** The alarm of a reminder: shows the notification. Never from another app (not exported). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TgReminders.ACTION) return
        TgReminders.show(context.applicationContext, intent.getIntExtra(TgReminders.EXTRA_ID, 0))
    }
}
