package kotlinx.coroutines

/** On the JVM a coroutine takes a thread's value along as it moves; Kotlin/Native cannot, and need not here ([java.lang.ThreadLocal.elsewhere]). */
fun <T> java.lang.ThreadLocal<T>.asContextElement(value: T? = get()): kotlin.coroutines.CoroutineContext = kotlin.coroutines.EmptyCoroutineContext
