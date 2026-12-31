package com.xlollx.songport.server

/** [SetlistSite] on the iPhone: the site in the app's own window, as this phone's browser shows it. "Done" chooses the page that is open. */
internal class PhoneSetlists(private val views: PhoneViews) {
    fun start() { SetlistSite.open = ::browse }

    private fun browse(url: String): SetlistSite.Page? {
        val end = Any(); var closed: Boolean? = null
        val view = views.open("setlist-fm", "setlist.fm", PhoneFace.OWN, false, object : PhoneViewEvents {
            override fun arrived(url: String) = Unit
            override fun loaded() = Unit
            override fun failed(why: String) = phoneNote("setlist.fm: $why")
            override fun said(text: String) = Unit
            override fun closed(done: Boolean) = synchronized(end) { closed = done }
        })
        try {
            view.load(pretendedAddress(url))
            val limit = System.currentTimeMillis() + 60 * 60_000L
            while (System.currentTimeMillis() < limit) {
                val how = synchronized(end) { closed }
                if (how == null) { Thread.sleep(300); continue }
                if (!how) return null
                return SetlistSite.Page(realAddress(view.address.orEmpty()), view.ask("document.documentElement.outerHTML") ?: "null")
            }
            return null
        } finally { view.close() }
    }
}
