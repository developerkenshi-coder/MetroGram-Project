package com.metrowin.metrogram.telegram

import android.content.Intent
import com.metrowin.metrogram.ui.metroPress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** The subscription of the account in use, and the limits that go with it, as Telegram's options say them. The app never decides this by itself. */
object TgPremium {
    val on = MutableStateFlow(false)

    /** The styles Telegram offers to rewrite a text, as name and title. */
    val styles = MutableStateFlow(emptyList<Pair<String, String>>())

    /** Another account, or a new start: nothing is assumed until Telegram says it. */
    fun reset() {
        set(false)
        styles.value = emptyList()
        TgStore.MAX_TEXT = 4096
        TgStore.MAX_CAPTION = 1024
        TgProfile.MAX_BIO = 70
    }

    private fun set(premium: Boolean) {
        on.value = premium
        TgOut.MAX_BYTES = (if (premium) 4000L else 2000L) shl 20
    }

    fun styles(u: TdApi.UpdateTextCompositionStyles) {
        styles.value = u.styles.orEmpty().map { it.name to it.title }
    }

    fun option(u: TdApi.UpdateOption) {
        if (u.name == "is_premium") {
            set((u.value as? TdApi.OptionValueBoolean)?.value == true)
            return
        }
        val n = (u.value as? TdApi.OptionValueInteger)?.value?.toInt()?.takeIf { it > 0 } ?: return
        when (u.name) {
            "message_text_length_max" -> TgStore.MAX_TEXT = n
            "message_caption_length_max" -> TgStore.MAX_CAPTION = n
            "bio_length_max" -> TgProfile.MAX_BIO = n
        }
    }
}

/** The way Telegram gives to subscribe: an invoice, or a page (its bot); null when it gives none (then only the official app can). */
suspend fun TgStore.premiumLink(): TdApi.InternalLinkType? = (callTd(TdApi.GetPremiumFeatures(TdApi.PremiumSourceSettings())) as? TdApi.PremiumFeatures)?.paymentLink

@Composable
internal fun isPremium(): Boolean = TgPremium.on.collectAsState().value

/** What an account without the subscription sees in place of a feature of Premium. */
@Composable
internal fun PremiumNote(store: TgStore, why: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var none by remember { mutableStateOf(false) }
    val link by produceState<TdApi.InternalLinkType?>(null) { value = store.premiumLink().also { none = it == null } }
    Column(Modifier.fillMaxWidth().testTag("tg:prem:note"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PageNote(stringResource(why), Modifier.testTag("tg:prem:why"))
        PageNote(stringResource(R.string.tg_prem_needed))
        if (none) PageNote(stringResource(R.string.tg_prem_official))
        else MetroButton(stringResource(R.string.tg_prem_how), Modifier.fillMaxWidth().testTag("tg:prem:how"), ButtonRole.Primary) {
            val type = link ?: return@MetroButton
            if (type is TdApi.InternalLinkTypeInvoice) TgPay.ask(TdApi.InputInvoiceName(type.invoiceName))
            else scope.launch {
                // The bot of Telegram, opened here: its invoice is paid on the sheet of this app.
                val url = (store.callTd(TdApi.GetInternalLink(type, true)) as? TdApi.HttpUrl)?.url ?: return@launch
                if (tmeOf(url) != null) TgIncoming.offer(url)
                else runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
        PageNote(stringResource(R.string.tg_prem_pay_where))
    }
}

/** [content] for who has the subscription, the note that says it is needed for the others. */
@Composable
internal fun PremiumOnly(store: TgStore, why: Int, content: @Composable () -> Unit) {
    if (isPremium()) content() else PremiumNote(store, why)
}

@Composable
internal fun PremiumGateDialog(store: TgStore, title: String, why: Int, onClose: () -> Unit) {
    DialogFrame(onClose, title = title) { PremiumNote(store, why) }
}

/** The page of the subscription, from the profile: its state and the settings that belong to no other page. */
@Composable
internal fun PremiumDialog(store: TgStore, onClose: () -> Unit) {
    val premium = isPremium()
    val scope = rememberCoroutineScope()
    var ads by remember { mutableStateOf<Boolean?>(null) }
    val known by produceState<Boolean?>(null, premium) {
        value = if (premium) (store.callTd(TdApi.GetUserFullInfo(store.meId())) as? TdApi.UserFullInfo)?.hasSponsoredMessagesEnabled else null
    }
    DialogFrame(onClose, title = stringResource(R.string.tg_prem_title), modifier = Modifier.testTag("tg:prem")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!premium) PremiumNote(store, R.string.tg_prem_list) else PageNote(stringResource(R.string.tg_prem_active))
            PageNote(stringResource(R.string.tg_prem_list))
            val shown = ads ?: known
            if (premium && shown != null) Toggle(stringResource(R.string.tg_prem_ads), shown, "tg:prem:ads", Modifier.fillMaxWidth()) {
                scope.launch { if (store.callTd(TdApi.ToggleHasSponsoredMessagesEnabled(!shown)) is TdApi.Ok) ads = !shown }
            }
        }
    }
}

/** The custom emoji of the sets of the account: a touch writes one in the box, as a mark that becomes the emoji when sent. */
@Composable
internal fun PremiumEmojiDialog(store: TgStore, content: TgContent, insert: (String) -> Unit, onClose: () -> Unit) {
    if (!isPremium()) {
        PremiumGateDialog(store, stringResource(R.string.tg_prem_emoji), R.string.tg_why_emoji, onClose)
        return
    }
    val sets by produceState<List<TgStickerSet>?>(null) { value = content.emojiSets() }
    var picked by remember { mutableStateOf(0L) }
    val set = picked.takeIf { it != 0L } ?: sets?.firstOrNull()?.id ?: 0
    val list by produceState(emptyList<TgSticker>(), set) { value = if (set == 0L) emptyList() else content.setStickers(set).filter { it.customId != 0L } }
    DialogFrame(onClose, title = stringResource(R.string.tg_prem_emoji), modifier = Modifier.testTag("tg:prem:emoji")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sets?.isEmpty() == true) PageNote(stringResource(R.string.tg_g_nothing))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                sets.orEmpty().forEach { Choice(it.title, it.id == set, "tg:prem:set") { picked = it.id } }
            }
            list.chunked(6).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { e ->
                        val name = e.emoji.ifEmpty { "★" }
                        Box(Modifier.size(44.dp).metroPress(onClick = { insert("[$name](tg://emoji?id=${e.customId})"); onClose() }).semantics { contentDescription = name }.testTag("tg:prem:pick"), contentAlignment = Alignment.Center) {
                            CustomEmoji(e.customId, name, content, 36.dp)
                        }
                    }
                }
            }
        }
    }
}

/** Telegram's own tools on the words of the box: correct, rewrite in a style, translate. The result replaces them only at the touch of the person. */
@Composable
internal fun PremiumAiDialog(store: TgStore, text: String, language: String, replace: (String) -> Unit, onClose: () -> Unit) {
    if (!isPremium()) {
        PremiumGateDialog(store, stringResource(R.string.tg_prem_ai), R.string.tg_why_ai, onClose)
        return
    }
    val scope = rememberCoroutineScope()
    val styles by TgPremium.styles.collectAsState()
    var result by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<TgError?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun ask(f: TdApi.Function<*>) {
        if (busy) return
        busy = true
        scope.launch {
            val r = store.callTd(f)
            busy = false
            failed = (r as? TdApi.Error)?.let { TgErrors.of(it) }
            result = (r as? TdApi.FormattedText)?.text ?: (r as? TdApi.FixedText)?.text?.text
        }
    }
    val source = TdApi.FormattedText(text, emptyArray())
    DialogFrame(onClose, title = stringResource(R.string.tg_prem_ai), modifier = Modifier.testTag("tg:prem:ai")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (text.isBlank()) PageNote(stringResource(R.string.tg_prem_ai_empty))
            else {
                MetroButton(stringResource(R.string.tg_prem_ai_fix), Modifier.fillMaxWidth().testTag("tg:prem:ai:fix")) { ask(TdApi.FixTextWithAi(source)) }
                MetroButton(stringResource(R.string.tg_prem_ai_translate), Modifier.fillMaxWidth().testTag("tg:prem:ai:translate")) { ask(TdApi.ComposeTextWithAi(source, language, "", false)) }
                styles.forEach { (name, title) -> MetroButton(title, Modifier.fillMaxWidth().testTag("tg:prem:ai:style")) { ask(TdApi.ComposeTextWithAi(source, "", name, false)) } }
                if (busy) PageNote(stringResource(R.string.tg_l20_loading))
                errorText(failed)?.let { PageNote(it) }
                result?.let { out ->
                    PageNote(out, Modifier.testTag("tg:prem:ai:result"))
                    MetroButton(stringResource(R.string.tg_prem_ai_use), Modifier.fillMaxWidth().testTag("tg:prem:ai:use"), ButtonRole.Primary) { replace(out); onClose() }
                }
            }
        }
    }
}

/** A message with headings, lists, tables and the rest, written in Markdown: Telegram draws it. */
@Composable
internal fun PremiumRichDialog(store: TgStore, start: String, onSend: (TdApi.InputMessageContent) -> Unit, onClose: () -> Unit) {
    if (!isPremium()) {
        PremiumGateDialog(store, stringResource(R.string.tg_prem_rich), R.string.tg_why_rich, onClose)
        return
    }
    var text by remember { mutableStateOf(start) }
    DialogFrame(onClose, title = stringResource(R.string.tg_prem_rich), modifier = Modifier.testTag("tg:prem:rich")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_prem_rich_note))
            MetroTextField(text, { text = it.take(32_768) }, stringResource(R.string.tg_msg_hint), Modifier.testTag("tg:prem:rich:field"), singleLine = false)
            MetroButton(stringResource(R.string.tg_send), Modifier.fillMaxWidth().testTag("tg:prem:rich:send"), ButtonRole.Primary) {
                if (text.isNotBlank()) { onSend(richMessage(text)); onClose() }
            }
        }
    }
}

internal fun richMessage(markdown: String): TdApi.InputMessageContent =
    TdApi.InputMessageRichMessage(TdApi.InputRichMessage(TdApi.RichMessageSourceMarkdown(markdown.trim(), emptyArray()), false, true), true)

/** The summary of a long message, made by Telegram. */
@Composable
internal fun PremiumSummary(store: TgStore, chatId: Long, messageId: Long, language: String, onClose: () -> Unit) {
    if (!isPremium()) {
        PremiumGateDialog(store, stringResource(R.string.tg_prem_summary), R.string.tg_why_summary, onClose)
        return
    }
    val out by produceState<TdApi.Object?>(null, messageId) { value = store.callTd(TdApi.SummarizeMessage(chatId, messageId, language, "")) }
    DialogFrame(onClose, title = stringResource(R.string.tg_prem_summary)) {
        PageNote(
            when (val r = out) {
                null -> stringResource(R.string.tg_l20_loading)
                is TdApi.FormattedText -> r.text
                else -> errorText((r as? TdApi.Error)?.let { TgErrors.of(it) } ?: TgError.Other).orEmpty()
            },
            Modifier.testTag("tg:prem:summary"),
        )
    }
}
