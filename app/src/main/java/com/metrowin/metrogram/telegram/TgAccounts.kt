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

/** One account of the phone: its [slot] (the number that names its database and its key) and the [name] it had when it was last open (empty while it has not signed in). */
data class TgSlot(val slot: Int, val name: String)

/** The accounts of this phone and which one is open (idea 37). */
data class TgAccountsData(val active: Int = 0, val slots: List<TgSlot> = listOf(TgSlot(0, "")))

/**
 * The list of accounts, kept sealed by the Keystore (the names are the person's own data). Every account has a database and a key of its own: slot 0 is the one the app always had
 * (`tdlib`, `tdlib.key`), so nobody who has one account sees any change; the others are `tdlib-N` and `tdlib-N.key`. A file that cannot be read counts as one account, slot 0.
 */
class TgAccountBook(private val file: File? = null, crypt: Crypt? = null) {
    private val sealed = if (file != null && crypt != null) AtomicEncryptedFile(file, crypt) else null
    private val state = MutableStateFlow(runCatching { fromJson(sealed?.read()!!) }.getOrDefault(TgAccountsData()))
    val data: StateFlow<TgAccountsData> = state.asStateFlow()

    fun active(): Int = state.value.active
    fun slots(): List<TgSlot> = state.value.slots

    @Synchronized
    private fun put(next: TgAccountsData) {
        if (next == state.value) return
        state.value = next
        sealed?.write(toJson(next))
    }

    /** Remembers the [name] of the account in [slot] (shown in the list of accounts). */
    @Synchronized
    fun setName(slot: Int, name: String) { put(state.value.let { d -> d.copy(slots = d.slots.map { if (it.slot == slot) it.copy(name = name.take(80)) else it }) }) }

    /** Opens the place of a new account (the lowest number not in use) and makes it the open one; null when [MAX] accounts are there. */
    @Synchronized
    fun add(): Int? {
        val d = state.value
        if (d.slots.size >= MAX) return null
        val slot = generateSequence(0) { it + 1 }.first { n -> d.slots.none { it.slot == n } }
        put(TgAccountsData(slot, (d.slots + TgSlot(slot, "")).sortedBy { it.slot }))
        return slot
    }

    /** Makes the account in [slot] the open one; false when there is none. */
    @Synchronized
    fun activate(slot: Int): Boolean {
        val d = state.value
        if (d.slots.none { it.slot == slot }) return false
        put(d.copy(active = slot))
        return true
    }

    /** Takes the account in [slot] away; if it was the open one, the first of the others opens. With no other left the list is back to the one empty slot 0. */
    @Synchronized
    fun remove(slot: Int) {
        val d = state.value
        val left = d.slots.filter { it.slot != slot }
        put(if (left.isEmpty()) TgAccountsData() else TgAccountsData(if (d.active == slot) left.first().slot else d.active, left))
    }

    /** Everything is forgotten, the file too. */
    @Synchronized
    fun wipe() {
        state.value = TgAccountsData()
        file?.delete()
    }

    private fun toJson(d: TgAccountsData) = JSONObject().put("v", 1).put("active", d.active).put("slots", JSONArray().also { a -> d.slots.forEach { a.put(JSONObject().put("s", it.slot).put("n", it.name)) } }).toString()

    private fun fromJson(t: String): TgAccountsData = JSONObject(t).let { j ->
        require(j.optInt("v") == 1)
        val a = j.getJSONArray("slots")
        val slots = (0 until a.length()).map { a.getJSONObject(it).let { o -> TgSlot(o.getInt("s"), o.optString("n")) } }.ifEmpty { listOf(TgSlot(0, "")) }
        TgAccountsData(j.optInt("active").takeIf { n -> slots.any { it.slot == n } } ?: slots.first().slot, slots)
    }

    companion object {
        const val MAX = 3

        /** The folder of the database of an account, inside [root] (the no-backup folder of the app). */
        fun dir(root: File, slot: Int) = File(root, if (slot == 0) "tdlib" else "tdlib-$slot")
        fun keyFile(root: File, slot: Int) = File(root, if (slot == 0) "tdlib.key" else "tdlib-$slot.key")

        /** Deletes the database and the key of an account (what is left of it on this phone). */
        fun erase(root: File, slot: Int) {
            dir(root, slot).deleteRecursively()
            keyFile(root, slot).delete()
            File(root, keyFile(root, slot).name + ".tmp").delete()
        }

        /** Deletes the databases and keys of accounts the list does not know (a crash between two steps left them): nothing of a closed account stays on the phone. */
        fun sweep(root: File, known: List<TgSlot>) {
            val keep = known.map { it.slot }.toSet()
            root.listFiles()?.forEach { f ->
                val n = Regex("tdlib-(\\d+)(\\.key(\\.tmp)?)?").matchEntire(f.name)?.groupValues?.get(1)?.toIntOrNull() ?: return@forEach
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
