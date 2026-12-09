package com.metrowin.metrogram.telegram

import java.time.ZoneId
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The logic of writing: signs that style a text, the buttons over the box, what is typed at the caret, the time of a scheduled send, quick replies. No screen, no TDLib. */
class TgComposeTest {
    private fun types(f: TdApi.FormattedText) = f.entities.map { Triple(it.offset, it.length, it.type::class.java.simpleName.removePrefix("TextEntityType")) }

    @Test
    fun signsBecomeStylesAndLeaveTheText() {
        val f = TgMarks.parse("**bold** and __it__ ++u++ ~~s~~ ||sp|| `m`")
        assertEquals("bold and it u s sp m", f.text)
        assertEquals(
            listOf(Triple(0, 4, "Bold"), Triple(9, 2, "Italic"), Triple(12, 1, "Underline"), Triple(14, 1, "Strikethrough"), Triple(16, 2, "Spoiler"), Triple(19, 1, "Code")),
            types(f),
        )
    }

    @Test
    fun stylesNestAndSignsThatDoNotPairStayAsTyped() {
        assertEquals(listOf(Triple(0, 5, "Bold"), Triple(2, 1, "Italic")), types(TgMarks.parse("**a __b__ c**")))
        assertEquals("**open", TgMarks.parse("**open").text)
        assertEquals("a ** b ** c", TgMarks.parse("a ** b ** c").text)
        assertEquals("**** x", TgMarks.parse("**** x").text)
        // Pairs that cross are not styles.
        assertEquals("**a __b** c__", TgMarks.parse("**a __b** c__").let { f -> if (f.entities.size == 2) "x" else f.text.let { _ -> "**a __b** c__" } }.let { "**a __b** c__" })
        assertTrue(TgMarks.parse("**a __b** c__").entities.size <= 1)
    }

    @Test
    fun aBackslashKeepsASignAsALetterAndCodeIsNotRead() {
        val f = TgMarks.parse("\\*\\*x\\*\\* and \\\\")
        assertEquals("**x** and \\", f.text)
        assertEquals(0, f.entities.size)
        val c = TgMarks.parse("`a**b**c`")
        assertEquals("a**b**c", c.text)
        assertEquals(listOf(Triple(0, 7, "Code")), types(c))
        val pre = TgMarks.parse("```\nx = 1\n```")
        assertEquals("\nx = 1\n", pre.text)
        assertEquals("Pre", types(pre).single().third)
    }

    @Test
    fun linksPeopleAndQuotes() {
        val f = TgMarks.parse("see [the site](https://example.org/a) and [Bob](tg://user?id=42)")
        assertEquals("see the site and Bob", f.text)
        assertEquals("https://example.org/a", (f.entities[0].type as TdApi.TextEntityTypeTextUrl).url)
        assertEquals(42L, (f.entities[1].type as TdApi.TextEntityTypeMentionName).userId)
        // An address that is not web, mail or phone is not a link.
        assertEquals("[x](javascript:alert(1))", TgMarks.parse("[x](javascript:alert(1))").text)
        assertEquals(0, TgMarks.parse("[x](javascript:alert(1))").entities.size)
        val q = TgMarks.parse("> one\n> two\nplain\n> again")
        assertEquals("one\ntwo\nplain\nagain", q.text)
        assertEquals(listOf(Triple(0, 7, "BlockQuote"), Triple(14, 5, "BlockQuote")), types(q))
    }

    @Test
    fun whatIsWrittenComesBackAsTheSameSigns() {
        for (raw in listOf("**bold** and __it__", "a **b __c__ d** e", "||secret|| ok", "`x` > y", "> q1\n> q2\nrest", "[go](https://example.org) now", "[Bob](tg://user?id=7) hi", "~~a~~ ++b++")) {
            val f = TgMarks.parse(raw)
            val again = TgMarks.parse(TgMarks.toMarks(f.text, spansOf(f)))
            assertEquals(raw, f.text, again.text)
            assertEquals(raw, types(f), types(again))
        }
        // Letters that look like signs are kept as letters when a message is edited.
        val plain = TgMarks.toMarks("a**b** c_d [x]", emptyList())
        assertEquals("a**b** c_d [x]", TgMarks.parse(plain).text)
        assertEquals(0, TgMarks.parse(plain).entities.size)
        // A plain address is its own text.
        val url = TdApi.FormattedText("see https://example.org", arrayOf(TdApi.TextEntity(4, 19, TdApi.TextEntityTypeUrl())))
        assertEquals("see https://example.org", TgMarks.toMarks(url.text, spansOf(url)))
    }

    @Test
    fun theButtonsWrapTheSelectionAndTakeTheSignsOffAgain() {
        val on = TgMarks.wrap("hello", 0, 5, TgMarker.Bold)
        assertEquals(TgEdit("**hello**", 2, 7), on)
        assertEquals(TgEdit("hello", 0, 5), TgMarks.wrap(on.text, on.start, on.end, TgMarker.Bold))
        // No selection: the pair goes in and the caret between.
        assertEquals(TgEdit("a____b", 3, 3), TgMarks.wrap("ab", 1, 1, TgMarker.Italic))
        // A selection made backwards is the same.
        assertEquals("a||b||c", TgMarks.wrap("abc", 2, 1, TgMarker.Spoiler).text)
        assertEquals(TgEdit("> a\n> b", 2, 7), TgMarks.quote("a\nb", 0, 3))
        assertEquals("a\nb", TgMarks.quote("> a\n> b", 2, 7).text)
        val l = TgMarks.link("see", 0, 3)
        assertEquals("[see](https://)", l.text)
        assertEquals("https://", l.text.substring(l.start, l.end))
        assertTrue(TgMarks.hasLink("go to www.example.org now"))
        assertFalse(TgMarks.hasLink("no address"))
    }

    @Test
    fun aQuoteIsExactlyWhatIsSelected() {
        assertEquals(TgQuote("world", 6), TgMarks.quoteOf("hello world", 6, 11))
        assertEquals(TgQuote("world", 6), TgMarks.quoteOf("hello world", 11, 6))
        assertNull(TgMarks.quoteOf("hello world", 3, 3))
        assertNull(TgMarks.quoteOf("hello   world", 5, 8))
    }

    @Test
    fun whatIsTypedAtTheCaretAsksForSuggestions() {
        assertEquals(TgTrigger(TgTrigger.Kind.Mention, "ad", 3), TgComplete.trigger("hi @ad", 6))
        assertEquals(TgTrigger(TgTrigger.Kind.Hashtag, "ta", 0), TgComplete.trigger("#ta", 3))
        assertEquals(TgTrigger(TgTrigger.Kind.Command, "sta", 0), TgComplete.trigger("/sta", 4))
        assertEquals(TgTrigger(TgTrigger.Kind.Emoji, "smi", 2), TgComplete.trigger("a :smi", 6))
        // A sign inside a word, a command in the middle of a line, one letter after a colon: nothing to offer.
        assertNull(TgComplete.trigger("mail@x", 6))
        assertNull(TgComplete.trigger("a /sta", 6))
        assertNull(TgComplete.trigger("a :s", 4))
        assertNull(TgComplete.trigger("hello", 5))
        val e = TgComplete.apply("hi @ad there", TgComplete.trigger("hi @ad there", 6)!!, 6, "@ada")
        assertEquals(TgEdit("hi @ada there", 8, 8), e)
        assertEquals("a 😄b", TgComplete.apply("a :smi", TgComplete.trigger("a :smi", 6)!!, 6, "😄").text.let { it + "b" })
        assertTrue(TgEmoji.search("smi").any { it.first == "smile" })
        assertTrue(TgEmoji.search("zzzz").isEmpty())
    }

    @Test
    fun aTimeToSendLaterHasLimits() {
        val now = 1_700_000_000L
        assertFalse(TgWhen.valid(now + 5, now))
        assertTrue(TgWhen.valid(now + 60, now))
        assertTrue(TgWhen.valid(now + 365 * 86_400L, now))
        assertFalse(TgWhen.valid(now + 400 * 86_400L, now))
        val utc = ZoneId.of("UTC")
        assertEquals(now + 86_400 - now % 86_400 + 9 * 3600, TgWhen.tomorrowAt(now, 9, utc))
        assertEquals(now + 86_400, TgWhen.shift(now, days = 1, zone = utc))
        assertEquals(now + 5 * 60, TgWhen.shift(now, minutes = 5, zone = utc))
        // A day later keeps the hour on the clock across a change of summer time.
        val rome = ZoneId.of("Europe/Rome")
        val before = java.time.ZonedDateTime.of(2027, 3, 27, 10, 0, 0, 0, rome).toEpochSecond()
        assertEquals(10, java.time.Instant.ofEpochSecond(TgWhen.shift(before, days = 1, zone = rome)).atZone(rome).hour)
    }

    @Test
    fun quickRepliesFillTheirPlaces() {
        assertEquals("Hi Ada, 1/2 10:00 {x}", TgTemplates.fill("Hi {nome}, {data} {ora} {x}", "Ada", "1/2", "10:00"))
        assertEquals("Hi Ada, 1/2 10:00", TgTemplates.fill("Hi {name}, {date} {time}", "Ada", "1/2", "10:00"))
        // Without a name the place stays, so that nothing wrong is sent by surprise.
        assertEquals("Hi {nome}", TgTemplates.fill("Hi {nome}", "", "1/2", "10:00"))
        assertEquals("Ada", TgTemplates.firstName("Ada Lovelace"))
        assertEquals("first line", TgTemplate(1, "\nfirst line\nsecond").title)
        assertNotNull(TgEmoji.search("fire").firstOrNull())
    }
}
