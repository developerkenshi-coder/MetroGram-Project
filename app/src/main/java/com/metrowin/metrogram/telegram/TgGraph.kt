package com.metrowin.metrogram.telegram

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroText
import org.json.JSONObject

data class TgLine(val name: String, val color: String?, val values: List<Float>)

/** A graph of the statistics: its title (a string of the app) and its lines. */
data class TgGraph(val title: Int, val lines: List<TgLine>)

/** The lines in what Telegram sends for a graph: {"columns":[["x",…],["y0",…]],"names":{…},"colors":{"y0":"BLUE#3497ED"}}. Anything else gives no line. */
fun graphLines(json: String): List<TgLine> = runCatching {
    val o = JSONObject(json)
    val columns = o.getJSONArray("columns")
    (0 until columns.length()).mapNotNull { i ->
        val c = columns.getJSONArray(i)
        val id = c.getString(0)
        if (id == "x") return@mapNotNull null
        val values = (1 until c.length()).map { c.optDouble(it, 0.0).toFloat() }
        val color = o.optJSONObject("colors")?.optString(id)?.substringAfter('#', "")?.takeIf { it.length == 6 }
        TgLine(o.optJSONObject("names")?.optString(id).orEmpty(), color, values)
    }.filter { it.values.size > 1 }
}.getOrDefault(emptyList())

@Composable
internal fun GraphCard(g: TgGraph) {
    val accent = LocalAccent.current
    val faint = LocalMetroColors.current.subtle.copy(alpha = 0.3f)
    fun colour(l: TgLine) = l.color?.toLongOrNull(16)?.let { Color(0xFF000000 or it) } ?: accent
    val top = g.lines.maxOf { l -> l.values.max() }.coerceAtLeast(1f)
    val bottom = g.lines.minOf { l -> l.values.min() }.coerceAtMost(0f)
    Column(Modifier.fillMaxWidth().testTag("tg:stats:graph"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MetroText(stringResource(g.title), size = 14.sp, weight = FontWeight.SemiBold)
        MetroText(top.toLong().toString(), size = 11.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            repeat(3) { val y = size.height * it / 2; drawLine(faint, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) }
            g.lines.forEach { l ->
                val path = Path()
                l.values.forEachIndexed { i, v ->
                    val x = size.width * i / (l.values.size - 1)
                    val y = size.height * (1 - (v - bottom) / (top - bottom))
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, colour(l), style = Stroke(2.dp.toPx()))
            }
        }
        if (g.lines.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            g.lines.take(4).forEach { MetroText(it.name, size = 11.sp, weight = FontWeight.SemiBold, color = colour(it), maxLines = 1) }
        }
    }
}
