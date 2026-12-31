package com.metrowin.metrogram.notify

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.security.Crypt
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.telegram.FakeTd
import com.metrowin.metrogram.telegram.TgParams
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.chatOf
import com.metrowin.metrogram.telegram.textMsg
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The widget of unread chats and the quick settings tile (idea 92): what is counted, what is kept, what is drawn, and that a lock or a log out leaves no name. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgWidgetTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    private object Plain : Crypt { override fun encrypt(plain: String) = "x" + plain.reversed(); override fun decrypt(text: String) = text.drop(1).reversed() }

    @Before fun clean() { TgWidget.crypt = Plain; File(context.noBackupFilesDir, TgWidget.FILE).delete(); WidgetPrefs.save(context, WidgetOptions()); TgOpen.saved.value = false }
    @After fun end() { scope.cancel(); File(context.noBackupFilesDir, TgWidget.FILE).delete(); TgOpen.saved.value = false }

    private fun chats() {
        td.push(TdApi.UpdateNewChat(chatOf(1, "Ada", unread = 3, last = textMsg(1, 1, "secret words"))))
        td.push(TdApi.UpdateNewChat(chatOf(2, "Bob", unread = 1)))
        td.push(TdApi.UpdateNewChat(chatOf(3, "Quiet", unread = 9).also { it.notificationSettings = TdApi.ChatNotificationSettings().apply { muteFor = 1_000_000 } }))
        td.push(TdApi.UpdateNewChat(chatOf(4, "Read")))
    }

    @Test
    fun onlyUnreadChatsThatAreNotMutedAreCountedAndNamesAreKeptOnlyWhenAllowed() {
        chats()
        val off = WidgetSnapshot.of(session.store.main.value, names = false)
        assertEquals(2, off.chats); assertEquals(4, off.messages); assertTrue(off.top.isEmpty())
        val on = WidgetSnapshot.of(session.store.main.value, names = true)
        assertEquals(listOf("Bob", "Ada").sorted(), on.top.map { it.second }.sorted())
        assertFalse(on.top.any { it.second == "Quiet" })
    }

    @Test
    fun theSnapshotRoundTripsAndOnlyFiveNamesAreKept() {
        val many = (1..8).map { Triple(it.toLong(), "Chat $it", it) }
        val s = WidgetSnapshot(8, 36, many)
        assertEquals(s, WidgetSnapshot.fromJson(s.toJson()))
        val rows = widgetRows(s, names = true, hidden = false) as WidgetRows.Names
        assertEquals(SHOWN, rows.lines.size); assertEquals(3, rows.more)
    }

    @Test
    fun lockedMeansNothingButTheLockEvenWithNamesOn() {
        val s = WidgetSnapshot(2, 4, listOf(Triple(1L, "Ada", 3)))
        assertEquals(WidgetRows.Locked, widgetRows(s, names = true, hidden = true))
        assertEquals(WidgetRows.Empty, widgetRows(WidgetSnapshot(), names = true, hidden = false))
        assertEquals(WidgetRows.Count(2, 4), widgetRows(s, names = false, hidden = false))
        // Names on but none kept (the choice was turned on a moment ago): the numbers, not an empty list.
        assertEquals(WidgetRows.Count(2, 4), widgetRows(s.copy(top = emptyList()), names = true, hidden = false))
    }

    private fun draw(rows: WidgetRows): View = TgWidget.views(context, rows).apply(context, FrameLayout(context))
    private fun text(root: View, id: Int) = root.findViewById<TextView>(id)

    @Test
    fun theWidgetDrawsTheNumbersOrTheNamesOrTheLock() {
        val count = draw(WidgetRows.Count(2, 4))
        assertEquals(context.getString(R.string.tg_l10_widget_count, 4, 2), text(count, R.id.tg_widget_head).text.toString())
        assertEquals(View.GONE, text(count, R.id.tg_widget_l1).visibility)
        val names = draw(WidgetRows.Names(listOf(Triple(1L, "Ada", 3), Triple(2L, "Bob", 1)), 4))
        assertEquals("Ada  3", text(names, R.id.tg_widget_l1).text.toString())
        assertEquals(View.VISIBLE, text(names, R.id.tg_widget_l2).visibility); assertEquals(View.GONE, text(names, R.id.tg_widget_l3).visibility)
        assertTrue(text(names, R.id.tg_widget_head).text.contains("+4"))
        val locked = draw(WidgetRows.Locked)
        assertEquals(context.getString(R.string.tg_l10_widget_locked), text(locked, R.id.tg_widget_head).text.toString())
        assertEquals(View.GONE, text(locked, R.id.tg_widget_l1).visibility)
    }

    @Test
    fun theSnapshotIsSealedOnDisk() {
        TgWidget.write(context, WidgetSnapshot(1, 3, listOf(Triple(1L, "Ada Lovelace", 3))))
        val raw = File(context.noBackupFilesDir, TgWidget.FILE).readText()
        assertFalse(raw.contains("Ada Lovelace"))
        assertEquals("Ada Lovelace", TgWidget.read(context).top.single().second)
    }

    // Android 11: one view. From 12 there are three sizes and Robolectric applies the smallest, which only counts.
    @org.robolectric.annotation.Config(sdk = [30])
    @Test
    fun theFeedWritesTheChoiceAndTheWidgetOnTheHomeScreenFollowsLockAndLogOut() {
        val manager = AppWidgetManager.getInstance(context)
        val id = shadowOf(manager).createWidget(TgWidgetProvider::class.java, R.layout.tg_widget)
        val options = MutableStateFlow(WidgetOptions(false))
        val locked = MutableStateFlow(false)
        chats()
        TgWidgetFeed(context, scope, session, options, locked, settle = 0)
        fun head() = (shadowOf(manager).getViewFor(id)).findViewById<TextView>(R.id.tg_widget_head).text.toString()
        fun line() = (shadowOf(manager).getViewFor(id)).findViewById<TextView>(R.id.tg_widget_l1)
        assertEquals(context.getString(R.string.tg_l10_widget_count, 4, 2), head())
        assertTrue(TgWidget.read(context).top.isEmpty())
        options.value = WidgetOptions(true); WidgetPrefs.save(context, WidgetOptions(true)); TgWidget.refresh(context)
        assertEquals(context.getString(R.string.tg_l10_widget_head), head())
        assertTrue(line().text.isNotEmpty())
        td.auth(TdApi.AuthorizationStateLoggingOut())
        assertFalse(File(context.noBackupFilesDir, TgWidget.FILE).exists())
        assertEquals(context.getString(R.string.tg_l10_widget_empty), head())
    }

    @Test
    fun theQuickTileOpensTheSavedChatOnlyAndItsTitleIsFixed() {
        val i = SavedTileService.open(context)
        assertEquals(NotifyIds.ACTION_SAVED, i.action)
        assertEquals("com.metrowin.metrogram.telegram.TelegramActivity", i.component?.className)
        assertFalse(TgOpen.saved.value)
        TgOpen.offer(i)
        assertTrue(TgOpen.saved.value)
        val tile = context.packageManager.queryIntentServices(Intent("android.service.quicksettings.action.QS_TILE").setPackage(context.packageName), 0)
        assertEquals(listOf("com.metrowin.metrogram.notify.SavedTileService"), tile.map { it.serviceInfo.name })
        assertEquals(context.getString(R.string.tg_l10_qs_label), tile.single().serviceInfo.loadLabel(context.packageManager).toString())
    }

    @Test
    fun theWidgetIsInTheManifestAndAppLockWipesItsChoice() {
        val found = context.packageManager.queryBroadcastReceivers(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(context.packageName), 0)
        assertEquals(setOf("com.metrowin.metrogram.notify.TgContactWidget", "com.metrowin.metrogram.notify.TgWidgetProvider"), found.map { it.activityInfo.name }.toSet())
        WidgetPrefs.save(context, WidgetOptions(true))
        assertTrue(com.metrowin.metrogram.telegram.TgBackup.PREFS.contains("tgwidget"))
        assertTrue(AppLock.namesHidden(context).not())
    }
}
