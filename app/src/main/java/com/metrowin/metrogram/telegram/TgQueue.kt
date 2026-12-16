package com.metrowin.metrogram.telegram

enum class TgTState { Waiting, Running, Paused, Done, Failed }

/** One download of the queue. [priority] is 1..32 (the scale of TDLib); [smart] ones start only when the phone is on Wi-Fi and charging. [got] is how much is down. */
data class TgTransfer(
    val fileId: Int, val chatId: Long, val name: String, val size: Long, val priority: Int, val state: TgTState, val got: Long = 0, val smart: Boolean = false,
)

/**
 * The line of the big downloads: at most [slots] run together, the others wait by priority (then by who came first). A download can be paused (TDLib keeps the part already down)
 * and resumed, and its priority raised or lowered. Pure logic: the store sends to TDLib what [next] says to start. Not thread safe: the store calls it under its own lock.
 */
class TgQueue(private val slots: Int = 8) {
    private val items = LinkedHashMap<Int, TgTransfer>()

    /** Everything the page shows: the running first, then the waiting by priority, then the paused and the failed, then the last few that are done. */
    fun list(): List<TgTransfer> {
        val order = items.keys.toList()
        val rank = { t: TgTransfer -> when (t.state) { TgTState.Running -> 0; TgTState.Waiting -> 1; TgTState.Paused -> 2; TgTState.Failed -> 3; TgTState.Done -> 4 } }
        return items.values.sortedWith(compareBy<TgTransfer> { rank(it) }.thenByDescending { if (it.state == TgTState.Waiting) it.priority else 0 }.thenBy { order.indexOf(it.fileId) })
    }

    fun get(id: Int): TgTransfer? = items[id]

    /** Puts a download in the line (or raises the priority of one already there and sets it waiting again if it was paused, failed or done without the file). */
    fun add(t: TgTransfer) {
        val old = items[id(t)]
        items[id(t)] = if (old == null || old.state == TgTState.Done) t else old.copy(priority = maxOf(old.priority, t.priority), state = if (old.state == TgTState.Running) old.state else TgTState.Waiting, smart = old.smart && t.smart)
        trimDone()
    }

    /** A download that starts at once, out of turn (a touch of the person): it runs beside the others and counts as one of them. */
    fun startNow(t: TgTransfer) { items[t.fileId] = t.copy(state = TgTState.Running) }

    private fun id(t: TgTransfer) = t.fileId

    private fun set(id: Int, f: (TgTransfer) -> TgTransfer) { items[id]?.let { items[id] = f(it) } }

    fun pause(id: Int) = set(id) { if (it.state == TgTState.Running || it.state == TgTState.Waiting) it.copy(state = TgTState.Paused) else it }
    fun resume(id: Int) = set(id) { if (it.state == TgTState.Paused || it.state == TgTState.Failed) it.copy(state = TgTState.Waiting, smart = false) else it }
    fun bump(id: Int, delta: Int) = set(id) { it.copy(priority = (it.priority + delta).coerceIn(1, 32)) }
    fun progress(id: Int, got: Long) = set(id) { if (it.state == TgTState.Running) it.copy(got = got) else it }
    fun finish(id: Int) { set(id) { it.copy(state = TgTState.Done, got = maxOf(it.got, it.size)) }; trimDone() }
    fun fail(id: Int) = set(id) { it.copy(state = TgTState.Failed) }
    fun remove(id: Int) { items.remove(id) }
    fun running(): List<TgTransfer> = items.values.filter { it.state == TgTState.Running }

    /** Takes the downloads that may start now ([ready]: Wi-Fi and charging, which the smart ones wait for), marks them running and returns them, best first. */
    fun next(ready: Boolean): List<TgTransfer> {
        val free = slots - running().size
        if (free <= 0) return emptyList()
        val order = items.keys.toList()
        val start = items.values.filter { it.state == TgTState.Waiting && (ready || !it.smart) }
            .sortedWith(compareByDescending<TgTransfer> { it.priority }.thenBy { order.indexOf(it.fileId) }).take(free)
        start.forEach { items[it.fileId] = it.copy(state = TgTState.Running) }
        return start.map { items.getValue(it.fileId) }
    }

    /** Only the last [KEEP_DONE] finished ones stay in the list. */
    private fun trimDone() {
        val done = items.values.filter { it.state == TgTState.Done }
        done.dropLast(KEEP_DONE).forEach { items.remove(it.fileId) }
    }

    companion object { const val KEEP_DONE = 5 }
}
