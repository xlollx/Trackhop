@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class)

package java.lang.ref

class WeakReference<T : Any>(to: T) {
    private val it = kotlin.native.ref.WeakReference(to)
    fun get(): T? = it.get()
}
