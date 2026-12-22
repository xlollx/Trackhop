package java.text

import com.xlollx.songport.ios.Split

object Normalizer {
    enum class Form { NFC, NFD, NFKC, NFKD }
    fun normalize(s: CharSequence, form: Form): String {
        val d = buildString { for (c in s) Split.apart[c]?.let { append(it) } ?: append(c) }
        if (form == Form.NFD || form == Form.NFKD) return d
        return buildString {
            for (c in d) {
                val one = if (isEmpty()) null else Split.together["${last()}$c"]
                if (one == null) append(c) else { deleteAt(length - 1); append(one) }
            }
        }
    }
}
