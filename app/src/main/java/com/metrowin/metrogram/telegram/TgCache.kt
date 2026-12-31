package com.metrowin.metrogram.telegram

/**
 * What [TgStore] built last for each message and each row, so that a progress of a download or a "is writing" does not build the whole chat again.
 * Used with the lock of the store held. An entry is good while it comes from the same object ([source], [dep]) and nobody dropped it.
 * The rule of the store: a publish drops everything unless its caller says what changed.
 */
internal class TgCache<V> {
    class Entry<V>(val value: V, val source: Any?, val dep: Any?, val files: Set<Int>, val replyTo: Long)

    private val map = HashMap<Long, Entry<V>>()

    fun get(id: Long, source: Any?, dep: Any?): V? = map[id]?.takeIf { it.source === source && it.dep === dep }?.value
    fun put(id: Long, entry: Entry<V>) { map[id] = entry }
    fun dropFile(fileId: Int) { if (map.isNotEmpty()) map.values.removeAll { fileId in it.files } }
    /** [id] changed: it, and what quotes it. */
    fun drop(id: Long) { map.remove(id); if (map.isNotEmpty()) map.values.removeAll { it.replyTo == id } }
    fun clear() = map.clear()
}

/** [TgStore.publish] and [TgStore.publishConv]: what of the cache is no longer good ([ALL] is the safe default, [NONE] none, else the id of a chat or of a message). */
internal const val ALL = -1L
internal const val NONE = 0L
