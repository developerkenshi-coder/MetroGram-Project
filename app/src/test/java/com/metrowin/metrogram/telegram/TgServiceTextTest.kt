package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The words of the service messages: every code of the list has a text, and a code nobody knows still shows something. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgServiceTextTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val codes = listOf(
        "registered", "created", "title", "joined", "added", "joined_link", "joined_request", "left", "removed", "pinned", "photo", "photo_del", "screenshot", "autodel_on", "autodel_off",
        "vc_start", "vc_end", "upgrade", "topic_new", "topic_edit", "topic_closed", "topic_open", "topic_hidden", "topic_shown", "theme", "background", "protect_on", "protect_off", "shared",
        "bot_write", "webapp_data", "poll_option", "vc_sched", "vc_invite", "owner", "boost", "expired", "game", "invoice", "story", "paid", "gift", "giveaway", "unsupported",
    )

    @Test fun everyCodeHasATextThatTakesTheNamesAndIsNotTheCode() {
        for (code in codes) {
            val text = TgServiceText.of(context, code, listOf("Ada", "Bob", "Carl"))
            assertTrue("$code gave nothing", text.isNotBlank())
            assertFalse("$code has no string", text.startsWith("$code "))
        }
    }

    @Test fun theNamesAreInTheSentence() {
        assertEquals("Ada joined Telegram", TgServiceText.of(context, "registered", listOf("Ada")))
        assertEquals("Ada joined the group", TgServiceText.of(context, "joined", listOf("Ada")))
        assertEquals("Ada added Bob", TgServiceText.of(context, "added", listOf("Ada", "Bob")))
        assertEquals("Ada changed the name to “Hikers”", TgServiceText.of(context, "title", listOf("Ada", "Hikers")))
    }

    @Test fun aCodeThatIsNotInTheListShowsTheCodeAndTheNames() {
        assertEquals("brand_new Ada Bob", TgServiceText.of(context, "brand_new", listOf("Ada", "Bob")))
        assertEquals("brand_new", TgServiceText.of(context, "brand_new", emptyList()))
    }
}

/** The counted words take the singular for one: "1 member", not "1 members". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgPluralsTest {
    private val res get() = ApplicationProvider.getApplicationContext<Context>().resources

    @Test fun oneTakesTheSingularAndTheOthersTheNumberAndThePlural() {
        assertEquals("1 member", res.getQuantityString(com.metrowin.metrogram.R.plurals.tg_g_members_n, 1, 1))
        assertEquals("2 members", res.getQuantityString(com.metrowin.metrogram.R.plurals.tg_g_members_n, 2, 2))
        assertEquals("0 views", res.getQuantityString(com.metrowin.metrogram.R.plurals.tg_g_views, 0, 0))
        assertEquals("1 vote", res.getQuantityString(com.metrowin.metrogram.R.plurals.tg_poll_votes, 1, 1))
        assertEquals("1 reply", res.getQuantityString(com.metrowin.metrogram.R.plurals.tg_g_replies, 1, 1))
        assertEquals("1 digit typed", res.getQuantityString(com.metrowin.metrogram.R.plurals.tg_lock_digits, 1, 1))
        assertEquals("4 digits typed", res.getQuantityString(com.metrowin.metrogram.R.plurals.tg_lock_digits, 4, 4))
        assertEquals("Sharing your place with 1 chat", res.getQuantityString(com.metrowin.metrogram.R.plurals.tg_r_live_count, 1, 1))
    }
}
