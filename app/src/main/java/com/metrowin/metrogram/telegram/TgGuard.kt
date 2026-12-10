package com.metrowin.metrogram.telegram

import java.net.URLDecoder
import java.text.Normalizer
import java.util.Locale

/*
 * L8 (ideas 71, 73, 74, 75, 77, 78): the rules that look at links, files, words and a stranger's profile. All of them are pure and local: nothing here opens a connection, and the
 * words of a message are never logged or kept. What they say is only a warning; no message is hidden, changed or kept back by them.
 */

// ---- links (71)

/** What is odd about the address of a link. */
enum class TgLinkWarn { Shortener, Punycode, Userinfo, IpAddress, NotSecure, Lookalike }

/** An address after the cleaning: [url] to open, the tracking parameters that were [removed], the real [host] (where the page lives), what looks odd, and the brand it imitates. */
data class TgLinkInfo(val url: String, val removed: List<String>, val host: String, val warnings: Set<TgLinkWarn>, val imitates: String? = null)

object TgLinkClean {
    /** Parameters that only tell a site where the click came from; `utm_*` is every one that starts with `utm_`. The person edits the list in the page of security. */
    val DEFAULT_PARAMS = listOf(
        "utm_*", "fbclid", "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid", "ttclid", "igshid", "mc_cid", "mc_eid", "_hsenc", "_hsmi", "mkt_tok",
        "vero_id", "oly_enc_id", "oly_anon_id", "ref_src", "ref_url", "srsltid",
    )

    /** Services that hide the real destination behind a short address: only the service knows where it leads, and the app does not connect to find out. */
    private val SHORTENERS = setOf(
        "bit.ly", "t.co", "tinyurl.com", "goo.gl", "ow.ly", "is.gd", "buff.ly", "cutt.ly", "rebrand.ly", "shorturl.at", "tiny.cc", "rb.gy", "t.ly", "lnkd.in", "s.id", "v.gd", "tr.im", "clck.ru",
    )

    private val SECOND_LEVEL = setOf("co.uk", "org.uk", "gov.uk", "ac.uk", "com.br", "com.au", "co.jp", "com.es", "com.ar", "com.mx", "co.nz", "com.tr", "co.in", "gov.it", "edu.it", "gov.br", "co.za")
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    private fun matches(entry: String, name: String) = if (entry.endsWith("*")) name.startsWith(entry.dropLast(1)) else name == entry

    /** The part of the host that a person or a company registers: `login.paypal.com` is `paypal.com`, `shop.example.co.uk` is `example.co.uk`. */
    fun registrable(host: String): String {
        val labels = host.split('.').filter { it.isNotEmpty() }
        if (labels.size <= 2) return labels.joinToString(".")
        val last2 = labels.takeLast(2).joinToString(".")
        return if (last2 in SECOND_LEVEL) labels.takeLast(3).joinToString(".") else last2
    }

    /** The host of a web address as the browser takes it: after any `user@`, with no port, lower case; empty for an address that is not http or https. */
    fun hostOf(raw: String): String = parse(raw)?.host.orEmpty()

    private class Parts(val scheme: String, val host: String, val userinfo: Boolean, val base: String, val query: String, val fragment: String)

    private fun parse(raw: String): Parts? {
        val url = raw.trim()
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = url.substring(0, schemeEnd).lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null
        val start = schemeEnd + 3
        val hash = url.indexOf('#', start).let { if (it < 0) url.length else it }
        val q = url.indexOf('?', start).let { if (it < 0 || it > hash) -1 else it }
        val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), start).let { if (it < 0) url.length else it }
        val authority = url.substring(start, authorityEnd)
        val hostPort = authority.substringAfterLast('@')
        val host = (if (hostPort.startsWith("[")) hostPort.substringBefore(']') + "]" else hostPort.substringBefore(':')).trimEnd('.').lowercase(Locale.ROOT)
        return Parts(scheme, host, '@' in authority, url.substring(0, if (q >= 0) q else hash), if (q >= 0) url.substring(q + 1, hash) else "", url.substring(hash))
    }

    /** [raw] without the tracking parameters of [params] (when [clean]), and what is odd about it. An address that is not http or https is returned as it is. */
    fun inspect(raw: String, params: List<String> = DEFAULT_PARAMS, clean: Boolean = true): TgLinkInfo {
        val p = parse(raw) ?: return TgLinkInfo(raw.trim(), emptyList(), "", emptySet())
        val list = params.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
        val removed = ArrayList<String>()
        val kept = ArrayList<String>()
        if (p.query.isNotEmpty()) p.query.split('&').filter { it.isNotEmpty() }.forEach { piece ->
            val name = runCatching { URLDecoder.decode(piece.substringBefore('='), "UTF-8") }.getOrDefault(piece.substringBefore('=')).lowercase(Locale.ROOT)
            if (clean && list.any { matches(it, name) }) removed += name else kept += piece
        }
        val url = p.base + (if (kept.isNotEmpty()) "?" + kept.joinToString("&") else "") + p.fragment
        val reg = registrable(p.host)
        val warnings = LinkedHashSet<TgLinkWarn>()
        if (reg in SHORTENERS) warnings += TgLinkWarn.Shortener
        if (p.host.any { it.code > 127 } || p.host.split('.').any { it.startsWith("xn--") }) warnings += TgLinkWarn.Punycode
        if (p.userinfo) warnings += TgLinkWarn.Userinfo
        if (IPV4.matches(p.host) || p.host.startsWith("[")) warnings += TgLinkWarn.IpAddress
        if (p.scheme == "http") warnings += TgLinkWarn.NotSecure
        val imitates = TgScam.lookalike(p.host)
        if (imitates != null) warnings += TgLinkWarn.Lookalike
        return TgLinkInfo(url, removed, p.host, warnings, imitates)
    }
}

// ---- files (73)

enum class TgFileRisk { Apk, Executable, DoubleExtension, Disguised, Mismatch }

object TgFileCheck {
    private val APK = setOf("apk", "apks", "xapk", "apkm")
    private val EXEC = setOf("exe", "msi", "bat", "cmd", "com", "scr", "pif", "js", "jse", "vbs", "vbe", "wsf", "wsh", "ps1", "jar", "sh", "lnk", "hta", "cpl", "dll", "reg", "dex", "bin", "run", "appimage")
    private val DOCUMENT = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "jpg", "jpeg", "png", "gif", "webp", "heic", "mp3", "mp4", "mov", "zip", "rar", "7z")
    private val IMAGE = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic")
    private val VIDEO = setOf("mp4", "mov", "mkv", "avi", "webm", "3gp")
    private val AUDIO = setOf("mp3", "m4a", "ogg", "wav", "flac", "opus", "aac")
    private val BAD_MIME = setOf(
        "application/vnd.android.package-archive", "application/x-msdownload", "application/x-msdos-program", "application/x-sh", "application/java-archive", "application/x-executable",
        "application/x-dosexec", "application/x-bat", "application/x-apple-diskimage",
    )

    /** What is wrong with a file called [name] that Telegram says is of type [mime] (empty when it says nothing); empty list when nothing is. */
    fun check(name: String, mime: String): List<TgFileRisk> {
        val out = LinkedHashSet<TgFileRisk>()
        val n = name.trim()
        val type = mime.trim().lowercase(Locale.ROOT).substringBefore(';')
        val parts = n.lowercase(Locale.ROOT).split('.')
        val ext = if (parts.size > 1) parts.last() else ""
        // The letters that turn the end of a name around (U+202E) make `photo_gpj.apk` read as `photo_apk.jpg`.
        if (n.any { it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }) out += TgFileRisk.Disguised
        if (ext in APK || type == "application/vnd.android.package-archive") out += TgFileRisk.Apk
        else if (ext in EXEC || type in BAD_MIME) out += TgFileRisk.Executable
        if (parts.size > 2 && (ext in APK || ext in EXEC) && parts[parts.size - 2] in DOCUMENT) out += TgFileRisk.DoubleExtension
        // A type that does not fit the name: the name says a picture and Telegram says a program, or the name says a program and the type a picture.
        if (ext.isNotEmpty() && type.isNotEmpty() && TgFileRisk.Apk !in out) {
            val group = when (ext) { in IMAGE -> "image"; in VIDEO -> "video"; in AUDIO -> "audio"; "pdf" -> "pdf"; else -> null }
            val top = type.substringBefore('/')
            val clash = when {
                type in BAD_MIME -> group != null
                group == null -> (ext in APK || ext in EXEC) && top in setOf("image", "video", "audio")
                group == "pdf" -> top in setOf("image", "video", "audio") || type in BAD_MIME
                else -> top in setOf("image", "video", "audio") && top != group
            }
            if (clash) out += TgFileRisk.Mismatch
        }
        return out.toList()
    }
}

// ---- scams (74)

enum class TgScamReason { Imitates, OfficialName, BankLink, LinkMismatch, Phrases }

object TgScam {
    /** A comparison key: lower case, no accents, no invisible letters, the look-alike letters of other alphabets as Latin ones. */
    fun fold(s: String): String {
        val b = StringBuilder()
        Normalizer.normalize(s, Normalizer.Form.NFD).forEach { c ->
            val t = Character.getType(c)
            if (t == Character.NON_SPACING_MARK.toInt() || t == Character.FORMAT.toInt() || c in '\u200B'..'\u200F' || c == '\uFEFF') return@forEach
            b.append(HOMOGLYPHS[c] ?: c.lowercaseChar())
        }
        return b.toString().replace('’', '\'').replace(Regex("\\s+"), " ").trim()
    }

    /** [fold] with only letters and digits left (spaces and signs added to a name do not make it another name). */
    fun key(s: String): String = fold(s).filter { it.isLetterOrDigit() }

    private val HOMOGLYPHS: Map<Char, Char> = mapOf(
        'а' to 'a', 'е' to 'e', 'о' to 'o', 'р' to 'p', 'с' to 'c', 'у' to 'y', 'х' to 'x', 'і' to 'i', 'ѕ' to 's', 'ј' to 'j', 'ԁ' to 'd', 'һ' to 'h', 'ο' to 'o', 'ρ' to 'p', 'α' to 'a', 'ε' to 'e', 'ι' to 'i',
        'А' to 'a', 'В' to 'b', 'Е' to 'e', 'К' to 'k', 'М' to 'm', 'Н' to 'h', 'О' to 'o', 'Р' to 'p', 'С' to 'c', 'Т' to 't', 'Х' to 'x', 'ᴀ' to 'a', 'ɡ' to 'g', 'ｏ' to 'o', 'ａ' to 'a',
    )

    private fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    // ---- banks, shops and delivery services the scams like to imitate (the real addresses)

    private val BRANDS: List<Set<String>> = listOf(
        setOf("paypal.com", "paypal.me"), setOf("poste.it"), setOf("postepay.it"), setOf("intesasanpaolo.com"), setOf("unicredit.it"), setOf("bancobpm.it"), setOf("mps.it"), setOf("bper.it"),
        setOf("fineco.it"), setOf("n26.com"), setOf("revolut.com"), setOf("hype.it"), setOf("satispay.com"), setOf("ing.it"), setOf("bnl.it"), setOf("mediolanum.it"),
        setOf("amazon.com", "amazon.it", "amazon.de", "amazon.es", "amazon.fr", "amazon.co.uk", "amazon.com.br"), setOf("apple.com", "icloud.com"), setOf("microsoft.com", "live.com", "outlook.com"),
        setOf("google.com", "google.it", "google.de", "google.es", "google.fr"), setOf("netflix.com"), setOf("binance.com"), setOf("coinbase.com"), setOf("inps.it"), setOf("agenziaentrate.gov.it"),
        setOf("dhl.com", "dhl.it", "dhl.de"), setOf("ups.com"), setOf("fedex.com"), setOf("sda.it"), setOf("brt.it"), setOf("gls-italy.com", "gls-group.eu"), setOf("bbva.es"), setOf("caixabank.es"),
        setOf("santander.com", "santander.es"), setOf("sparkasse.de"), setOf("dkb.de"), setOf("commerzbank.de"), setOf("deutsche-bank.de", "db.com"), setOf("bnpparibas.com", "bnpparibas.fr"),
        setOf("societegenerale.fr"), setOf("credit-agricole.fr", "credit-agricole.com"), setOf("itau.com.br"), setOf("bradesco.com.br"), setOf("caixa.gov.br"), setOf("nubank.com.br"),
        setOf("whatsapp.com"), setOf("telegram.org", "t.me", "telegram.me"), setOf("facebook.com", "fb.com"), setOf("instagram.com"),
    )

    private fun labelOf(domain: String) = domain.substringBefore('.')

    /** The brand that [host] looks like but is not (the registered name of the real one), or null. A look-alike is a name one or two letters off, a digit in place of a letter, the brand inside a longer name, or the same name on another ending. */
    fun lookalike(host: String): String? {
        val h = host.lowercase(Locale.ROOT).trimEnd('.')
        if (h.isEmpty() || h.startsWith("[")) return null
        val reg = TgLinkClean.registrable(h)
        if (BRANDS.any { reg in it }) return null
        val regLabel = labelOf(reg)
        val digits = regLabel.replace('0', 'o').replace('1', 'l').replace('3', 'e').replace('5', 's').replace("rn", "m").replace("vv", "w")
        val tokens = h.split('.').flatMap { it.split('-') }
        for (domains in BRANDS) {
            val brand = labelOf(domains.first())
            if (regLabel == brand && brand.length >= 6 || digits == brand && regLabel != digits && brand.length >= 4) return domains.first()
            val tooShort = brand.length < 6 || regLabel.length < 6
            val d = if (tooShort) 99 else distance(regLabel, brand)
            if (d in 1..(if (brand.length >= 9) 2 else 1)) return domains.first()
            // The brand as a word of a longer name: `poste-italiane-verifica.com`, `paypal.secure-login.xyz`.
            if (brand.length >= 5 && regLabel != brand && tokens.dropLast(1).any { it == brand }) return domains.first()
        }
        return null
    }

    // ---- words

    private val PHRASES: List<String> = listOf(
        // English
        "your account has been suspended", "your account will be suspended", "your account will be closed", "verify your account", "confirm your identity", "click the link below", "you have won", "claim your prize",
        "send me the code", "send the code you received", "guaranteed profit", "double your money", "investment opportunity", "crypto giveaway", "recovery phrase", "gift card", "wire transfer", "final notice",
        "unusual activity", "act now", "limited time offer", "your package is on hold", "unpaid toll",
        // Italiano
        "il tuo conto e stato sospeso", "il tuo account e stato sospeso", "conto sospeso", "verifica il tuo account", "verifica i tuoi dati", "aggiorna i tuoi dati", "clicca sul link", "hai vinto", "ritira il premio",
        "inviami il codice", "mandami il codice", "codice ricevuto per sbaglio", "guadagno garantito", "raddoppia", "opportunita di investimento", "lavoro da casa", "pacco in giacenza", "ultimo avviso",
        "attivita sospetta", "accesso non autorizzato", "carta bloccata", "bonifico urgente", "contributo statale", "rimborso in attesa",
        // Deutsch
        "ihr konto wurde gesperrt", "konto verifizieren", "bestatigen sie ihre identitat", "sie haben gewonnen", "senden sie mir den code", "garantierter gewinn", "letzte mahnung", "ungewohnliche aktivitat", "paket wartet",
        // Español
        "su cuenta ha sido suspendida", "tu cuenta ha sido suspendida", "verifica tu cuenta", "confirma tu identidad", "has ganado", "reclama tu premio", "envia el codigo", "ganancia garantizada", "ultimo aviso",
        "actividad inusual", "paquete retenido",
        // Français
        "votre compte a ete suspendu", "verifiez votre compte", "confirmez votre identite", "vous avez gagne", "envoyez-moi le code", "gain garanti", "dernier avis", "activite inhabituelle", "colis en attente",
        // Português
        "sua conta foi suspensa", "verifique sua conta", "confirme sua identidade", "voce ganhou", "me envie o codigo", "lucro garantido", "ultimo aviso", "atividade incomum", "encomenda retida",
    ).map { fold(it) }

    /** How many of the typical phrases of frauds [text] holds (each counted once). */
    fun phraseHits(text: String): Int {
        val t = fold(text)
        return PHRASES.count { it in t }
    }

    private val BRAND_WORDS = setOf("telegram", "whatsapp", "paypal", "binance", "coinbase", "poste", "amazon", "apple", "google", "microsoft", "inps", "agenziaentrate", "banca", "bank", "bnl", "unicredit", "intesa", "revolut", "netflix")
    private val ROLE_WORDS = setOf("support", "supporto", "assistenza", "helpdesk", "official", "ufficiale", "service", "servizio", "team", "security", "sicurezza", "admin", "moderator", "soporte", "assistance", "hilfe")

    /** A name that lays claim to a service ("Telegram Support", "PayPal Assistenza"). */
    fun officialLooking(name: String): Boolean {
        val k = key(name)
        return BRAND_WORDS.any { it in k } && ROLE_WORDS.any { it in k }
    }

    private val URL_IN_TEXT = Regex("(?i)\\b(?:https?://|www\\.)[^\\s<>\"]+")
    private val DOMAINISH = Regex("(?i)^(?:https?://)?(?:www\\.)?([a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.[a-z]{2,})(?:[/?#].*)?$")

    /** Every web address in [text]: the ones the entities mark and the ones only typed. */
    fun urlsIn(text: String, spans: List<TgSpan>): List<String> =
        (spans.mapNotNull { (it.target as? TgTarget.Url)?.url } + URL_IN_TEXT.findAll(text).map { it.value.trimEnd('.', ',', ')', ';') }.map { if (it.startsWith("www.", true)) "https://$it" else it }.toList()).distinct()

    /**
     * Why a message may be a fraud, from what is on the phone alone: the [sender] writes under the name of one of [contacts] (id and name) without being it, or under the name of a
     * service; a link looks like a bank's or a shop's; a link says one address and goes to another; the words are those of a fraud (two phrases, or one and a link).
     */
    fun check(text: String, spans: List<TgSpan>, sender: String?, senderId: Long, contacts: List<Pair<Long, String>>): List<TgScamReason> {
        val out = LinkedHashSet<TgScamReason>()
        if (senderId != 0L && senderId != SERVICE_ID && !sender.isNullOrBlank()) {
            val k = key(sender)
            if (k.length >= 4 && contacts.any { (id, name) -> id != senderId && key(name).let { c -> c.length >= 4 && (c == k || (c.length >= 8 && distance(c, k) == 1)) } }) out += TgScamReason.Imitates
            if (officialLooking(sender)) out += TgScamReason.OfficialName
        }
        val urls = urlsIn(text, spans)
        if (urls.any { TgLinkClean.inspect(it).imitates != null }) out += TgScamReason.BankLink
        spans.forEach { s ->
            val target = (s.target as? TgTarget.Url)?.url ?: return@forEach
            if (s.style != TgStyle.Link || s.start < 0 || s.end > text.length || s.start >= s.end) return@forEach
            val shown = DOMAINISH.matchEntire(text.substring(s.start, s.end).trim())?.groupValues?.get(1) ?: return@forEach
            val real = TgLinkClean.hostOf(target)
            if (real.isNotEmpty() && TgLinkClean.registrable(shown.lowercase(Locale.ROOT)) != TgLinkClean.registrable(real)) out += TgScamReason.LinkMismatch
        }
        val hits = phraseHits(text)
        if (hits >= 2 || hits == 1 && urls.isNotEmpty()) out += TgScamReason.Phrases
        return out.toList()
    }

    /** The service account of Telegram (login codes): never taken for an imitation. */
    const val SERVICE_ID = 777000L
}

// ---- sensitive data (77)

enum class TgSensitive { Iban, Card, Password }

object TgSensitiveData {
    private val IBAN_CANDIDATE = Regex("(?i)(?<![A-Za-z0-9])[A-Z]{2}\\d{2}(?:\\s?[A-Z0-9]{1,4}){3,9}")
    private val CARD_CANDIDATE = Regex("(?<![\\d])(?:\\d[ -]?){12,18}\\d(?![\\d])")
    private val PASSWORD = Regex(
        "(?i)\\b(?:password|passwd|pwd|passcode|passwort|kennwort|contrase(?:ñ|n)a|mot de passe|senha|parola d'ordine|seed phrase|recovery phrase|frase di recupero|frase segreta|chiave privata|private key)" +
            "\\b\\s*(?:[:=]|\\bis\\b|(?<!\\p{L})[èé](?!\\p{L})|\\bist\\b|\\bes\\b|\\best\\b)\\s*\\S+",
    )
    private val PIN = Regex("(?i)\\b(?:pin|cvv2?|cvc)\\b\\s*[:=]?\\s*\\d{3,8}\\b")

    /** Whether the IBAN in [s] (letters, digits, no spaces) has the right length and passes the check of the two digits (mod 97). */
    fun ibanValid(s: String): Boolean {
        val t = s.uppercase(Locale.ROOT)
        if (t.length !in 15..34 || !t.take(2).all { it in 'A'..'Z' } || !t.substring(2, 4).all { it.isDigit() } || !t.all { it in 'A'..'Z' || it in '0'..'9' }) return false
        var rest = 0
        (t.substring(4) + t.substring(0, 4)).forEach { c -> rest = (if (c.isDigit()) rest * 10 + (c - '0') else (rest * 100 + (c - 'A' + 10))) % 97 }
        return rest == 1
    }

    /** The Luhn check of the digits of a card number. */
    fun luhn(digits: String): Boolean {
        if (digits.length !in 13..19 || digits.all { it == digits[0] }) return false
        var sum = 0
        digits.reversed().forEachIndexed { i, c -> var d = c - '0'; if (i % 2 == 1) { d *= 2; if (d > 9) d -= 9 }; sum += d }
        return sum % 10 == 0
    }

    /** What kind of secret [text] seems to hold. The values themselves are never returned or kept. */
    fun find(text: String): Set<TgSensitive> {
        val out = LinkedHashSet<TgSensitive>()
        IBAN_CANDIDATE.findAll(text).forEach { m ->
            val s = m.value.filter { !it.isWhitespace() }
            for (n in minOf(34, s.length) downTo 15) if (ibanValid(s.take(n))) { out += TgSensitive.Iban; return@forEach }
        }
        if (CARD_CANDIDATE.findAll(text).any { luhn(it.value.filter(Char::isDigit)) }) out += TgSensitive.Card
        if (PASSWORD.containsMatchIn(text) || PIN.containsMatchIn(text)) out += TgSensitive.Password
        return out
    }
}

// ---- a code in the clipboard (78)

object TgCodeText {
    private val DIGITS = Regex("(?<!\\d)\\d{4,8}(?!\\d)")
    private val WORDS = listOf("code", "codice", "codigo", "kod", "otp", "pin", "password", "verification", "verifica", "verificacion", "verifizierung", "verificacao", "login", "accesso", "anmeldung", "connexion", "acceso", "einmal", "one-time", "monouso")

    /** Whether [text] is a code the person is to type somewhere (a few digits alone, or digits in a line that says it is a code); a longer text with a number in it is not. */
    fun isCode(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > 300) return false
        if (Regex("^[0-9][0-9 -]{2,10}[0-9]$").matches(t) && t.count(Char::isDigit) in 4..8) return true
        val f = TgScam.fold(t)
        return DIGITS.containsMatchIn(t) && WORDS.any { it in f }
    }
}

// ---- the card of a stranger (75)

enum class TgRiskLevel { Low, Medium, High }

/**
 * What Telegram itself says about a person who is not a contact, and what the phone knows: the marks "scam" and "fake" of Telegram, the month and year the account was made and the
 * country of its number (given with the offer to report it), when the name and the photo were changed last, the groups in common, the first message here. Nothing is sent anywhere.
 */
data class TgRisk(
    val scam: Boolean = false, val fake: Boolean = false, val restricted: Boolean = false, val canReport: Boolean = false, val inCommon: Int = 0,
    val regYear: Int = 0, val regMonth: Int = 0, val country: String = "", val nameChanged: Int = 0, val photoChanged: Int = 0, val firstMessage: Int = 0,
) {
    /** Months since the account was made, or -1 when Telegram did not say. */
    fun ageMonths(year: Int, month: Int): Int = if (regYear <= 0) -1 else (year - regYear) * 12 + (month - regMonth)

    /** A mark of Telegram is enough for High; else points: no group in common, an account made lately, a name changed lately, a report offered, a restriction. */
    fun level(nowSeconds: Long): TgRiskLevel {
        if (scam || fake) return TgRiskLevel.High
        val now = java.time.Instant.ofEpochSecond(nowSeconds).atZone(java.time.ZoneOffset.UTC)
        val age = ageMonths(now.year, now.monthValue)
        var points = 0
        if (inCommon == 0) points++
        if (age in 0..3) points += 2 else if (age in 4..12) points++
        if (nameChanged > 0 && nowSeconds - nameChanged < 30 * 86_400L) points++
        if (canReport) points++
        if (restricted) points++
        return when { points >= 3 -> TgRiskLevel.High; points >= 1 -> TgRiskLevel.Medium; else -> TgRiskLevel.Low }
    }
}
