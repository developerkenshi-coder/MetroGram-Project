package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure rules of groups and channels: rights, silence, status, t.me links, errors. */
class TgGroupsTest {
    private val perms = { send: Boolean, pin: Boolean -> TdApi.ChatPermissions().apply { canSendBasicMessages = send; canSendPhotos = send; canPinMessages = pin; canInviteUsers = true } }
    private fun chat(p: TdApi.ChatPermissions) = TdApi.Chat().apply { permissions = p }

    @Test
    fun theOwnerMayDoEverythingAndAnAdminOnlyWhatHerRightsSay() {
        val owner = rightsOf(chat(perms(true, false)), TdApi.ChatMemberStatusCreator(false, true), channel = false, group = true)
        assertTrue(owner.canPin && owner.canDelete && owner.canRestrict && owner.canPromote && owner.canInvite)
        assertEquals(TgRole.Owner, owner.role)
        val rights = TdApi.ChatAdministratorRights().apply { canDeleteMessages = true; canPostMessages = false }
        val admin = rightsOf(chat(perms(true, false)), TdApi.ChatMemberStatusAdministrator(false, rights), channel = true, group = false)
        assertTrue(admin.canDelete)
        assertFalse(admin.canWrite) // a channel: only an administrator who may post
        assertFalse(admin.canRestrict || admin.canPromote || admin.canPin)
        rights.canPostMessages = true
        assertTrue(rightsOf(chat(perms(true, false)), TdApi.ChatMemberStatusAdministrator(false, rights), channel = true, group = false).canWrite)
    }

    @Test
    fun aMemberFollowsThePermissionsOfTheChatAndARestrictedOneHisOwn() {
        val member = TdApi.ChatMemberStatusMember(0)
        assertFalse(rightsOf(chat(perms(false, false)), member, channel = false, group = true).canWrite)
        assertTrue(rightsOf(chat(perms(true, true)), member, channel = false, group = true).canPin)
        assertFalse(rightsOf(chat(perms(true, true)), member, channel = true, group = false).canWrite) // a subscriber never posts
        val restricted = TdApi.ChatMemberStatusRestricted(true, 0, perms(false, false))
        assertFalse(rightsOf(chat(perms(true, true)), restricted, channel = false, group = true).canWrite)
        assertEquals(TgRole.Restricted, rightsOf(null, restricted, channel = false, group = true).role)
        // Not a member: nothing, and the screen offers "join".
        for (s in listOf(TdApi.ChatMemberStatusLeft(), TdApi.ChatMemberStatusBanned(0))) {
            val r = rightsOf(chat(perms(true, true)), s, channel = false, group = true)
            assertFalse(r.member || r.canWrite || r.canPin)
        }
        assertFalse(rightsOf(chat(perms(true, true)), null, channel = true, group = false).member)
    }

    @Test
    fun anUnknownStatusInAGroupIsAMemberAndAPrivateChatUsesItsPermissions() {
        assertTrue(rightsOf(chat(perms(true, false)), null, channel = false, group = true).canWrite)
        assertFalse(rightsOf(chat(perms(false, false)), null, channel = false, group = false).canWrite)
        assertEquals(TgRole.Banned, roleOf(TdApi.ChatMemberStatusBanned(0)))
        assertEquals(TgRole.Member, roleOf(null))
    }

    @Test
    fun silenceKeepsTheOtherChoicesAndSecondsAreExact() {
        val old = TdApi.ChatNotificationSettings().apply { useDefaultSound = false; soundId = 5; useDefaultShowPreview = false; showPreview = true; muteFor = 0; useDefaultMuteFor = true }
        val m = muted(old, 3600)
        assertEquals(3600, m.muteFor)
        assertFalse(m.useDefaultMuteFor)
        assertEquals(5L, m.soundId)
        assertTrue(m.showPreview && !m.useDefaultShowPreview && !m.useDefaultSound)
        assertEquals(0, muted(m, 0).muteFor)
        assertTrue(TgMute.choices.all { it > 0 } && TgMute.choices.last() == TgMute.FOREVER)
    }

    @Test
    fun presenceIsWhatTelegramSaysAndNothingMore() {
        assertEquals(TgPresence.Online, presenceOf(TdApi.UserStatusOnline(2000), now = 1000))
        assertEquals(TgPresence.Seen(2000), presenceOf(TdApi.UserStatusOnline(2000), now = 3000))
        assertEquals(TgPresence.Seen(500), presenceOf(TdApi.UserStatusOffline(500)))
        assertEquals(TgPresence.Recently, presenceOf(TdApi.UserStatusRecently()))
        assertEquals(TgPresence.LastWeek, presenceOf(TdApi.UserStatusLastWeek()))
        assertEquals(TgPresence.LastMonth, presenceOf(TdApi.UserStatusLastMonth()))
        assertEquals(TgPresence.Unknown, presenceOf(TdApi.UserStatusEmpty()))
        assertEquals(TgPresence.Unknown, presenceOf(null))
    }

    @Test
    fun onlyChatLinksOfTelegramAreRecognisedAndEverythingElseGoesToTheBrowser() {
        assertEquals(TgTme.Invite("https://t.me/+AbCdEfGh12"), tmeOf("https://t.me/+AbCdEfGh12"))
        assertEquals(TgTme.Invite("https://t.me/+AbCdEfGh12"), tmeOf("https://t.me/joinchat/AbCdEfGh12"))
        assertEquals(TgTme.Invite("https://t.me/+AbCdEfGh12"), tmeOf("tg://join?invite=AbCdEfGh12"))
        assertEquals(TgTme.Name("durov"), tmeOf("https://t.me/durov"))
        assertEquals(TgTme.Name("durov", start = "x"), tmeOf("https://telegram.me/durov?start=x"))
        assertEquals(TgTme.Name("durov", startGroup = ""), tmeOf("https://t.me/durov?startgroup"))
        assertEquals(TgTme.Name("durov", startGroup = "g_1"), tmeOf("https://t.me/durov?startgroup=g_1&admin=x"))
        assertEquals(TgTme.Name("durov", start = "abc"), tmeOf("tg://resolve?domain=durov&start=abc"))
        assertEquals(TgTme.Name("durov"), tmeOf("https://t.me/durov?other=1"))
        assertNull(tmeOf("https://t.me/durov?start=a b%20c")) // a parameter Telegram does not accept
        assertEquals(TgTme.Name("some_channel"), tmeOf("tg://resolve?domain=some_channel"))
        assertEquals(TgTme.Name("durov"), tmeOf("  https://t.me/durov  "))
        assertNull(tmeOf("http://t.me/durov")) // clear text
        assertNull(tmeOf("https://t.me.evil.example/durov"))
        assertNull(tmeOf("https://evil.example/https://t.me/durov"))
        assertEquals(TgTme.Folder("https://t.me/addlist/AbCdEfGh12"), tmeOf("https://t.me/addlist/AbCdEfGh12"))
        assertEquals(TgTme.Folder("https://t.me/addlist/AbCdEfGh12"), tmeOf("tg://addlist?slug=AbCdEfGh12"))
        assertNull(tmeOf("https://t.me/addlist/x")) // too short
        assertEquals(TgTme.Internal("https://t.me/addstickers/Cats_1"), tmeOf("https://t.me/addstickers/Cats_1"))
        assertEquals(TgTme.Internal("https://t.me/addtheme/Night_1"), tmeOf("tg://addtheme?slug=Night_1"))
        assertNull(tmeOf("https://t.me/addtheme/a.b"))
        assertEquals(TgTme.Internal("https://t.me/addemoji/Cats_1"), tmeOf("tg://addemoji?set=Cats_1"))
        assertEquals(TgTme.Internal("https://t.me/+15551234567"), tmeOf("https://t.me/+15551234567"))
        assertEquals(TgTme.Internal("https://t.me/+15551234567"), tmeOf("tg://resolve?phone=15551234567"))
        assertEquals(TgTme.Internal("tg://proxy?server=p.example.org&port=443&secret=ee00"), tmeOf("tg://proxy?server=p.example.org&port=443&secret=ee00"))
        assertEquals(TgTme.Internal("https://t.me/proxy?server=p.example.org&port=443&secret=ee00"), tmeOf("https://t.me/proxy?server=p.example.org&port=443&secret=ee00"))
        assertNull(tmeOf("tg://proxy?server=bad host&port=443&secret=ee00")) // not a proxy the app accepts
        assertNull(tmeOf("https://t.me/addstickers/")) // no name
        assertNull(tmeOf("https://t.me/addstickers/a-b")) // not a name of a set
        assertEquals(TgTme.Internal("https://t.me/addstickers/Pack"), tmeOf("https://t.me/addstickers/Pack")) // not a chat, but a set the app can show
        assertNull(tmeOf("https://t.me/proxy?server=a&port=1"))
        assertNull(tmeOf("https://t.me/durov/123")) // a single message
        assertNull(tmeOf("https://t.me/c/123/4"))
        assertNull(tmeOf("https://t.me/ab")) // too short for a name
        assertNull(tmeOf("https://t.me/+short"))
        assertNull(tmeOf("https://example.org/"))
        assertNull(tmeOf("tg://resolve?domain=a&x=y"))
    }

    @Test
    fun errorsOfPermissionAreToldAndTheirCodeHasNoContent() {
        assertEquals(TgError.Forbidden("CHAT ADMIN REQUIRED".replace(' ', '_')), TgErrors.of(TdApi.Error(400, "CHAT_ADMIN_REQUIRED")))
        assertTrue(TgErrors.of(TdApi.Error(403, "Not enough rights to send")) is TgError.Forbidden)
        assertEquals(TgError.Privacy, TgErrors.of(TdApi.Error(400, "USER_PRIVACY_RESTRICTED")))
        assertEquals(TgError.BadLink, TgErrors.of(TdApi.Error(400, "INVITE_HASH_EXPIRED")))
        assertEquals(TgError.FloodWait(30), TgErrors.of(TdApi.Error(429, "Too Many Requests: retry after 30")))
        assertTrue(TgErrors.of(TdApi.Error(500, "Something")) is TgError.Rejected)
    }
}
