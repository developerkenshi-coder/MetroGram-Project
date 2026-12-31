package com.metrowin.metrogram.notify

import com.metrowin.metrogram.telegram.open
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.lock.FakeCrypt
import com.metrowin.metrogram.lock.LockKind
import com.metrowin.metrogram.lock.LockStore
import com.metrowin.metrogram.lock.SecurityPrefs
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.telegram.FakeTd
import com.metrowin.metrogram.telegram.TgChatPref
import com.metrowin.metrogram.telegram.TgParams
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.chatOf
import com.metrowin.metrogram.telegram.textMsg
import com.metrowin.metrogram.telegram.userOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/** The notifications built from the updates of a made-up TDLib: one per chat, the summary, privacy, the answer and "mark as read", the removal. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgNotifierTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val nm: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    private var foreground = false
    private lateinit var notifier: TgNotifier

    @Before fun start() {
        notifier = TgNotifier(context, scope, session, { foreground }, { 1_000_000_000L })
        td.auth(TdApi.AuthorizationStateReady())
    }

    @After fun end() = scope.cancel()

    private fun chat(c: TdApi.Chat) = td.push(TdApi.UpdateNewChat(c))

    private fun message(id: Long, chat: Long, text: String, from: Long = chat) = textMsg(id, chat, text, from = from, date = 1_700_000_000)

    private fun notification(id: Int, message: TdApi.Message, preview: Boolean = true, silent: Boolean = false, secret: Boolean = false) =
        TdApi.Notification(id, 1_700_000_000, silent, if (secret) TdApi.NotificationTypeNewSecretChat() else TdApi.NotificationTypeNewMessage(message, preview))

    private fun group(gid: Int, chat: Long, vararg n: TdApi.Notification, type: TdApi.NotificationGroupType = TdApi.NotificationGroupTypeMessages()) =
        td.push(TdApi.UpdateNotificationGroup(gid, type, chat, chat, 1, n.size, n, IntArray(0)))

    private fun shown(): List<android.service.notification.StatusBarNotification> = nm.activeNotifications.filter { it.tag == NotifyIds.TAG }
    private fun summary() = nm.activeNotifications.filter { it.tag == NotifyIds.TAG_SUMMARY }
    private fun options(o: NotifyOptions) = NotifyPrefs.save(context, o)

    private fun lines(n: Notification) = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!.messages.map { it.text.toString() }

    /** Every piece of text a notification carries, the public version included. */
    private fun allText(n: Notification): String {
        val e = n.extras
        val own = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_CONVERSATION_TITLE).mapNotNull { e.getCharSequence(it)?.toString() } + lines(n)
        val people = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!.messages.mapNotNull { it.person?.name?.toString() }
        return (own + people + (n.publicVersion?.let { listOfNotNull(it.extras.getCharSequence(Notification.EXTRA_TITLE), it.extras.getCharSequence(Notification.EXTRA_TEXT)).map { c -> c.toString() } } ?: emptyList())).joinToString("|")
    }

    @Test
    fun notificationsAreOnlyAskedForOnceTheAccountIsReady() {
        val set = td.sent.filterIsInstance<TdApi.SetOption>().associate { it.name to (it.value as TdApi.OptionValueInteger).value }
        assertEquals(NotifyIds.GROUPS_MAX, set["notification_group_count_max"])
        assertEquals(NotifyIds.GROUP_SIZE_MAX, set["notification_group_size_max"])
        assertEquals(3, td.sent.filterIsInstance<TdApi.GetScopeNotificationSettings>().size)
    }

    @Test
    fun oneNotificationPerChatWithItsMessagesAndASummary() {
        options(NotifyOptions(reveal = Reveal.Always))
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        group(11, 1, notification(1, message(10, 1, "first")), notification(2, message(11, 1, "second")))
        group(12, 2, notification(3, message(20, 2, "hi from bob")))
        assertEquals(setOf(11, 12), shown().map { it.id }.toSet())
        assertEquals(listOf("first", "second"), lines(shown().first { it.id == 11 }.notification))
        assertEquals("Ada", shown().first { it.id == 11 }.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(1, summary().size)
        assertTrue(summary().single().notification.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        assertTrue(summary().single().notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("2"))
    }

    @Test
    fun theSenderOfAGroupMessageIsNamedAndAMediaIsOnlyNamedByKind() {
        options(NotifyOptions(reveal = Reveal.Always))
        val g = chatOf(5, "Team", type = TdApi.ChatTypeSupergroup(5, false))
        chat(g)
        td.answer = { if (it is TdApi.GetUser) userOf(77, "Grace", "Hopper") else null }
        val photo = media(30, 5, 77)
        group(15, 5, notification(1, message(29, 5, "see this", from = 77)), notification(2, photo))
        val n = shown().single { it.id == 15 }.notification
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!
        assertEquals("Team", style.conversationTitle.toString())
        assertTrue(style.isGroupConversation)
        assertEquals(listOf("Grace Hopper", "Grace Hopper"), style.messages.map { it.person!!.name.toString() })
        assertEquals(listOf("see this", context.getString(R.string.tg_k_photo)), style.messages.map { it.text.toString() })
    }

    private fun media(id: Long, chat: Long, from: Long) = TdApi.Message().apply {
        this.id = id; chatId = chat; senderId = TdApi.MessageSenderUser(from); date = 1_700_000_000
        content = TdApi.MessagePhoto(null, null, TdApi.FormattedText("", emptyArray()), false, false, false)
    }

    @Test
    fun byDefaultTheLockScreenShowsNoWordsAndNoName() {
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "my secret plan")))
        val n = shown().single().notification
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        // Unlocked: the words. Locked: the public version says only that there is something, and does not name the chat.
        assertEquals(listOf("my secret plan"), lines(n))
        val pub = n.publicVersion!!
        assertEquals(context.getString(R.string.tg_n_new), pub.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(context.getString(R.string.app_name), pub.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertFalse((pub.extras.getCharSequence(Notification.EXTRA_TITLE).toString() + pub.extras.getCharSequence(Notification.EXTRA_TEXT)).contains("Ada"))
    }

    @Test
    fun withTheWordsHiddenNothingOfTheMessageIsInTheNotificationAtAll() {
        options(NotifyOptions(reveal = Reveal.Never))
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "my secret plan")))
        val n = shown().single().notification
        val text = allText(n)
        assertFalse(text, text.contains("secret"))
        assertFalse(text, text.contains("Ada"))
        assertTrue(text.contains(context.getString(R.string.tg_n_new)))
        // The name can be asked for.
        options(NotifyOptions(reveal = Reveal.Never, names = true))
        notifier.refresh()
        val named = allText(shown().single().notification)
        assertTrue(named, named.contains("Ada"))
        assertFalse(named, named.contains("secret"))
    }

    @Test
    fun theUserCanLetTheWordsShowOnTheLockScreen() {
        options(NotifyOptions(reveal = Reveal.Always))
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "hello")))
        val n = shown().single().notification
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
        assertNull(n.publicVersion)
    }

    @Test
    fun aSecretChatNeverShowsItsWordsNotEvenWhenAskedTo() {
        options(NotifyOptions(reveal = Reveal.Always))
        chat(chatOf(1, "Ada", type = TdApi.ChatTypeSecret(5, 1)))
        group(11, 1, notification(1, message(10, 1, "end to end secret")), type = TdApi.NotificationGroupTypeSecretChat())
        val text = allText(shown().single().notification)
        assertFalse(text, text.contains("end to end"))
        assertEquals(Notification.VISIBILITY_PRIVATE, shown().single().notification.visibility)
    }

    @Test
    fun whenTelegramSaysNoPreviewForTheChatThereIsNone() {
        options(NotifyOptions(reveal = Reveal.Always))
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "hello"), preview = false))
        val text = allText(shown().single().notification)
        assertFalse(text, text.contains("hello"))
    }

    @Test
    fun theButtonsAreAnswerAndMarkAsReadAndNeedAnUnlock() {
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "hello")))
        val n = shown().single().notification
        assertEquals(listOf(context.getString(R.string.tg_n_reply), context.getString(R.string.tg_n_read), context.getString(R.string.tg_g_silence)), n.actions.map { it.title.toString() })
        assertNotNull(n.actions[0].remoteInputs.single())
        assertFalse("no answers suggested by another service", n.actions[0].allowGeneratedReplies)
        assertTrue(n.actions[0].isAuthenticationRequired)
        assertTrue(n.actions[1].isAuthenticationRequired)
        assertNotNull(n.contentIntent)
        assertNotNull(n.deleteIntent)
    }

    @Test
    fun aChannelYouCannotPostInOffersNoAnswer() {
        chat(chatOf(5, "News", type = TdApi.ChatTypeSupergroup(5, true)))
        group(15, 5, notification(1, message(10, 5, "post")))
        assertEquals(listOf(context.getString(R.string.tg_n_read), context.getString(R.string.tg_g_silence)), shown().single().notification.actions.map { it.title.toString() })
    }

    @Test
    fun theAnswerSendsTheTextAsAReplyAndReadsTheChat() = runBlocking {
        chat(chatOf(5, "Team", type = TdApi.ChatTypeSupergroup(5, false)))
        NotifyActions.act(session, NotifyIds.ACTION_REPLY, 5, 15, 3, longArrayOf(30, 31), 31, "on my way")
        val send = td.last<TdApi.SendMessage>()!!
        assertEquals(5L, send.chatId)
        assertEquals("on my way", (send.inputMessageContent as TdApi.InputMessageText).text.text)
        assertEquals(31L, (send.replyTo as TdApi.InputMessageReplyToMessage).messageId)
        val view = td.last<TdApi.ViewMessages>()!!
        assertEquals(listOf(30L, 31L), view.messageIds.toList())
        assertTrue(view.forceRead)
        assertEquals(15, td.last<TdApi.RemoveNotificationGroup>()!!.notificationGroupId)
    }

    @Test
    fun anAnswerInAPrivateChatIsNotAReply() = runBlocking {
        NotifyActions.act(session, NotifyIds.ACTION_REPLY, 1, 11, 1, longArrayOf(10), 0, "ok")
        assertNull(td.last<TdApi.SendMessage>()!!.replyTo)
    }

    @Test
    fun markAsReadViewsTheMessagesAndClearsTheGroupWithoutSendingAnything() = runBlocking {
        NotifyActions.act(session, NotifyIds.ACTION_READ, 1, 11, 2, longArrayOf(10, 11), 0, null)
        assertNull(td.last<TdApi.SendMessage>())
        assertEquals(listOf(10L, 11L), td.last<TdApi.ViewMessages>()!!.messageIds.toList())
        val r = td.last<TdApi.RemoveNotificationGroup>()!!
        assertEquals(listOf(11, 2), listOf(r.notificationGroupId, r.maxNotificationId))
    }

    @Test
    fun swipingAwayOnlyTellsTdlibNothingIsRead() = runBlocking {
        NotifyActions.act(session, NotifyIds.ACTION_DISMISS, 1, 11, 2, longArrayOf(10), 0, null)
        assertNull(td.last<TdApi.ViewMessages>())
        assertEquals(11, td.last<TdApi.RemoveNotificationGroup>()!!.notificationGroupId)
    }

    @Test
    fun whatTdlibRemovesGoesAndTheLastOneTakesTheSummaryWithIt() {
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        group(11, 1, notification(1, message(10, 1, "a")), notification(2, message(11, 1, "b")))
        group(12, 2, notification(3, message(20, 2, "c")))
        td.push(TdApi.UpdateNotificationGroup(11, TdApi.NotificationGroupTypeMessages(), 1, 1, 1, 1, emptyArray(), intArrayOf(1)))
        // Still there, with what is left.
        assertEquals(listOf("b"), lines(shown().first { it.id == 11 }.notification))
        td.push(TdApi.UpdateNotificationGroup(11, TdApi.NotificationGroupTypeMessages(), 1, 1, 1, 0, emptyArray(), intArrayOf(2)))
        assertEquals(setOf(12), shown().map { it.id }.toSet())
        td.push(TdApi.UpdateNotificationGroup(12, TdApi.NotificationGroupTypeMessages(), 2, 2, 1, 0, emptyArray(), intArrayOf(3)))
        assertTrue(shown().isEmpty())
        assertTrue(summary().isEmpty())
    }

    @Test
    fun theChatThatIsOpenOnTheScreenIsNotNotifiedAndTelegramIsToldItWasSeen() {
        chat(chatOf(1, "Ada"))
        session.store.open(1)
        foreground = true
        group(11, 1, notification(1, message(10, 1, "hello")))
        assertTrue(shown().isEmpty())
        assertEquals(11, td.last<TdApi.RemoveNotificationGroup>()!!.notificationGroupId)
        // Another chat still notifies, and so does the same chat when the app is in the background.
        chat(chatOf(2, "Bob"))
        group(12, 2, notification(2, message(20, 2, "hi")))
        assertEquals(setOf(12), shown().map { it.id }.toSet())
        foreground = false
        group(13, 1, notification(3, message(12, 1, "again")))
        assertEquals(setOf(12, 13), shown().map { it.id }.toSet())
    }

    @Test
    fun whatTdlibKeptFromBeforeIsShownAgainAndWhatIsGoneIsRemoved() {
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        group(12, 2, notification(3, message(20, 2, "old")))
        td.push(TdApi.UpdateActiveNotifications(arrayOf(TdApi.NotificationGroup(11, TdApi.NotificationGroupTypeMessages(), 1, 1, arrayOf(notification(1, message(10, 1, "kept")))))))
        assertEquals(setOf(11), shown().map { it.id }.toSet())
    }

    @Test
    fun aChangedNotificationIsDrawnAgain() {
        options(NotifyOptions(reveal = Reveal.Always))
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "before")))
        td.push(TdApi.UpdateNotification(11, notification(1, message(10, 1, "after"))))
        assertEquals(listOf("after"), lines(shown().single().notification))
    }

    @Test
    fun theChannelFollowsTheChoiceOfSoundAndVibrationAndTheSilence() {
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "a")))
        assertEquals("tg_private_11", shown().single().notification.channelId)
        options(NotifyOptions(sound = emptySet()))
        notifier.refresh()
        assertEquals("tg_private_01", shown().single().notification.channelId)
        options(NotifyOptions(sound = emptySet(), vibration = emptySet()))
        notifier.refresh()
        assertEquals("tg_private_00", shown().single().notification.channelId)
        assertEquals(NotificationManager.IMPORTANCE_LOW, nm.getNotificationChannel("tg_private_00")!!.importance)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, nm.getNotificationChannel("tg_private_11")?.importance ?: NotificationManager.IMPORTANCE_HIGH)
        // Silence for a time: quiet, but still there to read.
        options(NotifyOptions(muteUntil = 2_000_000_000L))
        notifier.refresh()
        assertEquals("tg_private_00", shown().single().notification.channelId)
        assertEquals(1, shown().size)
    }

    @Test
    fun aGroupAChannelAndACallHaveTheirOwnChannels() {
        chat(chatOf(5, "Team", type = TdApi.ChatTypeSupergroup(5, false))); chat(chatOf(6, "News", type = TdApi.ChatTypeSupergroup(6, true)))
        td.answer = { if (it is TdApi.GetUser) userOf(77, "Grace") else null }
        group(15, 5, notification(1, message(1, 5, "a", from = 77)))
        group(16, 6, notification(2, message(2, 6, "b")))
        group(17, 1, notification(3, message(3, 1, "c")), type = TdApi.NotificationGroupTypeCalls())
        assertEquals(setOf("tg_group_11", "tg_channel_11", "tg_other_11"), shown().map { it.notification.channelId }.toSet())
    }

    @Test
    fun logOutRemovesEveryNotificationAndNothingOfAChatIsLogged() {
        ShadowLog.clear()
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "my secret plan")))
        assertEquals(1, shown().size)
        td.auth(TdApi.AuthorizationStateLoggingOut())
        assertTrue(shown().isEmpty())
        assertTrue(summary().isEmpty())
        val log = ShadowLog.getLogs().joinToString("\n") { it.msg }
        assertFalse(log, log.contains("secret plan") || log.contains("Ada"))
    }

    @Test
    fun telegramsOwnSettingsPerKindAreKeptForTheSettingsPage() {
        td.push(TdApi.UpdateScopeNotificationSettings(TdApi.NotificationSettingsScopeGroupChats(), TdApi.ScopeNotificationSettings(3600, 0, false, false, false, 0, false, false, false)))
        assertEquals(3600, notifier.telegramSays.value.getValue(NKind.Group).muteFor)
    }

    private fun lockOn() {
        val store = LockStore(java.io.File(context.cacheDir, "lock-test.key"), FakeCrypt())
        AppLock.reset(store)
        store.set(LockKind.Pin, "4711")
        context.getSharedPreferences("tgsecurity", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun withAnAppLockTheWordsAreHiddenAndThereIsNoQuickAnswerUntilThePersonAllowsThem() {
        lockOn()
        try {
            options(NotifyOptions(reveal = Reveal.Always))
            chat(chatOf(1, "Ada"))
            group(11, 1, notification(1, message(10, 1, "my secret plan")))
            val n = shown().single().notification
            assertFalse(allText(n), allText(n).contains("secret plan"))
            assertEquals(listOf(context.getString(R.string.tg_n_read), context.getString(R.string.tg_g_silence)), n.actions.map { it.title.toString() })

            SecurityPrefs.setNotifyContent(context, true)
            SecurityPrefs.setQuickReply(context, true)
            group(11, 1, notification(2, message(11, 1, "second words")))
            val after = shown().single().notification
            assertTrue(lines(after).contains("second words"))
            assertEquals(listOf(context.getString(R.string.tg_n_reply), context.getString(R.string.tg_n_read), context.getString(R.string.tg_g_silence)), after.actions.map { it.title.toString() })
        } finally {
            AppLock.reset(null)
        }
    }

    @Test
    fun aSecretChatNeverOffersAQuickAnswer() {
        chat(chatOf(1, "Ada", type = TdApi.ChatTypeSecret(7, 1)))
        group(11, 1, notification(1, message(10, 1, "x"), secret = true), type = TdApi.NotificationGroupTypeSecretChat())
        assertEquals(listOf(context.getString(R.string.tg_n_read), context.getString(R.string.tg_g_silence)), shown().single().notification.actions.map { it.title.toString() })
    }

    // ---- the exceptions of one chat

    @Test
    fun aChatCanHideItsWordsWhileOthersShowThem() {
        options(NotifyOptions(reveal = Reveal.Always))
        session.store.local.setPref(1, TgChatPref(preview = 2))
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        group(11, 1, notification(1, message(10, 1, "for ada only")))
        group(12, 2, notification(2, message(20, 2, "for bob")))
        assertEquals(listOf(context.getString(R.string.tg_n_new)), lines(shown().single { it.id == 11 }.notification))
        assertEquals(listOf("for bob"), lines(shown().single { it.id == 12 }.notification))
        assertFalse(allText(shown().single { it.id == 11 }.notification).contains("for ada only"))
    }

    @Test
    fun aChatCanShowItsWordsEvenWhenTheChoiceIsNever() {
        options(NotifyOptions(reveal = Reveal.Never))
        session.store.local.setPref(1, TgChatPref(preview = 1))
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        group(11, 1, notification(1, message(10, 1, "shown")))
        group(12, 2, notification(2, message(20, 2, "kept back")))
        val n = shown().single { it.id == 11 }.notification
        assertEquals(listOf("shown"), lines(n))
        // Not on the lock screen: the public version says nothing of the words.
        assertFalse((n.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT).toString()).contains("shown"))
        assertEquals(listOf(context.getString(R.string.tg_n_new)), lines(shown().single { it.id == 12 }.notification))
    }

    @Test
    fun soundAndVibrationOfOneChatCanDifferFromTheKind() {
        options(NotifyOptions())
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob")); chat(chatOf(3, "Cy"))
        session.store.local.setPref(1, TgChatPref(sound = 2))
        session.store.local.setPref(2, TgChatPref(vibration = 2))
        group(11, 1, notification(1, message(10, 1, "a")))
        group(12, 2, notification(2, message(20, 2, "b")))
        group(13, 3, notification(3, message(30, 3, "c")))
        fun channel(id: Int) = shown().single { it.id == id }.notification.channelId
        assertEquals("tg_private_01", channel(11))
        assertEquals("tg_private_10", channel(12))
        assertEquals("tg_private_11", channel(13))
    }

    @Test
    fun aSoundOnForOneChatStaysQuietWhileEverythingIsSilenced() {
        options(NotifyOptions(sound = emptySet(), vibration = emptySet(), muteUntil = 2_000_000_000L))
        session.store.local.setPref(1, TgChatPref(sound = 1, vibration = 1))
        chat(chatOf(1, "Ada"))
        group(11, 1, notification(1, message(10, 1, "a")))
        assertEquals("tg_private_00", shown().single().notification.channelId)
    }
}
