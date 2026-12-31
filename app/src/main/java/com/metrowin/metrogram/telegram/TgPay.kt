package com.metrowin.metrogram.telegram

import java.math.BigDecimal
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.text.NumberFormat
import java.time.YearMonth
import java.util.Currency
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import org.json.JSONObject

/** The invoice the person is being asked to pay: a message, or a link. Every way in only sets this; the sheet (see [PayHost]) asks before any money moves. */
object TgPay {
    private val _invoice = MutableStateFlow<TdApi.InputInvoice?>(null)
    val invoice: StateFlow<TdApi.InputInvoice?> = _invoice
    fun ask(invoice: TdApi.InputInvoice) { _invoice.value = invoice }
    fun close() { _invoice.value = null }
}

/** A card as typed. It lives only as long as the sheet: never saved, never logged, never given to Telegram or to the seller. `toString` shows nothing of it. */
class TgCard(val number: String, val month: Int, val year: Int, val cvc: String, val name: String, val country: String, val zip: String) {
    override fun toString() = "TgCard"
}

/** The card as typed, or null when the number (Luhn), the date (MM/YY, not past) or the code cannot be right. */
fun cardOf(number: String, expiry: String, cvc: String, name: String = "", country: String = "", zip: String = "", today: YearMonth = YearMonth.now()): TgCard? {
    val digits = number.filterNot { it == ' ' || it == '-' }
    if (digits.length !in 12..19 || !digits.all { it in '0'..'9' }) return null
    val sum = digits.reversed().mapIndexed { i, c -> val d = (c - '0') * (if (i % 2 == 1) 2 else 1); if (d > 9) d - 9 else d }.sum()
    if (sum % 10 != 0) return null
    val date = Regex("""^\s*(\d{1,2})\s*/\s*(\d{2})\s*$""").find(expiry) ?: return null
    val month = date.groupValues[1].toInt()
    val year = 2000 + date.groupValues[2].toInt()
    if (month !in 1..12 || YearMonth.of(year, month) < today) return null
    if (cvc.length !in 3..4 || !cvc.all { it in '0'..'9' }) return null
    return TgCard(digits, month, year, cvc, name.trim(), country.trim(), zip.trim())
}

/** Where a Smart Glocal card goes. The address comes from the seller's side, so only their own host over https is taken: null for anything else, and no card is sent. */
fun smartGlocalUrl(url: String, test: Boolean): String? {
    if (url.isEmpty()) return "https://tgb${if (test) "-playground" else ""}.smart-glocal.com/cds/v1/tokenize/card"
    val u = runCatching { URI(url) }.getOrNull() ?: return null
    val host = u.host?.lowercase() ?: return null
    return url.takeIf { u.scheme == "https" && u.userInfo == null && (u.port == -1 || u.port == 443) && host.endsWith(".smart-glocal.com") }
}

/** [amount] in the smallest unit of [currency], as the person reads money. */
fun payMoney(amount: Long, currency: String, locale: Locale = Locale.getDefault()): String {
    if (currency == "XTR") return "★ $amount"
    val c = runCatching { Currency.getInstance(currency) }.getOrNull() ?: return "$amount $currency"
    // shortcut: the decimals of ISO 4217; Telegram differs for a few rare currencies, take its table when one of them shows up.
    val value = BigDecimal.valueOf(amount).movePointLeft(c.defaultFractionDigits.coerceAtLeast(0))
    return NumberFormat.getCurrencyInstance(locale).apply { this.currency = c; minimumFractionDigits = c.defaultFractionDigits.coerceAtLeast(0); maximumFractionDigits = minimumFractionDigits }.format(value)
}

/** What Telegram gets in place of the card, from the answer of the provider; null when the answer holds no token. */
internal fun stripeCredentials(answer: String): String? = runCatching {
    val o = JSONObject(answer)
    JSONObject().put("type", o.getString("type")).put("id", o.getString("id")).toString()
}.getOrNull()

internal fun smartGlocalCredentials(answer: String): String? = runCatching {
    JSONObject().put("token", JSONObject(answer).getJSONObject("data").getString("token")).put("type", "card").toString()
}.getOrNull()

/** The card goes from the phone straight to the payment provider over TLS and comes back as a one-use token; null when it is refused. Only Stripe and Smart Glocal take it this way. */
suspend fun tokenizeCard(provider: TdApi.PaymentProvider, card: TgCard, test: Boolean): String? = withContext(Dispatchers.IO) {
    when (provider) {
        is TdApi.PaymentProviderStripe -> {
            val form = listOfNotNull(
                "card[number]" to card.number, "card[exp_month]" to "${card.month}", "card[exp_year]" to "${card.year}", "card[cvc]" to card.cvc,
                card.name.takeIf { it.isNotEmpty() }?.let { "card[name]" to it }, card.country.takeIf { it.isNotEmpty() }?.let { "card[address_country]" to it },
                card.zip.takeIf { it.isNotEmpty() }?.let { "card[address_zip]" to it },
            ).joinToString("&") { (k, v) -> URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8") }
            post("https://api.stripe.com/v1/tokens", "application/x-www-form-urlencoded", "Authorization" to "Bearer ${provider.publishableKey}", form)?.let(::stripeCredentials)
        }
        is TdApi.PaymentProviderSmartGlocal -> smartGlocalUrl(provider.tokenizeUrl.orEmpty(), test)?.let { url ->
            val body = JSONObject().put("card", JSONObject().put("number", card.number).put("expiration_month", "%02d".format(Locale.ROOT, card.month))
                .put("expiration_year", "%02d".format(Locale.ROOT, card.year % 100)).put("security_code", card.cvc)).toString()
            post(url, "application/json", "X-PUBLIC-TOKEN" to provider.publicToken, body)?.let(::smartGlocalCredentials)
        }
        else -> null
    }
}

private fun post(url: String, type: String, auth: Pair<String, String>, body: String): String? = runCatching {
    val c = URL(url).openConnection() as HttpsURLConnection
    try {
        c.requestMethod = "POST"
        // A redirect would carry the card to another address.
        c.instanceFollowRedirects = false
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        c.doOutput = true
        c.useCaches = false
        c.setRequestProperty("Content-Type", type)
        c.setRequestProperty(auth.first, auth.second)
        c.outputStream.use { it.write(body.toByteArray()) }
        if (c.responseCode == 200) c.inputStream.use { it.readBytes().decodeToString() } else null
    } finally {
        c.disconnect()
    }
}.getOrNull()
