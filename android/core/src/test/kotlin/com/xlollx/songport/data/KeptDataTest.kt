package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.KeptDataTest.In.AGAIN
import com.xlollx.songport.data.KeptDataTest.In.DEVICE
import com.xlollx.songport.data.KeptDataTest.In.ENCRYPTED
import com.xlollx.songport.data.KeptDataTest.In.FILE
import com.xlollx.songport.data.KeptDataTest.In.HISTORY
import com.xlollx.songport.data.KeptDataTest.In.JOINED
import com.xlollx.songport.data.KeptDataTest.In.MISSED
import com.xlollx.songport.model.DailyStop
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.diy.FakeSite
import com.xlollx.songport.diy.SavedDiy
import com.xlollx.songport.plugins.SavedKey
import com.xlollx.songport.plugins.SavedPlugin
import com.xlollx.songport.plugins.UsedPlugin
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedCollection
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.DecisionKind
import com.xlollx.songport.sync.HandedOver
import com.xlollx.songport.sync.ReviewDecision
import com.xlollx.songport.sync.ServerKeys
import com.xlollx.songport.sync.SongPart
import com.xlollx.songport.sync.Wrapped
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Everything Trackhop keeps, and what its backups do with it: who changes phone, or moves between the
 * app and Desktop or Docker, loses nothing that nobody thought about.
 *
 * A new field, setting, key-value store or file fails here until it is in the tables below. Decide first:
 * would a person miss it on a new phone? Then it goes in [ConfigBackup.Snapshot] (a secret in
 * [EncryptedBackup] only) and in the texts that say what a backup holds. If not, say here why.
 */
@OptIn(ExperimentalSerializationApi::class)
class KeptDataTest {
    // The sync of the tests is between two File playlists: with those here, it waits for no plugin.
    init { Providers.install(emptyList(), singletons = listOf(LocalFilesProvider)) }
    @After fun tearDown() = Providers.install(emptyList())

    enum class In {
        /** In the `.trackhop` file; it takes the place of what is here. */
        FILE,
        /** In the file; what is here and not in the file stays beside it. */
        JOINED,
        /** In the file when the run history is asked for. */
        HISTORY,
        /** Only in the encrypted backup. */
        ENCRYPTED,
        /** In none: it speaks of this device, or has to be chosen again on another one. */
        DEVICE,
        /** In none: found or worked out again by itself. */
        AGAIN,
        /** In none, though a person may miss it. Known, and still to be decided. */
        MISSED,
    }

    // ---------------------------------------------------------------- the state: store.json

    private val state = mapOf(
        "jobs" to JOINED, "reports" to HISTORY, "matchCache" to JOINED, "autoMatches" to JOINED, "ignoredTracks" to JOINED,
        "reviewDecisions" to JOINED, "twoSongs" to JOINED, "partsOffers" to JOINED, "settings" to FILE, "wrapped" to HISTORY, "serverKeys" to FILE,
        // The user's own multi syncs; a playlist shared with other people stays with this device's key.
        "groups" to JOINED, "collections" to MISSED,
        "droppedAdded" to JOINED, // the songs counted by runs no longer in the history: the larger of the two totals
        "handedOver" to MISSED, // the syncs arrive turned off, without the word that the server runs them
        "serverPairs" to MISSED,
        "wanted" to JOINED, "wantedSince" to AGAIN, "wantedImports" to AGAIN, // only those ticked "got it"
        "signed" to JOINED, // a sentence taken away by hand is not added once more
        "pluginWaits" to AGAIN, // the restore writes down again which syncs wait for a plugin; the file says which plugins were in use
        "matchUsed" to AGAIN, "missCache" to AGAIN, "missRevision" to AGAIN, "serverMissRevision" to AGAIN, "presentUnlisted" to AGAIN,
        "keptOnRemoval" to AGAIN, "lastWrites" to AGAIN, "quota" to AGAIN, "idChecks" to AGAIN,
        "pairStates" to AGAIN, // the first run of a two-way pair notes the state and removes nothing
        "listingGaps" to AGAIN, // each run counts its source again; the restore only marks the syncs that had run, so their first run here removes nothing on a gap it has not seen before
        "targetSongs" to AGAIN, // the first run on another device notes what the target holds
        "removalConfirmations" to DEVICE, "shrinkConfirmations" to DEVICE, // a yes to one run
        // The songs a sync holds for the user's own files: without them the next device could take one off once its file is gone.
        "ownFiles" to JOINED,
        // What each sync wrote as its target's description: without it Trackhop's own text would pass for a person's, and be followed no more.
        // What is here stays before the file's: it is the later one. An older file's text no longer matches the target's, and the sync stops there: nothing of a person's is replaced.
        "descriptions" to JOINED,
        "ownFilesRemovals" to AGAIN, // never in the state itself: each file's own, beside its syncs (OwnFilesTest)
        "ownFilesTold" to AGAIN, // that a sync leaves the files out is said once more on the new device
        "toFixLater" to DEVICE, "scheduleOffer" to DEVICE, "scheduleOffered" to DEVICE, "dailyResume" to DEVICE,
        "undoPauses" to DEVICE, // the syncs turned off to put a playlist back here, still to be answered about
    )

    private fun fullState() = StoreData(
        jobs = listOf(SyncJob("j", "A sync", PlaylistRef("csv", "a", "a"), PlaylistRef("csv", "b", "b"), scheduledOn = "x", followDescription = true)),
        reports = listOf(SyncReport("r", "j", "A sync", 1, 1)), droppedAdded = 3,
        matchCache = mapOf("a:1>b" to "x"), autoMatches = mapOf("a:1>b" to "1|x"), matchUsed = mapOf("a:1>b" to 1),
        missCache = mapOf("a:2>b" to 1L), missRevision = 1, serverMissRevision = 1, presentUnlisted = mapOf("p" to 1L), keptOnRemoval = mapOf("k" to 1L),
        lastWrites = mapOf("j" to LastWrites("b")), ignoredTracks = setOf("a:3>b"), settings = Settings(isrcLookup = false),
        quota = mapOf("youtube" to QuotaDay("2026-12-23", 1)), removalConfirmations = mapOf("j" to RemovalConfirmation(setOf("x"), 1)), shrinkConfirmations = mapOf("j" to 1L),
        wrapped = listOf(Wrapped.Saved("w", 1, 2026, 10)), pairStates = mapOf("p" to PairState("a", "b")),
        listingGaps = mapOf("j" to com.xlollx.songport.sync.ListingGap("csv|a", gap = 2)),
        targetSongs = mapOf("j" to com.xlollx.songport.sync.TargetSongs("csv|b", setOf("x"))),
        wanted = mapOf("w" to WantedMark(1, got = true)), wantedSince = 1, wantedImports = listOf(WantedImport("app", "A song")),
        twoSongs = mapOf("a:4 | b:5" to 1L),
        partsOffers = mapOf("a:6>b" to com.xlollx.songport.sync.PartsOffer(SongPart("6", "A / B"), listOf(SongPart("7", "A"), SongPart("8", "B")), at = 1, refused = true)),
        reviewDecisions = mapOf("a:3>b" to ReviewDecision(DecisionKind.IGNORE, null, 1)), handedOver = mapOf("j" to HandedOver("s", 1, true)), serverPairs = mapOf("j" to "s"),
        groups = listOf(SharedGroup("0123456789abcdef", "A multi sync", "c", "c", "", transport = Invite.LOCAL)),
        collections = listOf(SharedCollection("c", SharedGroup("fedcba9876543210", "Shared", "c", "c", ""))),
        signed = mapOf("s" to 1L), toFixLater = mapOf("r" to setOf("x")), idChecks = mapOf("plex" to 1L), scheduleOffer = "r", scheduleOffered = setOf("j"),
        dailyResume = mapOf("j" to DailyResume.Plan("youtube", 1, 1, "")), undoPauses = listOf(com.xlollx.songport.sync.AfterPutBack.Paused(setOf("j"), "b", 1)), serverKeys = ServerKeys.REVISION, pluginWaits = setOf("j"),
        descriptions = mapOf("j" to com.xlollx.songport.sync.DescriptionFollow.State("csv|b", "csv|a", "A text", "A text", "A text")),
        ownFiles = mapOf("j" to setOf("x")), ownFilesTold = setOf("j"), ownFilesRemovals = mapOf("j" to com.xlollx.songport.sync.OwnFiles.Removes(mirror = true)),
    )

    @Test fun everyFieldOfTheStateIsDecided() = decided("StoreData (FileStore.kt)", state.keys, StoreData.serializer().descriptor.elementNames.toSet())

    @Test fun theFileHoldsOfTheStateWhatTheTableSays() {
        val full = fields(fullState()); val empty = fields(StoreData())
        assertEquals("give these a value in fullState()", emptyList<String>(), state.keys.filter { full[it] == empty[it] })
        for (history in listOf(false, true)) {
            val from = ContractEnv().apply { store.update { fullState() } }
            val to = ContractEnv()
            val before = fields(to.store.data)
            ConfigBackup.import(to, ConfigBackup.read(ConfigBackup.export(from, "Trackhop test (Android)", history = history)), replacesOther = true)
            val after = fields(to.store.data); val sent = fields(from.store.data)
            for ((name, how) in state - "settings") when {
                // This device takes a key of its own in it.
                name == "wanted" -> assertEquals(listOf("w"), to.store.data.wanted.filterValues { it.got && it.firstSeen == 1L }.keys.toList())
                name == "groups" -> assertEquals(listOf("0123456789abcdef"), to.store.data.groups.map { it.id })
                how == FILE || how == JOINED || (how == HISTORY && history) -> assertEquals("$name does not come with the file", sent[name], after[name])
                else -> assertEquals("$name is said to stay on the device", before[name], after[name])
            }
        }
    }

    // ---------------------------------------------------------------- the settings

    private val settings = mapOf(
        "isrcLookup" to FILE, "descriptionSignature" to FILE, "destinationCopies" to FILE, "fileNameLayout" to FILE, "unplayableCheck" to FILE,
        "deezerRedirectUrl" to FILE, "concertCity" to FILE, "wrappedSkipped" to FILE, "wrappedSource" to FILE, "wrappedPeriod" to FILE, "roastLevel" to FILE,
        "roastAdultConfirmed" to FILE, "artistAlerts" to FILE, "artistAlertsWeekly" to FILE, "artistAlertKinds" to FILE, "skipAiArtists" to FILE,
        // Seen once, on either: never shown again.
        "connectorsInit" to FILE, "onboardingDone" to FILE, "tourDone" to FILE, "tipsPillDismissed" to FILE,
        "connectors" to JOINED, "connectorNames" to JOINED, "connectorColors" to JOINED, "radioStations" to JOINED, "extraAccounts" to JOINED, "clientIds" to JOINED,
        "labels" to JOINED, "savedSchedules" to JOINED, "blocklist" to JOINED, "followedArtists" to JOINED, "followedVenues" to JOINED, "discogsWantAlerts" to JOINED,
        "vanishedHiddenSyncs" to JOINED, "aiNotAi" to JOINED, "fileNamePatterns" to JOINED, "hopbackLibraries" to JOINED, "hopbackLeftOut" to JOINED,
        "playHistory" to FILE, "hopbackNotice" to FILE, "siteNotices" to FILE, "openOn" to FILE,
        "edition" to FILE, "media" to FILE, // which of the tracks that are the same recording is taken, for the syncs that say nothing themselves
        "syncProfiles" to JOINED, // the options kept under a name
        "starsReplace" to FILE, // the Plex accounts whose own stars a sync may change
        "historyDays" to FILE, "ruleLists" to JOINED, // the time machine's days; the playlists by rules
        "musicChats" to JOINED, // the Telegram chats used for music; their bot comes with the notification channels
        "linkCopies" to JOINED, // the copies of playlists sent by link, which their next links update: their files and syncs are in the file too
        "watchNotices" to FILE, "watched" to JOINED, // the playlists kept an eye on, and whether their changes are told
        "keptFolders" to JOINED, "fileFolders" to JOINED, // the folders kept in sync, and those the File playlists came from
        "playsAgain" to FILE,
        "clientSecrets" to ENCRYPTED,
        // The folders, and what depends on one: another device has others.
        "backupFolder" to DEVICE, "backupKeepDays" to DEVICE, "backupSchedule" to DEVICE, "wantedFolder" to DEVICE, "wantedFolderFormats" to DEVICE, "wantedFolderPerSync" to DEVICE,
        "gamesFolder" to DEVICE, "cloneHeroFolder" to DEVICE, "kodiFolder" to DEVICE, "watchedFolder" to DEVICE,
        // Only with this phone linked to the user's server (its address and token are sign-ins).
        "wantedSendToServer" to DEVICE, "logsToServer" to DEVICE,
        "appLock" to DEVICE, "deviceId" to DEVICE, "whatsNewSeen" to DEVICE, "preview2" to DEVICE, "supportPromptReport" to DEVICE, "supportPromptDone" to DEVICE,
        "appOpens" to DEVICE, "supportNudgeSeen" to DEVICE, "aiListAt" to DEVICE,
        "dynamicColor" to AGAIN, // an old switch, read into wallpaperAccents
    ) + (ConfigBackup.APP_SETTINGS + ConfigBackup.NEW_ON_SERVER + ConfigBackup.SERVER_SETTINGS).associateWith { FILE }

    /** A value for the settings a made-up one does not do for: the file's, then what a device in use has of its own. */
    private val samples = mapOf(
        "clientIds" to ("""{"youtube":"a"}""" to """{"spotify":"b"}"""), "clientSecrets" to ("""{"youtube":"a"}""" to """{"spotify":"b"}"""),
        "extraAccounts" to ("""{"spotify":["2"]}""" to """{"tidal":["2"]}"""), "connectors" to ("""["spotify","spotify@2"]""" to """["tidal"]"""),
        "connectorNames" to ("""{"spotify":"Mine"}""" to """{"tidal":"Ours"}"""), "connectorColors" to ("""{"spotify":"red"}""" to """{"tidal":"blue"}"""),
        "radioStations" to ("""{"radio":{"station":"A","stream":"https://a.example.org"}}""" to """{"radio@2":{"station":"B","stream":"https://b.example.org"}}"""),
        "labels" to ("""[{"id":"l1","color":"#112233","name":"A"}]""" to """[{"id":"l2","color":"#445566","name":"B"}]"""),
        "savedSchedules" to ("""[{"id":"s1","everyMinutes":60}]""" to """[{"id":"s2","everyMinutes":120}]"""),
        "syncProfiles" to ("""[{"id":"p1","name":"A","wifiOnly":true}]""" to """[{"id":"p2","name":"B","wifiOnly":true}]"""),
        "blocklist" to ("""[{"artist":"A"}]""" to """[{"artist":"B"}]"""), "followedArtists" to ("""[{"name":"A"}]""" to """[{"name":"B"}]"""),
        "followedVenues" to ("""[{"id":"tm:1","name":"A"}]""" to """[{"id":"tm:2","name":"B"}]"""),
        "discogsWantAlerts" to ("""{"1":{"newCopy":true}}""" to """{"2":{"newCopy":true}}"""),
        "vanishedHiddenSyncs" to ("""["a"]""" to """["b"]"""), "aiNotAi" to ("""["a"]""" to """["b"]"""), "fileNamePatterns" to ("""["%a"]""" to """["%t"]"""),
        "hopbackLeftOut" to ("""[{"artist":"A"}]""" to """[{"artist":"B","title":"C"}]"""),
        "hopbackLibraries" to ("""[{"connector":"spotify"}]""" to """[{"connector":"tidal"}]"""),
        "ruleLists" to ("""[{"id":"r1","name":"A"}]""" to """[{"id":"r2","name":"B"}]"""),
        "musicChats" to ("""[{"channel":"c1"}]""" to """[{"channel":"c2"}]"""),
        "watched" to ("""[{"provider":"deezer","playlistId":"1","name":"A"}]""" to """[{"provider":"deezer","playlistId":"2","name":"B"}]"""),
        "linkCopies" to ("""[{"id":"a","number":1,"name":"A","file":"a","jobId":"j"}]""" to """[{"id":"b","number":1,"name":"B","file":"b","jobId":"k"}]"""),
        "keptFolders" to ("""[{"id":"1","provider":"deezer","folder":[{"id":"f","name":"A"}],"target":"tidal"}]""" to """[{"id":"2","provider":"deezer","folder":[{"id":"g","name":"B"}],"target":"tidal"}]"""),
        "fileFolders" to ("""{"a":["A"]}""" to """{"b":["B"]}"""),
        "edition" to ("\"deluxe\"" to "\"original\""), "media" to ("\"video\"" to "\"song\""),
        "wrappedSkipped" to ("""["a"]""" to """["b"]"""), "starsReplace" to ("""["plex"]""" to """["plex@2"]"""), "discoverOrder" to ("""["concerts"]""" to """["records"]"""),
        "artistAlertKinds" to ("""{"merch":false}""" to """{"records":false}"""), "concertAlerts" to ("""{"sales":false}""" to """{"changes":false}"""),
        "backupSchedule" to ("\"DAILY\"" to "\"WEEKLY\""), "supportPromptReport" to ("\"a\"" to "\"b\""), "themeFillCards" to ("true" to "false"), "siteNotices" to ("true" to "false"),
        "themeStyle" to ("\"walnut\"" to "\"classic\""), "widgetStyle" to ("\"satin\"" to "\"vinyl\""), "dynamicColor" to ("false" to "false"),
    )

    /** Every setting away from its default, as [here] (a device in use) or as the one that writes the file. A yes or no has two values: the device in use keeps the default. */
    private fun fullSettings(here: Boolean): Settings {
        val d = Settings.serializer().descriptor
        val defaults = fields(Settings())
        return json.decodeFromJsonElement(Settings.serializer(), JsonObject((0 until d.elementsCount).associate { i ->
            val name = d.getElementName(i)
            val given = samples[name]?.let { json.parseToJsonElement(if (here) it.second else it.first) }
            // Encoded as the class writes them: with every field of theirs.
            name to (given ?: when (d.getElementDescriptor(i).kind) {
                PrimitiveKind.BOOLEAN -> (defaults[name] as JsonPrimitive).booleanOrNull!!.let { JsonPrimitive(if (here) it else !it) }
                PrimitiveKind.INT, PrimitiveKind.LONG -> JsonPrimitive(if (here) 17 else 18)
                PrimitiveKind.STRING -> JsonPrimitive(if (here) "here" else "there")
                else -> error("give $name two values in samples")
            })
        }))
    }

    @Test fun everySettingIsDecided() = decided("Settings (FileStore.kt)", settings.keys, Settings.serializer().descriptor.elementNames.toSet())

    private fun device(s: Settings? = null) = ContractEnv().apply { if (s != null) store.updateSettings { s }; ConfigBackup.deviceId(this) }

    @Test fun theFileHoldsOfTheSettingsWhatTheTableSays() {
        for (inUse in listOf(false, true)) {
            val from = device(fullSettings(here = false).copy(deviceId = "the-other"))
            val to = device(if (inUse) fullSettings(here = true).copy(deviceId = "this-one") else null)
            val before = fields(to.store.data.settings)
            ConfigBackup.import(to, ConfigBackup.read(ConfigBackup.export(from, "Trackhop test (Android)")))
            val sent = fields(from.store.data.settings); val after = fields(to.store.data.settings)
            for ((name, how) in settings) when (how) {
                FILE -> assertEquals("$name does not come with the file", sent[name], after[name])
                JOINED -> {
                    assertTrue("$name does not come with the file: ${after[name]}", holds(after[name], sent[name]))
                    assertTrue("$name: what was here is gone: ${after[name]}", holds(after[name], before[name]))
                }
                else -> assertEquals("$name is said to stay on the device", before[name], after[name])
            }
        }
    }

    /** A setting whoever wrote the file has no screen for is nobody's choice there: this device keeps its own. */
    @Test fun whatTheOtherKindNeverSetsStays() {
        for ((writtenBy, unset) in listOf("Trackhop test (Android)" to ConfigBackup.SERVER_SETTINGS, "Trackhop test" to ConfigBackup.APP_SETTINGS + ConfigBackup.NEW_ON_SERVER)) {
            val to = device(fullSettings(here = false).copy(deviceId = "this-one"))
            val before = fields(to.store.data.settings)
            ConfigBackup.import(to, ConfigBackup.read(ConfigBackup.export(device(), writtenBy)))
            val after = fields(to.store.data.settings)
            assertEquals(unset.associateWith { before[it] }, unset.associateWith { after[it] })
        }
    }

    /** How the cards look, chosen on a server of 2.6, comes with its file; what was chosen here goes only for a choice. */
    @Test fun theCardsOfAServerCome() {
        val from = device().also { e -> e.store.updateSettings { it.copy(cardSize = "small", runHistoryStyle = "dots") } }
        val to = device(fullSettings(here = false).copy(deviceId = "this-one", cardSize = "medium", minimalSyncs = true))
        ConfigBackup.import(to, ConfigBackup.read(ConfigBackup.export(from, "Trackhop test")))
        val s = to.store.data.settings
        assertEquals(listOf("small", "dots", "true"), listOf(s.cardSize, s.runHistoryStyle, "${s.minimalSyncs}"))
    }

    /** The two lists of names above are the code's: the server never writes a setting said to be the app's, nor the app one of the server's. */
    @Test fun whoSetsWhat() {
        fun setIn(dir: String, names: Set<String>) = sources(dir).flatMap { (_, text) -> names.filter { Regex("""\bcopy\([^\n]*\b$it = """).containsMatchIn(text) } }.distinct()
        assertEquals(emptyList<String>(), setIn("server/src/main", ConfigBackup.APP_SETTINGS))
        assertEquals(emptyList<String>(), setIn("android/app/src/main", ConfigBackup.SERVER_SETTINGS))
    }

    // ---------------------------------------------------------------- the fullest files

    /**
     * The fullest set-up there is, plain and encrypted, in build/backup-now: with every setting, the history,
     * plugins and all, it is read here whole. An older version is fed the same files by hand before a
     * release: who goes back to it has to be able to read them (how: docs-dev/backups.md).
     */
    @Test fun theFullestFilesAreReadWhole() {
        val from = device(fullSettings(here = false).copy(deviceId = "the-other"))
        val stopped = SyncReport("r2", "j", "A sync", 2, 1, dailyStop = DailyStop("youtube", 3), stopped = true, roundEnds = 4)
        from.store.update { d -> fullState().let { it.copy(reports = it.reports + stopped, settings = d.settings) } }
        from.store.flush()
        from.tokens.set("lastfm", Tokens(accessToken = "token-of-the-test", userName = "anna"))
        File(from.dataDir, "csv").apply { mkdirs() }.let { File(it, "Città.csv").writeText("Title,Artist\nSong,Björk 中\n") }
        Notify.put(from, Notify.Channel("t1", Notify.Kind.TELEGRAM, "Chat", true, setOf(Notify.Event.FAILED), mapOf("token" to "1:OF-THE-TEST", "chat" to "7")))
        val written = ConfigBackup.read(ConfigBackup.export(from, "Trackhop test", history = true, deviceName = "Test")).copy(
            plugins = listOf(SavedPlugin("org.example.p", "{}", "https://p.example.org", listed = false, granted = setOf("read"), enabled = true)),
            pluginsUsed = listOf(UsedPlugin("web", "org.example.p", "P", "1.0", listOf("j"))),
            diy = listOf(SavedDiy(1, Json.parseToJsonElement(FakeSite.RECIPE))),
        )
        val plain = Notify.intoBackup(from, json.encodeToString(ConfigBackup.Snapshot.serializer(), written))
        val secrets = EncryptedBackup.collect(from).copy(pluginKeys = mapOf("org.example.p" to SavedKey("https://p.example.org", "key-of-the-test")))
        val password = "correct horse battery"
        val sealed = EncryptedBackup.wrap(plain, secrets, password.toCharArray())
        val dir = File(root, "android/core/build/backup-now").apply { mkdirs() }
        File(dir, "setup.trackhop").writeText(plain)
        File(dir, "setup-encrypted.trackhop").writeText(sealed)
        // And as the app and the server write it, a piece at a time.
        val whole = File(dir, "setup-encrypted-whole.trackhop")
        whole.outputStream().use { EncryptedBackup.write(from, it, "Trackhop test", secrets, password.toCharArray(), history = true, deviceName = "Test", language = "it") }
        val open = File(dir, "setup-whole.trackhop")
        open.outputStream().use { ConfigBackup.write(from, it, "Trackhop test", history = true, deviceName = "Test", language = "it") }
        File(from.dataDir, "store.json").copyTo(File(dir, "store.json"), overwrite = true)

        val opened = EncryptedBackup.unwrap(sealed, password.toCharArray())
        assertEquals(secrets, opened.secrets)
        (EncryptedBackup.read(whole, dir) as EncryptedBackup.Locked).use { it.contents(password.toCharArray()) }.let { c ->
            // Neither web plugins nor do-it-yourself services on this device: put in by hand above, and read below.
            assertEquals(written.copy(writtenAt = c.snapshot.writtenAt, plugins = null, pluginsUsed = null, diy = null, language = "it"), c.snapshot)
            assertEquals(secrets, c.secrets)
            assertEquals(listOf("t1"), c.channels.map { it.id })
            val p = EncryptedBackup.read(open, dir) as EncryptedBackup.Plain
            assertEquals(c.snapshot.copy(writtenAt = p.snapshot.writtenAt), p.snapshot)
            assertEquals(listOf("t1"), p.channels.map { it.id })
            assertFalse("no secret in it", listOf("OF-THE-TEST", "token-of-the-test").any { it in open.readText() })
        }
        for (text in listOf(plain, opened.plain)) {
            assertEquals(written, ConfigBackup.read(text))
            assertEquals(listOf("t1"), Notify.inBackup(text).map { it.id })
        }
    }

    // ---------------------------------------------------------------- the small stores: Env.keyValues and the app's preferences

    private val stores = mapOf(
        // The channels, without their secrets; those only in the encrypted backup.
        "notify" to JOINED,
        "tokens" to ENCRYPTED, "tokens_plain" to ENCRYPTED, // every sign-in and key (Env.tokens)
        // The web connectors' sessions, by the Bridge itself; a server's are in its Env.tokens.
        "<fileName>" to ENCRYPTED, "amazon_session" to ENCRYPTED, "\${name}_plain" to ENCRYPTED, "<plainName>" to ENCRYPTED,

        "api" to ENCRYPTED, // the webhook's address, secret and events; the token's hash and what it may do only when asked for
        "amazon_notice" to DEVICE, // the user's yes to Amazon Music on Linux: another computer asks again
        "web_notice" to DEVICE, // the yes to the notice about the web connectors on the iPhone: another phone asks again
        "ui" to FILE, // the look of the server's pages, the country of its concerts
        "app_locale" to FILE, // the app's language: offered after a restore, not taken by itself
        "lyrics_folders" to MISSED, "lyrics_state" to MISSED, "lidarr_send_later" to MISSED, "lidarr_sent_albums" to MISSED, // the server's lyrics and Lidarr
        "concert_diary" to MISSED, "lifetime" to MISSED, "discogs" to MISSED, // setlist.fm's diary, the listening export, the collection and wantlist read: to read again
        "concerts_state" to MISSED, "spotify_charts" to MISSED, // the country and the range chosen
        "unplayable_fixes" to MISSED, // the way back from the last replacement in each playlist
        "unplayable_put_in" to JOINED, // the versions put in for songs that do not play: one that does not play either is not offered again
        "hopbacksongs" to MISSED, // the songs behind each Hopback: a new one keeps its own
        "discover_prices" to MISSED, "poster" to MISSED, "records" to MISSED, "ai_draft" to MISSED, // what was typed or picked on a page

        "oauth" to DEVICE, // the assistants allowed on this server: they ask again
        "automation" to DEVICE, "ytm_profiles" to DEVICE, "amazon_region" to DEVICE, "bridge_consent" to DEVICE, "ytm_verification" to DEVICE,
        "backup_state" to DEVICE, "wanted_folder" to DEVICE, "wanted_folder_state" to DEVICE, "folder_watch" to DEVICE, "wanted_sent" to DEVICE, "wanted_server" to DEVICE, "games_\$service" to DEVICE, // what was written in this device's folders, or sent to its server
        "destination_copy_ok" to DEVICE, "subsonic_rewrites" to DEVICE, "running" to DEVICE, "offline_queue" to DEVICE, "auth_pending" to DEVICE, "key_steps" to DEVICE, "plex_signin" to DEVICE, // under way
        "session_keep_alive" to DEVICE, "keepalive" to DEVICE, "server_alerts" to DEVICE, "unplayable_weekly" to DEVICE, "playlist_news" to DEVICE, "webhooknews" to DEVICE, "radio" to DEVICE, "opened" to DEVICE, // when, and what was told
        "app_updates" to DEVICE, "self_update" to DEVICE, "app_update_notice" to DEVICE, "store_review" to DEVICE, "notification_ask" to DEVICE, "ideas" to DEVICE, "hints" to DEVICE, "oli" to DEVICE,
        "hopback_notice" to DEVICE, // the last month told of
        "play_history" to DEVICE, // the day a server was last asked in vain for its play counts
        "crash_log" to DEVICE, "host_log" to DEVICE,
        "tiles" to DEVICE, // whether Trackhop's tile is in this phone's panel, as Android says
        "late_runs" to DEVICE, // how late this phone started the scheduled syncs, and "Not now"
        "phone" to DEVICE, // the iPhone app's own: what a long sync does with the screen
        "song_answers" to MISSED, // the songs gone or swapped that are fine as they are: asked about once more
        "playlist_looks" to DEVICE, // when each playlist was last looked at for them
        "diy_state" to DEVICE, // the last errors and the pause of each do-it-yourself service
        "diy_web" to DEVICE, // which of the browser's profiles holds each one's sign-in

        "artist_alerts" to AGAIN, "concert_alerts" to AGAIN, // what was seen: the first look says nothing
        "apple_favorites" to AGAIN, "plex_loved" to AGAIN, "plex_stars" to AGAIN, "apple_full_list_write" to AGAIN, "signed_in_users" to AGAIN, "library_scans" to AGAIN, "known_gaps" to AGAIN, "freshness" to AGAIN,
        "artist_ids" to AGAIN, "artist_suggest" to AGAIN, "concerts" to AGAIN, "discogs_tracks" to AGAIN, "isrc_oracle" to AGAIN, "itunes_podcasts" to AGAIN, "lastfm-web" to AGAIN,
        "lidarr_musicbrainz_release_plans" to AGAIN, "musicbrainz_artist_aliases" to AGAIN, "musicbrainz_artist_names" to AGAIN, "musicbrainz_artist_releases" to AGAIN,
        "musicbrainz_isrc" to AGAIN, "musicbrainz_isrc_artists" to AGAIN, "musicbrainz_isrc_titles" to AGAIN, "musicbrainz_places" to AGAIN, "new_releases" to AGAIN,
        "rule_list_sizes" to AGAIN, // how many songs each list behind the rules had: counted by the first run here
        "like_dates" to AGAIN, // which services take the day of a like: asked again after the new sign-in
        "chat_bots" to AGAIN, "chat_problems" to AGAIN, "chat_alone" to AGAIN, "chat_seen" to AGAIN, "chat_tried" to AGAIN, // what is known of the music chats' bots: asked of Telegram again
        "setlists" to AGAIN, "setlists_state" to AGAIN, "spotify_concerts" to AGAIN, "venues_top" to AGAIN,
        "<ServerWebHost.kvName>" to AGAIN, // each web connector's own
        "<name>" to AGAIN, // the platforms' own way in: any of the above
    )

    @Test fun everySmallStoreIsDecided() {
        val calls = Regex("""(?:keyValues\(|getSharedPreferences\(|EncryptedSharedPreferences\.create\(\s*\w+,)\s*([^,()\s]+|"[^"]*")""")
        decided("Env.keyValues and getSharedPreferences", stores.keys, names(calls))
    }

    // ---------------------------------------------------------------- the files

    private val files = mapOf(
        "store.json" to FILE, // the state above
        "csv" to JOINED, "plugins" to JOINED, // the File playlists; the web plugins, their keys in the encrypted backup
        "play-history" to JOINED, // the servers' play counts month by month: the first copy of each year and the latest, 2 MB at most (sync/PlayHistory)
        "diy" to JOINED, // the do-it-yourself services' recipes; their sign-ins are made again
        "run-history.json" to HISTORY, // the server's longer one: the file has the runs of the state
        "tokens.json" to ENCRYPTED, "kv" to MISSED, "shared_prefs" to MISSED, // the stores above, one by one
        "destination-copies" to MISSED, "shared" to MISSED, // the copies from before a big sync; the shared playlists and their history
        "csv-before" to DEVICE, // what a File playlist held before its last update from a file, for one Undo; the playlist itself is in csv
        "playlist-history" to MISSED, // the time machine's versions
        "run-copies" to MISSED, // each playlist as it was just before its last syncs, for "Before this sync…": as the two above, they stay on this device
        "chats" to MISSED, // the songs taken from the music chats, and what their diaries wrote: the playlists have them
        "users.json" to MISSED, "invites.json" to MISSED, "groups" to MISSED, // the people of a shared server, and the shared playlists it keeps for others
        "several-people" to DEVICE, "sessions.json" to DEVICE, "cli.json" to DEVICE, "\$FILE.tmp" to DEVICE, "updates.properties" to DEVICE, "uploads" to DEVICE, "unfinished" to DEVICE,
        "link-updates" to DEVICE, // the playlists this device sends again by link: two devices would number their messages alike, and the key is in no backup
        "playlist-notices.json" to DEVICE, // what this device found in the playlists, and what it told
        "kept-folders.json" to DEVICE, // how the last look at each folder kept in sync went: read again here, and what was done is in the setting
        "plays-again.json" to JOINED, // the songs that did not play, kept or taken out: looked for again there too
        "diagnostics.log" to DEVICE, "songport.log" to DEVICE, "device-logs" to DEVICE, "databases" to DEVICE,
        "browser" to DEVICE, "browser.key" to DEVICE, // the profiles the web connectors sign in with; what the browser container knows this server by
        "plugin-registry" to AGAIN, "lyrics-misses.tsv" to AGAIN, "lists" to AGAIN,
        "ai-songs" to AGAIN, // the last look for AI-made songs on each service, and the undo of what was done to them
        "moved-files" to AGAIN, // what the last look after tidying the files found on each server
        "coverage" to AGAIN, // how much of one service's songs another has, as last looked for: the matches it saved are in the store
        "site-notices" to AGAIN, // the last copy of our own notices, read again within a day
        "song-finder" to AGAIN, "watched" to AGAIN, // the copies Where is this song? looks in, and the last look at each playlist kept an eye on: read again here, the first look tells nothing
        "rule-dates" to AGAIN, // when a playlist by rules saw each song first: counted from the restore
    )

    /** The files each source names right under the data folder. Those deeper down belong to one of these. */
    @Test fun everyFileIsDecided() {
        val calls = Regex("""\bFile\((?:File\()*[\w.]*\b(?:dataDir|filesDir|applicationInfo\.dataDir)\)*, ([^,()\s]+|"[^"]*")\)""")
        decided("files in the data folder", files.keys, names(calls) + "store.json")
    }

    // ---------------------------------------------------------------- helpers

    private val json = Json { encodeDefaults = true }
    private fun fields(d: StoreData) = json.encodeToJsonElement(StoreData.serializer(), d).jsonObject
    private fun fields(s: Settings) = json.encodeToJsonElement(Settings.serializer(), s).jsonObject

    private fun holds(all: JsonElement?, part: JsonElement?): Boolean = when {
        all is JsonArray && part is JsonArray -> all.containsAll(part)
        all is JsonObject && part is JsonObject -> part.all { (k, v) -> all[k] == v }
        else -> all == part
    }

    private fun decided(where: String, table: Set<String>, found: Set<String>) {
        assertTrue("$where: too few found, the search is broken: $found", found.size > 20)
        assertEquals("$where: new, decide what a backup does with them and add them to the table", emptySet<String>(), found - table)
        assertEquals("$where: gone, take them out of the table", emptySet<String>(), table - found)
    }

    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "android/core").isDirectory }
    private fun sources(dir: String) = File(root, dir).walkTopDown().filter { it.extension == "kt" }.map { it.name to it.readText() }.toList()

    /** What [calls] finds in the sources of the app, the engine, the Bridge and the server: the text itself, a constant's value, or `<the code>`. */
    private fun names(calls: Regex): Set<String> {
        val constant = Regex("""const val (\w+)\s*=\s*"([^"]*)"""")
        val dirs = listOf("core", "ytm", "yandex", "app", "bridge").flatMap { m -> File(root, "android/$m/src").list().orEmpty().filterNot { "test" in it.lowercase() }.map { "android/$m/src/$it" } } + "server/src/main"
        return dirs.flatMap(::sources).flatMap { (_, text) ->
            val constants = constant.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }
            calls.findAll(text).map { it.groupValues[1] }.map { a -> if (a.startsWith("\"")) a.trim('"') else constants[a] ?: "<${a.removeSuffix(":")}>" }
        }.toSet()
    }
}
