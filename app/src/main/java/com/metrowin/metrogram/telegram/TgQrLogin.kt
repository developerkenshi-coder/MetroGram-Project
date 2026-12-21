package com.metrowin.metrogram.telegram

import androidx.core.graphics.scale
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.net.URI

/** The QR code another device shows to sign in (idea 49): what its link looks like, and how to read it from a picture. Reading a picture happens on this phone only. */
object TgQrLogin {
    private val token = Regex("[A-Za-z0-9_-]{8,256}")

    /** The link `tg://login?token=...` of [text] (a link that was pasted, or the text of a QR code); null when it is anything else. */
    fun clean(text: String): String? {
        val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "tg" || uri.host != "login") return null
        val t = uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("token=") }?.substringAfter('=') ?: return null
        return if (token.matches(t)) "tg://login?token=$t" else null
    }

    /** The text of the QR code in a picture of [width] x [height] pixels (ARGB), or null when there is none. */
    fun decode(width: Int, height: Int, pixels: IntArray): String? = runCatching {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, height, pixels))), mapOf(DecodeHintType.TRY_HARDER to true)).text
    }.getOrNull()

    fun decode(bitmap: Bitmap): String? {
        // A photo of a phone screen is big: a smaller copy reads as well and takes far less memory.
        val scaled = if (maxOf(bitmap.width, bitmap.height) > 1600) bitmap.scale(bitmap.width * 1600 / maxOf(bitmap.width, bitmap.height), bitmap.height * 1600 / maxOf(bitmap.width, bitmap.height)) else bitmap
        val px = IntArray(scaled.width * scaled.height)
        scaled.getPixels(px, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        return decode(scaled.width, scaled.height, px)
    }

    /** The text of the QR code in the picture of this file, or null. */
    fun decodeFile(path: String): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(path, it) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3200) sample *= 2
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return decode(bmp).also { bmp.recycle() }
    }
}
