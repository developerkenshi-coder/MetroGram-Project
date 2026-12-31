package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.security.TgKey
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

/** Where an access went wrong, in words the screen can say. */
sealed interface TgError {
    data object InvalidPhone : TgError
    data object WrongCode : TgError
    data object CodeExpired : TgError
    data object WrongPassword : TgError
    data class FloodWait(val seconds: Int) : TgError

    /** Telegram says the account may not do this here (the [code] it gave, e.g. CHAT_ADMIN_REQUIRED: no name or text of anyone in it). */
    data class Forbidden(val code: String) : TgError

    /** Telegram refused with an error that has no words of its own here: its [code], what it said ([detail], letters only, no content of anyone) and the call that failed ([where], empty when not known). */
    data class Rejected(val code: Int, val detail: String, val where: String = "") : TgError

    /** The person does not take part in what was asked (privacy of the other side, the group is full). */
    data object Privacy : TgError

    /** The link of invitation is wrong, expired or revoked; or the name is taken or not valid. */
    data object BadLink : TgError

    /** The chat cannot be pinned: [max] are pinned already (0 when Telegram refused without saying how many). */
    data class PinLimit(val max: Int) : TgError
    data object Other : TgError

    /** Telegram does this only for Premium accounts. */
    data object NeedsPremium : TgError

    /** A count Telegram limits (folders, links, groups, stories…): Premium raises most of them. */
    data object Limit : TgError
}

/** Where the code went: [via] is one of the `CODE_*` constants. */
data class TgCodeInfo(val phone: String, val via: Int, val length: Int, val timeout: Int, val canResend: Boolean)

/** The step of the access, as the screen shows it. Each step that asks something carries the [error] of the last try. */
sealed interface TgAuth {
    /** No api_id or api_hash in the build: nothing was started. */
    data object MissingKeys : TgAuth

    /** The key of the database cannot be kept (the Keystore failed): nothing was started. */
    data object NoKeystore : TgAuth

    /** TDLib refused to start (the database could not be opened). */
    data object Failed : TgAuth
    data object Starting : TgAuth
    data class Phone(val error: TgError? = null) : TgAuth
    data class Code(val info: TgCodeInfo, val error: TgError? = null) : TgAuth
    data class Password(val hint: String, val error: TgError? = null) : TgAuth
    data class Register(val terms: String, val error: TgError? = null) : TgAuth
    data class Qr(val link: String) : TgAuth

    /** Telegram asks for an e-mail address to send the login code to, and then for the code that came there ([pattern] is the address with its middle hidden). */
    data class Email(val error: TgError? = null) : TgAuth
    data class EmailCode(val pattern: String, val length: Int, val error: TgError? = null) : TgAuth

    /** A step this app does not do yet (a purchase, an Apple or Google sign-in): the account must be opened with another Telegram app first. */
    data object Unsupported : TgAuth
    data class Ready(val name: String?) : TgAuth
    data object LoggingOut : TgAuth
    data object Closed : TgAuth

    fun withError(e: TgError?): TgAuth = when (this) {
        is Phone -> copy(error = e)
        is Code -> copy(error = e)
        is Password -> copy(error = e)
        is Register -> copy(error = e)
        is Email -> copy(error = e)
        is EmailCode -> copy(error = e)
        else -> this
    }
}

const val CODE_APP = 0
const val CODE_SMS = 1
const val CODE_CALL = 2
const val CODE_OTHER = 3

/** The parameters TDLib is started with (see [TgSession]). */
class TgParams(val apiId: Int, val apiHash: String, val databaseDir: String, val filesDir: String, val language: String, val deviceModel: String, val systemVersion: String, val appVersion: String)

/**
 * One TDLib client and its authorization, from the parameters to "ready" and the exit. The client is made after [before] ends (the one before it, still closing,
 * holds the lock of the database) and lives until [close] or a log out. The text of messages, numbers and codes never leave the screen: nothing here logs.
 */
class TgSession(
    private val scope: CoroutineScope,
    private val params: TgParams,
    private val key: TgKey?,
    private val wipe: () -> Unit,
    private val gateway: () -> TdGateway,
    private val before: Job? = null,
    auto: () -> TgAuto = { TgAuto.Tap },
    wifi: () -> Boolean = { false },
    /** Called once, before the first update can come: where whoever listens ([observe]) registers, so that no update is missed. */
    attach: (TgSession) -> Unit = {},
    /** What the app keeps on this phone about the organization of chats (see [TgLocal]). */
    local: TgLocal = TgLocal(),
    box: TgMediaBox = TgMediaBox(),
    net: (() -> TgNet)? = null,
    charging: () -> Boolean = { false },
    rich: TgRich = TgRich(),
    /** An account that is only listened to for its notifications: it loads no chat list and leaves alone what belongs to the open account (Premium). */
    private val quiet: Boolean = false,
) {
    /** The account was switched away from: the screen that still shows it must not take what is meant for the next one. */
    @Volatile var retired = false

    private val _state = MutableStateFlow<TgAuth>(
        when {
            params.apiId <= 0 || params.apiHash.isBlank() -> TgAuth.MissingKeys
            key == null -> TgAuth.NoKeystore
            else -> TgAuth.Starting
        },
    )
    val state: StateFlow<TgAuth> = _state.asStateFlow()

    private val _waitingForNetwork = MutableStateFlow(false)

    /** TDLib has no connection (it keeps trying): the screen says so, since no step fails because of it. */
    val waitingForNetwork: StateFlow<Boolean> = _waitingForNetwork.asStateFlow()

    private val _connecting = MutableStateFlow(false)

    /** TDLib reaches for Telegram (connecting, or through a proxy) and is not there yet: the screen says "connecting". */
    val connecting: StateFlow<Boolean> = _connecting.asStateFlow()

    /** What the connection did and which calls failed, without any content (idea 96). */
    val diag = TgDiag()

    /** The chats and the conversation of the account: fed by every update that comes, asked through the client. */
    val store = TgStore(scope, { f -> (client?.send(f) ?: TdApi.Error(500, "no client")).also { if (it is TdApi.Error) diag.error(f.javaClass.simpleName, it.code, it.message) } }, auto = auto, wifi = wifi, local = local, box = box, net = net ?: { if (wifi()) TgNet.Wifi else TgNet.Mobile }, charging = charging, rich = rich)

    /** The timeline, searches by type and person, and the topics of forums. */
    val organize = TgOrganize(store)
    val conv = TgConvTools(store)
    val lists = TgListTools(store)
    val notify = TgNotifyTools(store)
    val files = TgMediaTools(store)
    val groups = TgGroupTools(store)
    val bots = TgBotTools(store)
    val folders = TgFolderTools(store)
    val plus = TgAccountPlus(store)
    val extra = TgExtra(store)
    val big = TgBig(store)

    /** Information, members, links and the making of groups and channels. */
    val info = TgInfo(store)
    val admin = TgAdmin(store)

    /** The export of a chat to a file (idea 64). */
    val export = TgExport(store)

    /** The search through all the chats (idea 54). */
    val searchAll = TgSearchAll(store)

    /** Devices, two steps, privacy, blocked people, proxies and space. */
    val account = TgAccount(store)

    /** Contacts and favorites, the own profile and the birthdays of the contacts. */
    val people = TgPeople(store)
    val profile = TgProfile(store)
    val birthdays = TgBirthdays(store)

    /** Secret chats. */
    val secret = TgSecret(store)

    /** Translation, polls, stickers, GIFs, emoji, bots, live locations and the posts to read offline. */
    val content = TgContent(store)

    /** What internal links of Telegram (sets of stickers, proxies, phone numbers) lead to. */
    val links = TgLinkTools(store, content, conv)

    private val done: CompletableJob = Job()

    /** Ends when the client is closed and the database free. */
    val closed: Job get() = done

    /** A message of Telegram that must be shown in a window, and new terms of service to accept (see [TgNotices]). */
    val serviceNotice = MutableStateFlow<TdApi.UpdateServiceNotification?>(null)
    val terms = MutableStateFlow<TdApi.UpdateTermsOfService?>(null)

    private var client: TdGateway? = null
    private var collecting: Job? = null
    private val observers = java.util.concurrent.CopyOnWriteArrayList<(TdApi.Object) -> Unit>()

    /** [f] sees every update after the store did (notifications, the number for the tile, shortcuts); it must not block. */
    fun observe(f: (TdApi.Object) -> Unit) { observers += f }

    init {
        observe(extra::onUpdate)
        if (!quiet) TgPremium.reset()
        store.quiet = quiet
        attach(this)
        if (_state.value == TgAuth.Starting) {
            scope.launch {
                before?.join()
                if (_state.value == TgAuth.Closed) return@launch
                if (key!!.fresh) wipe()
                val g = gateway().also { client = it }
                collecting = coroutineContext[Job]
                g.updates.collect(::onUpdate)
            }
        } else done.complete()
    }

    private fun onUpdate(update: TdApi.Object) {
        diag.onUpdate(update)
        store.onUpdate(update)
        big.onUpdate(update)
        // An observer that fails must not stop the updates of the account.
        observers.forEach { runCatching { it(update) } }
        when (update) {
            is TdApi.UpdateAuthorizationState -> onAuthorization(update.authorizationState)
            is TdApi.UpdateServiceNotification -> serviceNotice.value = update
            is TdApi.UpdateTermsOfService -> terms.value = update
            is TdApi.UpdateConnectionState -> {
                _waitingForNetwork.value = update.state is TdApi.ConnectionStateWaitingForNetwork
                _connecting.value = update.state is TdApi.ConnectionStateConnecting || update.state is TdApi.ConnectionStateConnectingToProxy
            }
        }
    }

    private fun onAuthorization(s: TdApi.AuthorizationState) {
        when (s) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> scope.launch {
                val r = client?.send(
                    TdApi.SetTdlibParameters(
                        false, params.databaseDir, params.filesDir, key!!.bytes, true, true, true, true,
                        params.apiId, params.apiHash, params.language, params.deviceModel, params.systemVersion, params.appVersion,
                    ),
                )
                if (r is TdApi.Error) _state.value = TgAuth.Failed
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> _state.value = TgAuth.Phone()
            is TdApi.AuthorizationStateWaitCode -> _state.value = TgAuth.Code(codeInfo(s.codeInfo))
            is TdApi.AuthorizationStateWaitPassword -> _state.value = TgAuth.Password(s.passwordHint.orEmpty())
            is TdApi.AuthorizationStateWaitRegistration -> _state.value = TgAuth.Register(s.termsOfService?.text?.text.orEmpty())
            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> _state.value = TgAuth.Qr(s.link)
            is TdApi.AuthorizationStateWaitEmailAddress -> _state.value = TgAuth.Email()
            is TdApi.AuthorizationStateWaitEmailCode -> _state.value = TgAuth.EmailCode(s.codeInfo?.emailAddressPattern.orEmpty(), s.codeInfo?.length ?: 0)
            is TdApi.AuthorizationStateReady -> {
                _state.value = TgAuth.Ready(null)
                if (!quiet) store.start()
                scope.launch {
                    val me = client?.send(TdApi.GetMe()) as? TdApi.User ?: return@launch
                    _state.update { if (it is TgAuth.Ready) TgAuth.Ready(listOf(me.firstName, me.lastName).filter { n -> n.isNotBlank() }.joinToString(" ")) else it }
                }
            }
            is TdApi.AuthorizationStateLoggingOut, is TdApi.AuthorizationStateClosing -> if (_state.value != TgAuth.Closed) _state.value = TgAuth.LoggingOut
            is TdApi.AuthorizationStateClosed -> { _state.value = TgAuth.Closed; done.complete(); collecting?.cancel() }
            else -> _state.value = TgAuth.Unsupported
        }
    }

    private fun codeInfo(i: TdApi.AuthenticationCodeInfo): TgCodeInfo {
        val (via, length) = when (val t = i.type) {
            is TdApi.AuthenticationCodeTypeTelegramMessage -> CODE_APP to t.length
            is TdApi.AuthenticationCodeTypeSms -> CODE_SMS to t.length
            is TdApi.AuthenticationCodeTypeCall -> CODE_CALL to t.length
            else -> CODE_OTHER to 0
        }
        return TgCodeInfo(i.phoneNumber.orEmpty(), via, length, i.timeout, i.nextType != null)
    }

    /** Sends a step; an error stays on the step that asked, a success changes the step by itself through an update. */
    private fun request(f: TdApi.Function<*>) {
        val g = client ?: return
        scope.launch {
            val r = g.send(f)
            if (r is TdApi.Error) _state.update { it.withError(TgErrors.of(r)) }
        }
    }

    /** "+39" for the country (ISO code, from the SIM or the network) of the phone, with the list of countries of TDLib; null when unknown. */
    suspend fun callingPrefix(iso: String): String? =
        (client?.send(TdApi.GetCountries()) as? TdApi.Countries)?.let { countryPrefix(it.countries, iso) }

    fun submitPhone(raw: String) {
        val phone = normalizePhone(raw)
        if (phone == null) _state.update { it.withError(TgError.InvalidPhone) } else request(TdApi.SetAuthenticationPhoneNumber(phone, null))
    }

    fun submitCode(code: String) = request(TdApi.CheckAuthenticationCode(code.filter { it.isDigit() }))
    fun submitPassword(password: String) = request(TdApi.CheckAuthenticationPassword(password))
    fun register(first: String, last: String) = request(TdApi.RegisterUser(first.trim(), last.trim(), false))
    fun resendCode() = request(TdApi.ResendAuthenticationCode(TdApi.ResendCodeReasonUserRequest()))
    fun submitEmail(address: String) = request(TdApi.SetAuthenticationEmailAddress(address.trim()))
    fun submitEmailCode(code: String) = request(TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(code.filter { it.isDigit() })))
    fun resendEmailCode() = request(TdApi.ResendAuthenticationCode(TdApi.ResendCodeReasonUserRequest()))
    fun requestQr() = request(TdApi.RequestQrCodeAuthentication(LongArray(0)))

    /** The step "number", from the QR or the code that did not come: TDLib takes a new number in every step that waits for the person. */
    fun backToPhone() { _state.value = TgAuth.Phone() }

    /** Ends the access of this phone at Telegram and wipes what TDLib kept; the client closes by itself after it. */
    fun logOut() {
        // A live location still running is ended first (a few seconds at most): after the exit nothing could update or end it.
        if (content.liveNow().isEmpty()) request(TdApi.LogOut())
        else scope.launch { withTimeoutOrNull(4_000) { content.stopAllLive() }; request(TdApi.LogOut()) }
    }

    /** Closes the client (the screen is gone): the database is unlocked when [closed] ends. */
    fun close() {
        val g = client
        // Closed at once for whoever asks for a session next; that one waits for [closed] before it opens the database.
        _state.value = TgAuth.Closed
        // With no client yet, the one before may still hold the database of the next: wait for it too.
        if (g != null) g.close() else before?.invokeOnCompletion { done.complete() } ?: done.complete()
    }
}

object TgErrors {
    private val retryAfter = Regex("""(?:retry after|FLOOD_WAIT_)\s*(\d+)""", RegexOption.IGNORE_CASE)

    private val limits = Regex("DIALOG_FILTERS_TOO_MUCH|FILTER_INCLUDE_TOO_MUCH|CHATLISTS_TOO_MUCH|INVITES_TOO_MUCH|(?<![A-Z_])CHANNELS_TOO_MUCH|CHANNELS_ADMIN_PUBLIC_TOO_MUCH|STORIES_TOO_MUCH|STORY_SEND_FLOOD", RegexOption.IGNORE_CASE)

    fun of(e: TdApi.Error, where: String = ""): TgError {
        val m = e.message.orEmpty()
        retryAfter.find(m)?.let { return TgError.FloodWait(it.groupValues[1].toInt()) }
        if (limits.containsMatchIn(m)) return TgError.Limit
        if (m.contains("PREMIUM", true)) return TgError.NeedsPremium
        return when {
            e.code == 429 || m.contains("FLOOD", true) -> TgError.FloodWait(0)
            m.contains("PHONE_NUMBER_INVALID", true) || m.contains("PHONE_NUMBER_BANNED", true) -> TgError.InvalidPhone
            m.contains("PHONE_CODE_EXPIRED", true) || m.contains("AUTH_TOKEN", true) -> TgError.CodeExpired
            m.contains("PHONE_CODE_INVALID", true) || m.contains("PHONE_CODE_EMPTY", true) -> TgError.WrongCode
            m.contains("PASSWORD_HASH_INVALID", true) || m.contains("PASSWORD_EMPTY", true) -> TgError.WrongPassword
            m.contains("PINNED_DIALOGS_TOO_MUCH", true) || m.contains("PINNED_TOO_MUCH", true) -> TgError.PinLimit(0)
            m.contains("INVITE_HASH", true) || m.contains("USERNAME_OCCUPIED", true) || m.contains("USERNAME_INVALID", true) -> TgError.BadLink
            m.contains("USER_PRIVACY", true) || m.contains("USER_NOT_MUTUAL", true) || m.contains("USERS_TOO_MUCH", true) || m.contains("USER_CHANNELS_TOO_MUCH", true) -> TgError.Privacy
            code403(e, m) -> TgError.Forbidden(m.take(60).filter { it.isLetterOrDigit() || it == '_' || it == ' ' })
            else -> TgError.Rejected(e.code, m.take(80).filter { it.isLetterOrDigit() || it == '_' || it == ' ' || it == '.' || it == ':' }.trim(), where)
        }
    }
}

private val forbidden = listOf("FORBIDDEN", "ADMIN_REQUIRED", "RIGHT", "NOT_PARTICIPANT", "BANNED", "RESTRICTED", "CHANNEL_PRIVATE", "not enough rights", "PROTECTED", "FORWARDS", "PEER_ID_INVALID", "CHAT_SEND")

private fun code403(e: TdApi.Error, m: String) = e.code == 403 || forbidden.any { m.contains(it, true) }

/** The first calling code of the country with this ISO code (any case), as "+39"; null when the country or its code is not in the list. */
fun countryPrefix(countries: Array<TdApi.CountryInfo>, iso: String): String? =
    countries.firstOrNull { it.countryCode.equals(iso.trim(), true) }?.callingCodes?.firstOrNull { it.isNotEmpty() }?.let { "+$it" }

/** "+39 333-123 4567" as "+393331234567"; null when it is not a number with a prefix (a + and 6 to 15 digits). */
fun normalizePhone(raw: String): String? {
    val t = raw.trim()
    val digits = t.filter { it.isDigit() }
    return if (t.startsWith("+") && digits.length in 6..15 && t.all { it.isDigit() || it in "+ -()." }) "+$digits" else null
}
