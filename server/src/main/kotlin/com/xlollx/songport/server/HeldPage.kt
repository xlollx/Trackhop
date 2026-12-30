package com.xlollx.songport.server

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A service's own page open out of sight, in the browser and the profile of its sign-in, for the calls
 * that only that page can make or show. It stays a short while for the ones that follow, and leaves as
 * soon as somebody else wants the browser. One per profile.
 */
internal abstract class HeldPage(protected val place: BrowserPlace, protected val profile: String, private val signedIn: BrowserIdentity?) : BrowserLocks.Held {
    @Volatile protected var browser: BrowserSession? = null
        private set
    @Volatile protected var tab: String? = null
        private set
    @Volatile protected var usedAt = System.currentTimeMillis()
    @Volatile private var asked = false
    private val over = CountDownLatch(1)
    /** Why the browser itself did not open. */
    @Volatile var problem: BrowserException? = null
        private set
    val open: Boolean get() = tab != null && !asked && over.count > 0
    /** Somebody else wanted the browser: what a call misses then is nobody's fault. */
    val givenUp: Boolean get() = asked
    val ended: Boolean get() = over.count == 0L

    /** Whose page it is, for a browser that shows itself to each site in its own way (the iPhone app's). */
    protected open val site: WebSite? get() = null
    /** Nobody waits for anything from the page now. */
    protected abstract val idle: Boolean
    /** The browser is up and has said who it is, on a page of ours: what comes before the service's page. */
    protected abstract fun prepare(b: BrowserSession, page: String, identity: BrowserIdentity?)
    /** The service's page itself. */
    protected abstract fun visit(b: BrowserSession, page: String)
    /** What happens in the page. */
    protected abstract fun event(b: BrowserSession, page: String, e: Cdp.Event)
    /** A last look, before the browser closes. */
    protected open fun leaving() {}
    /** It is over; [e]: what ended it, when something did. */
    protected open fun gone(e: Exception?) {}

    /** The profile's lock belongs to a thread, so one thread has the page from its opening to its end. */
    protected fun run(name: String) { Thread({ work() }, name).apply { isDaemon = true }.start() }

    /** Asked to close; the browser is gone a moment later, or at once when [close] waits for it. */
    override fun leave(now: Boolean) { if (now || idle) asked = true }
    fun close() { asked = true; over.await(20, TimeUnit.SECONDS) }

    private fun work() {
        val lock = BrowserLocks.of(profile)
        if (!lock.tryLock(60, TimeUnit.SECONDS)) { problem = BrowserException("browser_error_busy", "the profile is in use"); gone(problem); over.countDown(); return }
        var why: Exception? = null
        try {
            place.startPage(null).use { first ->
                place.driven(profile, BrowserIdentity.unseen(place, signedIn, "about:blank", site)).use { b ->
                    BrowserLocks.held[profile] = this
                    browser = b
                    val page = b.page()
                    b.navigate(page, first.url)
                    prepare(b, page, first.identity(10_000)?.copy(version = place.version()))
                    tab = page
                    visit(b, page)
                    watch(b, page)
                    leaving()
                }
            }
        } catch (e: Exception) {
            why = e
            if (e is BrowserException) problem = e
        } finally {
            tab = null
            browser = null
            BrowserLocks.held.remove(profile, this)
            gone(why)
            lock.unlock()
            over.countDown()
        }
    }

    /** Until somebody wants the browser, or nobody has used the page for a while. */
    private fun watch(b: BrowserSession, page: String) {
        val patience = if (place.shown) SHOWN_IDLE_MS else IDLE_MS
        while (!asked) {
            val e = b.cdp.events.poll(300, TimeUnit.MILLISECONDS)
            if (e == null) { if (idle && System.currentTimeMillis() - usedAt > patience) return; continue }
            if (e.method == Cdp.GONE) return
            if (e.session == page) event(b, page, e)
        }
    }

    /** The cookies the browser would send to [url] now; null when it is not open. */
    fun cookies(url: String): String? {
        val b = browser ?: return null
        val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return null
        return runCatching { WebCookieJar.sentTo(host, b.cookies()) }.getOrNull()
    }

    private companion object {
        const val IDLE_MS = 3 * 60_000L
        /** The browser container has one browser for everybody. */
        const val SHOWN_IDLE_MS = 15_000L
    }
}
