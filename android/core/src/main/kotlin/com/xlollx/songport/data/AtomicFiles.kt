package com.xlollx.songport.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * A file written whole or not at all: the text goes to a file beside it, is pushed to the disk, and
 * only then takes the name. A process killed, a phone switched off or a full disk half way leaves
 * the file as it was (or absent), never cut short: what reads it next finds the old content, and a
 * restore that looks for "a file with this name" never takes half of one for the whole.
 */
object AtomicFiles {
    /**
     * Set, for good, where this copy of the engine was stopped while the process goes on: a server for
     * several people gives each person a copy of their own (in a class loader of its own), and stops
     * one to start another on the same folder. From then on nothing is written from here, as on a disk
     * that is full: what was still winding down never lands over the new copy's files, nor brings back
     * a folder that was moved away. Nothing else sets it: the app, Desktop and a server for one
     * person write until the process ends.
     */
    @Volatile var stopped = false

    /** Before a write: fails once this copy of the engine was [stopped], before a folder is made or a byte written. */
    fun refuseIfStopped() {
        if (stopped) throw IOException("this Trackhop was stopped: nothing more is saved from it")
    }

    fun write(file: File, text: String) = write(file, text.toByteArray(Charsets.UTF_8))

    fun write(file: File, bytes: ByteArray) = write(file) { it.write(bytes) }

    fun write(file: File, text: (OutputStream) -> Unit) {
        refuseIfStopped()
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                text(out)
                out.flush()
                // On the disk before it takes the name: after a power cut the name never points at an empty file.
                runCatching { out.fd.sync() }
            }
            move(tmp, file)
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** [from] copied to [to] the same way: beside it first, then under its name. */
    fun copy(from: File, to: File) {
        refuseIfStopped()
        to.parentFile?.mkdirs()
        val tmp = File(to.parentFile, ".${to.name}.tmp")
        try {
            from.inputStream().use { inp -> FileOutputStream(tmp).use { out -> inp.copyTo(out); out.flush(); runCatching { out.fd.sync() } } }
            move(tmp, to)
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** On Windows a file being read cannot be replaced for an instant: tried again for up to a second. */
    private fun move(tmp: File, file: File) {
        var attempt = 0
        while (true) {
            try {
                try {
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (e: AtomicMoveNotSupportedException) {
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                return
            } catch (e: IOException) {
                if (++attempt >= 20 || !tmp.exists() || file.isDirectory) throw e
                Thread.sleep(50)
            }
        }
    }
}
