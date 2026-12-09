package com.metrowin.metrogram.telegram

import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the editor does to the pixels: turn, crop, line and text; and what a picture of nothing done is. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class TgPhotoEditTest {
    private fun plain(w: Int, h: Int, color: Int = Color.WHITE) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    @Test fun nothingDoneIsNotAChange() {
        assertFalse(PhotoEdit().changed)
        assertTrue(PhotoEdit(turns = 1).changed)
        assertFalse(PhotoEdit(turns = 4).changed)
        val b = plain(40, 20)
        assertEquals(40, TgPhotoEdit.render(b, PhotoEdit()).width)
    }

    @Test fun aTurnSwapsTheSidesAndTheColoursFollow() {
        val b = plain(40, 20).apply { setPixel(0, 0, Color.RED) }
        val r = TgPhotoEdit.render(b, PhotoEdit(turns = 1))
        assertEquals(20, r.width); assertEquals(40, r.height)
        // A clockwise turn takes the top left corner to the top right.
        assertEquals(Color.RED, r.getPixel(19, 0))
        assertEquals(40, TgPhotoEdit.render(b, PhotoEdit(turns = 2)).width)
        assertEquals(20, TgPhotoEdit.render(b, PhotoEdit(turns = -1)).width)
    }

    @Test fun aCropKeepsTheChosenPartOfTheTurnedPicture() {
        val b = plain(100, 50)
        val r = TgPhotoEdit.render(b, PhotoEdit(crop = TgCrop(0.25f, 0.5f, 0.75f, 1f)))
        assertEquals(50, r.width); assertEquals(25, r.height)
        // Corners given in the wrong order, or a sliver, are put right.
        assertEquals(TgCrop(0.2f, 0.1f, 0.8f, 0.9f), TgCrop(0.8f, 0.9f, 0.2f, 0.1f).fixed())
        val sliver = TgCrop(0.5f, 0.5f, 0.5f, 0.5f).fixed()
        assertTrue(sliver.r - sliver.l >= TgCrop.MIN - 0.0001f)
    }

    @Test fun aLineAndATextLeaveTheirColourOnThePicture() {
        val b = plain(100, 100)
        val line = TgStroke(Color.RED, 0.1f, listOf(0.1f to 0.5f, 0.9f to 0.5f))
        val r = TgPhotoEdit.render(b, PhotoEdit(strokes = listOf(line)))
        assertEquals(Color.RED, r.getPixel(50, 50))
        assertEquals(Color.WHITE, r.getPixel(50, 5))
        val t = TgPhotoEdit.render(b, PhotoEdit(labels = listOf(TgTextMark("HELLO", 0.5f, 0.5f, Color.BLUE, 0.3f))))
        var painted = 0
        for (x in 0 until 100) for (y in 30 until 70) if (t.getPixel(x, y) != Color.WHITE) painted++
        assertTrue(painted > 100)
        // A line of one point is a dot, not nothing.
        val dot = TgPhotoEdit.render(b, PhotoEdit(strokes = listOf(TgStroke(Color.BLACK, 0.2f, listOf(0.5f to 0.5f)))))
        assertNotEquals(Color.WHITE, dot.getPixel(50, 50))
    }

    @Test fun theMarksAreDrawnBeforeTheCropSoTheyCutWithIt() {
        val b = plain(100, 100)
        val r = TgPhotoEdit.render(b, PhotoEdit(crop = TgCrop(0f, 0f, 0.5f, 1f), strokes = listOf(TgStroke(Color.RED, 0.1f, listOf(0.25f to 0.5f, 0.75f to 0.5f)))))
        assertEquals(50, r.width)
        assertEquals(Color.RED, r.getPixel(30, 50))
    }

    @Test fun aTurnCarriesTheMarksAlong() {
        val e = PhotoEdit(crop = TgCrop(0f, 0f, 0.5f, 1f), strokes = listOf(TgStroke(Color.RED, 0.1f, listOf(0.25f to 0.5f))), labels = listOf(TgTextMark("x", 0.2f, 0.8f, Color.BLACK, 0.1f)))
        val t = e.turnedOnce()
        assertEquals(1, t.turns)
        assertEquals(TgCrop(0f, 0f, 1f, 0.5f), t.crop)
        assertEquals(0.5f to 0.25f, t.strokes[0].points[0])
        assertEquals(0.2f, t.labels[0].x, 0.0001f); assertEquals(0.2f, t.labels[0].y, 0.0001f)
        // Four turns bring everything back.
        assertEquals(e.copy(turns = 0).strokes[0].points[0].first, e.turnedOnce().turnedOnce().turnedOnce().turnedOnce().strokes[0].points[0].first, 0.0001f)
        assertEquals(0, e.turnedOnce().turnedOnce().turnedOnce().turnedOnce().turns)
        // The picture drawn after the turn has the red dot where the turned marks say.
        val b = plain(100, 50)
        val r = TgPhotoEdit.render(b, PhotoEdit(strokes = listOf(TgStroke(Color.RED, 0.2f, listOf(0.25f to 0.5f)))).turnedOnce())
        assertEquals(Color.RED, r.getPixel((0.5f * 50).toInt(), (0.25f * 100).toInt()))
    }

    @Test fun saveWritesAJpegWithoutExifAndSaysItsSize() {
        val src = File.createTempFile("src", ".jpg").apply { outputStream().use { plain(80, 40).compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        val out = File.createTempFile("out", ".jpg")
        assertEquals(40 to 80, TgPhotoEdit.save(src, out, PhotoEdit(turns = 1)))
        assertFalse(String(out.readBytes(), Charsets.ISO_8859_1).contains("Exif"))
        assertNull(TgPhotoEdit.save(File("/nonexistent/x.jpg"), out, PhotoEdit()))
    }
}
