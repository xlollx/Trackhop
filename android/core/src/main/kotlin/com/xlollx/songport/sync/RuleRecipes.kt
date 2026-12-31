package com.xlollx.songport.sync

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider

/**
 * Ready-made playlists by rules ([RuleList]): one tap fills the rules in, the user chooses the lists,
 * looks at what comes out and saves. What each one gives is what the same rules written by hand give:
 * there is nothing here that reads or judges songs.
 */
object RuleRecipes {
    enum class Kind {
        /** The service's weekly playlist, less the songs the user already has. */
        WEEKLY_NEW,
        /** Several playlists in one, each song once. */
        TOGETHER,
        /** The songs liked in the last [DAYS] days. */
        LAST_DAYS,
        /** A playlist without the songs of some artists; the blocked ones are filled in. */
        NOT_ARTISTS,
        /** A playlist without explicit songs. */
        CLEAN,
        /** The likes of every service connected, each song once, the latest liked first. */
        ALL_LIKES;

        val key: String get() = name.lowercase()
        companion object { fun of(key: String?): Kind? = entries.firstOrNull { it.key == key?.lowercase() } }
    }

    const val DAYS = 90

    /**
     * One card. [provider]: the connector it is about ([Kind.WEEKLY_NEW] and [Kind.LAST_DAYS]); [weekly]: the name
     * of its weekly playlist. [problem]: why it cannot be used with what is connected, in words: said on
     * the card, before anything is chosen.
     */
    data class Recipe(val kind: Kind, val provider: String? = null, val weekly: String? = null, val problem: String? = null) {
        val id: String get() = kind.key + provider?.let { ":$it" }.orEmpty()
        /** How many lists the user chooses at least. */
        val least: Int get() = when (kind) { Kind.TOGETHER -> 2; Kind.NOT_ARTISTS, Kind.CLEAN -> 1; else -> 0 }
        /** What the user chooses is what to leave out, not what to take from. */
        val leavesOut: Boolean get() = kind == Kind.WEEKLY_NEW
        /** Nothing to choose: the rules are ready. */
        val ready: Boolean get() = kind == Kind.LAST_DAYS || kind == Kind.ALL_LIKES
    }

    /**
     * What fits the services connected now, or [only] that one: what can be used first, what cannot last.
     * Discover Weekly only where the connection can read it: Spotify's rules keep the playlists it makes from
     * the official one ([ChangingPlaylists.weekly]), and there the card says so.
     */
    fun offered(env: Env, only: String? = null): List<Recipe> {
        val services = Providers.connectors().filter { it.requiresAuth && it.isConnected(env) && !it.linkOnly && !RadioConnectors.isRadio(it.id) && it.id != RadioConnectors.SHAZAM && it.id != com.xlollx.songport.shared.SharedProvider.ID }
            .filter { only == null || it.id == only }
        if (services.isEmpty()) return emptyList()
        val weekly = services.mapNotNull { p -> ChangingPlaylists.weekly(p.serviceId)?.let { Recipe(Kind.WEEKLY_NEW, p.id, it) } }
        val refused = if (weekly.any { it.weekly == SPOTIFYS }) null else services.firstOrNull { it.serviceId == "spotify" }?.let { Recipe(Kind.WEEKLY_NEW, it.id, SPOTIFYS, env.text("spotify_own_playlists_note")) }
        return weekly + Recipe(Kind.TOGETHER) + services.filter { it.supportsLikedSongs && !MusicProvider.hidesLikes(it, MusicProvider.LIKED_ID) }.map { Recipe(Kind.LAST_DAYS, it.id) } +
            listOfNotNull(Recipe(Kind.ALL_LIKES).takeIf { only == null && likedServices(env).isNotEmpty() }) + Recipe(Kind.NOT_ARTISTS) + Recipe(Kind.CLEAN) + listOfNotNull(refused)
    }

    /**
     * The connected services whose Liked songs can be read, one connection for each account of a service: what [Kind.ALL_LIKES]
     * is made from. YouTube Music too, which leaves a liked video out of its list: that one is only not there.
     */
    fun likedServices(env: Env): List<MusicProvider> =
        Providers.connectors().filter { it.requiresAuth && it.isConnected(env) && !it.linkOnly && !RadioConnectors.isRadio(it.id) && it.supportsLikedSongs }
            .distinctBy { com.xlollx.songport.data.FileStore.family(it.id) to it.accountName(env) }.take(RuleList.MAX_LISTS)

    /** The rules of [Kind.ALL_LIKES]. */
    fun allLikes(env: Env, id: String, name: String = env.text("recipe_all_likes_name"), order: RuleList.Order = RuleList.Order.ADDED_NEW): RuleList =
        RuleList(id, name, from = likedServices(env).map { liked(env, it) }, order = order)

    private const val SPOTIFYS = "Discover Weekly"

    fun find(env: Env, id: String): Recipe? = offered(env).firstOrNull { it.id == id } ?: Kind.of(id)?.let { k -> offered(env).firstOrNull { it.kind == k } }

    fun title(env: Env, r: Recipe): String = when (r.kind) {
        Kind.WEEKLY_NEW -> env.text("recipe_weekly_title", r.weekly.orEmpty())
        Kind.LAST_DAYS -> env.text("recipe_days_title", DAYS)
        else -> env.text("recipe_" + r.kind.key + "_title")
    }

    /** What it does, in a line; for one that cannot be used, why. */
    fun line(env: Env, r: Recipe): String = r.problem ?: when (r.kind) {
        Kind.WEEKLY_NEW -> env.text("recipe_weekly_desc")
        Kind.LAST_DAYS -> env.text("recipe_days_desc")
        else -> env.text("recipe_" + r.kind.key + "_desc")
    }

    /** What to choose, as the page asks it. */
    fun ask(env: Env, r: Recipe): String = env.text(when (r.kind) { Kind.WEEKLY_NEW -> "recipe_ask_minus"; Kind.TOGETHER -> "recipe_ask_many"; else -> "recipe_ask_one" })

    /** Already chosen when the page opens: for a weekly playlist, the liked songs. */
    fun suggested(env: Env, r: Recipe): List<RuleInput> = if (r.kind != Kind.WEEKLY_NEW) emptyList() else
        listOfNotNull(Providers.byId(r.provider.orEmpty())?.takeIf { it.supportsLikedSongs && !MusicProvider.hidesLikes(it, MusicProvider.LIKED_ID) }?.let { liked(env, it) })

    private fun liked(env: Env, p: MusicProvider) = RuleInput(p.id, MusicProvider.LIKED_ID, env.text("liked_songs"))

    /**
     * The rules [r] fills in with the lists [chosen], under [id], not saved. Reads the service's playlists only to find its
     * weekly one; when it is not among them that is said here, in words.
     */
    suspend fun rules(env: Env, r: Recipe, chosen: List<RuleInput>, id: String): RuleList {
        r.problem?.let { throw ProviderException(it) }
        if (chosen.distinct().size < r.least) throw ProviderException(ask(env, r))
        val first = chosen.firstOrNull()?.name.orEmpty()
        val list = when (r.kind) {
            Kind.WEEKLY_NEW -> {
                val p = Providers.byId(r.provider.orEmpty())?.takeIf { it.isConnected(env) } ?: throw ProviderException(env.text("error_not_connected", r.provider.orEmpty()))
                val weekly = p.playlists(env).firstOrNull { ChangingPlaylists.isWeekly(p.serviceId, it.name) }
                    ?: throw ProviderException(env.text("recipe_weekly_missing", r.weekly.orEmpty(), p.label(env)))
                RuleList(id, env.text("recipe_weekly_name", weekly.name), from = listOf(RuleInput(p.id, weekly.id, weekly.name)), minus = chosen.filter { it.playlistId != weekly.id || it.provider != p.id })
            }
            Kind.TOGETHER -> RuleList(id, env.text("recipe_together_name"), from = chosen)
            Kind.LAST_DAYS -> {
                val p = Providers.byId(r.provider.orEmpty()) ?: throw ProviderException(env.text("error_not_connected", r.provider.orEmpty()))
                RuleList(id, env.text("recipe_days_title", DAYS), from = listOf(liked(env, p)), addedDays = DAYS, order = RuleList.Order.ADDED_NEW)
            }
            Kind.NOT_ARTISTS -> RuleList(id, env.text("recipe_not_artists_name", first), from = chosen, notArtists = env.store.data.settings.blocklist.filter { it.isArtist }.map { it.artist })
            Kind.ALL_LIKES -> allLikes(env, id)
            Kind.CLEAN -> RuleList(id, env.text("recipe_clean_name", first), from = chosen, explicit = false)
        }
        return list.clean()
    }

    /** One list and no rule yet: "without some artists" with nobody blocked. The rules are what the user has to see first, not the songs. */
    fun unwritten(l: RuleList): Boolean = l.from.size == 1 && l.copy(name = "", from = emptyList()) == RuleList(l.id, "")

    /**
     * Whether a sync from [l] should take big changes as they come: a list it is made from renews itself, so most
     * of its songs go every week. By what the service says it is, or its weekly playlist: never by any other name.
     */
    fun renews(env: Env, source: com.xlollx.songport.model.PlaylistRef): Boolean =
        source.provider == RulesProvider.SERVICE && RulesProvider.list(env, source.playlistId.orEmpty())?.let(::renews) == true

    fun renews(l: RuleList): Boolean = l.from.any { i ->
        val service = Providers.byId(i.provider)?.serviceId ?: i.provider
        ChangingPlaylists.autoFollows(service, i.playlistId) || ChangingPlaylists.isWeekly(service, i.name)
    }
}
