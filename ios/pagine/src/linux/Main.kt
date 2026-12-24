package com.xlollx.songport.phone

/** The phone's pages on this machine: <folder> <language> [port] [the pretend services' address] [whole or store]. */
fun main(args: Array<String>) {
    args.getOrNull(3)?.let { PhoneServer.pretend(it) }
    val s = PhoneServer(args[0], args.getOrElse(1) { "en" }, args.getOrNull(4) == "store", args.getOrNull(2)?.toInt() ?: PhoneServer.PORT)
    println("ENTRANCE ${s.entrance()}")
    while (true) { platform.posix.sleep(5u); s.away() }
}
