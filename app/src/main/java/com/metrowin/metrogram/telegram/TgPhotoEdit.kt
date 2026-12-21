package com.metrowin.metrogram.telegram

import androidx.core.graphics.createBitmap
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import java.io.File

/** A line drawn on the picture: [points] are places as fractions (0..1) of the width and height of the picture as it is turned; [width] is a fraction of its short side. */
data class TgStroke(val color: Int, val width: Float, val points: List<Pair<Float, Float>>)

/** A short text put on the picture at ([x], [y]) (fractions, the middle of the text); [size] is a fraction of the short side of the picture. */
data class TgTextMark(val text: String, val x: Float, val y: Float, val color: Int, val size: Float)

/** The part kept: fractions of the turned picture. */
data class TgCrop(val l: Float = 0f, val t: Float = 0f, val r: Float = 1f, val b: Float = 1f) {
    val whole get() = l <= 0f && t <= 0f && r >= 1f && b >= 1f

    /** The same crop with its corners in order, inside the picture and at least [MIN] wide and tall. */
    fun fixed(): TgCrop {
        val a = minOf(l, r).coerceIn(0f, 1f - MIN); val c = maxOf(l, r).coerceIn(a + MIN, 1f)
        val d = minOf(t, b).coerceIn(0f, 1f - MIN); val e = maxOf(t, b).coerceIn(d + MIN, 1f)
        return TgCrop(a, d, c, e)
    }

    companion object { const val MIN = 0.05f }
}

/** What the person did to a picture before sending it: quarter turns clockwise, the part kept, lines and texts. All places are in the turned picture, so the order of the steps does not matter. */
data class PhotoEdit(val turns: Int = 0, val crop: TgCrop = TgCrop(), val strokes: List<TgStroke> = emptyList(), val labels: List<TgTextMark> = emptyList()) {
    val changed get() = turns % 4 != 0 || !crop.whole || strokes.isNotEmpty() || labels.isNotEmpty()

    /** One more quarter turn clockwise, with the crop, the lines and the texts carried along (a place (x, y) goes to (1 - y, x)). */
    fun turnedOnce(): PhotoEdit = PhotoEdit(
        (turns + 1) % 4, TgCrop(1f - crop.b, crop.l, 1f - crop.t, crop.r),
        strokes.map { s -> s.copy(points = s.points.map { (1f - it.second) to it.first }) }, labels.map { it.copy(x = 1f - it.y, y = it.x) },
    )
}

/** Draws a [PhotoEdit] on a picture: turn, lines and texts, then keep the part cropped. Pure on bitmaps; [save] writes the JPEG that goes out (no EXIF at all). */
object TgPhotoEdit {
    fun turn(src: Bitmap, turns: Int): Bitmap {
        val t = ((turns % 4) + 4) % 4
        if (t == 0) return src
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(90f * t) }, true)
    }

    fun render(src: Bitmap, e: PhotoEdit): Bitmap {
        val base = turn(src, e.turns)
        val canvas = createBitmap(base.width, base.height)
        val c = Canvas(canvas)
        c.drawBitmap(base, 0f, 0f, null)
        val w = base.width.toFloat(); val h = base.height.toFloat(); val short = minOf(w, h)
        e.strokes.forEach { s ->
            if (s.points.isEmpty()) return@forEach
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color; style = Paint.Style.STROKE; strokeWidth = (s.width * short).coerceAtLeast(1f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            val p = Path().apply { moveTo(s.points[0].first * w, s.points[0].second * h); s.points.drop(1).forEach { lineTo(it.first * w, it.second * h) }; if (s.points.size == 1) lineTo(s.points[0].first * w + 0.1f, s.points[0].second * h) }
            c.drawPath(p, paint)
        }
        e.labels.forEach { l ->
            val size = (l.size * short).coerceAtLeast(8f)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = l.color; textSize = size; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
            val edge = Paint(fill).apply { color = if (isLight(l.color)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = size / 8f }
            val y = l.y * h + size / 3f
            c.drawText(l.text, l.x * w, y, edge)
            c.drawText(l.text, l.x * w, y, fill)
        }
        val k = e.crop.fixed()
        if (k.whole) return canvas
        val x = (k.l * w).toInt().coerceIn(0, canvas.width - 1); val y = (k.t * h).toInt().coerceIn(0, canvas.height - 1)
        return Bitmap.createBitmap(canvas, x, y, ((k.r - k.l) * w).toInt().coerceIn(1, canvas.width - x), ((k.b - k.t) * h).toInt().coerceIn(1, canvas.height - y))
    }

    private fun isLight(color: Int): Boolean = ((color shr 16 and 0xFF) * 299 + (color shr 8 and 0xFF) * 587 + (color and 0xFF) * 114) / 1000 > 140

    /** Reads the JPEG [from] (already upright, see [TgOut]), applies [e] and writes a new JPEG into [to]; the size of the result, or null when it cannot be done. */
    fun save(from: File, to: File, e: PhotoEdit): Pair<Int, Int>? = runCatching {
        val src = BitmapFactory.decodeFile(from.path) ?: return null
        val out = render(src, e)
        to.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        out.width to out.height
    }.getOrNull()
}
