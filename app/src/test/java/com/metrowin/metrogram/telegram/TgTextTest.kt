package com.metrowin.metrogram.telegram

import java.time.ZoneId
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure rules of the chats: what a message says in a list, the styles of the text, the links that may open, the days, the initials. */
class TgTextTest {
    private fun e(offset: Int, length: Int, type: TdApi.TextEntityType) = TdApi.TextEntity(offset, length, type)

    @Test
    fun aMessageThatIsNotTextIsNamedByItsKindAndKeepsItsCaption() {
        assertEquals(TgKind.Text, previewOf(TdApi.MessageText(ft("hi"), null, null)).kind)
        val photo = previewOf(TdApi.MessagePhoto(null, null, ft("the sea"), false, false, false))
        assertEquals(TgKind.Photo, photo.kind)
        assertEquals("the sea", photo.text)
        assertEquals(TgKind.Voice, previewOf(TdApi.MessageVoiceNote().apply { caption = ft("") }).kind)
        assertEquals(TgKind.Sticker, previewOf(TdApi.MessageSticker().apply { sticker = TdApi.Sticker().apply { emoji = "😀" } }).kind)
        assertEquals(TgKind.Document, previewOf(TdApi.MessageDocument().apply { caption = ft("") }).kind)
        // A lone emoji that Telegram animates, and a die, are text with the emoji, never the "Message" of an unknown kind.
        val lone = TdApi.MessageAnimatedEmoji().apply { emoji = "😀" }
        assertEquals(TgKind.Text, previewOf(lone).kind)
        assertEquals("😀", previewOf(lone).text)
        assertEquals("😀", wordsOf(lone)?.text)
        // What this app does not show is a service line that says what it is, never a bare "Message"; a venue is a place; a checklist is read as lines.
        assertEquals(TgKind.Service, previewOf(TdApi.MessageStory()).kind)
        assertEquals(TgKind.Service, previewOf(TdApi.MessageGame()).kind)
        assertEquals(TgKind.Service, previewOf(TdApi.MessageForumTopicCreated()).kind)
        val venue = TdApi.MessageVenue(TdApi.Venue(TdApi.Location(1.0, 2.0, 0.0), "Bar Roma", "Via Po 1", "", "", ""))
        assertEquals(TgKind.Location, previewOf(venue).kind)
        assertEquals("Bar Roma", previewOf(venue).text)
        val list = TdApi.Checklist(ft("To do"), arrayOf(TdApi.ChecklistTask(1, ft("milk"), null, 0), TdApi.ChecklistTask(2, ft("eggs"), null, 5)), false, false, false, false)
        assertEquals("To do\n☐ milk\n☑ eggs", wordsOf(TdApi.MessageChecklist().apply { this.list = list })?.text)
        assertEquals("🎲 4", wordsOf(TdApi.MessageDice().apply { emoji = "🎲"; value = 4 })?.text)
        assertEquals(TgKind.Service, previewOf(TdApi.MessagePinMessage()).kind)
        assertEquals(TgKind.Other, previewOf(null).kind)
    }

    @Test
    fun entitiesBecomeStylesAndTheOnesOutsideTheTextAreDropped() {
        val text = ft(
            "bold italic code http://a.b @ann #tag", e(0, 4, TdApi.TextEntityTypeBold()), e(5, 6, TdApi.TextEntityTypeItalic()), e(12, 4, TdApi.TextEntityTypeCode()),
            e(17, 10, TdApi.TextEntityTypeUrl()), e(28, 4, TdApi.TextEntityTypeMention()), e(33, 4, TdApi.TextEntityTypeHashtag()),
            e(30, 50, TdApi.TextEntityTypeBold()), e(-1, 3, TdApi.TextEntityTypeBold()), e(2, 0, TdApi.TextEntityTypeBold()),
        )
        val spans = spansOf(text)
        assertEquals(listOf(TgStyle.Bold, TgStyle.Italic, TgStyle.Code, TgStyle.Link, TgStyle.Link, TgStyle.Link), spans.map { it.style })
        assertEquals(TgTarget.Url("http://a.b"), spans[3].target)
        assertEquals(TgTarget.Mention("ann"), spans[4].target)
        assertEquals(TgTarget.Hashtag("#tag"), spans[5].target)
    }

    @Test
    fun aTextLinkOpensItsAddressNotTheWordsOnScreen() {
        val s = spansOf(ft("click here", e(0, 10, TdApi.TextEntityTypeTextUrl("https://real.example/x"))))
        assertEquals(TgTarget.Url("https://real.example/x"), s.single().target)
    }

    @Test
    fun onlyWebMailAndPhoneAddressesOpen() {
        assertEquals("https://a.example/x", safeUrl("https://a.example/x"))
        assertEquals("https://www.example.org", safeUrl("www.example.org"))
        assertEquals("mailto:a@b.c", safeUrl("mailto:a@b.c"))
        assertEquals("tel:+393331234567", safeUrl("tel:+393331234567"))
        assertNull(safeUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(safeUrl("file:///sdcard/x"))
        assertNull(safeUrl("javascript:alert(1)"))
        assertNull(safeUrl("tg://resolve?domain=x"))
        assertNull(safeUrl("https://a.example/ x"))
        assertNull(safeUrl(""))
    }

    @Test
    fun initialsAreTheFirstLettersOfTheFirstTwoWords() {
        assertEquals("AL", initials("Ada Lovelace"))
        assertEquals("A", initials("ada"))
        assertEquals("GM", initials("Group Mario Rossi"))
        assertEquals("#", initials("🙂"))
    }

    @Test
    fun aDaySeparatorGoesWhereTheDayChanges() {
        val zone = ZoneId.of("UTC")
        val noon = 1_700_000_000 // 2023-11-14 22:13 UTC
        assertTrue(dayChanged(null, noon, zone))
        assertFalse(dayChanged(noon, noon + 60, zone))
        assertTrue(dayChanged(noon, noon + 3 * 3600, zone))
    }

    @Test
    fun theButtonCountsOnlyTheIncomingMessagesAfterTheOneSeen() {
        fun b(id: Long, out: Boolean) = TgBubble(id, 0, out, null, TgKind.Text, "", emptyList(), null, null, false, TgSend.Sent)
        val list = listOf(b(1, false), b(2, false), b(3, true), b(4, false), b(5, false))
        assertEquals(2, newSince(list, 2))
        assertEquals(0, newSince(list, 5))
    }
}
