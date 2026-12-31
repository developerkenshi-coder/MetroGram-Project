package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** A "rich" message (blocks, as an article) read as the words, the first media and the buttons of a bubble. */
internal fun richBlocks(c: TdApi.MessageContent?): Array<TdApi.PageBlock> = (c as? TdApi.MessageRichMessage)?.message?.blocks ?: emptyArray()

/** The words of the blocks, one under the other, with their marks: titles bold, quotes quoted. */
internal fun richText(blocks: Array<TdApi.PageBlock>): Pair<String, List<TgSpan>> {
    val out = StringBuilder()
    val spans = mutableListOf<TgSpan>()
    blocksOf(blocks) { null }.forEach { b ->
        if (b.text.isEmpty()) return@forEach
        if (out.isNotEmpty()) out.append("\n\n")
        val at = out.length
        out.append(b.text)
        spans += b.spans.map { it.copy(start = it.start + at, end = it.end + at) }
        if (b.kind == 1 || b.kind == 2) spans += TgSpan(at, out.length, TgStyle.Bold)
        if (b.kind == 4) spans += TgSpan(at, out.length, TgStyle.Quote)
    }
    return out.toString() to spans
}

/** The first picture, video, file or recording among the blocks, as the content of a message of its own. */
internal fun richMedia(blocks: Array<TdApi.PageBlock>): TdApi.MessageContent? = blocks.firstNotNullOfOrNull { b ->
    when (b) {
        is TdApi.PageBlockPhoto -> TdApi.MessagePhoto().apply { photo = b.photo }
        is TdApi.PageBlockVideo -> TdApi.MessageVideo().apply { video = b.video }
        is TdApi.PageBlockAnimation -> TdApi.MessageAnimation().apply { animation = b.animation }
        is TdApi.PageBlockDocument -> TdApi.MessageDocument().apply { document = b.document }
        is TdApi.PageBlockAudio -> TdApi.MessageAudio().apply { audio = b.audio }
        is TdApi.PageBlockEmbedded -> b.posterPhoto?.let { TdApi.MessagePhoto().apply { photo = it } }
        is TdApi.PageBlockCover -> richMedia(arrayOf(b.cover))
        is TdApi.PageBlockCollage -> b.blocks?.let { richMedia(it) }
        is TdApi.PageBlockSlideshow -> b.blocks?.let { richMedia(it) }
        is TdApi.PageBlockDetails -> b.blocks?.let { richMedia(it) }
        else -> null
    }
}

/** The rows of buttons written among the blocks, as the markup of a message has them. */
internal fun richButtons(blocks: Array<TdApi.PageBlock>): Array<Array<TdApi.InlineKeyboardButton>> = blocks.filterIsInstance<TdApi.PageBlockButtonRow>().map { row ->
    row.buttons.orEmpty().map { TdApi.InlineKeyboardButton(flat(it.text), 0, it.style, it.type) }.toTypedArray()
}.toTypedArray()
