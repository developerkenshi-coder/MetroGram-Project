package com.metrowin.metrogram.telegram

import android.content.Context
import com.metrowin.metrogram.security.AtomicEncryptedFile
import com.metrowin.metrogram.security.Crypt
import com.metrowin.metrogram.security.KeystoreCrypt
import java.io.File
import java.util.Base64

/**
 * The phrases kept for quick answers: only on this phone, in a file that the Keystore key seals (never in the database of Telegram, never sent anywhere
 * but as a message the person chooses to send). A file that cannot be read is as no phrases at all, and the next write starts a new one.
 */
class TgTemplateStore(file: File, crypt: Crypt) {
    private val sealed = AtomicEncryptedFile(file, crypt, keepPrevious = true)
    private val b64 = Base64.getEncoder()

    fun all(): List<TgTemplate> = runCatching {
        val lines = sealed.read()!!.lines()
        check(lines.first() == "v1")
        lines.drop(1).filter { it.isNotBlank() }.map { l -> TgTemplate(l.substringBefore('|').toLong(), String(Base64.getDecoder().decode(l.substringAfter('|')), Charsets.UTF_8)) }
    }.getOrDefault(emptyList())

    private fun save(list: List<TgTemplate>) = sealed.write((listOf("v1") + list.map { "${it.id}|" + b64.encodeToString(it.text.toByteArray(Charsets.UTF_8)) }).joinToString("\n"))

    /** Keeps [text] as a new phrase (or as [id] again, to change it); false when it is empty or cannot be kept. */
    fun put(text: String, id: Long = 0): Boolean {
        val t = text.trim().take(TgStore.MAX_TEXT)
        if (t.isEmpty()) return false
        val now = all()
        val next = if (id != 0L && now.any { it.id == id }) now.map { if (it.id == id) it.copy(text = t) else it } else now + TgTemplate((now.maxOfOrNull { it.id } ?: 0) + 1, t)
        return save(next)
    }

    fun remove(id: Long) { save(all().filter { it.id != id }) }
}

/** The one book of phrases of the app; tests put their own in place. */
object TgBook {
    @Volatile private var made: TgTemplateStore? = null

    @Volatile internal var make: (Context) -> TgTemplateStore = { TgTemplateStore(File(it.applicationContext.noBackupFilesDir, "templates.dat"), KeystoreCrypt) }

    fun of(context: Context): TgTemplateStore = made ?: synchronized(this) { made ?: make(context).also { made = it } }

    internal fun reset(with: ((Context) -> TgTemplateStore)? = null) { synchronized(this) { made = null; if (with != null) make = with } }
}
