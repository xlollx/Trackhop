package com.xlollx.songport.community

/**
 * Where the reports a person approves go: the only address Trackhop Community ever writes to. A constant
 * of the app on purpose: the plugin list, a manifest and the status file can only switch the function off,
 * never move it, so taking over any of them sends nobody's report elsewhere. Another project takes a new
 * version of Trackhop. Never a domain name of our own: one that lapses would hand the reports to its next owner.
 */
object CommunityServer {
    /** [address]: `https://<reference>.supabase.co`; [key]: the publishable key, the same for everybody; [status]: the file that says whether reports are taken. */
    class Target internal constructor(val address: String, val key: String, val status: String, internal val testing: Boolean = false) {
        /** False where these are not a real address and key: then nothing is offered, and nothing can be sent. */
        val configured: Boolean get() = testing || REAL_ADDRESS.matches(address) && REAL_KEY.matches(key)
    }

    /** The project and its publishable key, which is public by nature: who has it can only do what the four functions of `community/schema.sql` allow. Nowhere else but here. */
    val BUILT = Target(
        address = "https://yvjkhvxtjhhxcndtdxfk.supabase.co",
        key = "sb_publishable_aJHRZ7A8mUgtDY3-tbYRBA_CueDrEtY",
        status = "https://trackhop.org/community/status.json",
    )

    /** Tests only (the app's and the server's set it by reflection): a stand-in on this machine. No main code writes it (CommunityContractTest). */
    @Volatile internal var force: Target? = null

    val target: Target get() = force ?: BUILT

    private val REAL_ADDRESS = Regex("""https://[a-z0-9]{20}\.supabase\.co""")
    private val REAL_KEY = Regex("""sb_publishable_[A-Za-z0-9_-]{20,}""")
}

/** "Check for yourself" on the page "What is sent": the code that builds the text, and the database's. */
object CommunityLinks {
    const val TEXT = "https://github.com/xlollx/Trackhop/blob/main/android/core/src/main/kotlin/com/xlollx/songport/community/ReportText.kt"
    const val DATABASE = "https://github.com/xlollx/Trackhop/blob/main/community/schema.sql"
}
