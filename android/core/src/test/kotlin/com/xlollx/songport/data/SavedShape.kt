package com.xlollx.songport.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import java.util.TreeMap

/**
 * What the files Trackhop saves look like, read off the serializers: every type in them, nested ones
 * included, with its keys and what each holds; for an enum, its values. "= " before a type: the key may
 * be missing. The shape of a released version is kept in src/test/resources/invisible (shape-2.4.6.json,
 * written by this very code at the tag v2.4.6) and [ReleasedBackupTest] holds today's against it.
 */
@OptIn(ExperimentalSerializationApi::class)
internal object SavedShape {
    fun now(): Map<String, Map<String, String>> =
        of(StoreData.serializer().descriptor, ConfigBackup.Snapshot.serializer().descriptor, EncryptedBackup.Envelope.serializer().descriptor, EncryptedBackup.Secrets.serializer().descriptor)

    fun of(vararg roots: SerialDescriptor): Map<String, Map<String, String>> =
        TreeMap<String, Map<String, String>>().also { out -> roots.forEach { walk(it, out) } }

    private fun walk(d: SerialDescriptor, out: MutableMap<String, Map<String, String>>) {
        when (d.kind) {
            is PrimitiveKind -> {}
            StructureKind.LIST, StructureKind.MAP -> d.each { walk(d.getElementDescriptor(it), out) }
            SerialKind.ENUM -> out[plain(d)] = TreeMap<String, String>().also { m -> d.each { m[d.getElementName(it)] = "value" } }
            else -> if (plain(d) !in out) {
                val keys = TreeMap<String, String>()
                out[plain(d)] = keys
                d.each { i ->
                    val e = d.getElementDescriptor(i)
                    keys[d.getElementName(i)] = (if (d.isElementOptional(i)) "= " else "") + name(e)
                    walk(e, out)
                }
            }
        }
    }

    private inline fun SerialDescriptor.each(block: (Int) -> Unit) { for (i in 0 until elementsCount) block(i) }
    private fun plain(d: SerialDescriptor) = d.serialName.removeSuffix("?").removePrefix("com.xlollx.songport.")
    private fun name(d: SerialDescriptor): String = when (d.kind) {
        StructureKind.LIST -> "[" + name(d.getElementDescriptor(0)) + "]"
        StructureKind.MAP -> "{" + name(d.getElementDescriptor(0)) + ": " + name(d.getElementDescriptor(1)) + "}"
        else -> plain(d).removePrefix("kotlin.")
    } + if (d.isNullable) "?" else ""
}
