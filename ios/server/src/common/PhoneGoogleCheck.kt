package com.xlollx.songport.server

/** [GoogleCheck] on the iPhone. The window closes by itself when Google sends its reader on to music.youtube.com, as Android's. */
internal class PhoneGoogleCheck(private val views: PhoneViews) {
    fun start() { GoogleCheck.open = ::show }

    private fun show(profile: String, page: String?): Boolean {
        val end = Any(); var over = false
        val view = views.open(profile, "Google", PhoneFace.OWN, false, object : PhoneViewEvents {
            override fun arrived(url: String) = Unit
            override fun loaded() = Unit
            override fun failed(why: String) = phoneNote("Google's page: $why")
            override fun said(text: String) = Unit
            override fun closed(done: Boolean) = synchronized(end) { over = true }
        })
        try {
            if (page != null) view.show(page, HELD) else view.load(pretendedAddress("https://music.youtube.com/"))
            val limit = System.currentTimeMillis() + 15 * 60_000L
            while (System.currentTimeMillis() < limit && !synchronized(end) { over }) {
                Thread.sleep(400)
                val at = view.address?.let { realAddress(it) } ?: continue
                val host = runCatching { java.net.URI(at).host }.getOrNull() ?: continue
                if ((host == "youtube.com" || host.endsWith(".youtube.com")) && "/sorry/" !in at && view.ask("document.readyState") == "\"complete\"") return true
            }
            return false
        } finally { view.close() }
    }

    companion object { private const val HELD = "https://music.youtube.com/sorry/index" }
}
