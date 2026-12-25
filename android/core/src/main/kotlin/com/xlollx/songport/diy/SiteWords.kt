package com.xlollx.songport.diy

/**
 * The words a report on a site may have in it ([SiteReport]): what sites call the parts of an address and the fields of their answers. A name made of
 * other words is left out, whatever it looks like: a word nobody listed can be somebody's name, a playlist's, a token. So a first name
 * is never one of these, even where sites use it ("max", "art", "mark", "star"): a test holds the list against common ones.
 */
internal object SiteWords {
    private val WORDS = """
        api app web www open public private internal external service server gateway graphql gql rest rpc ajax json xml html php asp aspx data result response request query mutation
        operation variable extension persisted hash sha version client platform device browser session auth token login account user owner profile member person people subscriber customer
        me my self own author creator curator editor uploader contributor performer singer composer writer producer band artist musician
        music musical playlist track song album release record recording disc disk single video clip episode podcast show chapter station radio channel mix chart collection compilation library
        folder set setlist list queue item row entry element node edge object entity content page cursor next previous prev more after before first last offset limit start end total count
        number num size length per position index order sort rank results
        id ids uuid guid uid uri urn url href link permalink slug key code ref reference isrc upc ean iswc barcode identifier
        name title subtitle description text label caption heading header footer body note comment review message summary bio biography
        duration time seconds millis milliseconds minutes hours ms sec secs date day month year created updated modified added released published expires timestamp datetime
        image cover artwork picture photo avatar thumbnail thumb icon logo banner background color width height small medium large
        type typename kind category genre mood tag style language locale country region market currency price
        status state error reason success ok valid enabled disabled active available availability playable streamable explicit clean hidden visible locked deleted removed verified official
        followed following follower follow like liked love loved favorite favourite favorites saved starred play played playback player stream streaming audio sound quality bitrate
        format codec sample rate lossless lyrics download downloadable offline preview
        search filter find get fetch load browse discover home explore recommend recommended recommendation suggested related similar popular popularity top new latest recent recently trending
        featured feed section shelf carousel module component widget grid tab menu view screen layout render renderer template block group batch
        add create update edit remove delete move copy share shared sharing collaborative collaborator permission role access
        main sub root parent child children default original alternative display short full long primary secondary extra additional meta metadata context config configuration option settings
        setting param parameter arg input output value field include expand with without of by for from to in on at and or is has can not no all any
        license rights copyright provider source origin distributor publisher
        email phone address age birthday gender plan subscription premium free offer
        detail info information stat statistic analytics event log tracking
        nb sng dur len pos idx img pic desc qty lang src alb fn cmd doc op etag cdn static asset media file mobile desktop site host domain path route
        x csrf xsrf authorization authentication bearer signature nonce application accept requested correlation build
    """.split(Regex("\\s+")).filterTo(HashSet()) { it.isNotEmpty() }

    private val CUT = Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|(?<=[A-Za-z])(?=[0-9])|(?<=[0-9])(?=[A-Za-z])|[^A-Za-z0-9]+")
    private val NAME = Regex("[@$]?[A-Za-z0-9_.-]{1,48}")
    private val VERSION = Regex("v[1-9][0-9]?")
    private val FIGURES = Regex("[0-9]+")

    fun words(name: String): List<String> = name.split(CUT).filter { it.isNotEmpty() }

    fun known(word: String): Boolean = word.lowercase().let { w -> one(w) || joined(w) }

    private fun one(w: String) = w in WORDS || w.length > 3 && (w.endsWith("s") && w.dropLast(1) in WORDS || w.endsWith("ies") && w.dropLast(3) + "y" in WORDS)

    /** "trackcount", "userid": two long words, or one and "id". Shorter ones would make a name out of anything ("to" and "by"). */
    private fun joined(w: String) = (4..w.length - 2).any { i -> one(w.substring(0, i)) && w.substring(i).let { it == "id" || it == "ids" || it.length >= 4 && one(it) } }

    /** [raw] as a report may say it, its figures as `#`; null when a word of it is not one of these. `v2` stays: it is the site's, not the user's. */
    fun name(raw: String): String? {
        if (VERSION.matches(raw)) return raw
        if (!NAME.matches(raw)) return null
        val words = words(raw).filter { !FIGURES.matches(it) }
        return if (words.size in 1..6 && words.all(::known)) raw.replace(FIGURES, "#") else null
    }
}
