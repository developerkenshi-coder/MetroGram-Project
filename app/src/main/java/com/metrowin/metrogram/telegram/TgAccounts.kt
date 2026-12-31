package com.metrowin.metrogram.telegram

import android.content.Context
import com.metrowin.metrogram.security.AtomicEncryptedFile
import com.metrowin.metrogram.security.Crypt
import com.metrowin.metrogram.security.KeystoreCrypt
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One account of the phone: its [slot] (the number that names its database and its key), the [name] it had when it was last open and whether it is [signedIn]. */
data class TgSlot(val slot: Int, val name: String, val signedIn: Boolean = false)

/** The accounts of this phone, which one is open (idea 37) and which one was open before a new one was added ([back], -1 when none). */
data class TgAccountsData(val active: Int = 0, val slots: List<TgSlot> = listOf(TgSlot(0, "")), val back: Int = -1) {
    fun of(slot: Int): TgSlot? = slots.firstOrNull { it.slot == slot }

    /** Where the person goes back to from the sign in of the open account: the one they came from, or any other signed in one. Null when the open one is signed in or is the only one. */
    fun returnSlot(): Int? = if (of(active)?.signedIn == true) null
    else (of(back)?.takeIf { it.signedIn && it.slot != active } ?: slots.firstOrNull { it.signedIn && it.slot != active })?.slot
}

/**
 * The list of accounts, kept sealed by the Keystore (the names are the person's own data). Every account has a database and a key of its own: slot 0 is the one the app always had
 * (`tdlib`, `tdlib.key`), so nobody who has one account sees any change; the others are `tdlib-N` and `tdlib-N.key`. A file that cannot be read counts as one account, slot 0.
 */
class TgAccountBook(private val file: File? = null, crypt: Crypt? = null) {
    private val sealed = if (file != null && crypt != null) AtomicEncryptedFile(file, crypt, keepPrevious = true) else null
    private val kept = runCatching { fromJson(sealed?.read()!!) }.getOrNull()

    /** The list is on disk and cannot be read: what other accounts left must not be swept away as unknown. */
    val unreadable = kept == null && sealed?.exists() == true
    private val state = MutableStateFlow(kept ?: TgAccountsData())
    val data: StateFlow<TgAccountsData> = state.asStateFlow()

    fun active(): Int = state.value.active
    fun slots(): List<TgSlot> = state.value.slots

    @Synchronized
    private fun put(next: TgAccountsData) {
        if (next == state.value) return
        state.value = next
        sealed?.write(toJson(next))
    }

    private fun change(slot: Int, with: (TgSlot) -> TgSlot) { val d = state.value; put(d.copy(slots = d.slots.map { if (it.slot == slot) with(it) else it })) }

    /** Remembers the [name] of the account in [slot] (shown in the list of accounts). */
    @Synchronized
    fun setName(slot: Int, name: String) = change(slot) { it.copy(name = name.take(80)) }

    @Synchronized
    fun setSignedIn(slot: Int, signedIn: Boolean) = change(slot) { it.copy(signedIn = signedIn) }

    /** Opens the place of a new account (the lowest number not in use) and makes it the open one; null when [MAX] accounts are there. */
    @Synchronized
    fun add(): Int? {
        val d = state.value
        if (d.slots.size >= MAX) return null
        val slot = generateSequence(0) { it + 1 }.first { n -> d.of(n) == null }
        put(TgAccountsData(slot, (d.slots + TgSlot(slot, "")).sortedBy { it.slot }, d.active))
        return slot
    }

    /** Makes the account in [slot] the open one; false when there is none. */
    @Synchronized
    fun activate(slot: Int): Boolean {
        val d = state.value
        if (d.of(slot) == null) return false
        put(d.copy(active = slot))
        return true
    }

    /** Takes the account in [slot] away; if it was the open one, a signed in one opens. With no other left the list is back to the one empty slot 0. */
    @Synchronized
    fun remove(slot: Int) {
        val d = state.value
        val left = d.slots.filter { it.slot != slot }
        if (left.isEmpty()) return put(TgAccountsData())
        val next = if (d.active != slot) d.active else (left.firstOrNull { it.slot == d.back && it.signedIn } ?: left.firstOrNull { it.signedIn } ?: left.first()).slot
        put(TgAccountsData(next, left, d.back.takeIf { it != slot } ?: -1))
    }

    /** Everything is forgotten, the file too. */
    @Synchronized
    fun wipe() {
        state.value = TgAccountsData()
        sealed?.delete() ?: file?.delete()
    }

    private fun toJson(d: TgAccountsData) = JSONObject().put("v", 1).put("active", d.active).put("back", d.back).put("slots", JSONArray().also { a -> d.slots.forEach { a.put(JSONObject().put("s", it.slot).put("n", it.name).put("in", it.signedIn)) } }).toString()

    private fun fromJson(t: String): TgAccountsData = JSONObject(t).let { j ->
        require(j.optInt("v") == 1)
        val a = j.getJSONArray("slots")
        val active = j.optInt("active")
        // A list written before "in" was kept: an account with a name, or one that is not open (an unfinished one was dropped when left), had signed in.
        val slots = (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getInt("s").let { n -> TgSlot(n, o.optString("n"), o.optBoolean("in", o.optString("n").isNotBlank() || n != active)) } } }.ifEmpty { listOf(TgSlot(0, "")) }
        TgAccountsData(active.takeIf { n -> slots.any { it.slot == n } } ?: slots.first().slot, slots, j.optInt("back", -1))
    }

    companion object {
        const val MAX = 3

        /** The folder of the database of an account, inside [root] (the no-backup folder of the app). */
        fun dir(root: File, slot: Int) = File(root, if (slot == 0) "tdlib" else "tdlib-$slot")
        fun keyFile(root: File, slot: Int) = File(root, if (slot == 0) "tdlib.key" else "tdlib-$slot.key")

        /** The name of a file of the app's own data for one account: slot 0 keeps the old name, the others add their number. */
        fun dataName(name: String, slot: Int) = if (slot == 0) name else name.replace(".dat", "-$slot.dat")

        /** The file of the app's own data (notes, media, statistics...) of the open account. */
        fun dataFile(context: Context, name: String) = File(context.applicationContext.noBackupFilesDir, dataName(name, of(context).active()))

        private val DATA = listOf("local", "media", "activity", "rich")

        /** Deletes what the app itself kept of an account, with the copies beside each file. */
        fun eraseData(root: File, slot: Int) {
            val names = DATA.map { dataName("$it.dat", slot) }
            root.listFiles()?.forEach { f -> if (names.any { f.name == it || f.name.startsWith("$it.") }) f.delete() }
        }

        /** Deletes the database, the key and the data of an account (what is left of it on this phone). */
        fun erase(root: File, slot: Int) {
            dir(root, slot).deleteRecursively()
            keyFile(root, slot).delete()
            File(root, keyFile(root, slot).name + ".tmp").delete()
            eraseData(root, slot)
        }

        /** Deletes what is left of accounts the list does not know (a crash between two steps left them): nothing of a closed account stays on the phone. */
        fun sweep(root: File, known: List<TgSlot>) {
            val keep = known.map { it.slot }.toSet()
            val other = Regex("(?:tdlib-(\\d+)(?:\\.key(?:\\.tmp)?)?|(?:${DATA.joinToString("|")})-(\\d+)\\.dat(?:\\..*)?)")
            root.listFiles()?.forEach { f ->
                val n = other.matchEntire(f.name)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }?.toIntOrNull() ?: return@forEach
                if (n !in keep) f.deleteRecursively()
            }
        }

        @Volatile private var made: TgAccountBook? = null
        @Volatile internal var make: (Context) -> TgAccountBook = { TgAccountBook(File(it.applicationContext.noBackupFilesDir, FILE), KeystoreCrypt) }
        const val FILE = "accounts.dat"

        fun of(context: Context): TgAccountBook = made ?: synchronized(this) { made ?: make(context).also { made = it } }
        internal fun reset(with: ((Context) -> TgAccountBook)? = null) { synchronized(this) { made = null; if (with != null) make = with } }
    }
}
