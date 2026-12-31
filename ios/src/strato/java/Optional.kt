package java.util

class Optional<T : Any>(private val v: T?) { val isPresent: Boolean get() = v != null; fun orElse(other: T): T = v ?: other; fun orElse(other: Nothing?): T? = v; fun get(): T = v ?: throw NoSuchElementException("No value present") }
