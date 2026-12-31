package com.metrowin.metrogram.notify

import androidx.core.net.toUri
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
import com.metrowin.metrogram.telegram.TgBirthdays
import com.metrowin.metrogram.telegram.TgLocalBook
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The daily reminder of the birthdays of the contacts (off until the person turns it on): an inexact alarm of the system at 9 in the morning, which reads the dates kept on this phone and shows
 * one local notification. The notification says a name only when notifications may (see [TgReminders.showsTitle]); a touch opens the chat with the greeting in the box, never sent.
 */
object TgBirthdayAlarm {
    const val ACTION = "com.metrowin.metrogram.notify.BIRTHDAY"
    const val CHANNEL = "tg_birthday"
    private const val TAG = "tgb"
    private const val HOUR = 9

    /** The next 9 o'clock after [now]. */
    fun nextAt(now: LocalDateTime): LocalDateTime = now.toLocalDate().atTime(HOUR, 0).let { if (it.isAfter(now)) it else it.plusDays(1) }

    private fun intent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, BirthdayReceiver::class.java).setAction(ACTION).setData("metrogram-birthday://daily".toUri()), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Sets the alarm of the next morning when the reminder is on, and takes it away when it is off. */
    fun arm(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        val app = context.applicationContext
        val am = app.getSystemService(AlarmManager::class.java)
        if (!TgLocalBook.of(app).data.value.birthdayRemind) { runCatching { am.cancel(intent(app)) }; return }
        val at = nextAt(now).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(app)) }
    }

    fun cancel(context: Context, keepMessages: Boolean = false) {
        val app = context.applicationContext
        runCatching { app.getSystemService(AlarmManager::class.java).cancel(intent(app)) }
        runCatching {
            val nm = NotificationManagerCompat.from(app)
            if (!keepMessages) nm.cancelAll() else nm.activeNotifications.filter { it.notification.group?.startsWith(NotifyIds.BUNDLE) != true }.forEach { nm.cancel(it.tag, it.id) }
        }
    }

    @SuppressLint("MissingPermission")
    internal fun show(context: Context, today: LocalDate = LocalDate.now()) {
        val data = TgLocalBook.of(context).data.value
        if (!data.birthdayRemind) return
        val todays = TgBirthdays.upcoming(data.birthdays, today, 0)
        if (todays.isEmpty()) return
        val app = context.getString(R.string.app_name)
        val named = TgReminders.showsTitle(NotifyPrefs.load(context), AppLock.enabled(context) && !SecurityPrefs.notifyContent(context))
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.tg_bd_channel), NotificationManager.IMPORTANCE_DEFAULT))
        for (b in todays) {
            val open = PendingIntent.getActivity(
                context, b.userId.hashCode(), Intent(context, TelegramActivity::class.java).setAction(NotifyIds.ACTION_OPEN).setData("metrogram-open://birthday/${b.userId}".toUri())
                    .putExtra(NotifyIds.EXTRA_CHAT, b.userId).putExtra(NotifyIds.EXTRA_GREET, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val plain = context.getString(R.string.tg_bd_notice_plain)
            val text = if (named) context.getString(R.string.tg_bd_notice, b.name) else plain
            val n = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(app).setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_REMINDER).setLocalOnly(true).setAutoCancel(true).setContentIntent(open).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(app).setContentText(plain).build()).build()
            runCatching { NotificationManagerCompat.from(context).notify(TAG, b.userId.hashCode(), n) }
        }
    }
}

/** The alarm of the birthdays: shows the notification and sets the alarm of the next day. Never from another app (not exported). */
class BirthdayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TgBirthdayAlarm.ACTION) return
        val app = context.applicationContext
        TgBirthdayAlarm.show(app)
        TgBirthdayAlarm.arm(app)
    }
}
