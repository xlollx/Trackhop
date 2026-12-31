package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URLEncoder

/** How often the command line asks whether a look has ended; a test asks faster. */
internal var aiSongsPollMs = 1_500L

/**
 * The commands of the app's features brought to Desktop and Docker in 2.2, as the others
 * ([CliCommands]): calls to the API, plain text for people, the API's JSON with --json.
 */
internal class CliParity(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> = listOf(
            Cli.Cmd("unplayable", "Tools", listOf("unplayable weekly [on|off|now] [--wait]", "unplayable again [on|off]"), "the weekly look for tracks a service no longer plays, or swapped",
                "On, your playlists on every service that can tell are looked at each week, a big library in turns. What is found is in\n" +
                    "trackhop news, and your notification channels that take \"News about your playlists\" are told, once a day at most.\n" +
                    "Nothing is changed by itself. now looks at every playlist at once.\n" +
                    "again: the songs that did not play and that you kept or removed are looked for once a week, and you are asked when they\n" +
                    "play again; on unless you turn it off, also without the weekly look.",
                listOf("weekly", "again")),
            Cli.Cmd("news", "Services and playlists", listOf("news", "news fine <notice> [<song>]", "news mine <notice> <song>", "news yes|no <notice> [<song>]"),
                "what came, went or was swapped in your playlists, without you",
                "Songs swapped by a service show yours and the one there now. mine: yours goes back in its place, if the service still has it.\n" +
                    "fine: it stays as it is and is not brought up again; without a song, the whole notice. <song> is the id in brackets, or its title.\n" +
                    "Songs that play again: yes puts one you removed back, and the version that plays in the place of one you kept; no never asks again.",
                listOf("fine", "mine", "yes", "no")),
            Cli.Cmd("tofix", "Runs and review", listOf(
                "tofix [--by sync|service]",
                "tofix use|ignore|later|two <n>...|all [--list CODE]",
                "tofix pick <n> <track> [--list CODE]",
                "tofix back <n>...|all [--list CODE]",
            ), "the songs your syncs could not find or matched loosely, all in one list, and what to do with them",
                "One row per song and pair of services: a choice holds for every sync between them, and goes into their playlists now.\n" +
                    "use: take the suggestion; ignore: not on that service, not searched for again; later: set aside until its sync runs again;\n" +
                    "pick: use <track> instead (a link from any service, \"Artist - Title\", or its id there); back: a song set aside returns.\n" +
                    "<n> is a row's number from the list (back: from the Later list), or its key (--json). The numbers change after\n" +
                    "every action: better with --list and the code printed under the list, which is refused once the list has changed.",
                listOf("use", "ignore", "later", "pick", "back")),
            Cli.Cmd("export-matches", "Tools", listOf("export-matches [<file>] [--kind all|chosen|automatic|not_found|ignored] [--to SERVICE] [--search WORDS]"),
                "the saved matches as a CSV file (or on the screen without a file)",
                "Tools, Saved matches, Export as CSV: one row per song and target service, with its ids, the songs' names where Trackhop has them,\n" +
                    "and whether the match was chosen by you, automatic, not found or ignored. --to narrows it to one target service (its id, e.g. tidal),\n" +
                    "--search to the rows with those words in a song or artist."),
            Cli.Cmd("schedules", "Syncs", listOf(
                "schedules",
                "schedules add <name> [--every MINUTES] [--at HH:MM] [--days mon,fri]",
                "schedules edit <schedule> [--name NAME] [--every MINUTES] [--at HH:MM] [--days mon,fri]",
                "schedules rm <schedule>",
            ), "saved schedules: a timing kept once, with a name, for many syncs",
                "A sync follows one with trackhop edit <sync> --use-schedule <schedule>; when the schedule changes, every sync that follows it\n" +
                    "changes too. Deleted, its syncs keep running at the same times. --every: 60 to 10080 minutes (1440 daily, the default).",
                listOf("add", "edit", "rm")),
            CliProfiles.command,
            Cli.Cmd("transfers", "Services and playlists", listOf(
                "transfers",
                "transfers send <file> <service>",
                "transfers rm <transfer>",
            ), "recent transfers: File playlists sent once to a service (a setlist, a pasted list)",
                "send makes a new playlist on <service> from the File playlist <file>, once: not a sync. Its songs not found are\n" +
                    "reviewed on the web page, Tools › Recent transfers; each transfer leaves the list after a week (the playlist stays).",
                listOf("send", "rm")),
            Cli.Cmd("copies", "Services and playlists", listOf(
                "copies",
                "copies keep 0|3|5|10",
                "copies show <copy>",
                "copies restore <copy> [<list id>...] [--wait]",
                "copies rm <copy>",
            ), "copies of a service saved before big syncs, and their restore",
                "Before a sync that adds or removes many songs (100 or more), the first run of a new multi sync or several syncs made at once,\n" +
                    "the destination's playlists and library are saved as they were. show compares a copy with the service now; restore only\n" +
                    "adds: missing liked songs, albums and artists back, playlists gone or changed made again as private copies. Nothing is removed.\n" +
                    "keep: copies kept for each service (0: none).",
                listOf("keep", "show", "restore", "rm")),
            Cli.Cmd("timemachine", "Services and playlists", listOf(
                "timemachine",
                "timemachine keep 0|30|90|365",
                "timemachine show <service> <playlist> [<version> [--compare now|<version>]]",
                "timemachine restore <service> <playlist> <version> missing|copy|exact [--seen <seen>] [--pause] [--wait]",
                "timemachine before <run> [--restore [--nearest] [--pause] [--wait]]",
                "timemachine forget <service> <playlist>",
            ), "how playlists were at earlier dates, and the way back",
                "Versions are noted as syncs, copies and backups read the playlists; nothing is asked of the services for it. show without a\n" +
                    "version lists them; with one, its songs, or with --compare what left and came since. restore: missing adds the songs that left,\n" +
                    "copy makes a new private playlist as it was, exact makes the playlist itself what it was: it takes songs out,\n" +
                    "so without --seen it only lists them and says what to add. before: a playlist as it was just before a run (its id: trackhop runs --json), and what\n" +
                    "--restore would add and remove, listed first either way; --restore stops when only an older version is left, or one not read whole, unless --nearest. --pause turns off first the scheduled syncs that would undo it. keep: days (0: off, deletes them).",
                listOf("keep", "show", "restore", "before", "forget")),
            Cli.Cmd("rules", "Services and playlists", listOf(
                "rules",
                "rules show <rules>",
                "rules set <name> --from SERVICE:PLAYLIST... [--minus SERVICE:PLAYLIST]... [--in any|all] [--artist A]... [--not-artist A]... [--genre G]... [--year 1990-1999] [--added-days N] [--explicit only|none|any] [--unjudged leave|keep] [--order KEY] [--limit N]",
                "rules rm <rules>",
                "rules recipes",
                "rules make <recipe> [SERVICE:PLAYLIST...] [--name NAME]",
                "rules likes <service> [--name NAME]",
            ), "playlists made by rules from the lists you have: the source of a sync",
                "set makes one, or changes the one with that name (only what is given; none empties a list: --artist none). Its songs are those of\n" +
                    "the --from lists less those of the --minus lists that pass every rule; show says what it gives now and names the songs that could\n" +
                    "not be judged. --order: listed, added_new, added_old, year_new, year_old, artist, title. In a sync its service is \"rules\".\n" +
                    "recipes: ready-made ones, by what is connected (Discover Weekly less what you have, several playlists in one, the last months'\n" +
                    "likes...); make fills one in with the playlists it asks for, and show then says what it gives.\n" +
                    "likes: the Liked songs of every connected service in a new playlist on that one, by the day of the like, kept up to date.",
                listOf("show", "set", "rm", "recipes", "make", "likes")),
            Cli.Cmd("where", "Services and playlists", listOf(
                "where <title, artist>",
                "where <title, artist> --take-from SERVICE:PLAYLIST [--yes]",
                "where <title, artist> --add-to SERVICE:PLAYLIST [--yes]",
                "where --read-again [<service>] [--wait]",
            ), "where is this song: in which of your playlists, on every service; take it out, or add it where it is missing",
                "It looks in what Trackhop has read already, and says when; --read-again reads your playlists again (on YouTube at most a fifth of the day's\n" +
                    "quota). --take-from and --add-to take the first song found, read the playlist as it is now and say what would happen;\n" +
                    "with --yes it is done."),
            Cli.Cmd("watch", "Services and playlists", listOf(
                "watch",
                "watch add <service> <playlist>",
                "watch add <link>",
                "watch rm <playlist>",
                "watch look [--wait]",
            ), "keep an eye on playlists, yours or anybody's: once a day, what came and what went",
                "At most ${com.xlollx.songport.sync.WatchedPlaylists.MAX}. The news are on the page News about your playlists and go to the notification channels that take them, one message\n" +
                    "a day for all of them. Lists that renew themselves (daylist, Release Radar) are refused, with the reason.",
                listOf("add", "rm", "look")),
            Cli.Cmd("folders", "Services and playlists", listOf(
                "folders",
                "folders add <service> <folder> --to <service> [--schedule manual|hourly|every_6h|daily|weekly] [--placing folder|prefix|none]",
                "folders add <link of a profile> --to <service> [--schedule …] [--placing …]",
                "folders show <link of a profile>",
                "folders yes <folder>",
                "folders no <folder>",
                "folders rm <folder>",
                "folders look [--wait]",
            ), "keep a folder of playlists, or somebody's public profile, in sync: a playlist added later gets its sync too",
                "add makes a sync for each playlist in the folder that has none to that service, and from then on, once a day, for the ones that come to it\n" +
                    "or to a folder inside it. A folder is named as trackhop playlists <service> --folders shows it (\"Rock / 90s\"). --placing: folder puts the\n" +
                    "copies in folders of the same names, where the service can make them (there it is what happens unless you say otherwise); prefix writes\n" +
                    "the folder before the name. More than ${com.xlollx.songport.sync.FolderSyncs.ASK_OVER} new playlists at once wait: yes starts them, no leaves them alone. Nothing is ever removed.\n" +
                    "With the link of a public profile (${com.xlollx.songport.sync.PublicProfiles.SERVICES}) add follows it: the playlists it made\n" +
                    "and lets anyone see, those made later too. show lists them first.",
                listOf("add", "show", "yes", "no", "rm", "look")),
            Cli.Cmd("extend", "Tools", listOf("extend <service> <playlist> [--count N] [--describe TEXT] [--into-new NAME] [--wait]"),
                "more songs in a playlist's spirit from your own AI, added at its end (or into a new playlist)",
                "Your AI is the one set up on the page (Tools, Playlist generator). The names of the songs already there go to it with --describe;\n" +
                    "what it proposes is searched on the service and only the songs found are added. --into-new makes a new playlist instead."),
            Cli.Cmd("chats", "Services and playlists", listOf(
                "chats",
                "chats show <chat>",
                "chats find --channel <notification channel>",
                "chats add <chat id> --channel <notification channel> [--topic ID] [--name NAME]",
                "chats set <chat> [--listen on|off] [--commands on|off] [--diary SERVICE:PLAYLIST]... [--no-diary]",
                "chats rm <chat>",
            ), "your own Telegram chat used for music: songs written there go to your playlists, new songs are written there",
                "The bot is yours: add it first as a Telegram notification channel (trackhop notify), or set the chat up on the page, Tools, Telegram chat.\n" +
                    "find lists the chats that wrote to it lately, with their ids. A sync from service \"chat\" takes the songs: trackhop new chat <chat> <service>.\n" +
                    "--diary: the playlists whose new songs the bot writes in the chat (all of them: the ones left out go); --no-diary: none.\n" +
                    "rm forgets the chat's list of songs; the messages in Telegram and your playlists stay.",
                listOf("show", "find", "add", "set", "rm")),
            Cli.Cmd("newfrom", "Services and playlists", listOf("newfrom <service> <playlist> copy|merge|split|sort|group|shuffle [--with PLAYLIST] [--size N] [--part \"NAME=artist:A;album:B;song:C\"]... [--rest] [--by KEY] [--then KEY] [--name NAME] [--preview] [--wait]",
                    "newfrom <service> <playlist> merge --with PLAYLIST... --keep now|all [--schedule daily|weekly] [--every MINUTES] [--at HH:MM] [--days mon,fri] [--name NAME]"),
                "a new playlist on the same service from one: a copy, merged with others, split into parts, sorted, grouped or shuffled",
                "The original never changes, and nothing is searched: the songs are the service's own. --with (merge) can be given more than once.\n" +
                    "split: --size N (every N songs) or 2 to 5 named parts, one --part each: \"Rock=artist:Queen;album:Jazz;song:Bohemian Rhapsody\" (song: its title or id).\n" +
                    "A song goes in one part only (its song pick first, then its album, then its artist); --rest makes the songs in no part one more part.\n" +
                    "sort: --by artist|title|album|year|added|duration|reverse, --then a second key (songs equal on both keep their order).\n" +
                    "group: --by artist|album brings the songs of one artist or album together where the first one is, in their order.\n" +
                    "--preview prints the list as it is and the result, and makes nothing.\n" +
                    "merge --keep: made again by itself, every day unless you say otherwise, for playlists that change (Release Radar, Discover Weekly).\n" +
                    "now: only the songs they have at that moment; all: every song stays, and the new ones go at the end."),
            Cli.Cmd("scan", "Services and playlists", listOf("scan <service>"), "a service's whole library: songs in several of your playlists, liked songs in none",
                "Read only. It reads every playlist once (on YouTube, as much quota as a full backup)."),
            Cli.Cmd("playing", "Services and playlists", listOf(
                "playing",
                "playing add <service> <playlist>|liked [--last]",
            ), "the song playing now, as your accounts say, and into one of your playlists",
                "Last.fm, Libre.fm, ListenBrainz, Subsonic servers (Navidrome), Jellyfin, Emby and Plex say what is playing; with nothing playing, the song played last is shown.\n" +
                    "add: into a playlist of any connected service, when the song is found there for sure. --last: with nothing playing, the song played last.",
                listOf("add")),
            Cli.Cmd("coverage", "Services and playlists", listOf(
                "coverage <service> <other service> [--playlist PLAYLIST] [--again]",
                "coverage show <service> [<other service>]",
                "coverage stop <service>",
            ), "before you move: how much of one service's music another one has, and which songs it lacks",
                "The songs of your playlists and liked songs are looked for there as a sync's preview does: nothing is written on either service.\n" +
                    "It goes at the pace the other service allows; stopped, by you or by a limit, the same command goes on where it was (--again: from the start).\n" +
                    "The numbers are an estimate, as of the day they were made. show: the last look, or all of them side by side.",
                listOf("show", "stop")),
            Cli.Cmd("moved", "Services and playlists", listOf(
                "moved copy <server>",
                "moved <server> [--as-of COPY]",
                "moved show|stop <server>",
                "moved put <server> <n>...|all [--yes]",
            ), "playlists and favourites of your own server, put right after its files were renamed, moved or converted",
                "The server gives such files new ids, and its lists lose them. copy: before you touch the files, a dated copy of every list, kept here.\n" +
                    "Once the server has read the files again, moved <server> looks for what the lists lost and prints it, numbered; it only reads.\n" +
                    "--as-of: go by a copy (its id: trackhop copies), instead of the lists just before the files moved.\n" +
                    "put: the songs with those numbers go back (all: every one found for sure); without --yes it only says what it would do. Nothing is removed.",
                listOf("copy", "show", "stop", "put")),
            Cli.Cmd("ai-songs", "Services and playlists", listOf(
                "ai-songs <service> [--playlist PLAYLIST] [--again]",
                "ai-songs show|stop <service>",
                "ai-songs remove <service> <n>... --look MARK [--to PLAYLIST | --new NAME] [--yes]",
                "ai-songs remove <service> all [--by-name] [--to PLAYLIST | --new NAME] [--yes]",
                "ai-songs undo <service>",
                "ai-songs not-ai <artist>",
            ), "how many of your songs are by artists listed as AI-made, and which",
                "It looks for artists on a public community list, never at how a song sounds: the number is a minimum, and the list can be wrong. A song known\n" +
                    "by the artist's name only is never sure: it may be somebody else's.\n" +
                    "Read only; one that was stopped goes on where it was (--again: from the start). show: what the last one found.\n" +
                    "remove: the songs with those numbers leave their playlists (all: every one that is sure; --by-name: those to check too); with --to or\n" +
                    "--new they are moved to another one. The numbers belong to one look: --look is the mark show prints under them. Without --yes it\n" +
                    "only says what it would do, and what your syncs would make of it. undo: the last removal or move, then the one before it.\n" +
                    "not-ai: an artist the list is wrong about, for good.\n" +
                    "To keep syncs from adding an artist: trackhop blocklist add.",
                listOf("show", "stop", "remove", "undo", "not-ai")),
            Cli.Cmd("twins", "Services and playlists", listOf("twins <service>", "twins <service> keep <group> <copy> [--no-add]"),
                "the copies of one playlist on a service; keep one, delete the others",
                "keep: <group> and <copy> are numbers from the list, or the ids --json shows (they stay put when the list changes). Before deleting, the songs only the others have are added to the one\n" +
                    "kept (--no-add: not), and each deleted copy is saved in Files. A copy a sync uses is never deleted.", listOf("keep")),
            Cli.Cmd("add-link", "Services and playlists", listOf("add-link <link> <service> [<playlist>]"), "a song's link from any music app, found on a service and added to one of your playlists",
                "Without <playlist>: what was found (the song, the same recording there, the candidates). With it: the best is added."),
            Cli.Cmd("open-on", "Services and playlists", listOf("open-on <link> [<service>]"), "where a song's or a playlist's link opens on your own service",
                "Without <service>: the one of settings set openOn <service>. The address is written, nothing is opened or changed."),
            Cli.Cmd("open-link", "Services and playlists", listOf("open-link <link> [--to SERVICE] [--yes]"), "the link of a playlist that is sent again when it changes: your own copy, or its update",
                "Paste the link or the whole message, in quotes. Without more it only says what it would do. --to spotify makes your copy there; --yes updates the copy you have.\n" +
                    "Only songs that came with these links are ever taken out, never your own. A long playlist comes in several links: open each."),
            Cli.Cmd("test", "Services and playlists", listOf("test <service>"), "test a service's connection: who is signed in, the playlists, one search",
                "Three calls, one after the other, each with what the service answered: the first thing to look at when a sync stops.\nExit code 1 when one failed."),
            Cli.Cmd("roast", "Tools", listOf("roast <service> <playlist> [--level gentle|spicy|savage] [--explicit-words]"), "your own AI teases a playlist",
                "Your AI is the one set up on the page (Tools, Playlist generator). Only the playlist's name and a summary of its songs go to it."),
            Cli.Cmd("songs", "Tools", listOf("songs <file>|- [--ask-ai] [--save-as NAME [--all]] [--json]"), "the songs named in a text, or in a chat you exported",
                "Reads links to a song, \"Artist - Title\" and \"Title\" by Artist, each once; - reads the text from standard input. A line that may be no song\n" +
                    "is marked with ?. --save-as keeps the others as a File playlist (--all: every one). --ask-ai: your own AI looks too: the text goes to its provider, other people's words included, up to 96,000 characters.\n" +
                    "No page is opened for its text: copy the words yourself. <file> can also be a chat's export: Telegram Desktop's result.json (format JSON) or WhatsApp's .txt or .zip.\n" +
                    "Then its audio files, links and names are listed in the order of the chat; people's names and other messages are neither kept nor shown, and no AI is asked."),
            Cli.Cmd("newpipe", "Tools", listOf("newpipe <backup.zip> <service> <playlist>... [--save-as FILE]"), "playlists added to a copy of your NewPipe backup",
                "The backup is the .zip of NewPipe's Export database: it is only read. The copy (<backup>-Trackhop.zip, or --save-as) goes back with Import database;\n" +
                    "what you do in NewPipe between the two is lost. Songs are looked for on YouTube (a connected account); the ones not found are listed."),
            Cli.Cmd("vanished", "Services and playlists", listOf("vanished"), "the songs that left your playlists (from your backups and mirror syncs)"),
            Cli.Cmd("link", "Services and playlists", listOf("link <service> <playlist> [--with all|SERVICES] [--follow | --unfollow]", "link <service> <playlist> --updates [--sent] | --no-updates", "link <service> <playlist> --song <title or id>"), "a playlist as a link that opens it on any service",
                "The songs travel in the link itself (trackhop.org/open), nothing is uploaded; a long playlist takes several links.\n" +
                    "--with all, or --with spotify,tidal: the link also opens the whole playlist there (this one, and the ones your syncs keep the same as it).\n" +
                    "One that nobody else can open is left out and said: nothing is made public.\n" +
                    "--follow: whoever opens the link with Trackhop can also follow the playlist, a copy of their own kept up to date, while yours can stay private.\n" +
                    "Whoever has that link can read the playlist, also if it is passed on; only you can change it. --unfollow stops it.\n" +
                    "--updates: links that a later one can update, and the message to send now; run it again when the playlist has changed, with --sent once you sent it.\n" +
                    "Trackhop sends nothing by itself. --no-updates turns it off.\n" +
                    "--song: the links of that one song, of its album and of its artist instead."),
            Cli.Cmd("overlap", "Tools", listOf("overlap <service> <service>"), "two subscriptions: how much of your music on two services is on both",
                "Your liked songs and your own playlists (up to sixty each) are read on both: it can take minutes."),
            Cli.Cmd("compat", "Tools", listOf("compat <service> <playlist> (<link> | <service> <playlist>)"), "the compatibility of two playlists: yours and a friend's (one of yours, or a public link)"),
            Cli.Cmd("listened", "Discover", listOf("listened <service> <playlist> [--at 2026-11-24T21:00] [--started]"), "mark a playlist as listened: its songs sent to Last.fm and ListenBrainz",
                "One song after the other, the last ending at --at (now without it; --started: the first starting then). Last.fm takes the last 14 days only."),
            Cli.Cmd("my-records", "Discover", listOf("my-records [wantlist] [--refresh]", "my-records search <text or barcode>", "my-records add <collection|wantlist> <release>", "my-records bought <release>", "my-records remove <collection|wantlist> <release>[:<instance>]... --yes", "my-records link [<release>...] [--name NAME]"),
                "your Discogs collection (or wantlist), with your Discogs token; find, add and remove records",
                "search shows each record's release number. add puts a record in the collection (a second copy if it is there) or on the wantlist. bought moves a wanted record to the collection. remove takes off only the records named: without --yes it only says what it would remove. A record held twice needs its :instance (my-records shows them).\n" +
                    "link gives your wantlist, or the records named, as a link to a page that lists them and where to look for each, for whoever wants to give you one: the list travels in the link itself, and about 100 records fit in one.",
                listOf("wantlist", "search", "add", "bought", "remove", "link")),
            Cli.Cmd("venues", "Discover", listOf("venues [--nights]", "venues find <name> [--country IT]", "venues follow <id> <name>", "venues unfollow <id>"), "the venues you follow and their coming nights",
                "find gives each venue's id; follow and unfollow take it.", listOf("find", "follow", "unfollow")),
            Cli.Cmd("diary", "Discover", listOf("diary [--setlistfm-user NAME] [--refresh]", "diary import <file.csv>"), "your concert diary: the concerts you went to, from setlist.fm and from a CSV file of yours (columns date and artist; venue, city, country, tour if there)", subs = listOf("import")),
            Cli.Cmd("shared", "Shared playlists", listOf("shared", "shared create <name> <service> [--playlist ID] [--name NAME] [--folder PATH | --ntfy SERVER | --here]", "shared show <group>", "shared chat <group> <chat>", "shared join <link> <service> [--name NAME]", "shared leave <group>"), "shared playlists this Trackhop is in as a member",
                "create makes one of a playlist of yours (none: a new, empty one) and prints its invite. It meets on an encrypted\n" +
                    "ntfy.sh channel, with nothing to set up; --ntfy takes another ntfy server, --folder a folder the others see too,\n" +
                    "--here this Trackhop server. show prints the invite again, chat lets a Telegram chat (trackhop chats) feed it.\n" +
                    "join takes the invite link a member sent and keeps the group in a new playlist on <service>. --name is yours, as\n" +
                    "the others see it.", listOf("create", "show", "chat", "join", "leave")),
            Cli.Cmd("edit-many", "Syncs", listOf("edit-many <sync>... [--use-schedule NAME | --every MINUTES] [--at HH:MM] [--label NAME|none] [--changes add|mirror] [--ratings off|own|all]\n                [--keep-order|--no-keep-order] [--follows|--no-follows] [--strictness loose|normal|strict] [--explicit either|explicit|clean]\n                [--same-album|--no-same-album] [--studio-only|--no-studio-only] [--artist-names-differ|--no-artist-names-differ] [--on|--off]"),
                "change several syncs at once: their schedule, label, removals, star ratings, order and matching rules",
                "Both halves of a two-way pair, and all of a multi sync, follow. --changes leaves two-way syncs and archives as they are.\n" +
                    "--ratings sets the star ratings a playlist file (an iTunes library's) copies to a server that takes them: off, own (those set by hand)\n" +
                    "or all (and the ones iTunes derived from the album). The other syncs are left as they are.\n" +
                    "--keep-order (the source's order, for targets that can move tracks), --follows (the source renews itself, for syncs that\n" +
                    "mirror removals; --no-follows) and the matching rules --strictness, --explicit, --same-album, --studio-only and\n" +
                    "--artist-names-differ (each with its --no- form): a sync that\n" +
                    "does not offer an option is left as it is."),
        )

        val valued: Set<String> = setOf("by", "use-schedule", "count", "describe", "into-new", "with", "size", "level", "artists", "setlistfm-user", "ratings", "to", "search", "strictness", "explicit", "then", "part", "list", "compare", "minus", "in", "not-artist", "added-days", "unjudged", "order", "from", "keep", "channel", "topic", "listen", "commands", "diary", "take-from", "add-to", "playlist", "folder", "ntfy", "new", "placing", "look", "seen", "song", "as-of") + CliProfiles.valued
        val flags: Set<String> = setOf("rest", "on", "off", "no-add", "explicit-words", "started", "refresh", "nights", "ask-ai", "no-diary", "read-again", "here", "again", "last", "pause", "restore", "folders", "updates", "no-updates", "sent", "by-name", "nearest") + CliProfiles.flags

        private val pretty = Json { prettyPrint = true }
    }

    private val api get() = c.api
    private val out get() = c.out
    private fun print(e: JsonElement) = out.println(pretty.encodeToString(JsonElement.serializer(), e))
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
    private fun JsonElement?.str() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.s(k: String) = this[k].str().orEmpty()
    private fun JsonObject.n(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonObject.l(k: String) = (this[k] as? JsonPrimitive)?.longOrNull ?: 0L
    private fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull == true
    private fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty().map { it.jsonObject }
    private fun date(ms: Long) = if (ms <= 0) "never" else java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().withNano(0).toString().replace('T', ' ')

    private fun exportMatches(p: List<String>, o: Cli.Opts): Int {
        val query = listOfNotNull(o.value("kind")?.let { "kind=${enc(it)}" }, o.value("to")?.let { "to=${enc(it)}" }, o.value("search")?.let { "q=${enc(it)}" }).joinToString("&")
        val text = api.raw("GET", "matches/export" + if (query.isEmpty()) "" else "?$query", null)
        val file = p.firstOrNull() ?: return out.print(text).let { 0 }
        CliFiles.save(file, text)
        out.println("Saved the saved matches to $file")
        return 0
    }

    /** The exit code, or null for a command that is not one of these. */
    fun run(command: String, p: List<String>, o: Cli.Opts): Int? = when (command) {
        "unplayable" -> unplayable(p, o)
        "news" -> news(p)
        "tofix" -> toFix(p, o)
        "export-matches" -> exportMatches(p, o)
        "schedules" -> schedules(p, o)
        "sync-profiles" -> CliProfiles(c).run(p, o)
        "edit-many" -> editMany(p, o)
        "transfers" -> transfers(p)
        "copies" -> copies(p, o)
        "timemachine" -> timeMachine(p, o)
        "rules" -> rules(p, o)
        "where" -> where(p, o)
        "watch" -> watch(p, o)
        "folders" -> folders(p, o)
        "extend" -> extend(p, o)
        "newfrom" -> newFrom(p, o)
        "chats" -> chats(p, o)
        "scan" -> scan(p)
        "ai-songs" -> aiSongs(p, o)
        "moved" -> moved(p, o)
        "coverage" -> coverage(p, o)
        "playing" -> playing(p, o)
        "twins" -> twins(p, o)
        "add-link" -> addLink(p)
        "open-on" -> openOn(p)
        "open-link" -> openLink(p, o)
        "test" -> testService(p)
        "roast" -> roastCmd(p, o)
        "songs" -> songsInText(p, o)
        "newpipe" -> if (NewPipeWeb.here) newPipe(p, o) else null
        "vanished" -> vanished()
        "link" -> shareLink(p, o)
        "overlap" -> overlap(p)
        "compat" -> compat(p)
        "listened" -> listened(p, o)
        "my-records" -> myRecords(p, o)
        "venues" -> venues(p, o)
        "diary" -> if (p.firstOrNull() == "import") diaryImport(p.drop(1).joinToString(" ")) else diary(o)
        "shared" -> shared(p, o)
        else -> null
    }

    /** Waits for a background task; its end in words, the exit code. */
    private fun waitTask(task: String, what: String): Int {
        if (!c.asJson) out.println("$what...")
        while (true) {
            Thread.sleep(1500)
            val t = api.get("tasks/${enc(task)}").jsonObject
            if (!t.b("done")) continue
            if (c.asJson) print(t) else out.println(t["error"].str()?.let { "Failed: $it" } ?: "Done.")
            return if (t["error"].str() == null) 0 else 1
        }
    }

    // ------------------------------------------------------------------ unplayable

    private fun unplayable(p: List<String>, o: Cli.Opts): Int {
        val usage = "usage: trackhop unplayable weekly [on|off|now] [--wait] | again [on|off]"
        if (p.firstOrNull() == "again") {
            if (p.size > 2 || p.size == 2 && p[1] !in setOf("on", "off")) throw Cli.Failure(2, usage)
            val r = (if (p.size == 2) api.send("PATCH", "tools/unplayable/weekly", buildJsonObject { put("again", p[1] == "on") }) else api.get("tools/unplayable/weekly")).jsonObject
            if (c.asJson) print(r) else out.println("Look for songs that play again: ${if (r.b("again")) "on" else "off"}")
            return 0
        }
        if (p.firstOrNull() != "weekly") throw Cli.Failure(2, usage)
        when (p.getOrNull(1)) {
            "on", "off" -> api.send("PATCH", "tools/unplayable/weekly", buildJsonObject { put("enabled", p[1] == "on") })
            "now" -> {
                val task = api.post("tools/unplayable/weekly/run").jsonObject.s("task")
                if (o.has("wait")) return waitTask(task, "Looking at your playlists")
                if (c.asJson) print(buildJsonObject { put("task", task) }) else out.println("Looking at your playlists: trackhop task $task")
                return 0
            }
            null -> {}
            else -> throw Cli.Failure(2, usage)
        }
        val r = api.get("tools/unplayable/weekly").jsonObject
        if (c.asJson) return print(r).let { 0 }
        out.println("Weekly look at your playlists: ${if (r.b("enabled")) "on" else "off"}")
        out.println("Services asked: ${(r["services"] as? JsonArray).orEmpty().joinToString(", ") { it.str().orEmpty() }.ifEmpty { "none connected that can tell" }}")
        out.println("Channels told: ${r.n("channels")}${if (r.n("channels") == 0) " (none takes \"News about your playlists\": trackhop notify)" else ""}")
        (r["last"] as? JsonObject)?.let { out.println("Last look: ${date(it.l("at"))}: ${it.s("summary")}") }
        return 0
    }

    // ------------------------------------------------------------------ news

    private fun news(p: List<String>): Int {
        fun usage(): Nothing = throw Cli.Failure(2, "usage: trackhop news [fine <notice> [<song>] | mine <notice> <song> | yes|no <notice> [<song>]]")
        val all = api.get("playlist-notices").jsonObject
        val notices = all.list("notices")
        if (p.isEmpty()) {
            if (c.asJson) return print(all).let { 0 }
            if (notices.isEmpty()) out.println("Nothing to tell about your playlists.")
            fun one(t: JsonObject) = "${t.s("artist")} - ${t.s("title")}" + (t.s("album")?.let { " ($it)" } ?: "")
            notices.forEach { n ->
                out.println("${n.s("id")}  ${n.s("name")} (${n.s("service")}), ${date(n.l("at"))}: ${n.s("summary")}")
                n.list("came").forEach { out.println("  + ${one(it)}") }
                n.list("went").forEach { out.println("  - ${one(it)}  [${it.s("id")}]") }
                n.list("swapped").forEach { s ->
                    val was = s["was"]!!.jsonObject
                    out.println("  yours: ${one(was)}  [${was.s("id")}]")
                    out.println("    now: ${one(s["now"]!!.jsonObject)}" + if (s.s("why") == com.xlollx.songport.sync.PlaylistNotices.UNSURE) "  (maybe you changed it yourself)" else "")
                }
                n.list("again").forEach { s ->
                    val was = s["was"]!!.jsonObject
                    out.println("  ${when (s.s("why")) { "removed" -> "you removed it"; "kept" -> "you kept it, another version plays"; else -> "nothing to do, it plays" }}: ${one(was)}  [${was.s("id")}]")
                    if (s["now"]!!.jsonObject.s("id") != was.s("id")) out.println("    now: ${one(s["now"]!!.jsonObject)}")
                }
            }
            return 0
        }
        if (p[0] !in setOf("fine", "mine", "yes", "no") || p.size !in 2..3 || (p[0] == "mine" && p.size == 2)) usage()
        val n = notices.firstOrNull { it.s("id") == p[1] } ?: throw Cli.Failure(1, "no such notice: see trackhop news")
        val again = p[0] == "yes" || p[0] == "no"
        if (!again && p.size == 3 && n.s("kind") == "again") throw Cli.Failure(1, "songs that play again take yes or no")
        if (again && n.s("kind") != "again") throw Cli.Failure(1, "yes and no are for songs that play again: this notice takes fine or mine")
        val r = if (p.size == 2 && again) api.post("playlist-notices/${enc(p[1])}/answer", buildJsonObject { put("answer", p[0]) }).jsonObject else if (p.size == 2) api.send("DELETE", "playlist-notices/${enc(p[1])}").jsonObject else {
            val songs = n.list("went") + (n.list("swapped") + n.list("again")).map { it["was"]!!.jsonObject }
            val song = songs.firstOrNull { it.s("id") == p[2] } ?: songs.filter { it.s("title").equals(p[2], ignoreCase = true) }.let {
                if (it.size > 1) throw Cli.Failure(1, "more than one song there is called \"${p[2]}\": use its id") else it.firstOrNull()
            } ?: throw Cli.Failure(1, "no such song in this notice: see trackhop news")
            api.post("playlist-notices/${enc(p[1])}/answer", buildJsonObject { put("answer", p[0]); put("song", song.s("id")) }).jsonObject
        }
        if (c.asJson) print(r) else out.println(r.s("summary") ?: "Noted: it is not brought up again.")
        return if (r.s("outcome") == "not_there") 1 else 0
    }

    // ------------------------------------------------------------------ tofix

    private fun toFix(p: List<String>, o: Cli.Opts): Int {
        val by = o.value("by")
        val r = api.get("tofix" + (by?.let { "?by=${enc(it)}" } ?: "")).jsonObject
        val rows = r.list("groups").flatMap { it.list("items") }
        val later = r.list("later")
        // The order is part of the code: --by service numbers the same songs another way.
        val code = CliCommands.Rows.code(rows.map { it.s("key") } + "" + later.map { it.s("key") })
        val see = "trackhop tofix" + (by?.let { " --by $it" } ?: "")
        fun keys(list: List<JsonObject>, ask: List<String>): kotlinx.serialization.json.JsonElement {
            CliCommands.Rows.check(o.value("list"), code, see)
            if (ask == listOf("all")) return JsonPrimitive("all")
            val known = list.map { it.s("key") }
            fun missing(k: Any) = Cli.Failure(1, "no row $k: see $see")
            return JsonArray(c.rows(known, ask, o.value("list") != null) { missing(it) }.map { k -> JsonPrimitive(k.takeIf { it in known } ?: throw missing(k)) })
        }
        val action = p.firstOrNull()
        if (action == null) {
            if (c.asJson) return print(r).let { 0 }
            if (rows.isEmpty() && later.isEmpty()) return out.println("Nothing to fix: every song of your syncs was found.").let { 0 }
            var n = 0
            for (g in r.list("groups")) {
                out.println(g.s("name"))
                for (i in g.list("items")) {
                    n++
                    val t = i["track"] as JsonObject
                    val sug = (i["suggestion"] as? JsonObject)?.let { "suggested: ${it.s("artist")} - ${it.s("title")} (${i.n("score")}%)" } ?: "not found on ${i.s("on")}"
                    out.println("  $n. ${t.s("artist")} - ${t.s("title")}  [$sug]${i.list("syncs").size.takeIf { it > 1 }?.let { "  in $it syncs" } ?: ""}")
                }
            }
            if (later.isNotEmpty()) {
                out.println("Later (back <n> returns them):")
                later.forEachIndexed { k, i -> val t = i["track"] as JsonObject; out.println("  ${k + 1}. ${t.s("artist")} - ${t.s("title")}") }
            }
            out.println("To act on rows by their number, add${by?.let { " --by $it" } ?: ""} --list $code: it makes sure they are the rows of this list.")
            return 0
        }
        val body = when (action) {
            "use", "ignore", "later", "two" -> { if (p.size < 2) throw Cli.Failure(2, "usage: trackhop tofix $action <n>...|all"); buildJsonObject { put("action", action); put("keys", keys(rows, p.drop(1))) } }
            "back" -> { if (p.size < 2) throw Cli.Failure(2, "usage: trackhop tofix back <n>...|all"); buildJsonObject { put("action", "back"); put("keys", keys(later, p.drop(1))) } }
            "pick" -> { if (p.size < 3) throw Cli.Failure(2, "usage: trackhop tofix pick <n> <track>"); buildJsonObject { put("action", "pick"); put("keys", keys(rows, listOf(p[1]))); put("choice", p.drop(2).joinToString(" ")) } }
            else -> throw Cli.Failure(2, "usage: trackhop tofix [use|ignore|later|two|pick|back]")
        }
        val done = api.post("tofix", body).jsonObject
        if (c.asJson) return print(done).let { 0 }
        out.println("Done: ${done.n("done")}${if (done.n("syncs") > 0) ", ${done.n("syncs")} playlists written" else ""}. ${done.n("left")} left to fix.")
        c.printTracks(done)
        c.aboutNumbers()
        (done["failed"] as? JsonArray).orEmpty().takeIf { it.isNotEmpty() }?.let { f -> out.println("Not written now (the next run does it): ${f.joinToString(", ") { it.str().orEmpty() }}") }
        return 0
    }

    // ------------------------------------------------------------------ schedules

    private fun scheduleBody(o: Cli.Opts, name: String?) = buildJsonObject {
        (name ?: o.value("name"))?.let { put("name", it) }
        o.value("every")?.let { put("every", it.toIntOrNull() ?: throw Cli.Failure(2, "--every takes minutes, e.g. 1440")) }
        o.value("at")?.let { put("at", it) }
        o.value("days")?.let { d -> put("days", JsonArray(d.split(',').filter { it.isNotBlank() }.map { JsonPrimitive(c.day(it)) })) }
    }

    private fun schedules(p: List<String>, o: Cli.Opts): Int {
        fun show(s: JsonObject) = out.println("${s.s("name").ifEmpty { s.s("timing") }}  (${s.s("id")})  ${s.s("timing")}, ${(s["syncs"] as? JsonArray).orEmpty().size} syncs")
        val r: JsonElement = when (p.firstOrNull()) {
            null -> api.get("schedules").also { list ->
                if (!c.asJson) { val all = (list as JsonArray).map { it.jsonObject }; if (all.isEmpty()) out.println("No saved schedule: trackhop schedules add <name> --every 1440 --at 07:30"); all.forEach(::show); return 0 }
            }
            "add" -> api.post("schedules", scheduleBody(o, p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop schedules add <name> [--every MINUTES] [--at HH:MM] [--days mon,fri]") }))
            "edit" -> api.send("PATCH", "schedules/${enc(p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop schedules edit <schedule> [options]") })}", scheduleBody(o, null))
            "rm", "delete" -> api.send("DELETE", "schedules/${enc(p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop schedules rm <schedule>") })}")
                .also { if (!c.asJson) { out.println("Deleted. Its syncs keep running at the same times."); return 0 } }
            else -> throw Cli.Failure(2, "usage: trackhop schedules [add|edit|rm]")
        }
        if (c.asJson) print(r) else show(r.jsonObject)
        return 0
    }

    private fun editMany(p: List<String>, o: Cli.Opts): Int {
        if (p.isEmpty()) throw Cli.Failure(2, "usage: trackhop edit-many <sync>... [options]")
        val ids = p.map { c.sync(it).s("id") }
        val body = buildJsonObject {
            put("syncs", JsonArray(ids.map { JsonPrimitive(it) }))
            o.value("use-schedule")?.let { put("schedule", it) }
            o.value("every")?.let { put("every", it.toIntOrNull() ?: throw Cli.Failure(2, "--every takes minutes, e.g. 1440")) }
            o.value("at")?.let { put("at", it) }
            o.value("label")?.let { put("label", if (it == "none") JsonNull else JsonPrimitive(it)) }
            o.value("changes")?.let { put("changes", it) }
            o.value("ratings")?.let { put("ratings", it) }
            fun sw(on: String, off: String, key: String) {
                if (o.has(on) && o.has(off)) throw Cli.Failure(2, "--$on and --$off together: pick one")
                if (o.has(on)) put(key, true) else if (o.has(off)) put(key, false)
            }
            sw("keep-order", "no-keep-order", "keepOrder"); sw("follows", "no-follows", "renews"); sw("same-album", "no-same-album", "sameAlbum")
            sw("studio-only", "no-studio-only", "studioOnly"); sw("artist-names-differ", "no-artist-names-differ", "artistsDiffer")
            o.value("strictness")?.let { put("strictness", it) }
            o.value("explicit")?.let { put("explicit", it) }
            if (o.has("on")) put("enabled", true)
            if (o.has("off")) put("enabled", false)
        }
        if (body.size == 1) throw Cli.Failure(2, "say what to change: --use-schedule, --every, --at, --label, --changes, --ratings, --keep-order, --follows, --strictness, --explicit, --same-album, --studio-only, --artist-names-differ, --on or --off")
        val r = api.post("syncs/bulk", body).jsonObject
        if (c.asJson) return print(r).let { 0 }
        out.println("${r.n("changed")} syncs changed.")
        r.list("syncs").forEach { out.println("  ${it.s("name")}: ${it.s("timing")}") }
        return 0
    }

    // ------------------------------------------------------------------ copies before big syncs

    private fun copies(p: List<String>, o: Cli.Opts): Int {
        val r: JsonElement = when (p.firstOrNull()) {
            null -> api.get("copies")
            "keep" -> {
                val n = p.getOrNull(1)?.toIntOrNull() ?: throw Cli.Failure(2, "usage: trackhop copies keep 0|3|5|10")
                api.send("PATCH", "copies", buildJsonObject { put("keep", n) })
            }
            "show" -> { if (p.size < 2) throw Cli.Failure(2, "usage: trackhop copies show <copy>"); api.get("copies/${enc(p[1])}") }
            "restore" -> {
                if (p.size < 2) throw Cli.Failure(2, "usage: trackhop copies restore <copy> [<list id>...]")
                val lists = p.drop(2)
                val t = api.post("copies/${enc(p[1])}/restore", buildJsonObject { if (lists.isNotEmpty()) put("lists", kotlinx.serialization.json.JsonArray(lists.map { JsonPrimitive(it) })) })
                if (o.has("wait")) return waitTask(t.jsonObject.s("task"), "Restoring the copy")
                t
            }
            "rm", "delete" -> { if (p.size < 2) throw Cli.Failure(2, "usage: trackhop copies rm <copy>"); api.send("DELETE", "copies/${enc(p[1])}") }
            else -> throw Cli.Failure(2, "usage: trackhop copies [keep|show|restore|rm]")
        }
        if (c.asJson) return print(r).let { 0 }
        when (p.firstOrNull()) {
            null, "keep" -> {
                val o2 = r.jsonObject
                out.println("Copies kept for each service: ${o2.n("keep").takeIf { it > 0 } ?: "none (off)"}")
                val all = o2.list("copies")
                if (all.isEmpty()) out.println("No copies yet.")
                all.forEach { out.println("${it.s("id")}  ${it.s("serviceName")}  ${date(it.l("takenAt"))}  before ${it.s("reason")}: ${it.n("lists")} lists, ${it.n("tracks")} tracks") }
            }
            "show" -> {
                val o2 = r.jsonObject
                val todo = o2.list("lists").filter { it.s("action") != "same" }
                if (todo.isEmpty()) out.println("Nothing to put back: everything in the copy is still there.")
                todo.forEach { l ->
                    val what = when (l.s("action")) {
                        "add_missing" -> "${l.n("tracks")} missing songs added back"
                        "recreate" -> "gone, made again (private) with its ${l.n("tracks")} songs"
                        else -> "changed, a private copy \"${l.s("newName")}\" with its ${l.n("tracks")} songs"
                    }
                    out.println("${l.s("id")}  ${l.s("name")}: $what")
                }
            }
            "restore" -> out.println("Restoring: trackhop task ${r.jsonObject.s("task")} shows how it went.")
            else -> out.println("Deleted.")
        }
        return 0
    }

    // ------------------------------------------------------------------ the time machine

    private fun timeMachine(p: List<String>, o: Cli.Opts): Int {
        fun usage(): Nothing = throw Cli.Failure(2, "usage: trackhop timemachine [keep|show|restore|before|forget] (trackhop help timemachine)")
        /** The playlist by name or id among those with versions: it may be gone from its service. */
        fun path(): String {
            if (p.size < 3) usage()
            val s = c.service(p[1]).s("id")
            val list = api.get("timemachine").jsonObject.list("playlists").filter { it.s("service") == s }
            val one = list.firstOrNull { it.s("playlist") == p[2] } ?: list.filter { it.s("name").equals(p[2], ignoreCase = true) }.let {
                if (it.size > 1) throw Cli.Failure(1, "more than one playlist is called \"${p[2]}\": use its id (trackhop timemachine --json)") else it.firstOrNull()
            } ?: throw Cli.Failure(1, "no versions of \"${p[2]}\". See: trackhop timemachine")
            return "timemachine/${enc(s)}/${enc(one.s("playlist"))}"
        }
        fun next(r: JsonObject) = r.list("nextRuns").forEach { c.err?.println("The sync \"${it.s("sync")}\" " + when (it.s("effect")) { "again" -> "would make the same changes again"; "both" -> "would bring back what is taken out, and give the others what is put back"; "given" -> "would add the songs put back to the playlist it copies to"; else -> "would take the same songs out of the playlist it copies to" } + if (it.b("scheduled")) " at its next run." else " when you start it.") }
        fun songs(title: String, list: List<JsonObject>, out: java.io.PrintStream? = this.out) { if (list.isNotEmpty() && out != null) { out.println("$title:"); list.forEach { out.println("  ${it.s("artist")} - ${it.s("title")}") } } }
        when (p.firstOrNull()) {
            null, "keep" -> {
                val r = (if (p.isEmpty()) api.get("timemachine") else api.send("PATCH", "timemachine", buildJsonObject { put("days", p.getOrNull(1)?.toIntOrNull() ?: usage()) })).jsonObject
                if (c.asJson) return print(r).let { 0 }
                out.println("Versions kept for: ${r.n("days").takeIf { it > 0 }?.let { "$it days" } ?: "off"} (${"%.1f".format(java.util.Locale.ROOT, r.l("bytes") / 1e6)} MB)")
                val all = r.list("playlists")
                fun names(k: String) = (r[k] as? JsonArray).orEmpty().joinToString(", ") { it.str().orEmpty() }
                if (names("shortened").isNotEmpty()) out.println("No more room (${r.l("room") / (1024 * 1024)} MB): older versions dropped for ${names("shortened")}")
                if (names("notFollowed").isNotEmpty()) out.println("No more room (${r.l("room") / (1024 * 1024)} MB): not followed: ${names("notFollowed")}")
                if (all.isEmpty()) out.println("No versions yet: they are noted as syncs and backups read the playlists.")
                all.forEach { out.println("${it.s("name")}  (${it.s("serviceName")}): ${it.n("versions")} versions, last change ${date(it.l("changed"))}, ${it.n("tracks")} tracks") }
            }
            "show" -> {
                val path = path()
                val version = p.getOrNull(3)
                val with = o.value("compare")
                val r = api.get(path + (version?.let { "/${enc(it)}" } ?: "") + (with?.takeIf { version != null }?.let { "?with=${enc(it)}" } ?: "")).jsonObject
                if (c.asJson) return print(r).let { 0 }
                if (version == null) r.list("versions").forEach { v ->
                    out.println("${v.s("id")}  ${date(v.l("at"))}  ${v.n("tracks")} tracks" + (if (v.n("came") + v.n("left") > 0) ", came ${v.n("came")}, left ${v.n("left")}" else "") + "  (${v.s("from")})")
                } else {
                    out.println("${date(r.l("at"))}: ${r.n("tracks")} tracks")
                    if (with == null) r.list("songs").forEach { out.println("  ${it.s("artist")} - ${it.s("title")}") }
                    songs("Left since", r.list("leftSince"))
                    songs("Came since", r.list("cameSince"))
                    val problem = r["problem"]?.str()
                    if (problem != null) out.println(problem)
                    if (with != null && problem == null && r.list("leftSince").isEmpty() && r.list("cameSince").isEmpty()) out.println("The same songs.")
                    if (r.b("gone")) out.println("The playlist is no longer on its service: restore it as a copy.")
                    (r["undoneBy"] as? JsonArray).orEmpty().forEach { out.println("The sync \"${it.str()}\" removes songs there and would undo a restore.") }
                    (r["alsoUsedBy"] as? JsonArray).orEmpty().forEach { out.println("The sync \"${it.str()}\" uses this playlist too: after \"exact\" it may bring songs back, or take the change elsewhere.") }
                }
            }
            "restore" -> {
                if (p.size < 5) throw Cli.Failure(2, "usage: trackhop timemachine restore <service> <playlist> <version> missing|copy|exact")
                val seen = o.value("seen")
                if (p[4] == "exact" && seen == null) {
                    // It takes songs out: first which ones, and nothing done.
                    val now = api.get("${path()}/${enc(p[3])}?with=now").jsonObject
                    o.has("pause"); o.has("wait")
                    if (c.asJson) return print(JsonObject(now + ("error" to JsonPrimitive("Nothing was changed: exact takes out the songs in cameSince. To go ahead, the same with seen: ${now.s("seen")}")))).let { 1 }
                    (now["problem"] ?: now["incomplete"])?.str()?.let { throw Cli.Failure(1, it) }
                    songs("Would be put back", now.list("leftSince")); songs("Would be taken out", now.list("cameSince"))
                    next(now)
                    out.println("Nothing was changed. To go ahead, the same command with --seen ${now.s("seen")}")
                    return 1
                }
                val r = api.post("${path()}/${enc(p[3])}/restore", buildJsonObject { put("how", p[4]); if (seen != null) put("seen", seen); if (o.has("pause")) put("pause", true) }).jsonObject
                if (o.has("wait")) return waitTask(r.s("task"), "Going back")
                if (c.asJson) print(r) else out.println("Going back: trackhop task ${r.s("task")} shows how it went.")
            }
            "before" -> {
                val run = api.get("runs/${enc(p.getOrNull(1) ?: usage())}").jsonObject
                val b = run["before"] as? JsonObject ?: throw Cli.Failure(1, "nothing to go back to: that run changed no song, or no version from before it is kept")
                if (b.n("unread") > 0) c.err?.println("That run did not see the whole playlist (${b.n("unread")} songs it could not read)" + if (b.b("own")) "." else ", so it kept no copy of it.")
                val version = b["version"]?.str() ?: throw Cli.Failure(1, "no older version is kept either")
                val at = "timemachine/${enc(b.s("service"))}/${enc(b.s("playlist"))}/${enc(version)}"
                val r = api.get("$at?with=now").jsonObject
                if (!o.has("restore") && c.asJson) return print(JsonObject(r + ("before" to b))).let { 0 }
                // What comes and what goes is always said first, also when it is done at once (with --json beside the answer, not in it).
                val said = if (c.asJson) c.err else out
                said?.println("${date(b.l("at"))}: ${b.n("tracks")} tracks" + if (b.b("own") || b.b("exact")) ", just before that run" else ", the nearest version kept")
                (r["problem"] ?: r["incomplete"])?.str()?.let { said?.println(it) }
                val ways = (r["ways"] as? JsonArray).orEmpty().map { it.str() }
                songs("Would be put back", r.list("leftSince"), said); songs(if ("exact" in ways) "Would be taken out" else "Came since", r.list("cameSince"), said)
                next(r)
                if (!o.has("restore")) return 0
                if ((!b.b("exact") || b.n("unread") > 0) && !o.has("nearest"))
                    throw Cli.Failure(1, "nothing was changed: " + (if (b.b("own")) "that copy does not have the whole playlist" else "there is no copy from just before that run, only the nearest version kept, from ${date(b.l("at"))}: songs added since then would go too") + ". To go back to it all the same: --nearest")
                // By a version not read whole nothing is taken out: what is missing is put back.
                val how = if ("exact" !in ways && "missing" in ways) "missing" else "exact"
                if (how == "missing") c.err?.println("Only what is missing is put back; nothing is taken out.")
                val t = api.post("$at/restore", buildJsonObject { put("how", how); put("seen", r.s("seen")); if (o.has("pause")) put("pause", true) }).jsonObject
                if (o.has("wait")) return waitTask(t.s("task"), "Going back")
                if (c.asJson) print(t) else out.println("Going back: trackhop task ${t.s("task")} shows how it went.")
            }
            "forget" -> { val r = api.send("DELETE", path()); if (c.asJson) print(r) else out.println("Forgotten.") }
            else -> usage()
        }
        return 0
    }

    /** SERVICE:PLAYLIST, by names or ids, as the API's {"service", "playlist"}. */
    private fun listNamed(a: String): JsonObject {
        if (':' !in a) throw Cli.Failure(2, "write it as SERVICE:PLAYLIST, not \"$a\"")
        val s = c.service(a.substringBefore(':')).s("id")
        return buildJsonObject { put("service", s); put("playlist", c.playlist(s, a.substringAfter(':')).s("id")) }
    }

    // ------------------------------------------------------------------ where is this song

    private fun where(p: List<String>, o: Cli.Opts): Int {
        if (o.has("read-again")) {
            val task = api.post("where/refresh", buildJsonObject { if (p.isNotEmpty()) put("service", c.service(p.joinToString(" ")).s("id")) }).jsonObject.s("task")
            if (o.has("wait")) return waitTask(task, "Reading your playlists")
            if (c.asJson) print(buildJsonObject { put("task", task) }) else out.println("Reading your playlists: trackhop task $task")
            return 0
        }
        val r = api.get("where?q=${enc(p.joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop where <title, artist> (trackhop help where)") })}").jsonObject
        val takeFrom = o.value("take-from"); val addTo = o.value("add-to")
        if (takeFrom != null || addTo != null) {
            if (takeFrom != null && addTo != null) throw Cli.Failure(2, "--take-from or --add-to, one at a time")
            val at = listNamed(takeFrom ?: addTo!!)
            val song = r.list("songs").firstOrNull() ?: throw Cli.Failure(1, "no such song in the playlists read so far: trackhop where --read-again")
            val places = song.list("places")
            val x = if (addTo != null) places.first() else places.firstOrNull { it.s("service") == at.s("service") && it.s("playlist") == at.s("playlist") }
                ?: throw Cli.Failure(1, "${song.s("artist")} - ${song.s("title")} is not in that playlist, as it was last read")
            val track = x["track"]!!.jsonObject.s("id")
            val done = api.post(if (addTo != null) "where/add" else "where/remove", buildJsonObject {
                at.forEach { (k, v) -> put(k, v) }
                if (addTo != null) put("from", buildJsonObject { put("service", x.s("service")); put("playlist", x.s("playlist")); put("track", track) })
                else { put("track", track); put("position", x.n("position")) }
                put("confirm", o.has("yes"))
            }).jsonObject
            if (c.asJson) print(done) else out.println(done.s("says") + if (done.b("done") || o.has("yes")) "" else "\nNothing was changed: add --yes to do it.")
            return 0
        }
        if (c.asJson) return print(r).let { 0 }
        if (r.n("playlists") == 0) out.println("No playlist has been read yet: trackhop where --read-again")
        else if (r.list("songs").isEmpty()) out.println("No song with these words in the ${r.n("playlists")} playlists read so far.")
        r.list("songs").forEach { s ->
            out.println("${s.s("artist")} - ${s.s("title")}  (in ${s.n("in")} of ${r.n("playlists")} playlists)")
            s.list("places").forEach { x -> out.println("  ${x.s("name")} [${x.s("service")}], song ${x.n("position")}, read ${date(x.l("readAt"))}" + (x["otherVersion"].str()?.let { "  (another version: $it)" } ?: "")) }
            s.list("missing").forEach { x -> out.println("  not in ${x.s("name")} [${x.s("service")}], read ${date(x.l("readAt"))}") }
        }
        (r["notes"] as? JsonArray).orEmpty().forEach { out.println(it.str()) }
        return 0
    }

    // ------------------------------------------------------------------ playlists kept an eye on

    private fun watch(p: List<String>, o: Cli.Opts): Int {
        fun all() = api.get("watched").jsonObject
        when (p.firstOrNull()) {
            null -> {
                val r = all()
                if (c.asJson) return print(r).let { 0 }
                if (r.list("playlists").isEmpty()) out.println("You keep an eye on no playlist yet: trackhop help watch")
                r.list("playlists").forEach { w -> out.println("${w.s("name")} [${w.s("service")}], last look ${date(w.l("lastLook"))}" + if (w.l("failingSince") > 0) "\n    can't be read since ${date(w.l("failingSince"))}: ${w.s("why")}" else "") }
            }
            "add" -> {
                if (p.size < 2) throw Cli.Failure(2, "usage: trackhop watch add <service> <playlist> | <link>")
                val r = api.post("watched", if (p.size == 2) buildJsonObject { put("link", p[1]) } else { val s = c.service(p[1]).s("id"); buildJsonObject { put("service", s); put("playlist", c.playlist(s, p.drop(2).joinToString(" ")).s("id")) } }).jsonObject
                if (c.asJson) print(r) else out.println("From now on: what changes in ${r.s("name")}.")
            }
            "rm", "delete" -> {
                val ask = p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop watch rm <playlist>") }
                val w = all().list("playlists").let { l -> l.firstOrNull { it.s("playlist") == ask } ?: l.filter { it.s("name").equals(ask, ignoreCase = true) }.singleOrNull() } ?: throw Cli.Failure(1, "not one of the playlists you keep an eye on: trackhop watch")
                val r = api.send("DELETE", "watched/${enc(w.s("service"))}/${enc(w.s("playlist"))}")
                if (c.asJson) print(r) else out.println("No longer: ${w.s("name")}.")
            }
            "look" -> {
                val task = api.post("watched/look").jsonObject.s("task")
                if (o.has("wait")) return waitTask(task, "Looking at the playlists")
                if (c.asJson) print(buildJsonObject { put("task", task) }) else out.println("Looking at the playlists: trackhop task $task")
            }
            else -> throw Cli.Failure(2, "usage: trackhop watch [add|rm|look] (trackhop help watch)")
        }
        return 0
    }

    // ------------------------------------------------------------------ folders kept in sync

    private fun folders(p: List<String>, o: Cli.Opts): Int {
        fun all() = api.get("folders").jsonObject
        fun one(): JsonObject {
            val ask = p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop folders ${p[0]} <folder>") }
            return all().list("folders").let { l -> l.firstOrNull { it.s("id") == ask } ?: l.filter { it.s("name").equals(ask, ignoreCase = true) }.also { if (it.size > 1) throw Cli.Failure(1, "\"$ask\" is kept to more than one service: use its id (trackhop folders)") }.singleOrNull() }
                ?: throw Cli.Failure(1, "not one of the folders kept in sync: trackhop folders")
        }
        when (val what = p.firstOrNull()) {
            null -> {
                val r = all()
                if (c.asJson) return print(r).let { 0 }
                if (r.list("folders").isEmpty()) out.println("No folder is kept in sync yet: trackhop help folders")
                r.list("folders").forEach { f ->
                    out.println("${f.s("name")} [${f.s("service")}] -> ${f.s("to")}, ${f.s("schedule")}, last look ${date(f.l("lastLook"))}  (${f.s("id")})" + if (f.l("failingSince") > 0) "\n    can't be read since ${date(f.l("failingSince"))}: ${f.s("why")}" else "")
                    f.list("waiting").let { w -> if (w.isNotEmpty()) out.println("    ${w.size} new playlists wait for trackhop folders yes|no ${f.s("name")}: ${w.joinToString(", ") { it.s("name") }}") }
                }
            }
            "add" -> {
                val link = p.getOrNull(1)?.takeIf { p.size == 2 && ("://" in it || ':' in it) }
                if ((p.size < 3 && link == null) || o.value("to") == null) throw Cli.Failure(2, "usage: trackhop folders add <service> <folder> | <link of a profile> --to <service>")
                val r = api.post("folders", buildJsonObject {
                    if (link != null) put("link", link) else { put("service", c.service(p[1]).s("id")); put("folder", p.drop(2).joinToString(" ")) }
                    put("to", c.service(o.value("to")!!).s("id"))
                    o.value("schedule")?.let { put("schedule", it) }; o.value("placing")?.let { put("placing", it) }
                }).jsonObject
                if (c.asJson) print(r) else out.println("Kept in sync from now on: ${r.s("name")} to ${r.s("to")}. ${(r["syncs"] as? JsonArray).orEmpty().size} syncs made and started.${r.list("waiting").size.let { if (it > 0) " $it playlists wait for trackhop folders yes|no ${r.s("name")}." else "" }}")
            }
            "show" -> {
                val r = api.get("folders/profile?link=" + enc(p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop folders show <link of a profile>"))).jsonObject
                if (c.asJson) return print(r).let { 0 }
                out.println("${r.s("name")} [${r.s("service")}]")
                r.list("playlists").forEach { l -> out.println("    ${l.s("name")}  (${l.n("tracks")} tracks)  ${l.s("id")}") }
            }
            "yes", "no" -> {
                val f = one()
                val r = api.post("folders/${enc(f.s("id"))}/answer", buildJsonObject { put("answer", what) }).jsonObject
                if (c.asJson) print(r) else out.println(if (what == "yes") "${(r["syncs"] as? JsonArray).orEmpty().size} syncs made and started." else "Left alone: ${f.list("waiting").size} playlists.")
            }
            "rm", "delete" -> { val f = one(); val r = api.send("DELETE", "folders/${enc(f.s("id"))}"); if (c.asJson) print(r) else out.println("No longer: ${f.s("name")}. Its syncs stay.") }
            "look" -> {
                val task = api.post("folders/look").jsonObject.s("task")
                if (o.has("wait")) return waitTask(task, "Looking at the folders")
                if (c.asJson) print(buildJsonObject { put("task", task) }) else out.println("Looking at the folders: trackhop task $task")
            }
            else -> throw Cli.Failure(2, "usage: trackhop folders [add|show|yes|no|rm|look] (trackhop help folders)")
        }
        return 0
    }

    // ------------------------------------------------------------------ playlists by rules

    private fun rules(p: List<String>, o: Cli.Opts): Int {
        fun find(ask: String): JsonObject? = api.get("rules").jsonArray.map { it.jsonObject }.let { all -> all.firstOrNull { it.s("id") == ask } ?: all.firstOrNull { it.s("name").equals(ask, ignoreCase = true) } }
        fun need(): JsonObject = p.getOrNull(1)?.let { a -> find(a) ?: throw Cli.Failure(1, "no playlist by rules \"$a\". See: trackhop rules") } ?: throw Cli.Failure(2, "usage: trackhop rules ${p[0]} <rules>")
        fun line(l: JsonObject): String {
            fun names(k: String) = l.list(k).joinToString(", ") { it.s("name") }
            return "${l.s("name")}: ${names("from")}${names("minus").let { if (it.isEmpty()) "" else ", less $it" }}  (${l.s("id")})"
        }
        when (p.firstOrNull()) {
            null -> {
                val r = api.get("rules").jsonArray
                if (c.asJson) return print(r).let { 0 }
                if (r.isEmpty()) out.println("No playlist by rules yet: trackhop help rules")
                r.forEach { out.println(line(it.jsonObject)) }
            }
            "show" -> {
                val l = need()
                val r = api.get("rules/${enc(l.s("id"))}/tracks").jsonObject
                if (c.asJson) return print(buildJsonObject { put("rules", l); r.forEach { (k, v) -> put(k, v) } }).let { 0 }
                out.println(line(l))
                r.list("tracks").forEachIndexed { i, t -> out.println("${i + 1}. ${t.s("artist")} - ${t.s("title")}") }
                val open = r.list("unjudged")
                if (open.isNotEmpty()) {
                    out.println("Could not be judged (${if (l.s("unjudged") == "keep") "kept" else "left out"}):")
                    open.forEach { u -> val t = u["track"]!!.jsonObject; out.println("  ${t.s("artist")} - ${t.s("title")}  (no ${(u["missing"] as? JsonArray).orEmpty().joinToString(", ") { it.str().orEmpty() }})") }
                }
                (r["notes"] as? JsonArray).orEmpty().forEach { out.println(it.str()) }
            }
            "set" -> {
                val name = p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop rules set <name> --from SERVICE:PLAYLIST...") }
                val old = find(name)
                val body = buildJsonObject {
                    if (old == null) put("name", name)
                    fun lists(option: String) = o.all(option).takeIf { it.isNotEmpty() }?.let { asked ->
                        put(option, JsonArray(asked.filter { it != "none" }.map { a ->
                            if (':' !in a) throw Cli.Failure(2, "--$option takes SERVICE:PLAYLIST, not \"$a\"")
                            val s = c.service(a.substringBefore(':')).s("id")
                            buildJsonObject { put("service", s); put("playlist", c.playlist(s, a.substringAfter(':')).s("id")) }
                        }))
                    }
                    fun words(option: String, key: String) = o.all(option).takeIf { it.isNotEmpty() }?.let { a -> put(key, JsonArray(a.filter { it != "none" }.map { JsonPrimitive(it) })) }
                    fun number(option: String, key: String) = o.value(option)?.let { put(key, it.toIntOrNull() ?: throw Cli.Failure(2, "--$option takes a number")) }
                    lists("from"); lists("minus")
                    words("artist", "artists"); words("not-artist", "notArtists"); words("genre", "genres")
                    o.value("in")?.let { put("in", it) }
                    o.value("year")?.let { y ->
                        val m = Regex("""(\d{4})?(-)?(\d{4})?""").matchEntire(y)?.takeIf { y.isNotEmpty() } ?: if (y == "none") null else throw Cli.Failure(2, "--year takes 1994, 1990-1999, 1990- or -1999")
                        val from = m?.groupValues?.get(1).orEmpty(); val to = m?.groupValues?.get(3).orEmpty()
                        put("yearFrom", from.toIntOrNull() ?: 0); put("yearTo", to.toIntOrNull() ?: if (m != null && m.groupValues[2].isEmpty()) from.toIntOrNull() ?: 0 else 0)
                    }
                    number("added-days", "addedDays"); number("limit", "limit")
                    o.value("explicit")?.let { put("explicit", when (it) { "only" -> JsonPrimitive(true); "none" -> JsonPrimitive(false); "any" -> JsonNull; else -> throw Cli.Failure(2, "--explicit is only, none or any") }) }
                    o.value("unjudged")?.let { put("unjudged", it) }
                    o.value("order")?.let { put("order", it) }
                }
                val r = (if (old == null) api.post("rules", body) else api.send("PATCH", "rules/${enc(old.s("id"))}", body)).jsonObject
                if (c.asJson) print(r) else out.println((if (old == null) "Made: " else "Changed: ") + line(r))
            }
            "recipes" -> {
                val r = api.get("rules/recipes").jsonArray
                if (c.asJson) return print(r).let { 0 }
                if (r.isEmpty()) out.println("Connect a service first.")
                r.map { it.jsonObject }.forEach { x -> out.println("${x.s("id")}: ${x.s("name")}\n    ${x.s("about")}" + if (!x.b("usable") || x.s("lists") == "none") "" else "\n    Playlists ${x.s("lists")}: ${x.n("least").let { n -> if (n == 0) "as many as you like" else "at least $n" }}") }
            }
            "make" -> {
                val id = p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop rules make <recipe> [SERVICE:PLAYLIST...] (trackhop rules recipes)")
                val r = api.post("rules", buildJsonObject {
                    put("recipe", id); o.value("name")?.let { put("name", it) }
                    put("lists", JsonArray(p.drop(2).map(::listNamed)))
                }).jsonObject
                if (c.asJson) print(r) else out.println("Made: ${line(r)}\nWhat it gives now: trackhop rules show \"${r.s("name")}\"")
            }
            "likes" -> {
                val s = c.service(p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop rules likes <service> [--name NAME]")).s("id")
                val r = api.post("rules/likes", buildJsonObject { put("service", s); o.value("name")?.let { put("name", it) } }).jsonObject
                // The first run makes the playlist; a token that may not run syncs leaves it to its time.
                val started = runCatching { api.post("syncs/${enc((r["sync"] as JsonObject).s("id"))}/run", buildJsonObject { }) }.isSuccess
                if (c.asJson) print(r) else out.println(r.s("says") + if (started) "" else "\nNot started now: it starts at its time.")
            }
            "rm", "delete" -> { val r = api.send("DELETE", "rules/${enc(need().s("id"))}"); if (c.asJson) print(r) else out.println("Deleted.") }
            else -> throw Cli.Failure(2, "usage: trackhop rules [show|set|rm|recipes|make|likes] (trackhop help rules)")
        }
        return 0
    }

    // ------------------------------------------------------------------ transfers

    private fun transfers(p: List<String>): Int {
        val r: JsonElement = when (p.firstOrNull()) {
            null -> api.get("transfers")
            "send" -> { if (p.size < 3) throw Cli.Failure(2, "usage: trackhop transfers send <file> <service>"); api.post("transfers", buildJsonObject { put("file", p[1].removeSuffix(".csv")); put("to", c.service(p[2]).s("id")) }) }
            "rm", "delete" -> { if (p.size < 2) throw Cli.Failure(2, "usage: trackhop transfers rm <transfer>"); api.send("DELETE", "transfers/${enc(p[1])}") }
            else -> throw Cli.Failure(2, "usage: trackhop transfers [send|rm]")
        }
        if (c.asJson) return print(r).let { 0 }
        when (p.firstOrNull()) {
            null -> {
                val all = (r as JsonArray).map { it.jsonObject }
                if (all.isEmpty()) out.println("No transfers in the last week.")
                all.forEach { t ->
                    val res = t["result"] as? JsonObject
                    val what = when {
                        res == null -> "sending"
                        res["error"].str() != null -> "failed: ${res.s("error")}"
                        else -> "+${res.n("added")}, ${res.n("notFound")} not found" + if (res.n("toReview") > 0) " (to review: Tools › Recent transfers on the web page)" else ""
                    }
                    out.println("${t.s("name")}  (${t.s("id")})  to ${(t["target"] as JsonObject).s("service")}: $what")
                }
            }
            "send" -> out.println("Sending ${r.jsonObject.s("name")}: trackhop transfers shows how it went.")
            else -> out.println("Taken off the list; the playlist stays.")
        }
        return 0
    }

    // ------------------------------------------------------------------ extend

    private fun extend(p: List<String>, o: Cli.Opts): Int {
        if (p.size < 2) throw Cli.Failure(2, "usage: trackhop extend <service> <playlist> [--count N] [--describe TEXT] [--into-new NAME] [--wait]")
        val s = c.service(p[0]).s("id")
        val pl = c.playlist(s, p.drop(1).joinToString(" ")).s("id")
        val task = api.post("tools/ai/extend", buildJsonObject {
            put("service", s); put("playlist", pl)
            o.value("count")?.let { put("count", it.toIntOrNull() ?: throw Cli.Failure(2, "--count takes a number")) }
            o.value("describe")?.let { put("description", it) }
            o.value("into-new")?.let { put("into", "new"); put("name", it) }
        }).jsonObject.s("task")
        if (o.has("wait")) return waitTask(task, "Asking your AI and searching the songs")
        if (c.asJson) print(buildJsonObject { put("task", task) }) else out.println("Extending: trackhop task $task")
        return 0
    }

    // ------------------------------------------------------------------ the music chats

    private fun chats(p: List<String>, o: Cli.Opts): Int {
        fun one(ask: String?): JsonObject = api.get("chats").jsonArray.map { it.jsonObject }.let { all ->
            val a = ask ?: throw Cli.Failure(2, "say which chat: trackhop chats")
            all.firstOrNull { it.s("id") == a } ?: all.firstOrNull { it.s("name").equals(a, ignoreCase = true) } ?: throw Cli.Failure(1, "no chat \"$a\". See: trackhop chats")
        }
        fun kotlinx.serialization.json.JsonObjectBuilder.channel() = put("channel", o.value("channel") ?: throw Cli.Failure(2, "--channel names the Telegram notification channel that has your bot (trackhop notify)"))
        fun switch(key: String) = o.value(key)?.let { v -> when (v.lowercase()) { "on" -> true; "off" -> false; else -> throw Cli.Failure(2, "--$key is on or off") } }
        fun say(x: JsonObject) {
            out.println("${x.s("name")}  [${x.s("id")}]  ${x.n("songs")} songs${if (x.b("listen")) "" else ", not read"}")
            (x["problem"] as? JsonObject)?.let { out.println("  ${it.s("says")}") }
            x.list("syncs").forEach { out.println("  to ${it.s("name")}") }
            x.list("diary").forEach { d -> out.println("  from ${d.s("service")}:${d.s("name")}${d.s("error").let { e -> if (e.isEmpty()) "" else " ($e)" }}") }
        }
        when (p.firstOrNull()) {
            null, "list", "ls" -> {
                val all = api.get("chats").jsonArray
                if (c.asJson) print(all) else if (all.isEmpty()) out.println("No chat is used for music: trackhop help chats") else all.forEach { say(it.jsonObject) }
            }
            "show" -> {
                val x = one(p.drop(1).joinToString(" ").ifBlank { null })
                val songs = api.get("chats/${enc(x.s("id"))}/songs").jsonArray
                if (c.asJson) print(buildJsonObject { x.forEach { (k, v) -> put(k, if (k == "songs") songs else v) } })
                else { say(x); songs.forEachIndexed { i, s -> val t = s.jsonObject; out.println("${i + 1}. ${t.s("artist")} - ${t.s("title")}") } }
            }
            "find" -> {
                val all = api.post("chats/find", buildJsonObject { channel() }).jsonArray
                if (c.asJson) print(all) else if (all.isEmpty()) out.println("Nobody wrote to the bot lately: write something in the chat, then ask again.")
                else all.forEach { e -> val x = e.jsonObject; out.println("${x.s("id")}  ${x.s("name")}  (${x.s("type")}${if (x.s("topic").isEmpty()) "" else ", topic ${x.s("topic")}"})") }
            }
            "add" -> {
                val id = p.getOrNull(1) ?: throw Cli.Failure(2, "usage: trackhop chats add <chat id> --channel <notification channel>")
                val x = api.post("chats", buildJsonObject { channel(); put("chat", id); o.value("topic")?.let { put("topic", it) }; o.value("name")?.let { put("name", it) } }).jsonObject
                if (c.asJson) print(x) else say(x)
            }
            "set" -> {
                val x = one(p.drop(1).joinToString(" ").ifBlank { null })
                if (o.has("no-diary") && o.all("diary").isNotEmpty()) throw Cli.Failure(2, "--diary or --no-diary, not both")
                val r = api.send("PATCH", "chats/${enc(x.s("id"))}", buildJsonObject {
                    switch("listen")?.let { put("listen", it) }
                    switch("commands")?.let { put("commands", it) }
                    if (o.has("no-diary")) put("diary", JsonArray(emptyList()))
                    o.all("diary").takeIf { it.isNotEmpty() }?.let { l ->
                        put("diary", JsonArray(l.map { spec ->
                            if (':' !in spec) throw Cli.Failure(2, "--diary takes SERVICE:PLAYLIST")
                            val s = c.service(spec.substringBefore(':')).s("id")
                            buildJsonObject { put("service", s); put("playlist", c.playlist(s, spec.substringAfter(':')).s("id")) }
                        }))
                    }
                }).jsonObject
                if (c.asJson) print(r) else say(r)
            }
            "rm", "delete" -> { val r = api.send("DELETE", "chats/${enc(one(p.drop(1).joinToString(" ").ifBlank { null }).s("id"))}"); if (c.asJson) print(r) else out.println("Stopped using it.") }
            else -> throw Cli.Failure(2, "usage: trackhop chats [show|find|add|set|rm] (trackhop help chats)")
        }
        return 0
    }

    // ------------------------------------------------------------------ newfrom

    private fun newFrom(p: List<String>, o: Cli.Opts): Int {
        if (p.size < 3 || p.last() !in PlaylistMake.OPS) throw Cli.Failure(2, "usage: trackhop newfrom <service> <playlist> copy|merge|split|sort|group|shuffle [options]")
        val s = c.service(p[0]).s("id")
        val pl = c.playlist(s, p.drop(1).dropLast(1).joinToString(" ")).s("id")
        val body = buildJsonObject {
            put("op", p.last())
            val with = o.all("with").map { c.playlist(s, it).s("id") }
            if (with.isNotEmpty()) put("with", JsonArray(with.map { JsonPrimitive(it) }))
            o.value("size")?.let { put("size", it.toIntOrNull() ?: throw Cli.Failure(2, "--size takes a number")) }
            o.value("by")?.let { put("by", it) }
            o.value("then")?.let { put("then", it) }
            o.value("name")?.let { put("name", it) }
            val parts = o.all("part").map { spec ->
                val name = spec.substringBefore('=', "").trim()
                val picks = spec.substringAfter('=').split(';').map { it.trim() }.filter { it.isNotEmpty() }
                buildJsonObject {
                    if (name.isNotEmpty()) put("name", name)
                    for ((key, kind) in listOf("artists" to "artist", "albums" to "album", "songs" to "song")) {
                        put(key, JsonArray(picks.filter { it.substringBefore(':').trim().equals(kind, true) }.map { JsonPrimitive(it.substringAfter(':').trim()) }))
                    }
                    picks.firstOrNull { it.substringBefore(':').trim().lowercase() !in setOf("artist", "album", "song") || ':' !in it }
                        ?.let { throw Cli.Failure(2, "--part takes \"NAME=artist:A;album:B;song:C\", not \"$it\"") }
                }
            }
            if (parts.isNotEmpty()) put("parts", JsonArray(parts))
            if (o.has("rest")) put("rest", "part")
            if (o.has("preview")) put("preview", true)
        }
        o.value("keep")?.let { songs ->
            if (p.last() != "merge" || o.has("preview")) throw Cli.Failure(2, "--keep goes with merge, without --preview")
            val r = api.post("rules/merge", buildJsonObject {
                put("service", s); put("songs", songs)
                put("playlists", JsonArray((listOf(pl) + o.all("with").map { c.playlist(s, it).s("id") }).map { JsonPrimitive(it) }))
                with(c) { timingFields(o) }
                o.value("name")?.let { put("name", it) }
            }).jsonObject
            // The first run makes the playlist; a token that may not run syncs leaves it to its time.
            val started = runCatching { api.post("syncs/${enc((r["sync"] as JsonObject).s("id"))}/run", buildJsonObject { }) }.isSuccess
            if (c.asJson) print(r) else out.println(r.s("says") + if (started) "" else "\nNot started now: it starts at its time.")
            return 0
        }
        if (o.has("preview")) {
            val r = api.post("services/${enc(s)}/playlists/${enc(pl)}/new", body).jsonObject
            if (c.asJson) return print(r).let { 0 }
            for (side in listOf("before", "after")) {
                out.println(if (side == "before") "Before:" else "After:")
                for (g in r.list(side)) {
                    val tracks = g.list("tracks")
                    out.println("  ${g.s("name")} (${tracks.size} songs)")
                    tracks.forEachIndexed { i, t -> out.println("    ${i + 1}. ${t.s("artist")} - ${t.s("title")}") }
                }
            }
            return 0
        }
        val task = api.post("services/${enc(s)}/playlists/${enc(pl)}/new", body).jsonObject.s("task")
        if (o.has("wait")) return waitTask(task, "Making the playlist")
        if (c.asJson) print(buildJsonObject { put("task", task) }) else out.println("Making it: trackhop task $task")
        return 0
    }

    // ------------------------------------------------------------------ scan

    private fun scan(p: List<String>): Int {
        val s = c.service(p.joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop scan <service>") })
        if (!c.asJson) out.println("Reading every playlist of ${s.s("name")}...")
        val r = api.get("services/${enc(s.s("id"))}/scan").jsonObject
        if (c.asJson) return print(r).let { 0 }
        val repeats = r.list("repeats")
        out.println("In several playlists: ${repeats.size}")
        repeats.forEach { x -> val t = x["track"] as JsonObject; out.println("  ${t.s("artist")} - ${t.s("title")}  [${(x["playlists"] as JsonArray).joinToString(", ") { it.str().orEmpty() }}]") }
        val liked = r.list("likedInNoPlaylist")
        out.println("Liked, in no playlist: ${liked.size}")
        liked.forEach { out.println("  ${it.s("artist")} - ${it.s("title")}") }
        (r["notRead"] as? JsonArray).orEmpty().takeIf { it.isNotEmpty() }?.let { out.println("Not read: ${it.joinToString(", ") { e -> e.str().orEmpty() }}") }
        return 0
    }

    // ------------------------------------------------------------------ the song that is playing

    private fun playing(p: List<String>, o: Cli.Opts): Int {
        fun song(j: JsonObject) = "${j.s("artist")} - ${j.s("title")}"
        if (p.isEmpty()) {
            val r = api.get("playing").jsonObject
            if (c.asJson) return print(r).let { 0 }
            r.list("playing").forEach { out.println("Playing now: ${song(it["song"] as JsonObject)}  (${it.s("service")}${it["listener"]?.str()?.let { w -> ", $w" } ?: ""})") }
            r.list("last").forEach { out.println("Nothing is playing. Played last: ${song(it["song"] as JsonObject)}  (${it.s("service")}${it.l("at").takeIf { at -> at > 0 }?.let { at -> ", ${date(at)}" } ?: ""})") }
            if (r.list("playing").isEmpty() && r.list("last").isEmpty()) out.println(if (r.n("accounts") == 0) "None of your connected accounts can say what is playing." else "Nothing is playing, as far as your accounts say.")
            r.list("notRead").forEach { out.println("No answer from ${it.s("service")}: ${it.s("why")}") }
            return 0
        }
        if (p[0] != "add" || p.size < 3) throw Cli.Failure(2, "usage: trackhop playing | playing add <service> <playlist> [--last]")
        val s = c.service(p[1]).s("id")
        val r = api.post("playing/add", buildJsonObject { put("service", s); put("playlist", p.drop(2).joinToString(" ").let { if (it == "liked") it else c.playlist(s, it).s("id") }); if (o.has("last")) put("last", true) }).jsonObject
        if (c.asJson) return print(r).let { 0 }
        out.println(if (r.b("added")) "Added to ${r.s("playlist")}: ${song(r["song"] as JsonObject)}" else "Already in ${r.s("playlist")}: ${song(r["song"] as JsonObject)}")
        return 0
    }

    // ------------------------------------------------------------------ how much of one service's music another has

    private fun coverage(p: List<String>, o: Cli.Opts): Int {
        val usage = "usage: trackhop coverage <service> <other service> | show <service> [<other service>] | stop <service>"
        val verb = p.firstOrNull()?.takeIf { it == "show" || it == "stop" }
        val rest = if (verb == null) p else p.drop(1)
        if (rest.isEmpty() || rest.size > 2 || verb == null && rest.size < 2) throw Cli.Failure(2, usage)
        val from = c.service(rest[0]).s("id"); val to = rest.getOrNull(1)?.let { c.service(it).s("id") }
        val path = "services/${enc(from)}/coverage"
        if (verb == "stop") { val r = api.post("$path/stop").jsonObject; if (c.asJson) print(r) else out.println("Stopped. What was found stays: trackhop coverage show $from"); return 0 }
        if (verb == null) {
            val playlist = o.value("playlist")?.let { c.playlist(from, it).s("id") }
            val task = api.post(path, buildJsonObject { put("to", to); playlist?.let { put("playlist", it) }; if (o.has("again")) put("again", true) }).jsonObject.s("task")
            if (!c.asJson) out.println("Looking for the songs of $from on $to, it only reads...")
            var last = ""
            while (true) {
                val now = api.get(path).jsonObject
                if (!now.b("running")) break
                (now["now"] as? JsonObject)?.let { s -> "${s.s("name")}: ${s.n("lists") + 1} of ${s.n("allLists")}" }?.takeIf { it != last && !c.asJson }?.let { last = it; out.println("  $it") }
                Thread.sleep(aiSongsPollMs)
            }
            api.get("tasks/${enc(task)}").jsonObject["error"]?.str()?.let { throw Cli.Failure(1, it) }
        }
        if (to == null) {
            val all = api.get(path).jsonObject
            if (c.asJson) return print(all).let { 0 }
            val rows = all.list("results")
            if (rows.isEmpty()) out.println("Not looked at yet: trackhop coverage $from <other service>")
            rows.forEach { out.println("  about ${it.s("percent")}% on ${it.s("to")}: ${it.s("found")} of ${it.s("songs")} songs, ${it.s("missing")} missing, ${it.s("inDoubt")} in doubt (${date(maxOf(it.l("ended"), it.l("at")))})" + if (it.l("ended") == 0L) ", not finished" else "") }
            return 0
        }
        val r = api.get("$path/${enc(to)}").jsonObject
        if (c.asJson) return print(r).let { 0 }
        out.println("About ${r.s("percent")}% of the songs of $from are on $to: ${r.s("found")} of ${r.s("songs")}; ${r.s("missing")} missing, ${r.s("inDoubt")} perhaps in another version.")
        out.println("An estimate, made on ${date(maxOf(r.l("ended"), r.l("at")))}.")
        if (r.l("ended") == 0L) out.println("Not finished (${r.s("playlistsRead")} of ${r.s("playlists")} playlists)" + (r["stopped"]?.str()?.let { ": $it" } ?: ".") + " The same command goes on.")
        r.list("notRead").forEach { out.println("Not read: ${it.s("name")}: ${it.s("why")}") }
        r.list("missingSongs").forEach { out.println("  missing: ${it.s("artist")} - ${it.s("title")}") }
        r.list("doubts").forEach { d -> val a = d["song"] as JsonObject; val b = d["there"] as JsonObject; out.println("  perhaps: ${a.s("artist")} - ${a.s("title")} -> ${b.s("artist")} - ${b.s("title")}") }
        return 0
    }

    // ------------------------------------------------------------------ after tidying the files

    private fun moved(p: List<String>, o: Cli.Opts): Int {
        val usage = "usage: trackhop moved <server> | copy|show|stop <server> | put <server> <n>...|all"
        val verb = p.firstOrNull()?.takeIf { it in setOf("copy", "show", "stop", "put") }
        val rest = if (verb == null) p else p.drop(1)
        val s = c.service((if (verb == "put") rest.firstOrNull() else rest.joinToString(" ").ifBlank { null }) ?: throw Cli.Failure(2, usage)).s("id")
        val path = "services/${enc(s)}/moved"
        when (verb) {
            "stop" -> { val r = api.post("$path/stop").jsonObject; if (c.asJson) print(r) else out.println("Stopped."); return 0 }
            "copy" -> { val r = api.post("$path/copy").jsonObject; if (c.asJson) print(r) else out.println("Copied: ${r.s("lists")} lists, ${r.s("songs")} songs. Now you can tidy the files; then: trackhop moved $s"); return 0 }
            "put" -> return movedPut(path, rest.drop(1), o)
            null -> {
                val asOf = o.value("as-of")?.let { id -> api.get(path).jsonObject.list("copies").firstOrNull { it.s("id") == id }?.l("at") ?: throw Cli.Failure(1, "no copy \"$id\" of that server: see trackhop copies") }
                val task = api.post(path, buildJsonObject { asOf?.let { put("asOf", it) } }).jsonObject.s("task")
                if (!c.asJson) out.println("Looking for lost songs, it only reads...")
                while (api.get(path).jsonObject.b("running")) Thread.sleep(aiSongsPollMs)
                api.get("tasks/${enc(task)}").jsonObject["error"]?.str()?.let { throw Cli.Failure(1, it) }
            }
        }
        val r = api.get(path).jsonObject
        if (c.asJson) return print(r).let { 0 }
        val look = r["result"] as? JsonObject ?: return out.println("Not looked at yet: trackhop moved $s").let { 0 }
        out.println("${look.s("found")} songs can go back, ${look.s("missing")} not found on the server. Lists with an earlier version to compare: ${look.s("known")} of ${look.s("lists")}.")
        look.list("notRead").forEach { out.println("Not read: ${it.s("name")}: ${it.s("why")}") }
        var n = 0
        look.list("playlists").forEach { pl ->
            out.println("${pl.s("name")}, as it was on ${date(pl.l("at"))}" + (if (pl.b("gone")) " (no longer on the server: putting songs back makes it again)" else "") + (if (pl.n("takenOut") > 0) "; ${pl.n("takenOut")} taken out by somebody, left alone" else ""))
            (pl["undoneBy"] as? JsonArray).orEmpty().forEach { out.println("  The sync \"${it.str()}\" removes songs there and would take them out again.") }
            pl.list("songs").forEach { x ->
                val was = x["was"] as JsonObject; val now = x["now"] as? JsonObject
                out.println(if (now == null) "     -  ${was.s("artist")} - ${was.s("title")}: not found" else "  ${++n}. ${was.s("artist")} - ${was.s("title")}" + if (x.b("sure")) "" else if (x.n("possible") > 1) " -> ${x.n("possible")} possible files, the closest: ${now.s("artist")} - ${now.s("title")}" + (now.s("album").takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") else " -> perhaps ${now.s("artist")} - ${now.s("title")}")
            }
        }
        if (n > 0) out.println("Put them back with: trackhop moved put $s all (or their numbers)")
        return 0
    }

    private fun movedPut(path: String, which: List<String>, o: Cli.Opts): Int {
        val look = api.get(path).jsonObject["result"] as? JsonObject ?: throw Cli.Failure(1, "nothing was looked at yet: trackhop moved <server>")
        val found = look.list("playlists").flatMap { pl -> pl.list("songs").filter { it["now"] is JsonObject }.map { pl to it } }
        val picked = if (which.singleOrNull() == "all") found.filter { (pl, x) -> x.b("sure") && !pl.b("gone") }
            else which.ifEmpty { throw Cli.Failure(2, "usage: trackhop moved put <server> <n>...|all [--yes]") }
                .map { n -> n.toIntOrNull()?.let { found.getOrNull(it - 1) } ?: throw Cli.Failure(1, "no song $n: see trackhop moved show") }
        if (picked.isEmpty()) throw Cli.Failure(1, "nothing to put back")
        if (!o.has("yes")) {
            picked.forEach { (pl, x) -> val t = x["now"] as JsonObject; out.println("  ${t.s("artist")} - ${t.s("title")}  [${pl.s("name")}]") }
            out.println("${picked.size} to put back. Nothing was changed: add --yes to do it.")
            return 0
        }
        val r = api.post("$path/apply", buildJsonObject { put("songs", JsonArray(picked.map { (pl, x) -> buildJsonObject { put("playlist", pl.s("id")); put("id", (x["was"] as JsonObject).s("id")) } })) }).jsonObject
        val failed = (r["failed"] as? JsonArray).orEmpty().mapNotNull { it.str() }
        if (c.asJson) print(r) else { out.println("Put back: ${r.s("added")} songs in ${r.s("lists")} lists."); failed.forEach { out.println("Not done: $it") } }
        // Songs back at the end instead of in their places are back.
        return if (r.n("added") >= picked.size) 0 else 1
    }

    // ------------------------------------------------------------------ AI-made songs

    private fun aiSongs(p: List<String>, o: Cli.Opts): Int {
        val usage = "usage: trackhop ai-songs <service> | show|stop|undo <service> | remove <service> <n>... --look MARK|all | not-ai <artist>"
        val verb = p.firstOrNull()?.takeIf { it in setOf("show", "stop", "remove", "undo", "not-ai") }
        val rest = if (verb == null) p else p.drop(1)
        if (verb == "not-ai") {
            val r = api.post("ai-songs/not-ai", buildJsonObject { put("artist", rest.joinToString(" ").ifBlank { throw Cli.Failure(2, usage) }) }).jsonObject
            if (c.asJson) print(r) else out.println("Not AI: ${rest.joinToString(" ")}")
            return 0
        }
        val s = c.service((if (verb == "remove") rest.firstOrNull() else rest.joinToString(" ").ifBlank { null }) ?: throw Cli.Failure(2, usage)).s("id")
        val path = "services/${enc(s)}/ai-songs"
        when (verb) {
            "stop" -> { val r = api.post("$path/stop").jsonObject; if (c.asJson) print(r) else out.println("Stopped. Go on with: trackhop ai-songs $s"); return 0 }
            "undo" -> { val r = api.post("$path/undo").jsonObject; if (c.asJson) print(r) else out.println("Songs put back: ${r.s("back")}"); return 0 }
            "remove" -> return aiSongsRemove(path, s, rest.drop(1), o)
            null -> {
                api.post(path, buildJsonObject { o.value("playlist")?.let { put("playlist", it) }; if (o.has("again")) put("again", true) })
                if (!c.asJson) out.println("Reading the playlists, it only reads...")
                while (api.get(path).jsonObject.b("running")) Thread.sleep(aiSongsPollMs)
            }
        }
        val r = api.get(path).jsonObject
        if (c.asJson) return print(r).let { 0 }
        printAiSongs(r)
        return 0
    }

    private fun printAiSongs(r: JsonObject) {
        val list = r["list"] as JsonObject; val id = r.s("service")
        val look = r["result"] as? JsonObject ?: return out.println("Not looked at yet: trackhop ai-songs $id")
        out.println("At least ${look.s("percentAtLeast")}%: ${look.s("sure")} of ${look.s("songs")} songs are by artists listed as AI-made.")
        if (look.s("toCheck") != "0") out.println("${look.s("sure")} sure, ${look.s("toCheck")} to check: only the name is that of a listed artist, it may be somebody else.")
        out.println("Known by their artist, on a community list of ${list.s("artists")} (${list.s("updated")}), which can be wrong: ${list.s("url")}")
        if (!look.b("complete")) out.println("Not complete: ${look.s("playlistsRead")} of ${look.s("playlistsTotal")} playlists read." + (look["stopped"].str()?.let { " $it" } ?: ""))
        (look["notRead"] as? JsonArray).orEmpty().takeIf { it.isNotEmpty() }?.let { out.println("Not read: ${it.joinToString(", ") { e -> e.str().orEmpty() }}") }
        val found = look.list("playlists").flatMap { pl -> pl.list("found").map { pl to it } }
        found.forEach { (pl, f) ->
            val t = f["track"] as JsonObject
            val why = when (f.s("why")) { "artist_id" -> "sure"; "featuring" -> "featuring ${f.s("artist")}, not counted"; else -> "same name as a listed artist, may be somebody else" }
            out.println("  ${f.s("n")}. ${t.s("artist")} - ${t.s("title")}  [${pl.s("name")}] $why")
        }
        if (found.isNotEmpty()) out.println("To take songs out: trackhop ai-songs remove $id <number>... --look ${look.s("look")}")
    }

    private fun aiSongsRemove(path: String, service: String, which: List<String>, o: Cli.Opts): Int {
        if (which.isEmpty()) throw Cli.Failure(2, "usage: trackhop ai-songs remove <service> <n>... --look MARK | all [--by-name], [--to PLAYLIST | --new NAME] [--yes]")
        val look = api.get(path).jsonObject["result"] as? JsonObject ?: throw Cli.Failure(1, "not looked at yet: trackhop ai-songs $service")
        val all = which.singleOrNull() == "all"
        // A number is a song only in the look it was printed for.
        val mark = o.value("look")
        if (!all && mark == null) throw Cli.Failure(2, "the numbers belong to one look: add --look and the mark printed under them. See them with: trackhop ai-songs show $service")
        if (mark != null && mark != look.s("look")) throw Cli.Failure(1, "that is not the last look any more, and its numbers are of other songs now. See the new ones with: trackhop ai-songs show $service")
        val found = look.list("playlists").flatMap { pl -> pl.list("found").map { pl to it } }
        val picked = if (all) null else which.map { n -> found.firstOrNull { n.toIntOrNull() != null && it.second.s("n") == n } ?: throw Cli.Failure(1, "no song $n in this look any more: see trackhop ai-songs show $service") }
        val to = o.value("to"); val new = o.value("new")
        val done = api.post("$path/remove", buildJsonObject {
            if (picked == null) { put("all", true); if (o.has("by-name")) put("byName", true) }
            else put("songs", JsonArray(picked.map { (pl, f) -> buildJsonObject { put("playlist", pl.s("id")); put("id", (f["track"] as JsonObject).s("id")) } }))
            to?.let { put("to", it) }; new?.let { put("newPlaylist", it) }
            put("look", look.s("look"))
            if (o.has("yes")) put("confirm", true)
        }).jsonObject
        if (c.asJson) print(done)
        else if (!done.b("done")) {
            done.list("playlists").forEach { pl ->
                pl.list("songs").forEach { s -> val t = s["track"] as JsonObject; out.println("  ${s.s("n")}. ${t.s("artist")} - ${t.s("title")}  [${pl.s("name")}]" + if (s.s("why") == "artist_id") "" else " by the name only") }
                pl.list("reaches").forEach { out.println("  [${pl.s("name")}] This sync would remove them on ${it.s("service")} too: ${it.s("sync")}") }
                (pl["putBackBy"] as? JsonArray).orEmpty().forEach { out.println("  [${pl.s("name")}] This sync would put them back: ${it.str()}") }
            }
            out.println("${done.s("songs")} to ${if (to ?: new == null) "remove" else "move to ${to ?: new}"}. Nothing was changed: add --yes to do it.")
        } else out.println("Removed: ${done.s("removed")}" + (done["to"] as? JsonObject)?.let { ", moved to ${it.s("name")}" }.orEmpty() + (if (done.s("left") == "0") "" else "; left: ${done.s("left")}. ${done["why"].str().orEmpty()}") + ". Undo: trackhop ai-songs undo $service")
        return if (done["left"].str() ?: "0" == "0") 0 else 1
    }

    // ------------------------------------------------------------------ twins

    private fun twins(p: List<String>, o: Cli.Opts): Int {
        val s = c.service(p.firstOrNull() ?: throw Cli.Failure(2, "usage: trackhop twins <service> [keep <group> <copy>]")).s("id")
        if (!c.asJson) out.println("Reading every playlist...")
        val groups = (api.get("services/${enc(s)}/twins") as JsonArray).map { it.jsonObject }
        if (p.getOrNull(1) == "keep") {
            // By number from the list, or by the ids --json shows: an id names the same group and copy however the list changed.
            val ga = p.getOrNull(2)
            val g = (ga?.toIntOrNull()?.let { groups.getOrNull(it - 1) } ?: groups.firstOrNull { it.s("group") == ga })
                ?: throw Cli.Failure(1, "no such group: see trackhop twins $s")
            val ca = p.getOrNull(3)
            val copy = (ca?.toIntOrNull()?.let { g.list("copies").getOrNull(it - 1) } ?: g.list("copies").firstOrNull { it.s("id") == ca })
                ?: throw Cli.Failure(1, "no such copy in that group")
            val r = api.post("services/${enc(s)}/twins", buildJsonObject { put("group", g.s("group")); put("keep", copy.s("id")); put("addMissing", !o.has("no-add")) }).jsonObject
            if (c.asJson) print(r) else out.println("Kept ${copy.s("name")}; ${(r["deleted"] as JsonArray).size} deleted (each saved in Files).")
            return 0
        }
        if (c.asJson) return print(JsonArray(groups)).let { 0 }
        if (groups.isEmpty()) out.println("No playlist has a copy.")
        groups.forEachIndexed { i, g ->
            out.println("${i + 1}.")
            g.list("copies").forEachIndexed { k, cp ->
                out.println("  ${k + 1}. ${cp.s("name")}  ${cp.n("tracks")} songs${if (cp.s("id") == g.s("keep")) "  (proposed to keep)" else ""}${(cp["syncs"] as JsonArray).takeIf { it.isNotEmpty() }?.let { "  used by a sync" } ?: ""}")
            }
        }
        return 0
    }

    // ------------------------------------------------------------------ add-link

    private fun addLink(p: List<String>): Int {
        if (p.size < 2) throw Cli.Failure(2, "usage: trackhop add-link <link> <service> [<playlist>]")
        val s = c.service(p[1]).s("id")
        val pl = p.drop(2).joinToString(" ").takeIf { it.isNotBlank() }?.let { c.playlist(s, it).s("id") }
        val r = api.post("tracks/link", buildJsonObject { put("link", p[0]); put("service", s); pl?.let { put("playlist", it) } }).jsonObject
        if (c.asJson) return print(r).let { 0 }
        (r["source"] as? JsonObject)?.let { out.println("The link: ${it.s("artist")} - ${it.s("title")}") }
        (r["added"] as? JsonObject)?.let { out.println("Added: ${it.s("artist")} - ${it.s("title")}"); return 0 }
        (r["exact"] as? JsonObject)?.let { out.println("The same recording: ${it.s("artist")} - ${it.s("title")}  (${it.s("id")})") }
        r.list("candidates").forEach { x -> val t = x["track"] as JsonObject; out.println("  ${x.n("score")}%  ${t.s("artist")} - ${t.s("title")}  (${t.s("id")})") }
        if (r["best"] !is JsonObject) out.println("Not found there.")
        return 0
    }

    // ------------------------------------------------------------------ open-on

    private fun openOn(p: List<String>): Int {
        if (p.isEmpty()) throw Cli.Failure(2, "usage: trackhop open-on <link> [<service>]")
        val r = api.post("tracks/open", buildJsonObject { put("link", p[0]); p.drop(1).joinToString(" ").takeIf { it.isNotBlank() }?.let { put("service", it) } }).jsonObject
        if (c.asJson) return print(r).let { 0 }
        out.println(r.s("url"))
        if (r.s("how") == "search") out.println("(its search page: Trackhop could not tell which song there is the same one)")
        return 0
    }

    // ------------------------------------------------------------------ open-link

    private fun openLink(p: List<String>, o: Cli.Opts): Int {
        if (p.isEmpty()) throw Cli.Failure(2, "usage: trackhop open-link <link> [--to SERVICE] [--yes]")
        val to = o.value("to")?.let { c.service(it).s("id") }
        val r = api.post("links", buildJsonObject { put("link", p.joinToString(" ")); to?.let { put("service", it) }; if (o.has("yes")) put("apply", true) }).jsonObject
        if (c.asJson) return print(r).let { 0 }
        fun song(t: JsonObject) = "${t.s("artist")} - ${t.s("title")}"
        val name = r.s("name")
        when (r.s("state")) {
            "new" -> out.println("$name: ${r.n("songs")} songs. " + if (r.b("done")) "Your copy is being filled." else "Make your copy with --to SERVICE.")
            "update" -> {
                if (r.list("add").isEmpty() && r.list("remove").isEmpty()) out.println("The songs are the same: only their order may change.")
                r.list("add").forEach { out.println("+ ${song(it)}") }; r.list("remove").forEach { out.println("- ${song(it)}") }
                out.println(if (r.b("done")) "$name: your copy is being updated." else "$name: update your copy with --yes.")
            }
            "missing" -> out.println("$name: only the latest changes, and what comes before them is not here. Ask for the whole playlist.")
            "part" -> out.println("$name: ${r.n("have")} of ${r.n("of")} links are here. Open the others too.")
            "too_long" -> out.println("$name: in ${r.n("of")} links, and Trackhop puts together ${r.n("most")} at most.")
            else -> out.println("$name: your copy has this already.")
        }
        return if (r.s("state") in setOf("missing", "too_long")) 1 else 0
    }

    // ------------------------------------------------------------------ test

    private fun testService(p: List<String>): Int {
        val s = c.service(p.joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop test <service>") })
        val r = api.post("services/${enc(s.s("id"))}/test").jsonObject
        if (c.asJson) print(r) else r.list("steps").forEach { st -> out.println("${if (st.b("ok")) "ok  " else "FAIL"}  ${st.s("step")}: ${st.s("detail")}") }
        return if (r.b("ok")) 0 else 1
    }

    // ------------------------------------------------------------------ roast

    private fun roastCmd(p: List<String>, o: Cli.Opts): Int {
        if (p.size < 2) throw Cli.Failure(2, "usage: trackhop roast <service> <playlist> [--level gentle|spicy|savage] [--explicit-words]")
        val s = c.service(p[0]).s("id")
        val pl = c.playlist(s, p.drop(1).joinToString(" ")).s("id")
        if (!c.asJson) out.println("Asking your AI...")
        val r = api.post("tools/roast", buildJsonObject { put("service", s); put("playlist", pl); o.value("level")?.let { put("level", it) }; if (o.has("explicit-words")) put("explicit", true) }).jsonObject
        if (c.asJson) print(r) else out.println(r.s("roast"))
        return 0
    }

    // ------------------------------------------------------------------ songs in a text

    private fun songsInText(p: List<String>, o: Cli.Opts): Int {
        val path = p.singleOrNull() ?: throw Cli.Failure(2, "usage: trackhop songs <file>|- [--ask-ai] [--save-as NAME [--all]]")
        val name = o.value("save-as"); val all = o.has("all")
        val file = if (path == "-") null else java.io.File(path).takeIf { it.isFile } ?: throw Cli.Failure(2, "no file at $path")
        if (file != null && exportedChat(file)) {
            if (o.has("ask-ai")) throw Cli.Failure(2, "${file.name} is an exported chat: Trackhop reads it itself, it is never sent to an AI. Leave --ask-ai out.")
            return chat(file, name, all)
        }
        val text = file?.let { com.xlollx.songport.sync.PlaylistFiles.decode(it.readBytes()) } ?: System.`in`.readBytes().toString(Charsets.UTF_8)
        val r = api.post(if (name != null) "files/songs" else "tools/songs", buildJsonObject {
            put("text", text)
            if (o.has("ask-ai")) put("ai", true)
            if (name != null) { put("name", name); if (all) put("all", true) }
        }).jsonObject
        if (c.asJson) return print(r).let { 0 }
        printSongs(r)
        if (r.list("songs").isEmpty()) out.println("No songs found: names are read as Artist - Title, one or more on a line.")
        if (r.n("unreadLinks") > 0) out.println("Links that could not be read: ${r.n("unreadLinks")}")
        if (r.n("readOwnLinks") > 0) out.println("Only the first ${r.n("readOwnLinks")} Trackhop links were read: send the others on their own.")
        if (r.n("readChars") > 0) out.println("The text is very long: only its first ${r.n("readChars")} characters were read.")
        if (r.n("aiReadChars") > 0) out.println("Your AI read only the first ${r.n("aiReadChars")} characters.")
        r["aiError"].str()?.let { out.println("Your AI did not answer: $it") }
        if (name != null) out.println("Saved ${r.s("name")}: ${r.n("tracks")} songs")
        return 0
    }

    private fun printSongs(r: JsonObject) = r.list("songs").forEach { t ->
        val who = t.s("artist").let { if (it.isEmpty()) "" else "$it - " }
        out.println("${if (t.b("sure")) " " else "?"} $who${t.s("title")}${if (t.n("times") > 1) "  x${t.n("times")}" else ""}")
    }

    /** A chat's export by how it begins, or the .zip one comes in (no text to look for songs in is a .zip). */
    private fun exportedChat(f: java.io.File): Boolean = f.inputStream().use { it.readNBytes(16 * 1024) }
        .let { b -> String(b, Charsets.UTF_8).let { it.startsWith("PK\u0003\u0004") || com.xlollx.songport.sync.ChatExport.looksLike(it) } }

    private fun chat(file: java.io.File, name: String?, all: Boolean): Int {
        val r = Json.parseToJsonElement(api.rawFile("POST", if (name != null) "files/chat?name=${enc(name)}${if (all) "&all=true" else ""}" else "tools/chat", file)).jsonObject
        if (c.asJson) return print(r).let { 0 }
        printSongs(r)
        r["read"]?.jsonObject?.let { n ->
            out.println("Messages read: ${n.n("messages")}. Audio files: ${n.n("audio")}, links to a song: ${n.n("links")}, names: ${n.n("names")}.")
            if (n.n("chats") > 1) out.println("Songs of all the ${n.n("chats")} chats in the file: for one alone, export only that chat.")
        }
        if (r.list("songs").isEmpty()) out.println("No songs found in this chat.")
        if (r.n("unreadLinks") > 0) out.println("Links that could not be read: ${r.n("unreadLinks")}")
        if (r.n("readOwnLinks") > 0) out.println("Only the first ${r.n("readOwnLinks")} Trackhop links were read: send the others on their own.")
        if (r.b("more")) out.println("The chat names more songs than these: only the first ${com.xlollx.songport.sync.ChatExport.MAX_SONGS} are taken.")
        if (name != null) out.println("Saved ${r.s("name")}: ${r.n("tracks")} songs")
        return 0
    }

    // ------------------------------------------------------------------ NewPipe

    private fun newPipe(p: List<String>, o: Cli.Opts): Int {
        if (p.size < 3) throw Cli.Failure(2, "usage: trackhop newpipe <backup.zip> <service> <playlist>... [--save-as FILE]")
        val from = java.io.File(p[0]).takeIf { it.isFile } ?: throw Cli.Failure(2, "no file at ${p[0]}")
        val to = java.io.File(o.value("save-as") ?: "${from.path.removeSuffix(".zip")}-Trackhop.zip")
        // The user's own files are never written over, the backup least of all.
        if (to.exists()) throw Cli.Failure(2, "${to.path} is already there: choose another name with --save-as")
        val s = c.service(p[1]).s("id")
        val lists = p.drop(2).map { c.playlist(s, it).s("id") }
        val answer = api.rawFile("POST", "tools/newpipe?service=${enc(s)}" + lists.joinToString("") { "&playlist=${enc(it)}" } + "&keep=true", from)
        val r = Json.parseToJsonElement(answer).jsonObject
        // As a file of its own, not inside the answer: this program has little memory. From a server of before, inside.
        val made = r["file"].str()?.let { api.bytes("GET", "tools/newpipe/$it") } ?: r["backup"].str()?.let { java.util.Base64.getDecoder().decode(it) }
        if (made != null) CliFiles.save(to.path, made)
        if (c.asJson) return print(buildJsonObject { r.forEach { (k, v) -> if (k != "backup" && k != "file") put(k, v) }; if (made != null) put("saved", to.path) }).let { if (made == null) 1 else 0 }
        r.list("added").forEach { out.println("${it.s("name")}: ${it.n("songs")} songs") }
        r.list("leftOut").let { l -> if (l.isNotEmpty()) { out.println("Left out, not found on YouTube: ${l.size}"); l.forEach { out.println("  ${it.s("artist")} - ${it.s("title")}") } } }
        r["stopped"].str()?.let { out.println("YouTube stopped answering ($it): the songs not looked for yet are left out too.") }
        out.println(if (made == null) "None of these songs was found on YouTube: no file was made." else "Saved ${to.path}. In NewPipe: Import database, this file.")
        if (made != null) out.println("Keep ${from.path}: if anything is not as you expected, import it again and NewPipe is as it was.")
        return if (made == null) 1 else 0
    }

    // ------------------------------------------------------------------ vanished

    private fun vanished(): Int {
        val r = api.get("vanished") as JsonArray
        if (c.asJson) return print(r).let { 0 }
        if (r.isEmpty()) out.println("No song has vanished yet (back up your playlists on a schedule: trackhop backup).")
        r.map { it.jsonObject }.forEach { v -> val t = v["track"] as JsonObject; out.println("${t.s("artist")} - ${t.s("title")}  [${v.s("where")}, last seen ${date(v.l("lastSeen"))}]") }
        return 0
    }

    // ------------------------------------------------------------------ link

    private fun shareLink(p: List<String>, o: Cli.Opts): Int {
        if (p.size < 2) throw Cli.Failure(2, "usage: trackhop link <service> <playlist> [--with all|SERVICES] [--follow | --unfollow] [--song TITLE]")
        val s = c.service(p[0]).s("id")
        val pl = c.playlist(s, p.drop(1).joinToString(" ")).s("id")
        val at = "services/${enc(s)}/playlists/${enc(pl)}"
        if (o.has("unfollow")) return api.send("DELETE", "$at/follow").let { if (c.asJson) print(it) else out.println("Stopped: who follows it gets nothing new."); 0 }
        o.value("song")?.let { song ->
            val r = api.get("$at/link?song=${enc(song)}").jsonObject
            if (c.asJson) print(r) else r.list("links").forEach { out.println("${it.s("kind")}: ${listOfNotNull(it.s("artist")?.ifBlank { null }, it.s("title")).joinToString(" - ")}: ${it.s("url")}") }
            return 0
        }
        if (o.has("no-updates")) return api.send("DELETE", "$at/updates").let { if (c.asJson) print(it) else out.println("Off: its links are plain ones again."); 0 }
        if (o.has("updates")) {
            val r = api.post("$at/updates", buildJsonObject { if (o.has("sent")) put("sent", true) }).jsonObject
            if (c.asJson) return print(r).let { 0 }
            (r["messages"] as JsonArray).forEach { out.println((it as JsonPrimitive).content); out.println() }
            out.println(if (r.b("sent")) "Message ${r.n("number")}: sent. Run this again when the playlist has changed." else "Message ${r.n("number")}: send it yourself, then run this again with --sent.")
            return 0
        }
        val follow = o.has("follow")
        if (follow) api.post("$at/follow", buildJsonObject {})
        val r = api.get("$at/link" + listOfNotNull(o.value("with")?.let { "with=${enc(it)}" }, "follow=1".takeIf { follow }).joinToString("&").let { if (it.isEmpty()) "" else "?$it" }).jsonObject
        if (c.asJson) return print(r).let { 0 }
        val links = r.list("links")
        links.forEach { b -> out.println((if (links.size > 1) "${b.n("part")}/${b.n("parts")} (songs ${b.n("first")}-${b.n("last")}): " else "") + b.s("url")) }
        if (follow) out.println("Whoever has this link can read and follow the playlist, also if it is passed on.")
        r.list("playlists").forEach { t ->
            out.println((if (t.b("inLink")) "Opens on " else "Left out: ") + "${t.s("service")} (" + when (t.s("opens")) { "everyone" -> "public"; "link" -> "whoever has its link"; "nobody" -> "private, nobody else can open it"; else -> "who can open it is not known" } + ")")
        }
        return 0
    }

    // ------------------------------------------------------------------ overlap

    private fun overlap(p: List<String>): Int {
        if (p.size != 2) throw Cli.Failure(2, "usage: trackhop overlap <service> <service>")
        val a = c.service(p[0]); val b = c.service(p[1])
        if (!c.asJson) out.println("Reading both libraries (it can take minutes)...")
        val r = api.post("tools/overlap", buildJsonObject { put("a", a.s("id")); put("b", b.s("id")) }).jsonObject
        if (c.asJson) return print(r).let { 0 }
        out.println("${a.s("name")}: ${r.n("songsA")} songs; ${b.s("name")}: ${r.n("songsB")} songs; on both: ${r.n("both")} (${r.n("percent")}%)")
        out.println(r.s("summary"))
        ServerWrapped.unreadLine(r.n("unread"))?.let { out.println(it) }
        return 0
    }

    // ------------------------------------------------------------------ compat

    private fun compat(p: List<String>): Int {
        if (p.size < 3) throw Cli.Failure(2, "usage: trackhop compat <service> <playlist> (<link> | <service> <playlist>)")
        val sa = c.service(p[0]).s("id")
        val linkAt = p.indexOfFirst { it.startsWith("http://") || it.startsWith("https://") }
        val body = buildJsonObject {
            if (linkAt > 1) {
                put("a", buildJsonObject { put("service", sa); put("playlist", c.playlist(sa, p.subList(1, linkAt).joinToString(" ")).s("id")) })
                put("b", buildJsonObject { put("link", p[linkAt]) })
            } else {
                if (p.size < 4) throw Cli.Failure(2, "usage: trackhop compat <service> <playlist> <service> <playlist> (one word each, or ids)")
                val sb = c.service(p[2]).s("id")
                put("a", buildJsonObject { put("service", sa); put("playlist", c.playlist(sa, p[1]).s("id")) })
                put("b", buildJsonObject { put("service", sb); put("playlist", c.playlist(sb, p.drop(3).joinToString(" ")).s("id")) })
            }
        }
        val r = api.post("tools/compatibility", body).jsonObject
        if (c.asJson) return print(r).let { 0 }
        out.println("${r.n("score")}% compatible: ${(r["common"] as JsonArray).size} songs and ${(r["sharedArtists"] as JsonArray).size} artists in common.")
        r.list("forA").takeIf { it.isNotEmpty() }?.let { l -> out.println("For you, from theirs:"); l.forEach { out.println("  ${it.s("artist")} - ${it.s("title")}") } }
        r.list("forB").takeIf { it.isNotEmpty() }?.let { l -> out.println("For them, from yours:"); l.forEach { out.println("  ${it.s("artist")} - ${it.s("title")}") } }
        return 0
    }

    // ------------------------------------------------------------------ listened

    private fun listened(p: List<String>, o: Cli.Opts): Int {
        if (p.size < 2) throw Cli.Failure(2, "usage: trackhop listened <service> <playlist> [--at 2026-11-24T21:00] [--started]")
        val s = c.service(p[0]).s("id")
        val pl = c.playlist(s, p.drop(1).joinToString(" ")).s("id")
        val r = api.post("listens", buildJsonObject { put("service", s); put("playlist", pl); o.value("at")?.let { put("at", it) }; if (o.has("started")) put("finished", false) }).jsonObject
        if (c.asJson) print(r) else out.println(r.s("summary"))
        return 0
    }

    // ------------------------------------------------------------------ records, venues, diary

    private fun myRecords(p: List<String>, o: Cli.Opts): Int {
        when (p.firstOrNull()) {
            "search" -> {
                if (p.size < 2) throw Cli.Failure(2, "usage: trackhop my-records search <text or barcode>")
                val r = api.get("records/search?q=${enc(p.drop(1).joinToString(" "))}")
                if (c.asJson) return print(r).let { 0 }
                (r as JsonArray).map { it.jsonObject }.forEach { out.println("  ${it.s("release")}  ${it.s("artist")} - ${it.s("title")}${it["year"].str()?.let { y -> " ($y)" } ?: ""}") }
                return 0
            }
            "add", "remove" -> {
                val add = p[0] == "add"
                val kind = p.getOrNull(1)?.takeIf { it == "collection" || it == "wantlist" } ?: throw Cli.Failure(2, "usage: trackhop my-records ${p[0]} <collection|wantlist> <release>")
                val named = p.drop(2)
                if (named.isEmpty() || (add && named.size != 1)) throw Cli.Failure(2, "usage: trackhop my-records ${p[0]} $kind <release>${if (add) "" else "[:<instance>]..."}")
                if (add) {
                    val r = api.post("records/mine", buildJsonObject { put("kind", kind); put("release", named[0]) })
                    if (c.asJson) return print(r).let { 0 }
                    out.println("${r.jsonObject.s("artist")} - ${r.jsonObject.s("title")}: ${if (kind == "wantlist") "on your wantlist" else "in your collection"}.")
                    return 0
                }
                // Named by release, a copy is found in the list; two copies of one record need the one wanted.
                val list = api.get("records/mine?kind=$kind").jsonObject.list("items")
                val items = named.map { n ->
                    val release = n.substringBefore(':'); val instance = n.substringAfter(':', "")
                    val copies = list.filter { it.s("id") == release && (instance.isEmpty() || it.s("instance") == instance) }
                    when {
                        copies.isEmpty() -> throw Cli.Failure(1, "$n is not in your $kind (trackhop my-records${if (kind == "wantlist") " wantlist" else ""} --refresh).")
                        kind == "collection" && copies.size > 1 -> throw Cli.Failure(2, "$release is held ${copies.size} times: name the copy, ${copies.joinToString(" or ") { "$release:${it.s("instance")}" }}.")
                        else -> copies[0]
                    }
                }.distinctBy { it.s("id") + ":" + it.s("instance") }
                if (!o.has("yes")) {
                    out.println("Would remove ${items.size} from your $kind:")
                    items.forEach { out.println("  ${it.s("artist")} - ${it.s("title")}") }
                    out.println("Nothing was removed: add --yes to do it.")
                    return 2
                }
                val r = api.post("records/mine/remove", buildJsonObject {
                    put("kind", kind); put("confirm", true)
                    put("items", JsonArray(items.map { i -> buildJsonObject { put("release", i.s("id")); if (kind == "collection") { put("instance", i.s("instance")); put("folder", i.s("folder")) } } }))
                })
                if (c.asJson) return print(r).let { 0 }
                out.println("${r.jsonObject.n("removed")} removed.")
                return 0
            }
            "bought" -> {
                if (p.size != 2) throw Cli.Failure(2, "usage: trackhop my-records bought <release>")
                val r = api.post("records/mine/bought", buildJsonObject { put("release", p[1]) })
                if (c.asJson) return print(r).let { 0 }
                out.println("${r.jsonObject.s("artist")} - ${r.jsonObject.s("title")}: moved to your collection.")
                return 0
            }
            "link" -> {
                val q = listOfNotNull(p.drop(1).takeIf { it.isNotEmpty() }?.let { "releases=${enc(it.joinToString(","))}" }, o.value("name")?.let { "name=${enc(it)}" })
                val r = api.get("records/mine/link" + if (q.isEmpty()) "" else "?" + q.joinToString("&")).jsonObject
                // The QR drawing is for a page: here it would only bury the link.
                if (c.asJson) return print(r).let { 0 }
                val links = r.list("links")
                if (links.isEmpty()) out.println("Your wantlist is empty.")
                links.forEach { b -> out.println((if (links.size > 1) "${b.n("part")}/${b.n("parts")} (records ${b.n("first")}-${b.n("last")}): " else "") + b.s("url")) }
                return 0
            }
        }
        val wants = p.firstOrNull() == "wantlist"
        val r = api.get("records/mine?kind=${if (wants) "wantlist" else "collection"}${if (o.has("refresh")) "&refresh=true" else ""}").jsonObject
        if (c.asJson) return print(r).let { 0 }
        val items = r.list("items")
        out.println("${r.s("user")}: ${items.size} ${if (wants) "wanted" else "records"}")
        items.forEach { out.println("  ${it.s("id")}${it["instance"].str()?.let { i -> ":$i" } ?: ""}  ${it.s("artist")} - ${it.s("title")}${it["year"].str()?.let { y -> " ($y)" } ?: ""}") }
        return 0
    }

    private fun venues(p: List<String>, o: Cli.Opts): Int {
        val r: JsonElement = when (p.firstOrNull()) {
            null -> api.get("venues" + if (o.has("nights")) "?nights=true" else "")
            "find" -> api.get("venues/search?q=${enc(p.drop(1).joinToString(" "))}" + (o.value("country")?.let { "&country=${enc(it)}" } ?: ""))
            "follow" -> { if (p.size < 3) throw Cli.Failure(2, "usage: trackhop venues follow <id> <name>"); api.post("venues", buildJsonObject { put("id", p[1]); put("name", p.drop(2).joinToString(" ")) }) }
            "unfollow" -> { if (p.size < 2) throw Cli.Failure(2, "usage: trackhop venues unfollow <id>"); api.send("DELETE", "venues/${enc(p[1])}") }
            else -> throw Cli.Failure(2, "usage: trackhop venues [find|follow|unfollow]")
        }
        if (c.asJson) return print(r).let { 0 }
        when (p.firstOrNull()) {
            null -> {
                val v = r.jsonObject
                v.list("venues").forEach { out.println("${it.s("name")}  (${it.s("id")})  ${it.s("city")}") }
                if (v.list("venues").isEmpty()) out.println("No venue followed: trackhop venues find <name>")
                (v["nights"] as? JsonArray)?.map { it.jsonObject }?.forEach { out.println("  ${it.s("date")}  ${it.s("artist")}  ${it.s("venue")}, ${it.s("city")}") }
            }
            "find" -> (r as JsonArray).map { it.jsonObject }.forEach { out.println("${it.s("name")}  (${it.s("id")})  ${it.s("city")} ${it.s("country")}") }
            else -> out.println("Done.")
        }
        return 0
    }

    private fun diaryImport(file: String): Int {
        if (file.isEmpty()) throw Cli.Failure(2, "usage: trackhop diary import <file.csv>")
        val bytes = runCatching { java.io.File(file).readBytes() }.getOrElse { throw Cli.Failure(1, "cannot read $file") }
        val r = api.post("diary", buildJsonObject { put("csv", com.xlollx.songport.sync.PlaylistFiles.decode(bytes)) }).jsonObject
        if (c.asJson) return print(r).let { 0 }
        out.println("${r.n("added")} concerts added, ${r.n("known")} already there, ${r.n("skipped")} rows without a date or an artist left out.")
        return 0
    }

    private fun diary(o: Cli.Opts): Int {
        val r = api.get("diary?" + listOfNotNull(o.value("setlistfm-user")?.let { "user=${enc(it)}" }, "refresh=true".takeIf { o.has("refresh") }).joinToString("&")).jsonObject
        if (c.asJson) return print(r).let { 0 }
        out.println("${r.s("user").ifEmpty { "Your file" }}: ${r.n("concerts")} concerts, ${r.n("artists")} artists, ${r.n("venues")} venues")
        r.list("setlists").forEach { out.println("  ${it.s("date")}  ${it.s("artist")}  ${it.s("venue")}, ${it.s("city")}") }
        return 0
    }

    // ------------------------------------------------------------------ shared

    private fun shared(p: List<String>, o: Cli.Opts): Int {
        val r: JsonElement = when (p.firstOrNull()) {
            null -> api.get("shared")
            "join" -> { if (p.size < 3) throw Cli.Failure(2, "usage: trackhop shared join <link> <service> [--name NAME]"); api.post("shared", buildJsonObject { put("link", p[1]); put("service", c.service(p[2]).s("id")); o.value("name")?.let { put("name", it) } }) }
            "create" -> {
                if (p.size < 3) throw Cli.Failure(2, "usage: trackhop shared create <name> <service> [--playlist ID] [--name NAME] [--folder PATH | --ntfy SERVER | --here]")
                if (listOf(o.value("folder") != null, o.value("ntfy") != null, o.has("here")).count { it } > 1) throw Cli.Failure(2, "a group meets in one place: --folder, --ntfy or --here")
                api.post("shared", buildJsonObject {
                    put("group", p[1]); put("service", c.service(p[2]).s("id"))
                    o.value("playlist")?.let { put("playlist", it) }; o.value("name")?.let { put("name", it) }
                    o.value("folder")?.let { put("meets", "folder"); put("folder", it) }
                    o.value("ntfy")?.let { put("meets", "ntfy"); put("server", it) }
                    if (o.has("here")) put("meets", "server")
                })
            }
            "show" -> { if (p.size < 2) throw Cli.Failure(2, "usage: trackhop shared show <group>"); api.get("shared/${enc(p[1])}") }
            "chat" -> { if (p.size < 3) throw Cli.Failure(2, "usage: trackhop shared chat <group> <chat>"); api.send("PUT", "shared/${enc(p[1])}/chat", buildJsonObject { put("chat", p[2]) }) }
            "leave" -> { if (p.size < 2) throw Cli.Failure(2, "usage: trackhop shared leave <group>"); api.send("DELETE", "shared/${enc(p[1])}") }
            else -> throw Cli.Failure(2, "usage: trackhop shared [create|show|chat|join|leave]")
        }
        if (c.asJson) return print(r).let { 0 }
        when (p.firstOrNull()) {
            null -> { val all = (r as JsonArray).map { it.jsonObject }; if (all.isEmpty()) out.println("In no shared playlist: trackhop shared join <link> <service>"); all.forEach { g -> out.println("${g.s("name")}  (${g.s("id")})  ${g.list("members").joinToString(", ") { it.s("name") }}") } }
            "join" -> out.println("Joined ${r.jsonObject.s("name")}: its songs are coming.")
            "create" -> out.println("Made ${r.jsonObject.s("name")} (${r.jsonObject.s("id")}). Send this invite only to the people you want in:\n${r.jsonObject.s("invite")}")
            "show" -> r.jsonObject.let { g ->
                out.println("${g.s("name")}  (${g.s("id")})  ${g.s("where")}")
                g.list("members").forEach { m -> out.println("  ${m.s("name")}  ${m.s("service")}") }
                (g["waitsUntil"] as? JsonPrimitive)?.longOrNull?.let { out.println("The ntfy server takes no more for now: your changes go out after ${date(it)}.") }
                out.println("Code: ${g.s("code")}\nInvite: ${g.s("invite")}")
            }
            "chat" -> out.println("The songs written in that chat go into the group.")
            else -> out.println("Left. Your playlist stays as it is.")
        }
        return 0
    }
}
