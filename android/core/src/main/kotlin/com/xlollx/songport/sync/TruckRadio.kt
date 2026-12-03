package com.xlollx.songport.sync

import com.xlollx.songport.model.RadioStation

/**
 * The user's radio stations as `live_streams.sii`, the file Euro Truck Simulator 2 and American Truck
 * Simulator read their internet radio from (Documents/Euro Truck Simulator 2/ or American Truck
 * Simulator/). Each entry is "URL|Name|Genre|Language|Bitrate|Favorite". The games play http streams only.
 */
object TruckRadio {
    const val FILE = "live_streams.sii"

    private fun clean(s: String) = s.replace(Regex("[|\"\\\\\\p{Cntrl}]"), " ").replace(Regex(" +"), " ").trim()

    fun sii(stations: Collection<RadioStation>): String {
        val list = stations.filter { it.stream.isNotBlank() }
        val sb = StringBuilder("SiiNunit\n{\nlive_stream_def : _nameless.1c0.7e55 {\n stream_data: ${list.size}\n")
        list.forEachIndexed { i, s -> sb.append(" stream_data[$i]: \"${clean(s.stream)}|${clean(s.station)}|Various||128|0\"\n") }
        return sb.append("}\n}\n").toString()
    }

    /** Writes the file into [sink], never over an existing one ("live_streams (2).sii"); the name written, or null with no station. */
    fun write(sink: WantedFolder.Sink, stations: Collection<RadioStation>): String? {
        if (stations.none { it.stream.isNotBlank() }) return null
        val there = sink.names()
        var name = FILE
        var n = 2
        while (name in there) { name = "live_streams ($n).sii"; n++ }
        sink.write(name, "text/plain", sii(stations).toByteArray())
        return name
    }
}
