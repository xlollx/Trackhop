package com.xlollx.songport.sync

/**
 * Putting a file's new text under its name in a folder of the system picker, the safest way the
 * folder's app allows. The system's folders have no atomic rename that every provider honours, so:
 * a new file is made and written whole (what fails is removed); an existing one is replaced by
 * writing the new text beside it first, and only then taking the old one away and giving the new one
 * its name. A provider that cannot rename gets the text written under the name, as the last resort.
 * Kept free of Android ([Ops] is the folder), for the unit tests.
 */
internal object SafReplace {
    interface Ops<D> {
        /** A new empty file named [name] in the folder. */
        fun create(name: String): D
        fun write(doc: D, bytes: ByteArray)
        fun delete(doc: D)
        /** [doc] renamed, or null when the provider cannot. */
        fun rename(doc: D, name: String): D?
    }

    fun <D : Any> put(ops: Ops<D>, name: String, existing: D?, bytes: ByteArray) {
        if (existing == null) return writeNew(ops, name, bytes)
        val temp = ".$name.tmp"
        val beside = ops.create(temp)
        try { ops.write(beside, bytes) } catch (e: Exception) { runCatching { ops.delete(beside) }; throw e }
        // The old file is still whole if this fails.
        try { ops.delete(existing) } catch (e: Exception) { runCatching { ops.delete(beside) }; throw e }
        if (ops.rename(beside, name) == null) {
            runCatching { ops.delete(beside) }
            writeNew(ops, name, bytes)
        }
    }

    private fun <D : Any> writeNew(ops: Ops<D>, name: String, bytes: ByteArray) {
        val doc = ops.create(name)
        try { ops.write(doc, bytes) } catch (e: Exception) { runCatching { ops.delete(doc) }; throw e }
    }
}
