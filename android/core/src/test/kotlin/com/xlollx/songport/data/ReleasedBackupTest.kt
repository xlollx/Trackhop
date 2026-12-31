package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.net.json
import com.xlollx.songport.plugins.PluginsSwitch
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.ServerKeys
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * Files of the released 2.4.6, written by its own code (src/test/resources/invisible: its state, its
 * `.trackhop` file with the history, its encrypted backup with two sign-ins): this version reads them
 * whole, and with plugins off, as every build is, it writes files with no field 2.4.6 does not have.
 */
class ReleasedBackupTest {
    private fun file(name: String) = File("src/test/resources/invisible/$name").readText()
    private val state = json.decodeFromString<StoreData>(file("store-2.4.6.json"))
    private val password = "correct horse battery"

    @After fun tearDown() { Providers.pluginSources = null; PluginsSwitch.force = null }

    private fun assertRestored(env: ContractEnv, s: ConfigBackup.Summary) {
        assertEquals(state.jobs.size, s.syncs)
        assertEquals(0, s.plugins)
        val d = env.store.data
        assertEquals(state.jobs.map { listOf(it.id, it.name, it.source, it.target, it.schedule, it.at, it.mirrorRemovals) }, d.jobs.map { listOf(it.id, it.name, it.source, it.target, it.schedule, it.at, it.mirrorRemovals) })
        assertEquals(state.settings.connectors, d.settings.connectors)
        assertEquals(state.matchCache, d.matchCache)
        assertEquals(state.ignoredTracks, d.ignoredTracks)
    }

    @Test fun aSetUpOf246IsReadWhole() {
        val env = ContractEnv()
        val s = ConfigBackup.import(env, ConfigBackup.read(file("setup-2.4.6.trackhop")))
        assertRestored(env, s)
        assertEquals(state.reports.map { it.id }, env.store.data.reports.map { it.id })
    }

    @Test fun anEncryptedBackupOf246IsReadWithItsSignIns() {
        val env = ContractEnv()
        val opened = EncryptedBackup.unwrap(file("setup-2.4.6-encrypted.trackhop"), password.toCharArray())
        assertNull(opened.secrets.pluginKeys)
        val s = ConfigBackup.import(env, ConfigBackup.read(opened.plain))
        val r = EncryptedBackup.restore(env, opened.secrets, replace = false, webHere = null)
        assertRestored(env, s)
        assertEquals(2, r.signIns)
        assertEquals("refresh-of-the-test", env.tokens.get("spotify")!!.refreshToken)
        assertEquals("anna", env.tokens.get("subsonic")!!.extra["user"])
    }

    /** Of the file itself, its first level; what is inside, type by type: [everyKeyOf246IsWhatItWasAndNewOnesAreKnown]. */
    @Test fun aSetUpWrittenNowHasTheTopFieldsOf246AndTwoMore() {
        PluginsSwitch.force = false
        val env = ContractEnv().apply { store.update { state } }
        // Even where a plugin was once installed, by a version that had them on.
        Providers.pluginSources = { error("asked for the plugins while they are off") }
        val now = ConfigBackup.export(env, "test", history = true)
        // Two more: which matches the engine found by itself (2.5.0), how many songs were added so far (2.6.0). 2.4.6 reads past a field it does not know.
        assertEquals(json.parseToJsonElement(file("setup-2.4.6.trackhop")).jsonObject.keys + "autoMatches" + "added", json.parseToJsonElement(now).jsonObject.keys)
        val opened = EncryptedBackup.unwrap(EncryptedBackup.wrap(now, EncryptedBackup.collect(env), password.toCharArray()), password.toCharArray())
        assertNull(opened.secrets.pluginKeys)
        assertFalse(json.encodeToString(EncryptedBackup.Secrets.serializer(), opened.secrets).contains("plugin", ignoreCase = true))
    }

    /**
     * Keys and values 2.4.6 does not know, each looked at once: 2.4.6 leaves out a key it does not know
     * (`ignoreUnknownKeys`), so a new one is harmless where its absence is. A new value of an enum is not:
     * 2.4.6 cannot read a file that holds it. Add a line here only after thinking of 2.4.6 reading it.
     */
    private val known = setOf(
        // The notices read on trackhop.org (2.6.0), on or off when chosen: 2.4.6 has none.
        "data.Settings.siteNotices",
        // The service music links open on (2.6.0): 2.4.6 asks what to do with a link, as ever.
        "data.Settings.openOn",
        // The copies of a server's play counts (2.6.0): their switch, a few of them in the file, and the day a Hopback made of two counts
        // from. 2.4.6 takes no copies, leaves those of the file out, and shows such a Hopback with its period and not the day.
        // The monthly notice of Hopback (2.6.0), off by default: 2.4.6 has none.
        "data.Settings.hopbackNotice",
        "data.Settings.playHistory", "data.ConfigBackup.Snapshot.playCounts", "sync.Wrapped.Saved.since",
        // The syncs a day's limit stopped go on by themselves (2.5.0): read by 2.4.6, they wait for the person, as they did there.
        "data.StoreData.dailyResume", "model.SyncReport.dailyStop",
        // A turn the person stopped before it started (2.5.0): 2.4.6 shows a run with nothing to do.
        "model.SyncReport.stopped", "model.SyncReport.roundEnds",
        // Since when a new sync's time of day counts (2.5.0): 2.4.6 leaves it out, and there that sync waits for a first run by hand, as it always did.
        "model.SyncJob.timedFrom",
        // Web plugins (off): written only where some are installed.
        "data.ConfigBackup.Snapshot.plugins", "data.EncryptedBackup.Secrets.pluginKeys",
        // The plugins a set-up was using, and the restored syncs that wait for theirs (win/community): left out when there are none.
        "data.ConfigBackup.Snapshot.pluginsUsed", "data.StoreData.pluginWaits",
        // Which of a set-up's matches the engine found by itself (2.5.0): 2.4.6 takes them all as chosen, as it did.
        "data.ConfigBackup.Snapshot.autoMatches",
        // An exact copy whose own songs wait for a yes (2.5.0), and why a run left them there: 2.4.6 has no such wait and removes them at its next run, as it does for every exact copy.
        "model.SyncJob.unconfirmedExact", "model.SyncReport.heldWhy",
        // A multi sync that only reads the playlist it starts from (2.5.0): 2.4.6 brings the list back to it too, as it did.
        "shared.SharedGroup.copyOnly",
        // 2.6.0: a playlist others may follow by its link; false, as every group so far, where it is not written.
        "shared.SharedGroup.follow",
        // What a source counts and does not list, the songs a playlist keeps to itself and those no listing has shown yet (2.5.0):
        // the memory of one device, not in the file. 2.4.6 leaves them out and removes as it always did.
        "data.StoreData.listingGaps", "data.PairState.held", "data.PairState.unseen",
        // The songs a multi sync's playlist counts and hides (2.5.0), in the same memory: 2.4.6 removes nothing while there are any.
        "data.PairState.hidden", "data.PairState.lost",
        // The songs a sync's target is known to hold, and how many of them wait to be added again (2.6.0), in the same memory: 2.4.6 adds at once what is not listed, as it did.
        "data.StoreData.targetSongs", "model.SyncReport.addsWaiting",
        // The songs a run left out because they were ignored before, by name (2.6.0), in the run history only: 2.4.6 shows their number alone, as it did.
        "model.SyncReport.keptOut",
        // What stayed behind, to be said after a restore (2.5.0): 2.4.6 says nothing of it, as it did. Left out when there is nothing.
        "data.ConfigBackup.Snapshot.sharedLeft", "data.ConfigBackup.Snapshot.folders",
        // The songs ticked "got it", the sentences written, the total of added songs, the app's language, a server's look (2.6.0): 2.4.6 asks for them again, as it did.
        "data.ConfigBackup.Snapshot.got", "data.ConfigBackup.Snapshot.signed", "data.ConfigBackup.Snapshot.added", "data.ConfigBackup.Snapshot.language", "data.ConfigBackup.Snapshot.pages",
        "data.WantedMark.until",
        // A server's webhook and API token (2.6.0): only in the encrypted file, and in the plain one that they were there. 2.4.6 does without.
        "data.EncryptedBackup.Secrets.server", "data.ConfigBackup.Snapshot.serverLeft",
        // How many days the copies in the backup folder are kept (2.6.0): 2.4.6 deletes none there, whatever it says, as it did.
        "data.Settings.backupKeepDays",
        // The user's own files in a Spotify playlist (2.6.0): off unless turned on, and in the file only what a sync holds for them.
        // 2.4.6 leaves the option and its songs out, and such a sync is written for it as one that only adds: it removes nothing there (OwnFiles.forOlder).
        "model.SyncJob.ownFiles", "data.StoreData.ownFiles", "data.StoreData.ownFilesTold", "data.ConfigBackup.Snapshot.ownFiles",
        "data.StoreData.ownFilesRemovals", "data.ConfigBackup.Snapshot.ownFilesRemovals",
        // For how long the time machine keeps a playlist's versions, and the playlists by rules (2.6.0): 2.4.6 has neither. A sync from
        // a playlist by rules has a source it does not know: its runs end with an error before anything is written, and remove nothing.
        "data.Settings.historyDays", "data.Settings.ruleLists",
        // The Telegram chats used for music (2.6.0): the same for a sync from one of them.
        "data.Settings.musicChats",
        // Whether the news about the playlists are told, and the playlists kept an eye on (2.6.0): 2.4.6 tells none.
        "data.Settings.watchNotices", "data.Settings.watched",
        // The copies of playlists that came by link and are updated by the next one (2.6.0): 2.4.6 keeps their file and their syncs.
        "data.Settings.linkCopies",
        // The pairs of songs told apart in the review (2.6.0), left out of the file when there are none: 2.4.6 may match them again, as it did.
        "data.StoreData.twoSongs", "data.ConfigBackup.Snapshot.twoSongs",
        // A song that is several tracks on the other service (2.6.0), written only where there is one: 2.4.6 reads its first track as the match, and a pair's state as before.
        "sync.ReviewDecision.tracks", "data.PairState.more", "data.PairState.partsTold", "model.MatchReview.parts",
        // The proposals of that kind, and in the file those answered "Not this" (2.6.0): 2.4.6 makes none.
        "data.StoreData.partsOffers", "data.ConfigBackup.Snapshot.partsOffers",
        // The versions put in the place of songs that do not play (2.6.0), left out of the file when there are none: 2.4.6 and 2.5.0 may propose one again, as they did.
        "data.ConfigBackup.Snapshot.putIn",
        // The songs and artists left out of Hopback, and the month before in a Hopback of a month (2.6.0): 2.4.6 shows the figures as they were made, and compares nothing.
        "data.Settings.hopbackLeftOut", "sync.Wrapped.Saved.playsBefore", "sync.Wrapped.Saved.topArtistBefore",
        // The do-it-yourself services' recipes (2.6.0, off): written only where there are some. 2.4.6 leaves them out, and their syncs find no such service, as those of a web plugin do.
        "data.ConfigBackup.Snapshot.diy",
        // The songs kept or taken out as they did not play, and whether they are looked for again (2.6.0): left out of the file when there are none.
        // 2.4.6 does not look for them, and its syncs may add one taken out again, as they did. The new types are only in there, so it reads none of their values.
        "data.Settings.playsAgain", "data.ConfigBackup.Snapshot.playsAgain",
        // The options kept under a name (2.6.0): a copy is given to a sync, so the syncs are the same without them. 2.4.6 leaves them out.
        "data.Settings.syncProfiles",
        // The Plex accounts whose own stars may be changed (2.6.0): 2.4.6 leaves it out, and copies no stars to Plex.
        "data.Settings.starsReplace",
        // The folder of playlist files that is watched (2.6.0): a device's own, blank in the file, which only says there was one ("watched" in
        // folders: a word 2.4.6 and 2.5.0 pass over). They watch none, and its playlists stay File playlists like the others.
        "data.Settings.watchedFolder",
        // The folders of playlists kept in sync, the ones File playlists are in, and the one a sync's new playlist goes in (2.6.0): 2.4.6 has no folders.
        // It looks at none, and makes the playlist outside of them. The last is left out of the file when there is none.
        "data.Settings.keptFolders", "data.Settings.fileFolders", "model.PlaylistRef.folders",
        // Which playlists a run was about, in the run history only, and the syncs turned off to put a playlist back (2.6.0), which stay on
        // the device: 2.4.6 leaves those off, without saying why.
        "model.SyncReport.sourceService", "model.SyncReport.sourceName", "model.SyncReport.targetService", "model.SyncReport.targetName", "model.SyncReport.targetAccount",
        "data.StoreData.undoPauses",
        // Which edition of an album, and on YouTube the song or its video, among tracks that are the same recording (2.6.0), left out of the file
        // when nobody chose: 2.4.6 and 2.5.0 take the one they find, as they did, and what was added before stays as it is.
        "data.Settings.edition", "data.Settings.media", "model.MatchPolicy.edition", "model.MatchPolicy.media",
        // A description that goes on following the source's, and what was written so far (2.6.0), left out where no sync does: 2.4.6 and 2.5.0 leave
        // the target's as it is. Back from them without what was written, a sync takes the text for a person's: it says so and leaves it.
        "model.SyncJob.followDescription", "data.StoreData.descriptions", "data.ConfigBackup.Snapshot.descriptions",
    )
    /** Types new since 2.4.6, all of them inside a key above. */
    private val knownTypes = setOf("model.PlaylistFolder", "sync.KeptFolder", "sync.FolderPlacing", "sync.KeptKind", "sync.ListingGap", "sync.TargetSongs", "sync.HiddenSongs", "sync.HiddenSongs.Mark", "sync.HiddenSongs.Why", "sync.DailyResume.Plan", "model.DailyStop", "plugins.SavedPlugin", "plugins.SavedKey", "plugins.UsedPlugin",
        "sync.RuleList", "sync.RuleInput", "sync.RuleList.Order", "chat.MusicChat", "sync.WatchedPlaylist",
        "diy.SavedDiy", "kotlinx.serialization.json.JsonElement", "kotlinx.serialization.json.JsonNull", "sync.OwnFiles.Removes", "model.KeptOutSong", "sync.LinkCopy", "sync.HopbackLeftOut.Entry", "sync.SongPart", "sync.PartsOffer",
        "sync.PlaysAgain.Song", "sync.PlaysAgain.State", "sync.AfterPutBack.Paused",
        "sync.SyncProfile", "sync.ProfileChanges", "sync.BulkEdit.Ratings", "sync.DescriptionFollow.State")

    /** One line per difference between [then] and [now] that nobody has looked at. */
    private fun differences(then: Map<String, Map<String, String>>, now: Map<String, Map<String, String>>): List<String> =
        then.flatMap { (type, keys) ->
            val here = now[type] ?: return@flatMap listOf("$type is gone")
            keys.mapNotNull { (k, v) -> if (here[k] == v) null else "$type.$k was \"$v\", is ${here[k]?.let { "\"$it\"" } ?: "gone"}" } +
                (here.keys - keys.keys).filter { "$type.$it" !in known }.map { "$type.$it is new" }
        } + (now.keys - then.keys - knownTypes).map { "$it is new" }

    @Test fun everyKeyOf246IsWhatItWasAndNewOnesAreKnown() {
        val then = json.decodeFromString<Map<String, Map<String, String>>>(file("shape-2.4.6.json"))
        val now = SavedShape.now()
        assertEquals("what is saved changed: see [known]", "", differences(then, now).joinToString("\n"))
        // And the check sees what it is for.
        val job = "model.SyncJob"
        fun with(type: String, k: String, v: String?) = then + (type to (then.getValue(type).let { if (v == null) it - k else it + (k to v) }))
        assertEquals(1, differences(then, with(job, "enabled", "= Int") + (now - then.keys)).size)
        assertEquals(1, differences(then, with(job, "enabled", null)).size)
        assertEquals(1, differences(then, with(job, "somethingNew", "= Boolean")).size)
        assertEquals(1, differences(then, with("model.Schedule", "EVERY_MINUTE", "value")).size)
    }

    /** The state of 2.4.5 as 2.4.6 left it: nothing to move a second time. */
    @Test fun theStateOf246IsAlreadyInOrder() = assertEquals(state, ServerKeys.normalized(state))
}
