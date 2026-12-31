package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Test

class TgRichMessageTest {
    @Test
    fun theBlocksOfARichMessageAreItsWords() {
        fun words(s: String) = TdApi.RichTextPlain(s)
        val blocks = arrayOf<TdApi.PageBlock>(TdApi.PageBlockHeader(words("Offer")), TdApi.PageBlockParagraph(words("10 euro")))
        val c = TdApi.MessageRichMessage(TdApi.RichMessage(blocks, false, true))
        assertEquals("Offer\n\n10 euro", wordsOf(c)?.text)
        assertEquals(TgKind.Text, previewOf(c).kind)
        assertEquals(listOf(TgSpan(0, 5, TgStyle.Bold)), richText(richBlocks(c)).second)
    }
}
