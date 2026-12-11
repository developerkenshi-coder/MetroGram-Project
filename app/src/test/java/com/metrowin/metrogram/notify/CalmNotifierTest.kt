package com.metrowin.metrogram.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.lock.FakeCrypt
import com.metrowin.metrogram.lock.LockKind
import com.metrowin.metrogram.lock.LockStore
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.telegram.FakeTd
import com.metrowin.metrogram.telegram.TgParams
import com.metrowin.metrogram.telegram.TgPersonal
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.chatOf
import com.metrowin.metrogram.telegram.textMsg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/** A calendar of the phone that answers with what a test says, and remembers which columns were asked for. */
class FakeCalendar : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor {
        asked = projection?.toList()
        return MatrixCursor(projection).also { c -> rows.forEach { c.addRow(it) } }
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        var rows: List<Array<Any>> = emptyList()
        var asked: List<String>? = null
    }
}

/** Focus, VIP, calendar, watched words, a chat that writes too much, a channel for a person and the reading aloud, as the notifier makes them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CalmNotifierTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val nm: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    private val local get() = session.store.local
    private var clock = 1_000_000_000L
    private lateinit var notifier: TgNotifier

    @Before fun start() {
        notifier = TgNotifier(context, scope, session, { false }, { clock })
        td.auth(TdApi.AuthorizationStateReady())
        NotifyPrefs.save(context, NotifyOptions())
        CalmPrefs.save(context, CalmOptions())
        CalendarBusy.forget()
    }

    @After fun end() { scope.cancel(); CarVoice.reset(); CarVoice.make = { VoiceFlow(SystemSpeaker(it), HeadsetKeys(it)) } }

    private fun chat(c: TdApi.Chat) = td.push(TdApi.UpdateNewChat(c))
    private fun message(id: Long, chat: Long, text: String, from: Long = chat) = textMsg(id, chat, text, from = from, date = 1_700_000_000)
    private fun notification(id: Int, m: TdApi.Message, preview: Boolean = true) = TdApi.Notification(id, 1_700_000_000, false, TdApi.NotificationTypeNewMessage(m, preview))
    private fun group(gid: Int, chat: Long, vararg n: TdApi.Notification, type: TdApi.NotificationGroupType = TdApi.NotificationGroupTypeMessages()) =
        td.push(TdApi.UpdateNotificationGroup(gid, type, chat, chat, 1, n.size, n, IntArray(0)))
    private fun shown() = nm.activeNotifications.filter { it.tag == NotifyIds.TAG }
    private fun keywordAlerts() = nm.activeNotifications.filter { it.tag == KeywordAlert.TAG }
    private fun calm(o: CalmOptions) = CalmPrefs.save(context, o)
    private fun everything(n: Notification): String {
        val e = n.extras
        return listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_CONVERSATION_TITLE, Notification.EXTRA_BIG_TEXT).mapNotNull { e.getCharSequence(it)?.toString() }.joinToString("|") +
            "|" + (n.publicVersion?.extras?.getCharSequence(Notification.EXTRA_TEXT) ?: "")
    }

    // ---- 56 focus and VIP

    @Test
    fun inTheFocusHoursNothingMakesASoundButTheNotificationStillComes() {
        calm(CalmOptions(focus = true, from = 0, to = 0))
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "hello")))
        val n = shown().single()
        assertEquals("tg_private_00", n.notification.channelId)
        assertEquals(NotificationManager.IMPORTANCE_LOW, nm.getNotificationChannel("tg_private_00")!!.importance)
    }

    @Test
    fun aVipChatPassesTheFocusAndEveryOtherChatDoesNot() {
        calm(CalmOptions(focus = true, from = 0, to = 0))
        local.setVip(1, true)
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        group(11, 1, notification(1, message(10, 1, "hello")))
        group(12, 2, notification(2, message(20, 2, "hi")))
        assertEquals("tg_private_11", shown().first { it.id == 11 }.notification.channelId)
        assertEquals("tg_private_00", shown().first { it.id == 12 }.notification.channelId)
    }

    @Test
    fun outsideTheHoursNothingChanges() {
        // The clock is a Monday afternoon of 1970; the focus is only on Sundays.
        calm(CalmOptions(focus = true, days = 1 shl 6, from = 0, to = 0))
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "hello")))
        assertEquals("tg_private_11", shown().single().notification.channelId)
    }

    // ---- 99 calendar

    @Test
    fun aBusyEventQuietsTheNotificationsAndTheCalendarIsReadWithoutTitles() {
        org.robolectric.Robolectric.setupContentProvider(FakeCalendar::class.java, "com.android.calendar")
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.READ_CALENDAR)
        FakeCalendar.rows = listOf(arrayOf(clock - 1000, clock + 1000, 0, 0))
        calm(CalmOptions(calendar = true))
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "hello")))
        assertEquals("tg_private_00", shown().single().notification.channelId)
        val asked = FakeCalendar.asked!!
        assertEquals(4, asked.size)
        assertTrue("never the title, the place or the guests", asked.none { it.contains("title", true) || it.contains("location", true) || it.contains("attendee", true) || it.contains("description", true) })
        // Free, or only an all-day event: no change.
        CalendarBusy.forget()
        FakeCalendar.rows = listOf(arrayOf(clock - 1000, clock + 1000, 0, 1))
        assertFalse(CalendarBusy.busy(context, clock))
    }

    @Test
    fun withoutThePermissionTheCalendarIsNeverReadAndCountsAsFree() {
        org.robolectric.Robolectric.setupContentProvider(FakeCalendar::class.java, "com.android.calendar")
        FakeCalendar.asked = null
        FakeCalendar.rows = listOf(arrayOf(clock - 1000, clock + 1000, 0, 0))
        assertFalse(CalendarBusy.granted(context))
        assertFalse(CalendarBusy.busy(context, clock))
        assertNull("no query at all", FakeCalendar.asked)
    }

    // ---- 58 a chat that writes too much

    /** [n] messages of [chat] one after the other, in the group [gid]; the ids go on from [from]. */
    private fun flood(gid: Int, chat: Long, n: Int, from: Int = 1) = (from until from + n).forEach { group(gid, chat, notification(it + chat.toInt() * 100, message(it.toLong() + chat * 1000, chat, "m$it"))) }

    @Test
    fun aChatThatWritesTooMuchGoesQuietOnThisPhoneOnlyAndComesBack() {
        calm(CalmOptions(smart = true, smartCount = 5, smartWindow = 5, smartQuiet = 60))
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        flood(11, 1, 4)
        assertEquals("tg_private_11", shown().single().notification.channelId)
        flood(11, 1, 1, from = 5)
        assertEquals("the fifth is quiet", "tg_private_00", shown().single { it.id == 11 }.notification.channelId)
        flood(12, 2, 1)
        assertEquals("another chat is untouched", "tg_private_11", shown().single { it.id == 12 }.notification.channelId)
        assertTrue("Telegram is not told to mute anything", td.sent.none { it is TdApi.SetChatNotificationSettings || it is TdApi.SetScopeNotificationSettings })
        clock += 61 * 60_000L
        flood(11, 1, 1, from = 6)
        assertEquals("back after the quiet time", "tg_private_11", shown().single { it.id == 11 }.notification.channelId)
    }

    @Test
    fun aVipChatThatWritesTooMuchIsNotQuieted() {
        calm(CalmOptions(smart = true, smartCount = 5))
        local.setVip(1, true)
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        flood(11, 1, 6)
        flood(12, 2, 6)
        assertEquals("tg_private_11", shown().single { it.id == 11 }.notification.channelId)
        assertEquals("the same flood from a chat that is not a VIP is quiet", "tg_private_00", shown().single { it.id == 12 }.notification.channelId)
    }

    // ---- 57 words in a muted chat

    private fun muted(id: Long, title: String, type: TdApi.ChatType = TdApi.ChatTypePrivate(id)) =
        chatOf(id, title, type = type).apply { notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = false; muteFor = 3600 } }

    private fun incoming(chat: Long, text: String, id: Long = 100, outgoing: Boolean = false) = td.push(TdApi.UpdateNewMessage(textMsg(id, chat, text, outgoing = outgoing, from = chat)))

    @Test
    fun aWatchedWordInAMutedChatGivesAnAlertThatNeverShowsTheMessage() {
        local.addKeyword("urgent")
        chat(muted(1, "Ada"))
        incoming(1, "Hello, this is URGENT: bring the red folder")
        val a = keywordAlerts().single().notification
        val text = everything(a)
        assertTrue(text, text.contains(context.getString(R.string.tg_l9_kw_notice)))
        assertFalse(text, text.contains("red folder"))
        assertFalse(text, text.contains("urgent", ignoreCase = true) && !text.contains(context.getString(R.string.tg_l9_kw_notice)))
        assertNotNull(a.contentIntent)
        assertEquals(Notification.VISIBILITY_PRIVATE, a.visibility)
        assertEquals("the lock screen says nothing of the chat", context.getString(R.string.app_name), a.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    @Test
    fun noAlertForAnUnmutedChatAMessageWithoutTheWordMyOwnMessageOrASecretChat() {
        local.addKeyword("urgent")
        chat(chatOf(1, "Ada")); chat(muted(2, "Bob")); chat(muted(3, "Eve", TdApi.ChatTypeSecret(5, 3)))
        incoming(1, "urgent")
        incoming(2, "nothing special", id = 101)
        incoming(2, "urgent but mine", id = 102, outgoing = true)
        incoming(3, "urgent secret", id = 103)
        assertTrue(keywordAlerts().isEmpty())
        // No words at all: nothing is looked at.
        local.removeKeyword("urgent")
        incoming(2, "urgent", id = 104)
        assertTrue(keywordAlerts().isEmpty())
    }

    @Test
    fun aChatMutedByItsKindAlsoCountsAndTheAlertsAreSpacedOut() {
        local.addKeyword("urgent")
        chat(chatOf(5, "Team", type = TdApi.ChatTypeSupergroup(5, false)).apply { notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = true } })
        td.push(TdApi.UpdateScopeNotificationSettings(TdApi.NotificationSettingsScopeGroupChats(), TdApi.ScopeNotificationSettings().apply { muteFor = 99999 }))
        incoming(5, "urgent 1")
        assertEquals(1, keywordAlerts().size)
        nm.cancelAll()
        incoming(5, "urgent 2", id = 101)
        assertTrue("one alert in half a minute for a chat", keywordAlerts().isEmpty())
        clock += 31_000
        incoming(5, "urgent 3", id = 102)
        assertEquals(1, keywordAlerts().size)
    }

    @Test
    fun theAlertIsQuietInTheFocusHoursUnlessTheChatIsAVip() {
        calm(CalmOptions(focus = true, from = 0, to = 0))
        local.addKeyword("urgent")
        chat(muted(1, "Ada")); chat(muted(2, "Bob"))
        local.setVip(2, true)
        incoming(1, "urgent")
        incoming(2, "urgent", id = 101)
        val quiet = keywordAlerts().first { it.id == 1L.hashCode() }.notification
        val loud = keywordAlerts().first { it.id == 2L.hashCode() }.notification
        assertEquals("tg_other_00", quiet.channelId)
        assertEquals(KeywordAlert.CHANNEL, loud.channelId)
    }

    @Test
    fun silenceForATimeMakesTheAlertQuietToo() {
        local.addKeyword("urgent")
        chat(muted(1, "Ada"))
        NotifyPrefs.save(context, NotifyOptions(muteUntil = 2_000_000_000L))
        incoming(1, "urgent")
        assertEquals("tg_other_00", keywordAlerts().single().notification.channelId)
    }

    @Test
    fun theAlertNamesTheChatOnlyWhereNotificationsMayAndNothingIsLogged() {
        ShadowLog.clear()
        local.addKeyword("urgent")
        chat(muted(1, "Ada"))
        incoming(1, "urgent secret plan")
        assertEquals("Ada", keywordAlerts().single().notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        nm.cancelAll()
        NotifyPrefs.save(context, NotifyOptions(reveal = Reveal.Never))
        clock += 60_000
        incoming(1, "urgent again", id = 101)
        assertEquals(context.getString(R.string.app_name), keywordAlerts().single().notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(ShadowLog.getLogs().none { it.msg.contains("secret plan") || it.msg.contains("urgent") })
    }

    // ---- 93 a channel for a person

    @Test
    fun aPersonWithTheirOwnSoundGetsTheirOwnChannelAndOthersKeepTheNormalOne() {
        local.setPersonal(1, TgPersonal("content://media/tone/7", 2, "Ada"))
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        group(11, 1, notification(1, message(10, 1, "hello")))
        group(12, 2, notification(2, message(20, 2, "hi")))
        val id = shown().single { it.id == 11 }.notification.channelId
        assertEquals(CalmRules.personalChannel(1, "content://media/tone/7", 2), id)
        val ch = nm.getNotificationChannel(id)!!
        assertEquals("Ada", ch.name.toString())
        assertEquals(Uri.parse("content://media/tone/7"), ch.sound)
        assertEquals(CalmRules.PATTERNS[2].toList(), ch.vibrationPattern.toList())
        assertEquals(Notification.VISIBILITY_PRIVATE, ch.lockscreenVisibility)
        assertEquals("tg_private_11", shown().single { it.id == 12 }.notification.channelId)
    }

    @Test
    fun aNewChoiceMakesANewChannelAndDeletesTheOldOneAndPruneRemovesWhatIsLeftOver() {
        local.setPersonal(1, TgPersonal("content://media/tone/7", 2, "Ada"))
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "hello")))
        val first = shown().single().notification.channelId
        local.setPersonal(1, TgPersonal("content://media/tone/8", 3, "Ada"))
        notifier.refresh()
        val second = shown().single().notification.channelId
        assertTrue(first != second)
        assertNull("the old one is gone", nm.getNotificationChannel(first))
        assertNotNull(nm.getNotificationChannel(second))
        // The person is taken off: the channel goes at the next prune.
        local.setPersonal(1, TgPersonal())
        NotifyChannels.prune(context, local.data.value.personal)
        assertNull(nm.getNotificationChannel(second))
        assertEquals(0, nm.notificationChannels.count { it.id.startsWith("tg_p_") })
    }

    @Test
    fun theSoundOfAPersonNeverBreaksTheQuietNorTheSilenceOfEverything() {
        local.setPersonal(1, TgPersonal("content://media/tone/7", 2, "Ada"))
        chat(chatOf(1, "Ada"))
        NotifyPrefs.save(context, NotifyOptions(muteUntil = 2_000_000_000L))
        group(11, 1, notification(1, message(10, 1, "hello")))
        assertEquals("tg_private_00", shown().single().notification.channelId)
        NotifyPrefs.save(context, NotifyOptions())
        calm(CalmOptions(focus = true, from = 0, to = 0))
        notifier.refresh()
        assertEquals("tg_private_00", shown().single().notification.channelId)
    }

    // ---- 89 reading aloud

    private class Said : Speaker {
        val said = ArrayList<String>()
        var stops = 0
        override fun speak(text: String, onDone: () -> Unit) { said += text; onDone() }
        override fun stop() { stops++ }
    }

    private class Keys : AnswerKeys {
        var armed = false
        override fun arm(onYes: () -> Unit, onNo: () -> Unit) { armed = true }
        override fun release() { armed = false }
    }

    private val said = Said()
    private val keys = Keys()
    private lateinit var flow: VoiceFlow

    private fun voice(o: CalmOptions = CalmOptions(voice = true, voiceHeadset = false)) {
        flow = VoiceFlow(said, keys, { clock }, ttl = 90_000)
        CarVoice.reset(); CarVoice.make = { flow }
        calm(o)
        NotifyPrefs.save(context, NotifyOptions(reveal = Reveal.Always))
    }

    @Test
    fun aNewMessageIsAnnouncedWithoutItsWordsAndReadOnlyAfterAYes() {
        voice()
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "my private words")))
        assertTrue(flow.pending)
        assertTrue(keys.armed)
        assertEquals(listOf(context.getString(R.string.tg_l9_voice_from, "Ada")), said.said)
        assertFalse("the words were not said", said.said.any { it.contains("private") })
        val n = shown().single().notification
        assertTrue(n.actions.any { it.title.toString() == context.getString(R.string.tg_l9_voice_btn) && it.isAuthenticationRequired })
        assertTrue(flow.yes())
        assertEquals("my private words", said.said.last())
        assertFalse("the buttons are let go", keys.armed)
        assertFalse("one yes, one reading", flow.yes())
    }

    @Test
    fun noMeansTheWordsAreNeverSaidAndTheyAreForgotten() {
        voice()
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "my private words")))
        flow.no()
        assertFalse(flow.yes())
        assertFalse(said.said.any { it.contains("private") })
        assertFalse(keys.armed)
    }

    @Test
    fun anOfferNobodyAnswersExpiresWithItsWords() {
        voice()
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "my private words")))
        clock += 91_000
        assertFalse("too late", flow.yes())
        assertFalse(said.said.any { it.contains("private") })
    }

    @Test
    fun nothingIsOfferedWhenTheFeatureIsOffForASecretChatUnderALockWithHiddenWordsInTheFocusOrWithoutHeadphones() {
        voice(CalmOptions(voice = false))
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "a")))
        assertFalse("off by default", flow.pending)

        voice()
        chat(chatOf(2, "Eve", type = TdApi.ChatTypeSecret(5, 2)))
        group(12, 2, notification(2, message(20, 2, "b")), type = TdApi.NotificationGroupTypeSecretChat())
        assertFalse("a secret chat", flow.pending)

        voice(CalmOptions(voice = true, voiceHeadset = false, focus = true, from = 0, to = 0))
        group(13, 1, notification(3, message(30, 1, "c")))
        assertFalse("the focus hours", flow.pending)

        voice(CalmOptions(voice = true, voiceHeadset = true))
        group(14, 1, notification(4, message(40, 1, "d")))
        assertFalse("no headphones, no car (the emulator has none)", flow.pending)

        voice()
        NotifyPrefs.save(context, NotifyOptions(reveal = Reveal.Never))
        group(15, 1, notification(5, message(50, 1, "e")))
        assertFalse("the words are hidden", flow.pending)

        voice()
        NotifyPrefs.save(context, NotifyOptions(reveal = Reveal.Always, muteUntil = 2_000_000_000L))
        group(17, 1, notification(7, message(70, 1, "g")))
        assertFalse("silence for a time", flow.pending)

        voice()
        val store = LockStore(java.io.File(context.cacheDir, "lock-calm.key"), FakeCrypt())
        AppLock.reset(store)
        store.set(LockKind.Pin, "4711")
        context.getSharedPreferences("tgsecurity", Context.MODE_PRIVATE).edit().clear().commit()
        try {
            group(16, 1, notification(6, message(60, 1, "f")))
            assertFalse("an app lock hides the words, so nothing is read", flow.pending)
        } finally {
            AppLock.reset(null)
        }
        assertTrue(said.said.isEmpty())
    }
}
