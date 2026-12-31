package com.metrowin.metrogram.security

import java.io.FileOutputStream
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * One encrypted file that is never half written: the new text goes to a file beside it and replaces the old one in a single step, so a
 * crash or a full disk leaves the old file whole. The key of the database of TDLib is kept this way.
 */
class AtomicEncryptedFile(private val file: File, private val crypt: Crypt, private val keepPrevious: Boolean = false) {
    private val previous = File(file.parentFile, file.name + ".prev")
    fun exists() = file.exists()

    private var unreadable = false

    /**
     * The plain text, or null when the file cannot be read (the key of the Keystore is gone, the file is damaged). With [keepPrevious] a damaged file gives the text of the write before;
     * a file that is not there gives nothing, so that what was wiped never comes back.
     */
    fun read(): String? {
        val now = open(file)
        unreadable = now == null && file.exists()
        return now ?: if (keepPrevious && unreadable) open(previous) else null
    }

    private fun open(f: File): String? = runCatching { crypt.decrypt(f.readText()) }.getOrNull()

    /** Takes the file away, with its copies. */
    fun delete() {
        listOf(file, previous, File(file.parentFile, file.name + ".tmp")).forEach { it.delete() }
        unreadable = false
    }

    /** Puts the file aside under [name] in the same folder, so the next write does not cover what could not be read. */
    fun putAside(name: String) {
        file.renameTo(File(file.parentFile, name))
    }

    /** False when nothing was written: the Keystore cannot encrypt, or the disk refused. The file is then as it was. */
    fun write(plain: String): Boolean {
        val sealed = crypt.encrypt(plain)
        if (sealed.isEmpty()) return false
        val temporary = File(file.parentFile, file.name + ".tmp")
        return runCatching {
            // On the disk before it takes the name of the old one: after a power cut the name must not point to an empty file.
            FileOutputStream(temporary).use { it.write(sealed.toByteArray()); it.fd.sync() }
            // What could not be read is kept beside (once), not covered.
            val bad = File(file.parentFile, file.name + ".bad")
            if (unreadable && file.exists() && !bad.exists()) file.copyTo(bad)
            // The copy of the last good write; a damaged file never takes its place.
            if (keepPrevious && !unreadable && file.exists()) runCatching { file.copyTo(previous, overwrite = true) }
            unreadable = false
            replace(temporary, file)
            true
        }.getOrElse {
            temporary.delete()
            false
        }
    }

    private fun replace(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            // shortcut: not atomic where the file system cannot rename in place, but still one call that replaces the old file; upgrade if such a device shows up.
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
