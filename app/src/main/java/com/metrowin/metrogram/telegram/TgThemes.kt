package com.metrowin.metrogram.telegram

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.metrowin.metrogram.ui.ATT_MAX_BYTES
import com.metrowin.metrogram.ui.Look
import com.metrowin.metrogram.ui.parseAttheme
import java.io.File
import java.io.InputStream

/** The themes of Telegram kept on the phone, in the private folder of the app. All reading and writing is for a background thread. */
object TgThemes {
    /** A theme waiting for the yes of the person (name and bytes), shown by [ThemeAsk]. */
    var asked by mutableStateOf<Pair<String, ByteArray>?>(null)

    fun ask(name: String, bytes: ByteArray) { asked = safeName(name) to bytes }

    /** The name of the file of a theme: nothing that could leave the folder. */
    fun safeName(name: String): String =
        name.removeSuffix(".attheme").filter { it.isLetterOrDigit() || it in " _-" }.trim().take(40).ifEmpty { "theme" }

    /** At most [ATT_MAX_BYTES] of [input], or null when it holds more. */
    fun bounded(input: InputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > ATT_MAX_BYTES) return null
            out.write(buffer, 0, n)
        }
    }

    fun read(file: File): ByteArray? = runCatching { file.inputStream().use(::bounded) }.getOrNull()

    fun read(context: Context, uri: Uri): ByteArray? = runCatching { context.contentResolver.openInputStream(uri)?.use(::bounded) }.getOrNull()

    private fun dir(context: Context) = File(context.applicationContext.noBackupFilesDir, "themes")
    private fun wallpaperFile(context: Context) = File(context.applicationContext.noBackupFilesDir, "themewall")

    fun list(context: Context): List<String> = dir(context).list().orEmpty().filter { it.endsWith(".attheme") }.map { it.removeSuffix(".attheme") }.sorted()

    /** Keeps the theme under [name] and applies it; false when it is not a theme. */
    fun install(context: Context, name: String, bytes: ByteArray): Boolean = runCatching {
        if (parseAttheme(bytes) == null) return false
        dir(context).mkdirs()
        File(dir(context), "${safeName(name)}.attheme").writeBytes(bytes)
        apply(context, safeName(name))
    }.getOrDefault(false)

    fun apply(context: Context, name: String): Boolean = runCatching {
        val theme = read(File(dir(context), "$name.attheme"))?.let(::parseAttheme) ?: return false
        val wall = theme.wallpaper
        if (wall != null) wallpaperFile(context).writeBytes(wall) else wallpaperFile(context).delete()
        Look.chooseAtt(context, name, theme)
        true
    }.getOrDefault(false)

    fun remove(context: Context, name: String) {
        if (Look.attName == name) { Look.clearAtt(context); wallpaperFile(context).delete() }
        File(dir(context), "$name.attheme").delete()
    }

    fun wipe(context: Context) {
        Look.clearAtt(context)
        dir(context).deleteRecursively()
        wallpaperFile(context).delete()
    }

    /** The picture of the theme that is applied; a broken or absurdly large one is left out. */
    fun wallpaper(context: Context): Bitmap? = runCatching {
        if (Look.att == null) return null
        val path = wallpaperFile(context).takeIf { it.exists() }?.path ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth !in 1..10_000 || bounds.outHeight !in 1..10_000) return null
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = TgLook.sampleSize(bounds.outWidth, bounds.outHeight, TgLook.MAX_SIDE) })
    }.getOrNull()
}
