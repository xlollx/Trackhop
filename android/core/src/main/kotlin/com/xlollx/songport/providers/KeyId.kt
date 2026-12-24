package com.xlollx.songport.providers

/** What was put in the Client ID field: the id, or why it cannot be one. Refuses only what no service would take. */
object KeyId {
    private const val GOOGLE_SECRET = "GOCSPX-"
    private val SPOTIFY = Regex("(?<![0-9A-Za-z])[0-9a-fA-F]{32}(?![0-9A-Za-z])")
    private val GOOGLE = Regex("""(?<![\w.-])\d+(-\w+)?\.apps\.googleusercontent\.com(?![\w-])""")

    /** [id] to save, or [refusal], the name of the string that says why the text is not one; both null where nothing was typed. */
    class Read(val id: String?, val refusal: String?)

    /**
     * What was typed or pasted in the first field of [service]'s key, whose page is [guide]'s: the one check of
     * the key steps, the page with the fields and the server's page. A field that asks for something else than a
     * Client ID (Apple's token, an API key) is taken as it is.
     */
    fun read(service: String, guide: SetupGuide?, text: String): Read {
        val typed = text.trim()
        if (typed.isEmpty()) return Read(null, null)
        if (guide != null && guide.fieldLabelName != "setup_field_client_id") return Read(typed, null)
        of(service, typed)?.let { return Read(it, null) }
        return Read(null, if (isSecret(service, typed)) "key_id_secret" else "key_id_wrong")
    }

    /**
     * The id in [text]: the text itself, or the only id a longer text holds (the address of the app's
     * page, the line it was copied with). Null when there is none, or more than one to choose from.
     */
    fun of(service: String, text: String): String? {
        val t = text.trim()
        val alone = t.isNotEmpty() && t.none { it.isWhitespace() } && "://" !in t
        val form = when (service) { SpotifyProvider.SERVICE -> SPOTIFY; YouTubeProvider.SERVICE -> GOOGLE; else -> null }
        // Google's form is not asked of an id by itself: the sign-in never did.
        if (alone && (if (service == SpotifyProvider.SERVICE) SPOTIFY.matches(t) else !isSecret(service, t))) return t
        // Spotify's secret has the form of its id: a line that names a secret is not trusted.
        if (service == SpotifyProvider.SERVICE && t.contains("secret", ignoreCase = true)) return null
        return form?.findAll(t)?.map { it.value }?.distinct()?.singleOrNull()
    }

    /** Google's secrets say what they are. */
    fun isSecret(service: String, text: String): Boolean = service == YouTubeProvider.SERVICE && GOOGLE_SECRET in text
}
