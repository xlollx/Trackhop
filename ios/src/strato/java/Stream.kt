package java.util.stream

class IntStream(private val values: IntArray) { fun toArray(): IntArray = values }
class Stream<T>(private val all: List<T>) { fun anyMatch(is_: (T) -> Boolean): Boolean = all.any(is_); fun toList(): List<T> = all }
