package com.xlollx.songport.phone

/**
 * The phone's pages on this machine: <folder> <language> [port] [the pretend services' address] [whole or store].
 * Then what a phone does, one word a line: "asleep" (iOS closes the door), "back" (says where the pages are by now),
 * "sleep" and "goon" (the syncs wait, and go on), "look" (what the app shows of them).
 */
fun main(args: Array<String>) {
    args.getOrNull(3)?.let { PhoneServer.pretend(it) }
    val s = PhoneServer(args[0], args.getOrElse(1) { "en" }, args.getOrNull(4) == "store", args.getOrNull(2)?.toInt() ?: PhoneServer.PORT)
    println("ENTRANCE ${s.entrance()}")
    while (true) when (readlnOrNull()) {
        "asleep" -> { s.away(); s.asleep(); println("ASLEEP") }
        "back" -> { s.back(); println("ENTRANCE ${s.entrance()}") }
        "sleep" -> { s.sleep(); println("SLEEP") }
        "goon" -> { s.goOn(); println("GOON") }
        "look" -> s.look().let { l -> println("LOOK " + (l.work?.let { "${it.title}|${it.service}|${it.done}|${it.total}|${it.secondsLeft}" } ?: "nothing") + " ENDED " + l.ended.joinToString("|")) }
        null -> { platform.posix.sleep(5u); s.away() }
    }
}
