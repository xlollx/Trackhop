package com.xlollx.songport.ui

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.net.json
import kotlinx.serialization.Serializable

/**
 * The full pages open over the tabs, and the way back to them (2.6.0). A link inside a page ("Open the 21 in
 * Missing on my server") goes to a tab: every page over the tabs goes, not only the one with the link, or the
 * one below it would hide the place the link leads to. They wait in a [Way], and Back from that place opens
 * them again as they were. Plain Kotlin; MainActivity holds the state.
 */
@Serializable
data class OpenPages(
    val preview: SyncJob? = null, val matches: SyncJob? = null, val target: SyncJob? = null, val wizard: String? = null, val review: String? = null,
    val files: Boolean = false, val log: Boolean = false, val howTo: Boolean = false, val manage: String? = null, val scan: String? = null,
    val unplayable: String? = null, val unplayablePlaylist: String? = null, val transfer: Boolean = false, val stats: Boolean = false, val backup: Boolean = false,
    val connections: Boolean = false, val shared: Boolean = false, val nwayEdit: String? = null, val nwayAt: String? = null, val nwayOpen: String? = null,
    val tips: Boolean = false, val editing: SyncJob? = null, val credits: String? = null,
) {
    /** Which are open, the first of them over the others where nothing else says it ([PageOrder]). */
    val kinds: List<Page> get() = listOfNotNull(
        Page.PREVIEW.takeIf { preview != null }, Page.MATCHES.takeIf { matches != null }, Page.TARGET.takeIf { target != null }, Page.WIZARD.takeIf { wizard != null },
        Page.REVIEW.takeIf { review != null }, Page.FILES.takeIf { files }, Page.LOG.takeIf { log }, Page.HOW_TO.takeIf { howTo }, Page.MANAGE.takeIf { manage != null },
        Page.SCAN.takeIf { scan != null }, Page.UNPLAYABLE.takeIf { unplayable != null }, Page.TRANSFER.takeIf { transfer }, Page.STATS.takeIf { stats },
        Page.BACKUP.takeIf { backup }, Page.CONNECTIONS.takeIf { connections }, Page.SHARED.takeIf { shared }, Page.GROUP_EDIT.takeIf { nwayEdit != null },
        Page.GROUP.takeIf { nwayOpen != null }, Page.TIPS.takeIf { tips }, Page.EDITOR.takeIf { editing != null }, Page.CREDITS.takeIf { credits != null },
    )

    /** Only the pages something is being typed in: an editor, a key's set-up. */
    fun typedIn() = OpenPages(wizard = wizard, nwayEdit = nwayEdit, nwayAt = nwayAt, editing = editing)

    /** The name of [page]'s own content: another sync's review is another page. Its saved state waits under it. */
    fun key(page: Page): String = when (page) {
        Page.PREVIEW -> "preview:" + preview?.id
        Page.MATCHES -> "matches:" + matches?.id
        Page.TARGET -> "target:" + target?.id
        Page.WIZARD -> "wizard:$wizard"
        Page.REVIEW -> "unmatched:$review"
        Page.FILES -> "files"
        Page.LOG -> "log"
        Page.HOW_TO -> "howto"
        Page.MANAGE -> "manage:$manage"
        Page.SCAN -> "scan:$scan"
        Page.UNPLAYABLE -> "unplayable:$unplayable"
        Page.TRANSFER -> "transfer"
        Page.STATS -> "stats"
        Page.BACKUP -> "backup"
        Page.CONNECTIONS -> "connections"
        Page.SHARED -> "shared"
        Page.GROUP_EDIT -> "nway-edit:$nwayEdit"
        Page.GROUP -> "nway:$nwayOpen"
        Page.TIPS -> "tips"
        Page.EDITOR -> "edit:" + editing?.id
        Page.CREDITS -> "credits:" + credits?.hashCode()
    }
}

enum class Page { PREVIEW, MATCHES, TARGET, WIZARD, REVIEW, FILES, LOG, HOW_TO, MANAGE, SCAN, UNPLAYABLE, TRANSFER, STATS, BACKUP, CONNECTIONS, SHARED, GROUP_EDIT, GROUP, TIPS, EDITOR, CREDITS }

/** Which page lies over which: the one opened last is on top. */
object PageOrder {
    /** [was], from the lowest to the top, with the pages that closed gone and those just opened over the others. [open]: as [OpenPages.kinds] says them. */
    fun next(was: List<Page>, open: List<Page>): List<Page> = was.filter { it in open } + open.filter { it !in was }.reversed()

    fun encode(l: List<Page>): String = l.joinToString(",") { it.name }
    fun decode(s: String): List<Page> = s.split(',').mapNotNull { n -> Page.entries.firstOrNull { it.name == n } }
}

/** Where a link was tapped: the tab, the pages open over it with their order, and the tab [to] it went to, whose Back leads here again. */
@Serializable
data class Way(val tab: Int, val to: Int, val pages: OpenPages, val order: List<Page>) {
    /** The page that was on the screen: its saved state waits for it. */
    val top: String? get() = order.lastOrNull()?.let { pages.key(it) }

    companion object {
        /** More than this many links one from another, and the first is forgotten. */
        const val MOST = 5

        fun encode(l: List<Way>): String = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(serializer()), l)
        fun decode(s: String): List<Way> = runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(serializer()), s) }.getOrDefault(emptyList())
    }
}
