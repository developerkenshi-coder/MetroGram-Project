package com.metrowin.metrogram.telegram

import java.util.Locale
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure logic of the media: sizes and times in words, the picture a bubble shows, what a tap does, what comes down by itself, albums, safe names, the Opus check. */
class TgMediaTest {
    private fun f(id: Int, size: Long = 1000, done: Boolean = false, loading: Boolean = false) = TgFile(id, size, if (done) "/p/$id" else null, done, loading, 0, false, 0)
    private fun pic(id: Int, w: Int, h: Int) = TgPic(f(id), w, h)

    @Test fun sizesAreWritenInSteps() {
        assertEquals("12 B", sizeText(12))
        assertEquals("1.0 KB", sizeText(1024))
        assertEquals("1.5 KB", sizeText(1536))
        assertEquals("230 KB", sizeText(230 * 1024L))
        assertEquals("3.4 MB", sizeText((3.4 * 1024 * 1024).toLong()))
        assertEquals("2.0 GB", sizeText(2L shl 30))
        assertEquals("1,5 KB", sizeText(1536, Locale.ITALY))
    }

    @Test fun timesAreWrittenAsClocks() {
        assertEquals("0:07", durationText(7))
        assertEquals("1:05", durationText(65))
        assertEquals("1:02:03", durationText(3723))
        assertEquals("0:00", durationText(-4))
    }

    @Test fun theBubbleTakesTheFirstSizeThatIsBigEnoughAndTheViewerTheBiggest() {
        val sizes = listOf(pic(1, 90, 90), pic(2, 320, 240), pic(3, 800, 600), pic(4, 1280, 960))
        assertEquals(2, pickPic(sizes, 320)?.file?.id)
        assertEquals(4, pickPic(sizes, 5000)?.file?.id)
        assertNull(pickPic(emptyList(), 320))
        val p = TgMedia.Photo(sizes, null, 1280, 960)
        assertEquals(3, p.shown()?.file?.id)
        assertEquals(4, p.full()?.file?.id)
    }

    @Test fun aPictureAlreadyOnThePhoneIsShownEvenWhenItIsNotTheSizeOfTheBubble() {
        // A photo just sent: only the size made here is on the phone, the 800 one is not (it must not read as "to download").
        val sizes = listOf(TgPic(f(1), 90, 90), TgPic(f(2), 800, 600), TgPic(f(4, done = true), 1280, 960))
        assertEquals(4, TgMedia.Photo(sizes, null, 1280, 960).shown()?.file?.id)
        // The size of the bubble wins when it is there too.
        assertEquals(2, TgMedia.Photo(listOf(TgPic(f(2, done = true), 800, 600), TgPic(f(4, done = true), 1280, 960)), null, 1280, 960).shown()?.file?.id)
    }

    @Test fun aTapStartsStopsOrOpens() {
        assertEquals(TgTap.Download, tapOf(f(1)))
        assertEquals(TgTap.Download, tapOf(null))
        assertEquals(TgTap.Cancel, tapOf(f(1, loading = true)))
        assertEquals(TgTap.Open, tapOf(f(1, done = true)))
        assertEquals(0.5f, TgFile(1, 100, null, false, true, 50, false, 0).progress, 0.001f)
        assertEquals(0.25f, TgFile(1, 100, "/x", true, false, 100, true, 25).progress, 0.001f)
        assertEquals(0f, TgFile(1, 0, null, false, true, 50, false, 0).progress, 0f)
    }

    private val small = TgMedia.Photo(listOf(pic(1, 800, 600), pic(2, 1280, 960)), null, 1280, 960)

    @Test fun nothingComesDownByItselfByDefaultAndWifiMeansWifi() {
        assertTrue(autoFiles(small, TgAuto.Tap, true).isEmpty())
        assertTrue(autoFiles(small, TgAuto.Wifi, false).isEmpty())
        // Only the size of the bubble, never the big one.
        assertEquals(listOf(1), autoFiles(small, TgAuto.Wifi, true).map { it.id })
        assertEquals(listOf(1), autoFiles(small, TgAuto.Always, false).map { it.id })
    }

    @Test fun bigThingsStayForATouchAndTheSmallOnesOfEveryKindComeWhenAllowed() {
        val big = TgMedia.Photo(listOf(TgPic(f(1, 11L shl 20), 800, 600)), null, 800, 600)
        assertTrue(autoFiles(big, TgAuto.Always, true).isEmpty())
        val video = TgMedia.Clip(ClipKind.Video, f(5, 20L shl 20), null, null, 3, 10, 10, "v.mp4")
        assertEquals(listOf(5), autoFiles(video, TgAuto.Always, true).map { it.id })
        assertTrue(autoFiles(video, TgAuto.Wifi, false).isEmpty())
        assertTrue(autoFiles(TgMedia.Clip(ClipKind.Video, f(5, 31L shl 20), null, null, 3, 10, 10, "v.mp4"), TgAuto.Always, true).isEmpty())
        assertEquals(listOf(6), autoFiles(TgMedia.Audio(f(6, 10), 3, "t", "a", "n"), TgAuto.Always, true).map { it.id })
        assertEquals(listOf(7), autoFiles(TgMedia.Doc(f(7, 10), "a.pdf", "", null, null), TgAuto.Always, true).map { it.id })
        assertTrue(autoFiles(TgMedia.Doc(f(7, 4L shl 20), "a.pdf", "", null, null), TgAuto.Always, true).isEmpty())
        // Small ones the user allowed do come, once.
        assertEquals(listOf(8), autoFiles(TgMedia.Voice(f(8, 5000), 3), TgAuto.Always, true).map { it.id })
        assertEquals(listOf(9), autoFiles(TgMedia.Clip(ClipKind.Animation, f(9, 5000), null, null, 3, 10, 10, "g.mp4"), TgAuto.Always, true).map { it.id })
        assertTrue(autoFiles(TgMedia.Voice(f(8, 5000, done = true), 3), TgAuto.Always, true).isEmpty())
        assertTrue(autoFiles(TgMedia.Voice(f(8, 5000, loading = true), 3), TgAuto.Always, true).isEmpty())
    }

    @Test fun fileNamesAreSafeToMake() {
        assertEquals("a.pdf", safeName("../../etc/a.pdf"))
        assertEquals("a.pdf", safeName("C:\\x\\a.pdf"))
        assertEquals("file", safeName("   "))
        assertEquals("file", safeName("///"))
        assertEquals("hidden", safeName("...hidden"))
        assertEquals("ab", safeName("a\u0000b"))
        assertTrue(safeName("x".repeat(300) + ".jpeg").length <= 100)
        assertTrue(safeName("x".repeat(300) + ".jpeg").endsWith(".jpeg"))
    }

    @Test fun aVoiceMessageIsOggWithOpus() {
        val head = "OggS".toByteArray(Charsets.ISO_8859_1) + ByteArray(24) + "OpusHead".toByteArray(Charsets.ISO_8859_1) + ByteArray(20)
        assertTrue(looksLikeOpus(head))
        assertFalse(looksLikeOpus("OggS".toByteArray() + ByteArray(60)))
        assertFalse(looksLikeOpus(ByteArray(64)))
        assertFalse(looksLikeOpus("ftypM4A ".toByteArray() + ByteArray(60)))
        assertFalse(looksLikeOpus(ByteArray(3)))
    }

    @Test fun aPlaceIsOnlyItsCoordinates() {
        assertEquals("geo:45.464200,9.190000?q=45.464200,9.190000", geoUri(45.4642, 9.19))
    }

    @Test fun speedsGoRoundOneAndAHalfAndTwo() {
        assertEquals(1.5f, nextSpeed(1f), 0f)
        assertEquals(2f, nextSpeed(1.5f), 0f)
        assertEquals(1f, nextSpeed(2f), 0f)
    }

    private fun bubble(id: Long, album: Long, out: Boolean = false, text: String = "") =
        TgBubble(id, 0, out, null, TgKind.Photo, text, emptyList(), null, null, false, TgSend.Sent, albumId = album)

    @Test fun picturesSentTogetherAreOneBubbleWithTheCaptionOfTheOneThatHasIt() {
        val all = listOf(bubble(1, 0), bubble(2, 7), bubble(3, 7, text = "trip"), bubble(4, 7), bubble(5, 0), bubble(6, 8), bubble(7, 8, out = true))
        val g = groupAlbums(all)
        assertEquals(listOf(1L, 4L, 5L, 6L, 7L), g.map { it.id })
        assertEquals(listOf(2L, 3L, 4L), g[1].parts.map { it.id })
        assertEquals("trip", g[1].text)
        assertTrue(g[0].parts.isEmpty())
        // The same album id on two sides is two bubbles.
        assertTrue(g[3].parts.isEmpty() && g[4].parts.isEmpty())
    }

    // ---- the messages of TDLib as media

    private val same: (TdApi.File?) -> TgFile? = { fileOf(it) }

    @Test fun aPhotoKeepsItsSizesInOrderAndItsTinyPreview() {
        val m = mediaOf(photoContent(photo(size("x", tdFile(2), 1280, 960), size("m", tdFile(1), 320, 240))), same) as TgMedia.Photo
        assertEquals(listOf(1, 2), m.sizes.map { it.file.id })
        assertEquals(1280, m.w)
        assertNotNull(m.mini)
    }

    @Test fun aVideoHasItsThumbnailDurationAndTheNameOfItsFile() {
        val m = mediaOf(videoContent(tdFile(3, 5_000_000), tdFile(4), 65), same) as TgMedia.Clip
        assertEquals(ClipKind.Video, m.kind)
        assertEquals(65, m.duration)
        assertEquals(4, m.thumb?.file?.id)
        assertEquals("clip.mp4", m.name)
        assertEquals(5_000_000L, m.file.size)
    }

    @Test fun voiceMusicFilesStickersPlacesContactsAndPolls() {
        assertEquals(7, (mediaOf(voiceContent(tdFile(1)), same) as TgMedia.Voice).duration)
        val audio = TdApi.MessageAudio(TdApi.Audio(200, "Song", "Band", "s.mp3", "audio/mpeg", null, null, emptyArray(), tdFile(2)), ft(""))
        (mediaOf(audio, same) as TgMedia.Audio).let { assertEquals("Song", it.title); assertEquals("Band", it.performer) }
        (mediaOf(docContent(tdFile(3)), same) as TgMedia.Doc).let { assertEquals("report.pdf", it.name); assertEquals("application/pdf", it.mime) }
        fun sticker(format: TdApi.StickerFormat) = TdApi.MessageSticker(TdApi.Sticker(1, 1, 512, 512, "😀", format, null, null, tdFile(4)), false)
        assertFalse((mediaOf(sticker(TdApi.StickerFormatWebp()), same) as TgMedia.Sticker).animated)
        assertTrue((mediaOf(sticker(TdApi.StickerFormatTgs()), same) as TgMedia.Sticker).animated)
        assertTrue((mediaOf(sticker(TdApi.StickerFormatTgs()), same) as TgMedia.Sticker).tgs)
        assertFalse((mediaOf(sticker(TdApi.StickerFormatWebm()), same) as TgMedia.Sticker).tgs)
        // A lone emoji that Telegram animates plays as its TGS or WebM sticker; without one it stays words.
        fun lone(format: TdApi.StickerFormat?) = TdApi.MessageAnimatedEmoji(
            format?.let { TdApi.AnimatedEmoji(TdApi.Sticker(1, 1, 512, 512, "😀", it, null, null, tdFile(4)), 512, 512, 0, null, false) }, "😀",
        )
        val played = mediaOf(lone(TdApi.StickerFormatTgs()), same) as TgMedia.Sticker
        assertTrue(played.tgs)
        assertEquals("😀", played.emoji)
        assertFalse((mediaOf(lone(TdApi.StickerFormatWebm()), same) as TgMedia.Sticker).tgs)
        assertNull(mediaOf(lone(null), same))
        assertTrue((mediaOf(sticker(TdApi.StickerFormatWebm()), same) as TgMedia.Sticker).animated)
        (mediaOf(TdApi.MessageLocation().apply { location = TdApi.Location(45.5, 9.2, 0.0) }, same) as TgMedia.Place).let { assertEquals(45.5, it.lat, 0.0) }
        (mediaOf(TdApi.MessageContact(TdApi.Contact("+39333", "Ada", "Lovelace", "", 5)), same) as TgMedia.Card).let { assertEquals("Ada Lovelace", it.name); assertEquals("+39333", it.phone) }
        val poll = mediaOf(pollContent("Mon", "Tue", voted = 1), same) as TgMedia.Poll
        assertEquals(listOf("Mon", "Tue"), poll.options.map { it.text })
        assertTrue(poll.voted)
        assertEquals(75, poll.options[1].percent)
        assertFalse((mediaOf(pollContent("a", "b"), same) as TgMedia.Poll).voted)
        assertNull(mediaOf(TdApi.MessageText(ft("hi"), null, null), same))
    }

    @Test fun theCaptionOfAMediaKeepsItsEntities() {
        val e = TdApi.TextEntity(0, 4, TdApi.TextEntityTypeBold())
        val c = TdApi.MessagePhoto(photo(size("m", tdFile(1), 10, 10)), null, ft("bold text", e), false, false, false)
        assertEquals("bold text", wordsOf(c)?.text)
        assertEquals(TgStyle.Bold, spansOf(wordsOf(c)).single().style)
    }

    @Test fun theLinkPreviewOfATextMessage() {
        val lp = TdApi.LinkPreview().apply {
            url = "https://example.org/a"; siteName = "Example"; title = "A page"; description = ft("About it"); type = TdApi.LinkPreviewTypeArticle(photo(size("m", tdFile(1), 100, 100)))
        }
        val card = linkOf(TdApi.MessageText(ft("see https://example.org/a"), lp, null), same)!!
        assertEquals("A page", card.title)
        assertEquals("About it", card.text)
        assertEquals("Example", card.site)
        assertNotNull(card.photo)
        assertNull(linkOf(TdApi.MessageText(ft("hi"), null, null), same))
        assertNull(linkOf(TdApi.MessageText(ft("x"), TdApi.LinkPreview().apply { url = "u" }, null), same))
    }

    /** A link to a video, an album, a file or a channel shows a picture too, not only a link to a page. */
    @org.junit.Test
    fun everyKindOfLinkPreviewHasItsPicture() {
        val file = { x: org.drinkless.tdlib.TdApi.File? -> x?.let { TgFile(it.id, 10, null, false, false, 0, false, 0) } }
        val photo = org.drinkless.tdlib.TdApi.Photo(false, null, arrayOf(org.drinkless.tdlib.TdApi.PhotoSize("x", tdFile(7, 10), 800, 600, IntArray(0))))
        fun card(type: org.drinkless.tdlib.TdApi.LinkPreviewType) = linkOf(org.drinkless.tdlib.TdApi.MessageText().apply {
            linkPreview = org.drinkless.tdlib.TdApi.LinkPreview().apply { url = "https://example.org"; this.type = type }
        }, file)
        val kinds = listOf(
            org.drinkless.tdlib.TdApi.LinkPreviewTypeVideo().apply { cover = photo },
            org.drinkless.tdlib.TdApi.LinkPreviewTypeEmbeddedVideoPlayer().apply { thumbnail = photo },
            org.drinkless.tdlib.TdApi.LinkPreviewTypeAlbum(arrayOf(org.drinkless.tdlib.TdApi.LinkPreviewAlbumMediaPhoto(photo)), ""),
            org.drinkless.tdlib.TdApi.LinkPreviewTypeDocument().apply { document = org.drinkless.tdlib.TdApi.Document().apply { thumbnail = org.drinkless.tdlib.TdApi.Thumbnail(null, 90, 90, tdFile(8, 10)) } },
            org.drinkless.tdlib.TdApi.LinkPreviewTypeChat().apply { this.photo = org.drinkless.tdlib.TdApi.ChatPhoto().apply { sizes = photo.sizes } },
        )
        kinds.forEach { org.junit.Assert.assertNotNull(it.javaClass.simpleName, card(it)?.photo) }
        org.junit.Assert.assertNull(card(org.drinkless.tdlib.TdApi.LinkPreviewTypeUnsupported()))
    }
}
