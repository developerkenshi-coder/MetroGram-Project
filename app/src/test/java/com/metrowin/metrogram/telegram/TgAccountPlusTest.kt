package com.metrowin.metrogram.telegram

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account beyond the first pages (lot L22), as [TgAccountPlus] and the store make the calls to a made-up TDLib. */
class TgAccountPlusTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store: TgStore = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val plus: TgAccountPlus = TgAccountPlus(store)

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> last() = sent.filterIsInstance<T>().last()

    private fun rules(vararg r: TdApi.UserPrivacySettingRule) = TdApi.UserPrivacySettingRules(arrayOf(*r))

    @Test fun theExceptionsOfAChoiceAreReadAsOneListEachForPeopleAndGroups() = runBlocking {
        answer = { if (it is TdApi.GetUserPrivacySettingRules) rules(
            TdApi.UserPrivacySettingRuleRestrictUsers(longArrayOf(5)), TdApi.UserPrivacySettingRuleAllowUsers(longArrayOf(7, 8)),
            TdApi.UserPrivacySettingRuleAllowChatMembers(longArrayOf(-100)), TdApi.UserPrivacySettingRuleAllowContacts(),
        ) else TdApi.Ok() }
        val ex = plus.exceptions(TgPrivacy.LastSeen).value!!
        assertEquals(listOf(7L, 8L, -100L), ex.allow)
        assertEquals(listOf(5L), ex.deny)
    }

    @Test fun writingExceptionsKeepsTheBaseChoiceAndPutsTheOnesKeptOutFirst() = runBlocking {
        answer = { if (it is TdApi.GetUserPrivacySettingRules) rules(TdApi.UserPrivacySettingRuleAllowUsers(longArrayOf(9)), TdApi.UserPrivacySettingRuleAllowContacts()) else TdApi.Ok() }
        assertNull(plus.setExceptions(TgPrivacy.Photo, TgExceptions(allow = listOf(7, -100), deny = listOf(5))))
        val set = last<TdApi.SetUserPrivacySettingRules>()
        assertTrue(set.setting is TdApi.UserPrivacySettingShowProfilePhoto)
        val r = set.rules.rules
        assertEquals(listOf("RestrictUsers", "AllowUsers", "AllowChatMembers", "AllowContacts"), r.map { it.javaClass.simpleName.removePrefix("UserPrivacySettingRule") })
        assertEquals(listOf(5L), (r[0] as TdApi.UserPrivacySettingRuleRestrictUsers).userIds.toList())
        assertEquals(listOf(7L), (r[1] as TdApi.UserPrivacySettingRuleAllowUsers).userIds.toList())
        assertEquals(listOf(-100L), (r[2] as TdApi.UserPrivacySettingRuleAllowChatMembers).chatIds.toList())
    }

    @Test fun anEmptyListOfExceptionsLeavesOnlyTheBaseChoice() = runBlocking {
        answer = { if (it is TdApi.GetUserPrivacySettingRules) rules(TdApi.UserPrivacySettingRuleAllowUsers(longArrayOf(9)), TdApi.UserPrivacySettingRuleRestrictAll()) else TdApi.Ok() }
        assertNull(plus.setExceptions(TgPrivacy.Bio, TgExceptions()))
        assertEquals(listOf("RestrictAll"), last<TdApi.SetUserPrivacySettingRules>().rules.rules.map { it.javaClass.simpleName.removePrefix("UserPrivacySettingRule") })
    }

    @Test fun aNewNumberAsksForACodeAndThenChecksIt() = runBlocking {
        answer = { if (it is TdApi.SendPhoneNumberCode) TdApi.AuthenticationCodeInfo("+39333", TdApi.AuthenticationCodeTypeSms(5), null, 60) else TdApi.Ok() }
        val info = plus.sendPhoneCode(" +39333 ").value!!
        assertEquals("+39333", info.phoneNumber)
        val ask = last<TdApi.SendPhoneNumberCode>()
        assertEquals("+39333", ask.phoneNumber)
        assertTrue(ask.type is TdApi.PhoneNumberCodeTypeChange)
        assertNull(plus.checkPhoneCode("12 345"))
        assertEquals("12345", last<TdApi.CheckPhoneNumberCode>().code)
        assertNull(plus.resendPhoneCode())
        assertNotNull(last<TdApi.ResendPhoneNumberCode>())
    }

    @Test fun aWrongCodeOrNumberComesBackAsAnError() = runBlocking {
        answer = { if (it is TdApi.CheckPhoneNumberCode) TdApi.Error(400, "PHONE_CODE_INVALID") else if (it is TdApi.SendPhoneNumberCode) TdApi.Error(400, "PHONE_NUMBER_INVALID") else TdApi.Ok() }
        assertNotNull(plus.checkPhoneCode("1"))
        assertNotNull(plus.sendPhoneCode("x").error)
    }

    @Test fun theAutosaveOfTheAccountIsReadAndOneKindOfChatIsWritten() = runBlocking {
        answer = { if (it is TdApi.GetAutosaveSettings) TdApi.AutosaveSettings(TdApi.ScopeAutosaveSettings(true, false, 1000), TdApi.ScopeAutosaveSettings(false, true, 2000), TdApi.ScopeAutosaveSettings(false, false, 0), emptyArray()) else TdApi.Ok() }
        val all = plus.autosave().value!!
        assertEquals(TgAutosave(true, false, 1000), all.private)
        assertEquals(TgAutosave(false, true, 2000), all.group)
        assertNull(plus.setAutosave(TgChatKind.Channel, TgAutosave(true, true, 5)))
        val set = last<TdApi.SetAutosaveSettings>()
        assertTrue(set.scope is TdApi.AutosaveSettingsScopeChannelChats)
        assertEquals(5L, set.settings.maxVideoFileSize)
        assertTrue(set.settings.autosavePhotos && set.settings.autosaveVideos)
        // The store keeps what it wrote, so the next picture follows the new rule at once.
        assertTrue(store.autosave!!.channelSettings.autosavePhotos)
    }

    @Test fun theSoundOfAChatIsSetWithoutTouchingTheRestOfItsSettings() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada").apply { notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = false; muteFor = 3600; useDefaultShowPreview = true; useDefaultDisablePinnedMessageNotifications = true; useDefaultDisableMentionNotifications = true; useDefaultSound = true } }))
        assertNull(plus.chatSound(5, 77))
        val s = last<TdApi.SetChatNotificationSettings>().notificationSettings
        assertEquals(77L, s.soundId)
        assertTrue(!s.useDefaultSound && !s.useDefaultMuteFor && s.muteFor == 3600)
        assertNull(plus.chatSound(5, 0))
        assertTrue(last<TdApi.SetChatNotificationSettings>().notificationSettings.useDefaultSound)
    }

    @Test fun theKeptSoundsAreListedAndOneIsTakenOut() = runBlocking {
        answer = { if (it is TdApi.GetSavedNotificationSounds) TdApi.NotificationSounds(arrayOf(TdApi.NotificationSound().apply { id = 4; title = "Ping"; duration = 2 })) else TdApi.Ok() }
        assertEquals(listOf(TgSound(4, "Ping", 2)), plus.sounds().value)
        assertNull(plus.removeSound(4))
        assertEquals(4L, last<TdApi.RemoveSavedNotificationSound>().notificationSoundId)
    }

    @Test fun theNoteAndThePhotoOfAContactAreSetAndTheNoteIsCut() = runBlocking {
        assertNull(plus.setNote(9, "  " + "x".repeat(300)))
        val n = last<TdApi.SetUserNote>()
        assertEquals(9L, n.userId)
        assertEquals(TgAccountPlus.NOTE_MAX, n.note.text.length)
        assertNull(plus.setPersonalPhoto(9, "/cache/p.jpg"))
        assertEquals("/cache/p.jpg", ((last<TdApi.SetUserPersonalProfilePhoto>().photo as TdApi.InputChatPhotoStatic).photo as TdApi.InputFileLocal).path)
        assertNull(plus.setPersonalPhoto(9, null))
        assertNull(last<TdApi.SetUserPersonalProfilePhoto>().photo)
    }

    @Test fun suggestionsComeByUpdateAndThePaidOnesAreLeftOut() {
        store.onUpdate(TdApi.UpdateSuggestedActions(arrayOf(TdApi.SuggestedActionSetPassword(7), TdApi.SuggestedActionUpgradePremium(), TdApi.SuggestedActionSetBirthdate()), emptyArray()))
        assertEquals(listOf("SuggestedActionSetPassword", "SuggestedActionSetBirthdate"), store.suggested.value.map { it.javaClass.simpleName })
        store.onUpdate(TdApi.UpdateSuggestedActions(emptyArray(), arrayOf(TdApi.SuggestedActionSetPassword(7))))
        assertEquals(listOf("SuggestedActionSetBirthdate"), store.suggested.value.map { it.javaClass.simpleName })
    }

    // ---- the gallery

    private fun open(vararg chats: TdApi.Chat) = chats.forEach { store.onUpdate(TdApi.UpdateNewChat(it)) }

    private fun ruleFor(photos: Boolean, videos: Boolean, max: Long = 0) = TdApi.AutosaveSettings(TdApi.ScopeAutosaveSettings(photos, videos, max), TdApi.ScopeAutosaveSettings(photos, videos, max), TdApi.ScopeAutosaveSettings(photos, videos, max), emptyArray())

    @Test fun aPhotoThatComesInIsFetchedWholeAndWrittenToTheGalleryWhenTheAccountAsksForIt() {
        val saved = java.util.Collections.synchronizedList(mutableListOf<Triple<String, String, Boolean>>())
        store.saveGallery = { f, n, v -> saved += Triple(f.path, n, v) }
        store.autosave = ruleFor(photos = true, videos = false)
        open(chatOf(5, "Ada"))
        store.onUpdate(TdApi.UpdateNewMessage(photoMsg(9, 5, small = 21, big = 22)))
        // The big picture comes down (not only the one of the bubble) and, whole, goes to the gallery once.
        assertTrue(sent.filterIsInstance<TdApi.DownloadFile>().any { it.fileId == 22 })
        store.onUpdate(TdApi.UpdateFile(tdFile(22, 900_000, "/data/big.jpg", done = true)))
        store.onUpdate(TdApi.UpdateFile(tdFile(22, 900_000, "/data/big.jpg", done = true)))
        for (i in 0 until 100) { if (saved.isNotEmpty()) break; Thread.sleep(20) }
        Thread.sleep(100)
        assertEquals(listOf(Triple("/data/big.jpg", "photo", false)), saved.toList())
    }

    @Test fun nothingGoesToTheGalleryWhenTheChoiceIsOffOrTheChatForbidsSavingOrTheVideoIsTooBig() {
        val saved = java.util.Collections.synchronizedList(mutableListOf<String>())
        store.saveGallery = { f, _, _ -> saved += f.path }
        store.autosave = ruleFor(photos = false, videos = true, max = 1000)
        open(chatOf(5, "Ada"), chatOf(6, "Locked").apply { hasProtectedContent = true })
        store.onUpdate(TdApi.UpdateNewMessage(photoMsg(9, 5, small = 21, big = 22)))
        store.onUpdate(TdApi.UpdateNewMessage(media(10, 5, videoContent(tdFile(31, 5000)))))
        store.onUpdate(TdApi.UpdateFile(tdFile(22, 900_000, "/data/big.jpg", done = true)))
        store.onUpdate(TdApi.UpdateFile(tdFile(31, 5000, "/data/v.mp4", done = true)))
        store.autosave = ruleFor(photos = true, videos = true, max = 0)
        store.onUpdate(TdApi.UpdateNewMessage(photoMsg(11, 6, small = 41, big = 42)))
        store.onUpdate(TdApi.UpdateFile(tdFile(42, 900_000, "/data/locked.jpg", done = true)))
        Thread.sleep(200)
        assertTrue(saved.isEmpty())
        assertTrue(sent.filterIsInstance<TdApi.DownloadFile>().none { it.fileId == 22 || it.fileId == 31 || it.fileId == 42 })
    }

    @Test fun aChatOfItsOwnRuleBeatsTheOneOfItsKind() {
        val saved = java.util.Collections.synchronizedList(mutableListOf<String>())
        store.saveGallery = { f, _, _ -> saved += f.path }
        store.autosave = ruleFor(photos = true, videos = false).also { it.exceptions = arrayOf(TdApi.AutosaveSettingsException(5, TdApi.ScopeAutosaveSettings(false, false, 0))) }
        open(chatOf(5, "Ada"))
        store.onUpdate(TdApi.UpdateNewMessage(photoMsg(9, 5, small = 21, big = 22)))
        store.onUpdate(TdApi.UpdateFile(tdFile(22, 900_000, "/data/big.jpg", done = true)))
        Thread.sleep(200)
        assertTrue(saved.isEmpty())
    }
}
