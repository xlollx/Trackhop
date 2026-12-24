package com.xlollx.songport.diy

/**
 * Between the page and the [ListFinder]: the calls as they left and as they came back, handed to the search in the order they left. In
 * memory only: an answer goes as soon as the search read it, and of the second step the addresses and the questions stay, to
 * know which playlist was opened, until [clear].
 *
 * A call that never comes back does not hold up the others: past [patience] they go on without it, and it is left out.
 */
class GuideCapture(private val clock: () -> Long = System::currentTimeMillis, private val patience: Long = 4_000) {
    private class Waiting(val key: String, val step: GuideStep, val since: Long) { var over = false; var call: Captured? = null }

    private var seenCalls = SeenCalls()
    private var finder = search()
    /** A report that cannot be made never stops the search. */
    private fun search() = ListFinder().also { it.told = { c, b -> runCatching { seenCalls.add(c, b) } } }
    private val waiting = ArrayDeque<Waiting>()
    private val askedNow = ArrayDeque<String>()
    private val pagesNow = ArrayDeque<String>()

    /** How many calls the search has seen: for the screen, to know that something moved. */
    var seen = 0
        private set

    /**
     * The first step was skipped: the user opens a playlist at once. The list of all of them is looked for in what that page asks too
     * (many sites have it beside the songs), since no recipe goes without it.
     */
    @Synchronized fun skipFirst() { skipped = true }
    private var skipped = false

    /** The page is about to make the call [key]. */
    @Synchronized fun left(key: String, step: GuideStep) {
        // A page that asks without end keeps no more than this waiting.
        while (waiting.size >= MOST) waiting.removeFirst()
        waiting += Waiting(key, step, clock())
    }

    /** The call [key] came back as [call]; null: it failed, or is not for the search. */
    @Synchronized fun came(key: String, call: Captured?) {
        waiting.firstOrNull { it.key == key }?.let { it.over = true; it.call = call?.takeUnless { c -> c.body?.let(SECRET::containsMatchIn) == true } }
        pass()
    }

    /** Hands over what is ready. */
    @Synchronized fun pass() {
        while (true) {
            val w = waiting.firstOrNull() ?: return
            if (!w.over && clock() - w.since < patience) return
            waiting.removeFirst()
            val c = w.call ?: continue
            if (w.step == GuideStep.PLAYLIST) {
                c.page?.let { keep(pagesNow, it) }
                if (c.contentType?.startsWith("text/html") != true) keep(askedNow, c.url + "\n" + c.body?.take(20_000).orEmpty())
            }
            if (skipped && w.step == GuideStep.PLAYLIST) finder.add(GuideStep.PLAYLISTS, c)
            finder.add(w.step, c)
            seen++
        }
    }

    private fun keep(q: ArrayDeque<String>, s: String) { if (q.lastOrNull() == s) return; q += s; while (q.size > KEPT) q.removeFirst() }

    /** Where the browser is now: a playlist may open without any call that says so. */
    @Synchronized fun at(page: String, step: GuideStep) { if (step == GuideStep.PLAYLIST) keep(pagesNow, page) }

    @Synchronized fun playlists(): Finding { pass(); return finder.playlists() }
    @Synchronized fun tracks(): Finding { pass(); return finder.tracks() }

    /** [DiyGuide.opened], from what was seen in the second step. */
    @Synchronized fun opened(rows: List<RecipeRow>): RecipeRow? = DiyGuide.opened(rows, pagesNow.toList(), askedNow.toList())

    /**
     * How the site is made, for the user to send: what its pages asked, with nothing of theirs ([SiteReport]). [start]: the page the user opened, where it is known. [recipe]: when
     * the lists were found, and the site did not give them again. Null when there is nothing to say of it.
     */
    @Synchronized fun report(version: String, start: String?, step: GuideStep, recipe: Recipe? = null): SiteReport? = runCatching {
        pass()
        val host = start?.let(SiteReport::hostOf) ?: seenCalls.host() ?: return null
        val f = if (step == GuideStep.PLAYLISTS) finder.playlists() else finder.tracks()
        val why = if (recipe != null) "found, not given a second time" else (f as? Finding.None)?.why?.name?.lowercase()?.replace('_', ' ') ?: "found, not repeated"
        SiteReport.failed(version, "$why, " + if (step == GuideStep.PLAYLISTS) "playlists" else "songs", host, recipe, seenCalls.all())
    }.getOrNull()

    /** Everything seen goes. */
    @Synchronized fun clear() { seenCalls = SeenCalls(); finder = search(); waiting.clear(); askedNow.clear(); pagesNow.clear(); seen = 0; skipped = false }

    private companion object {
        const val MOST = 200
        const val KEPT = 100
        /** A sign-in sent while the guide looks on (the site asked again): never read, nor kept. */
        val SECRET = Regex("""(?i)["&?]?(?:password|passwd|passcode|pwd)["']?\s*[:=]""")
    }
}
