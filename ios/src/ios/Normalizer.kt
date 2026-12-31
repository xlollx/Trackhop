@file:OptIn(kotlinx.cinterop.BetaInteropApi::class)

package java.text

import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.decomposedStringWithCanonicalMapping
import platform.Foundation.decomposedStringWithCompatibilityMapping
import platform.Foundation.precomposedStringWithCanonicalMapping
import platform.Foundation.precomposedStringWithCompatibilityMapping

object Normalizer {
    enum class Form { NFC, NFD, NFKC, NFKD }
    fun normalize(s: CharSequence, form: Form): String {
        val n = NSString.create(string = s.toString())
        return when (form) {
            Form.NFC -> n.precomposedStringWithCanonicalMapping
            Form.NFD -> n.decomposedStringWithCanonicalMapping
            Form.NFKC -> n.precomposedStringWithCompatibilityMapping
            Form.NFKD -> n.decomposedStringWithCompatibilityMapping
        }
    }
}
