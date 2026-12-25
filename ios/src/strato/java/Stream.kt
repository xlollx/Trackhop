package java.util.stream

class IntStream(private val values: IntArray) { fun toArray(): IntArray = values; fun forEach(each: (Int) -> Unit) { for (v in values) each(v) }; fun noneMatch(test: (Int) -> Boolean): Boolean = values.none(test) }
class Stream<T>(private val all: List<T>) { fun anyMatch(is_: (T) -> Boolean): Boolean = all.any(is_); fun toList(): List<T> = all; fun <R> flatMap(each: (T) -> Stream<R>): Stream<R> = Stream(all.flatMap { each(it).toList() }) }
