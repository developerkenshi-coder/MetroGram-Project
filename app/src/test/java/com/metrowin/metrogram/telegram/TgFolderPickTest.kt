package com.metrowin.metrogram.telegram

import org.junit.Assert.assertEquals
import org.junit.Test

class TgFolderPickTest {
    private fun row(id: Long, title: String, kind: TgChatKind) = TgChatRow(id, title, kind, TgPreview(TgKind.Text, ""), 0, 0, false, false, null, null)

    @Test
    fun byKindGroupsAndSearches() {
        val rows = listOf(row(1, "News", TgChatKind.Channel), row(2, "Anna", TgChatKind.Private), row(3, "Gita", TgChatKind.Group), row(4, "Anna secret", TgChatKind.Secret))
        assertEquals(listOf(TgChatKind.Private, TgChatKind.Group, TgChatKind.Channel), byKind(rows, "").map { it.first })
        assertEquals(listOf(TgChatKind.Private to listOf(2L, 4L)), byKind(rows, " ann ").map { (k, of) -> k to of.map { it.id } })
    }
}
