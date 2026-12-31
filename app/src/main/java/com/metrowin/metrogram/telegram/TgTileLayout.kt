package com.metrowin.metrogram.telegram

import org.json.JSONArray
import org.json.JSONObject

/** The three sizes of a tile, in cells of a grid of four: small, medium, wide. */
enum class TgTileSize(val w: Int, val h: Int) { Small(1, 1), Medium(2, 2), Wide(4, 2) }

/** How the person arranged the tiles of the pinned chats: their sizes, their places, the named groups and which of them are folders. */
data class TgTileLayout(val sizes: Map<Long, TgTileSize> = emptyMap(), val order: List<Long> = emptyList(), val groups: Map<Long, String> = emptyMap(), val folders: Set<String> = emptySet()) {
    fun size(chat: Long) = sizes[chat] ?: TgTileSize.Medium
    fun resized(chat: Long) = copy(sizes = sizes + (chat to TgTileSize.entries[(size(chat).ordinal + 1) % TgTileSize.entries.size]))

    /** [ids] as arranged: the ones with a place first, in their order, the new ones after. */
    fun sorted(ids: List<Long>): List<Long> = order.filter { it in ids } + ids.filter { it !in order }

    /** [chat] takes the place of [target], and its group; the others move along. */
    fun moved(ids: List<Long>, chat: Long, target: Long): TgTileLayout {
        val now = sorted(ids).toMutableList()
        val to = now.indexOf(target)
        if (to < 0 || chat == target || !now.remove(chat)) return this
        now.add(to, chat)
        return copy(order = now).grouped(chat, groups[target].orEmpty())
    }

    fun grouped(chat: Long, name: String) = copy(groups = if (name.isBlank()) groups - chat else groups + (chat to name.take(40)))

    fun toJson(): JSONObject = JSONObject()
        .put("s", JSONObject().also { o -> sizes.forEach { (k, v) -> o.put(k.toString(), v.ordinal) } })
        .put("o", JSONArray(order))
        .put("g", JSONObject().also { o -> groups.forEach { (k, v) -> o.put(k.toString(), v) } })
        .put("f", JSONArray(folders.toList()))

    companion object {
        fun fromJson(j: JSONObject?): TgTileLayout {
            if (j == null) return TgTileLayout()
            fun <T> byId(name: String, f: (JSONObject, String) -> T) = j.optJSONObject(name)?.let { o -> o.keys().asSequence().associate { it.toLong() to f(o, it) } }.orEmpty()
            val o = j.optJSONArray("o")
            val f = j.optJSONArray("f")
            return TgTileLayout(
                byId("s") { x, k -> TgTileSize.entries.getOrElse(x.getInt(k)) { TgTileSize.Medium } },
                (0 until (o?.length() ?: 0)).map { o!!.getLong(it) },
                byId("g") { x, k -> x.getString(k) },
                (0 until (f?.length() ?: 0)).map { f!!.getString(it) }.toSet(),
            )
        }
    }
}

/** Puts blocks of [sizes] (width, height in cells) in a grid [columns] wide, each in the first place from the top left where it fits. */
fun packTiles(sizes: List<Pair<Int, Int>>, columns: Int = 4): List<Pair<Int, Int>> {
    val taken = HashSet<Pair<Int, Int>>()
    return sizes.map { (w, h) ->
        var y = 0
        var x: Int? = null
        while (x == null) {
            x = (0..columns - w).firstOrNull { at -> (at until at + w).all { cx -> (y until y + h).none { cy -> (cx to cy) in taken } } }
            if (x == null) y++
        }
        for (cx in x until x + w) for (cy in y until y + h) taken.add(cx to cy)
        x to y
    }
}
