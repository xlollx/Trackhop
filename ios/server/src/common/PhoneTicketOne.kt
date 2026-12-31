package com.xlollx.songport.server

import com.xlollx.songport.sync.TicketOne
import com.xlollx.songport.ytmbridge.TicketOneScripts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * TicketOne's concert dates (Italy, unofficial) on the iPhone, as Android reads them (TicketOnePage): the site's own page in a
 * web view out of sight, with the phone's own name, and what it shows read with the same script. One page at a time with a
 * pause between them; the "only necessary" choice of a cookie banner; a check page is never answered.
 */
internal class PhoneTicketOne(private val views: PhoneViews) {
    private val one = Mutex()
    private var lastDone = 0L

    fun start() { TicketOne.reader = { url -> withContext(Dispatchers.IO) { read(url) } } }

    private suspend fun read(url: String): String {
        if (!TicketOneScripts.allowed(url)) throw java.io.IOException("only TicketOne's search and artist pages are read")
        return one.withLock {
            val wait = lastDone + GAP_MS - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            try { load(url) } finally { lastDone = System.currentTimeMillis() }
        }
    }

    private suspend fun load(url: String): String {
        val lock = Any()
        var loaded = false; var failure: Pair<String, String>? = null
        val events = object : PhoneViewEvents {
            // A waiting room or another site: not followed.
            override fun arrived(url: String) { if (!TicketOneScripts.onSite(realAddress(url))) failed("challenge", "the page went to ${TicketOneScripts.hostOf(url)}") }
            override fun loaded() = synchronized(lock) { loaded = true }
            override fun failed(why: String) = failed("error", why)
            override fun said(text: String) = Unit
            override fun closed(done: Boolean) = failed("error", "iOS closed the page")
            private fun failed(state: String, why: String) = synchronized(lock) { if (failure == null) failure = state to why }
        }
        fun over() = synchronized(lock) { failure }
        val view = views.open(PROFILE, null, PhoneFace.OWN, false, events)
        try {
            view.load(pretendedAddress(url))
            val limit = System.currentTimeMillis() + LOAD_MS
            while (!synchronized(lock) { loaded }) {
                over()?.let { return done(null, it.first, it.second) }
                if (System.currentTimeMillis() > limit) return done(null, "error", "the page did not load in ${LOAD_MS / 1000}s")
                delay(200)
            }
            val deadline = System.currentTimeMillis() + RENDER_MS
            var asked = false
            while (true) {
                over()?.let { return done(null, it.first, it.second) }
                val seen = view.ask(TicketOneScripts.COLLECT)?.let { TicketOneScripts.decode(it) }
                val state = (seen?.get("state") as? JsonPrimitive)?.contentOrNull
                when (state) {
                    "challenge", "empty" -> return done(seen, state)
                    "found" -> return done(seen, "ready")
                    "consent" -> if (!asked) {
                        asked = true
                        val clicked = view.ask(TicketOneScripts.CONSENT)?.let { TicketOneScripts.decodeString(it) } == "clicked"
                        Log.add("ticketone", if (clicked) "cookie banner: only the necessary cookies chosen" else "cookie banner with no \"necessary only\" choice: stopped")
                        if (!clicked) return done(seen, "consent")
                    }
                }
                if (System.currentTimeMillis() > deadline) return done(seen, if ((seen?.get("artists") as? JsonArray)?.isNotEmpty() == true) "ready" else if (state == "consent") "consent" else "waiting")
                delay(POLL_MS)
            }
        } finally { view.close() }
    }

    /** What the page showed with how it ended, and why when it failed: what [TicketOne.parsePage] reads. */
    private fun done(seen: JsonObject?, state: String, why: String? = null): String {
        Log.add("ticketone", "page read: $state" + why?.let { " ($it)" }.orEmpty())
        return JsonObject(seen.orEmpty() + ("state" to JsonPrimitive(state)) + (why?.let { mapOf("error" to JsonPrimitive(it)) }.orEmpty())).toString()
    }

    private companion object {
        const val PROFILE = "ticketone"; const val GAP_MS = 1_500L; const val LOAD_MS = 25_000L; const val RENDER_MS = 15_000L; const val POLL_MS = 750L
    }
}
