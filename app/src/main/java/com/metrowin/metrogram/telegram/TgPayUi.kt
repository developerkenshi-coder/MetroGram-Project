package com.metrowin.metrogram.telegram

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.Loading
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroToast
import com.metrowin.metrogram.ui.PageNote
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** The mini app of a bot in its guarded page: what the page asked for is done by the app once the page is closed. Without [onEvent] only invoices and links are followed. */
@Composable
internal fun rememberWebApp(onClosed: () -> Unit = {}, onEvent: ((String, String) -> Unit)? = null): androidx.activity.compose.ManagedActivityResultLauncher<android.content.Intent, androidx.activity.result.ActivityResult> {
    val context = LocalContext.current
    return rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.extras?.let { x ->
            x.keySet().forEach { key ->
                val value = x.getString(key) ?: return@forEach
                when {
                    key == TgWebAppActivity.SLUG -> TgPay.ask(TdApi.InputInvoiceName(value))
                    onEvent != null -> onEvent(key, value)
                    key == TgWebAppActivity.LINK -> safeUrl(value)?.let { openLink(context, it) }
                }
            }
        }
        onClosed()
    }
}

/** The sheet of payment, over every page, in a window that cannot be captured. */
@Composable
internal fun PayHost(store: TgStore) {
    val invoice = TgPay.invoice.collectAsState().value ?: return
    key(invoice) {
        com.metrowin.metrogram.lock.Unlocked {
            Dialog({}, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
                val view = LocalView.current
                SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f) }
                PaySheet(store, invoice, TgPay::close)
            }
        }
    }
}

@Composable
private fun PaySheet(store: TgStore, invoice: TdApi.InputInvoice, onClose: () -> Unit) {
    val answer by produceState<TdApi.Object?>(null) { value = store.callTd(TdApi.GetPaymentForm(invoice, null)) }
    var busy by remember { mutableStateOf(false) }
    val form = answer as? TdApi.PaymentForm
    // Money on the way: the sheet stays until the answer comes.
    DialogFrame({ if (!busy) onClose() }, title = stringResource(R.string.tg_pay_title), modifier = Modifier.testTag("tg:pay")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                answer == null -> Loading(stringResource(R.string.tg_l20_loading))
                form == null -> PageNote((answer as? TdApi.Error)?.message ?: stringResource(R.string.tg_pay_failed), Modifier.testTag("tg:pay:error"))
                else -> {
                    val seller by produceState("") { value = (store.userOf(form.sellerBotUserId) ?: store.callTd(TdApi.GetUser(form.sellerBotUserId)) as? TdApi.User)?.let { "${it.firstName} ${it.lastName}".trim() }.orEmpty() }
                    MetroText(form.productInfo?.title.orEmpty(), size = 20.sp, weight = FontWeight.SemiBold)
                    form.productInfo?.description?.text?.takeIf { it.isNotEmpty() }?.let { PageNote(it) }
                    PageNote(stringResource(R.string.tg_pay_seller, seller))
                    when (val t = form.type) {
                        is TdApi.PaymentFormTypeStars -> StarsPay(store, invoice, form, t.starCount, busy, { busy = it }, onClose)
                        is TdApi.PaymentFormTypeStarSubscription -> StarsPay(store, invoice, form, t.pricing.starCount, busy, { busy = it }, onClose)
                        is TdApi.PaymentFormTypeRegular -> CardPay(store, invoice, form, t, busy, { busy = it }, onClose)
                        else -> PageNote(stringResource(R.string.tg_pay_failed))
                    }
                }
            }
            MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:pay:cancel"), enabled = !busy, onClick = onClose)
        }
    }
}

@Composable
private fun StarsPay(store: TgStore, invoice: TdApi.InputInvoice, form: TdApi.PaymentForm, stars: Long, busy: Boolean, setBusy: (Boolean) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val done = stringResource(R.string.tg_more_done)
    val failed = stringResource(R.string.tg_pay_failed)
    PageNote(stringResource(R.string.tg_more_pay_ask, stars.toString()))
    MetroButton(stringResource(R.string.tg_more_pay) + " " + payMoney(stars, "XTR"), Modifier.fillMaxWidth().testTag("tg:pay:do"), ButtonRole.Primary, enabled = !busy) {
        setBusy(true)
        scope.launch {
            val r = store.callTd(TdApi.SendPaymentForm(invoice, form.id, "", "", null, 0))
            setBusy(false)
            val ok = (r as? TdApi.PaymentResult)?.success == true
            MetroToast.show(context, if (ok) done else (r as? TdApi.Error)?.message ?: failed)
            if (ok) onClose()
        }
    }
}

@Composable
private fun CardPay(store: TgStore, invoice: TdApi.InputInvoice, form: TdApi.PaymentForm, type: TdApi.PaymentFormTypeRegular, busy: Boolean, setBusy: (Boolean) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val info = type.invoice
    val provider = type.paymentProvider
    val saved = type.savedOrderInfo
    var name by remember { mutableStateOf(saved?.name.orEmpty()) }
    var phone by remember { mutableStateOf(saved?.phoneNumber.orEmpty()) }
    var email by remember { mutableStateOf(saved?.emailAddress.orEmpty()) }
    var street by remember { mutableStateOf(saved?.shippingAddress?.streetLine1.orEmpty()) }
    var city by remember { mutableStateOf(saved?.shippingAddress?.city.orEmpty()) }
    var state by remember { mutableStateOf(saved?.shippingAddress?.state.orEmpty()) }
    var zip by remember { mutableStateOf(saved?.shippingAddress?.postalCode.orEmpty()) }
    var country by remember { mutableStateOf(saved?.shippingAddress?.countryCode.orEmpty()) }
    var tip by remember { mutableStateOf(0L) }
    var agreed by remember { mutableStateOf(false) }
    var order by remember { mutableStateOf<TdApi.ValidatedOrderInfo?>(null) }
    var shipping by remember { mutableStateOf<TdApi.ShippingOption?>(null) }
    // Plain `remember`: the card is not kept in any saved state of the screen.
    var number by remember { mutableStateOf("") }
    var expiry by remember { mutableStateOf("") }
    var cvc by remember { mutableStateOf("") }
    var holder by remember { mutableStateOf("") }
    var billCountry by remember { mutableStateOf("") }
    var billZip by remember { mutableStateOf("") }

    fun say(text: String) = MetroToast.show(context, text)
    val failed = stringResource(R.string.tg_pay_failed)
    val badCard = stringResource(R.string.tg_pay_bad_card)
    val done = stringResource(R.string.tg_more_done)

    val web = rememberWebApp()
    fun send(credentials: String) {
        setBusy(true)
        scope.launch {
            val r = store.callTd(TdApi.SendPaymentForm(invoice, form.id, order?.orderInfoId.orEmpty(), shipping?.id.orEmpty(), TdApi.InputCredentialsNew(credentials, false), tip))
            setBusy(false)
            val result = r as? TdApi.PaymentResult
            val check = result?.verificationUrl.orEmpty()
            when {
                // The bank asks to confirm (3-D Secure): its own page finishes the payment.
                check.isNotEmpty() && TgWebGuard.allowed(check) -> { web.launch(TgWebAppActivity.intent(context, form.productInfo?.title.orEmpty(), check, pay = true)); onClose() }
                result?.success == true -> { say(done); onClose() }
                else -> say((r as? TdApi.Error)?.message ?: failed)
            }
        }
    }
    val page = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringExtra(TgWebAppActivity.CREDENTIALS)?.takeIf { r.resultCode == Activity.RESULT_OK }?.let(::send)
    }

    val parts = info.priceParts.toList() + shipping?.priceParts.orEmpty()
    parts.forEach { PageNote("${it.label}: ${payMoney(it.amount, info.currency)}") }
    if (info.maxTipAmount > 0 && info.suggestedTipAmounts.isNotEmpty()) {
        PageNote(stringResource(R.string.tg_pay_tip))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            info.suggestedTipAmounts.forEach { a ->
                MetroButton(payMoney(a, info.currency), Modifier.weight(1f), if (tip == a) ButtonRole.Primary else ButtonRole.Normal) { tip = if (tip == a) 0 else a }
            }
        }
    }
    MetroText(stringResource(R.string.tg_pay_total, payMoney(parts.sumOf { it.amount } + tip, info.currency)), Modifier.testTag("tg:pay:total"), size = 18.sp, weight = FontWeight.SemiBold)
    if (info.isTest) PageNote(stringResource(R.string.tg_pay_test))

    // What the seller asks to know. A change after the check asks for a new check.
    fun edit(set: (String) -> Unit): (String) -> Unit = { set(it); order = null; shipping = null }
    val address = info.needShippingAddress || info.isFlexible
    if (info.needName) MetroTextField(name, edit { name = it }, stringResource(R.string.tg_pay_name), plain = true)
    if (info.needPhoneNumber) MetroTextField(phone, edit { phone = it }, stringResource(R.string.tg_pay_phone), keyboardType = KeyboardType.Phone)
    if (info.needEmailAddress) MetroTextField(email, edit { email = it }, stringResource(R.string.tg_pay_email), keyboardType = KeyboardType.Email, plain = true)
    if (address) {
        MetroTextField(street, edit { street = it }, stringResource(R.string.tg_pay_street), plain = true)
        MetroTextField(city, edit { city = it }, stringResource(R.string.tg_pay_city), plain = true)
        MetroTextField(state, edit { state = it }, stringResource(R.string.tg_pay_state), plain = true)
        MetroTextField(zip, edit { zip = it }, stringResource(R.string.tg_pay_zip), plain = true)
        MetroTextField(country, edit { country = it.uppercase().take(2) }, stringResource(R.string.tg_pay_country), plain = true)
    }
    val asks = info.needName || info.needPhoneNumber || info.needEmailAddress || address
    order?.shippingOptions?.forEach { o ->
        MetroButton("${o.title} · ${payMoney(o.priceParts.sumOf { it.amount }, info.currency)}", Modifier.fillMaxWidth(), if (shipping?.id == o.id) ButtonRole.Primary else ButtonRole.Normal) { shipping = o }
    }

    val terms = info.recurringPaymentTermsOfServiceUrl.orEmpty().ifEmpty { info.termsOfServiceUrl.orEmpty() }
    if (terms.isNotEmpty()) Toggle(stringResource(R.string.tg_pay_terms, terms), agreed, "tg:pay:terms", Modifier.fillMaxWidth()) { agreed = !agreed }
    val ready = !busy && (terms.isEmpty() || agreed)

    if (asks && order == null) {
        MetroButton(stringResource(R.string.tg_pay_continue), Modifier.fillMaxWidth().testTag("tg:pay:check"), ButtonRole.Primary, enabled = ready) {
            setBusy(true)
            scope.launch {
                val a = if (address) TdApi.Address(country, state, city, street, "", zip) else null
                val r = store.callTd(TdApi.ValidateOrderInfo(invoice, TdApi.OrderInfo(name, phone, email, a), false))
                setBusy(false)
                if (r is TdApi.ValidatedOrderInfo) { order = r; shipping = r.shippingOptions.orEmpty().singleOrNull() } else say((r as? TdApi.Error)?.message ?: failed)
            }
        }
        return
    }
    val chosen = !info.isFlexible || shipping != null
    fun open(url: String) = if (TgWebGuard.allowed(url)) page.launch(TgWebAppActivity.intent(context, form.productInfo?.title.orEmpty(), url, pay = true)) else say(failed)

    when (provider) {
        is TdApi.PaymentProviderStripe, is TdApi.PaymentProviderSmartGlocal -> {
            val stripe = provider as? TdApi.PaymentProviderStripe
            MetroTextField(number, { number = it.take(23) }, stringResource(R.string.tg_pay_card), Modifier.testTag("tg:pay:card"), keyboardType = KeyboardType.Number, password = false, plain = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroTextField(expiry, { expiry = it.take(7) }, stringResource(R.string.tg_pay_expiry), Modifier.weight(1f), plain = true)
                MetroTextField(cvc, { cvc = it.take(4) }, "CVC", Modifier.weight(1f), keyboardType = KeyboardType.Number, password = true)
            }
            if (stripe?.needCardholderName == true) MetroTextField(holder, { holder = it }, stringResource(R.string.tg_pay_holder), plain = true)
            if (stripe?.needCountry == true) MetroTextField(billCountry, { billCountry = it.uppercase().take(2) }, stringResource(R.string.tg_pay_country), plain = true)
            if (stripe?.needPostalCode == true) MetroTextField(billZip, { billZip = it }, stringResource(R.string.tg_pay_zip), plain = true)
            PageNote(stringResource(R.string.tg_pay_safe))
            MetroButton(stringResource(R.string.tg_more_pay), Modifier.fillMaxWidth().testTag("tg:pay:do"), ButtonRole.Primary, enabled = ready && chosen) {
                val card = cardOf(number, expiry, cvc, holder, billCountry, billZip)
                if (card == null) say(badCard) else {
                    setBusy(true)
                    scope.launch {
                        val token = tokenizeCard(provider, card, info.isTest)
                        if (token == null) { setBusy(false); say(failed) } else { number = ""; cvc = ""; send(token) }
                    }
                }
            }
        }
        is TdApi.PaymentProviderOther -> {
            PageNote(stringResource(R.string.tg_pay_safe))
            MetroButton(stringResource(R.string.tg_more_pay), Modifier.fillMaxWidth().testTag("tg:pay:do"), ButtonRole.Primary, enabled = ready && chosen) { open(provider.url) }
        }
    }
    type.additionalPaymentOptions.orEmpty().forEach { o -> MetroButton(o.title, Modifier.fillMaxWidth(), enabled = ready && chosen) { open(o.url) } }
}
