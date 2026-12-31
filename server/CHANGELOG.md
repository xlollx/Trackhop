# Trackhop Desktop & Server: changes

Docker (`ghcr.io/xlollx/trackhop`) and Trackhop Desktop share this version (`server/VERSION`) and are
released together as `server-v<version>`. The app keeps its own (`v1.x`, `v2.x`), and the engine each
server version runs is the app's of the same commit, shown in the page footer. Up to the app's 1.3.8
the Docker image carried the app's version.

## 2.6.1

Released with the app's 2.6.1.

- **Songs already matched are not asked about again**; after the update to 2.6.0 a match made before it, in another version or written another way, came back as *to check* on every service and at every run. It stays as it is now, and those questions go away with the next run. Nothing was taken off a playlist. A new song found only in another version is still asked about.
- **A song written in two ways is one song**; "Song - 2016" and "Song (2016)", "Artist | Song" and "Song", a file named "Artist - Album - 04 - Song", "feat.Name" without a space.

## 2.6.0

Released with the app's 2.6.0.

Do you have an iPhone? Try the alpha: free, installed from a computer. Guide: https://trackhop.org/guide/iphone-alpha

- **Matches that make more sense, and say why**; title, artist, album, length and track number are looked at together. Another version of a song (extended, revisited, piano, "Title: Some Edition"…) or the same title by another artist is never taken without asking. On your own server a file that is longer than the song is the song when title, artist and album agree and the album holds one track of that title; so is one tagged "Various Artists", or with the artist written another way, or with the name of the compilation's own artist, when title, album and length agree. A title with one word changed is taken only when artist, album, length and track number all agree; without the track number it is asked about, and so is another song of the album that reads almost alike, which was taken before. A word in its other spelling (*Fiber* and *Fibre*, *Mtn* and *Mountain*) is the same word. The review and To fix say the reason in words, and a track the playlist already holds for another song says so. *Strictness* on strict forgives nothing. Matches you have stay as they are: one that was sure and no longer is gets asked about once. No sync takes a song off, or adds a second one beside it, because the playlist holds another version of it: the review asks whether it is the same song, and *Two different songs* tells them apart for good (`two` in the API's review and To fix, and in `trackhop review` and `tofix`). When many are asked about at once they are one line, kept with one tap. After the update, songs remembered as not found are looked for once more: where a service counts searches by the day (YouTube), a long list may take more than one day. In the API each match to check has `why`, and so has each candidate of `GET /api/v1/syncs/{sync}/why`.
- **One song that is several tracks on your server**, or the other way round: "A / B" on Spotify, "A" and "B" on the album. Trackhop recognises it when title, artist, album, track numbers and lengths all agree, and proposes it in the review and in *To fix*: *Add both*, or *Not this* and it is not proposed again. You can also tick two to four results yourself, *Use the 2 ticked as one song*. The song is there when all its tracks are; taking one of them out never takes the song out of the other side. Going back to 2.5 undoes these songs: it knows the first track only, so a Mirror takes the others off, and a two-way or multi sync copies them to the other side as songs of their own. [Guide](https://trackhop.org/guide/troubleshooting#several-tracks). `trackhop review <sync> together <n>`, `pick <n> <track> <track> --parts`, and the API's `together` and `chosen`.
- **The pages speak your language**, twelve of them; English, Italian, German, French, Spanish, Portuguese, Polish, Russian, Turkish, Chinese, Japanese and Korean, with the words of the Android app. They follow your browser; *Settings › Language* chooses another one, for the notifications too. The API, the command line and the log stay in English. The translations of the sentences only the server has are not proofread yet: a wrong word is worth a report.
- **On a phone the pages look like the Android app**; the five places in a bar at the bottom, the title and round buttons at the top, compact cards, lists in place of wide tables, a form's Cancel and Save always in sight. A wide window stays as it was. With large text the words of a sync's card go on a second line instead of over each other.
- **A multi sync says what it did, playlist by playlist**; its page shows what the last run added, removed or did not find on each service; *What the last sync did here* opens those songs and the four runs before. What needs you comes first (*Needs you*: removals on hold and why, songs not found or to check, a service that failed), each with its button. Songs kept out by an earlier choice are listed by name, with *Let in again*. A song counts once (*1 song added on 6 services*), and each of the last five runs opens its songs. The API gives the same for each playlist.
- **Songs a service swapped or took out**: the two versions side by side, and *Put mine back*, if the service still has yours; *It's fine like this* leaves it as it is. In *Tools › News about your playlists*. The same recording on another album is not a swap, and neither is a song you changed yourself; where a service does not let anyone tell, it is on the page and no notice is sent. A swap that keeps the title, the length and the code cannot be seen. Nothing is corrected by itself. The weekly look for songs that no longer play is part of it: offered once after the first sync that went well, a playlist read lately is not read again, a big library is looked at in turns, and what it finds comes in one notice a day at most, no longer in a message of its own. If it was on, it stays on. [How it works](https://trackhop.org/guide/swapped-songs). `trackhop news`, `POST /api/v1/playlist-notices/{notice}/answer`.
- **AI-made songs** (*Tools › Clean up*): how many songs of your playlists are by artists on a public community list of AI-made music, as a percentage, and which; take them out, move them to another playlist, mark an artist as not AI or block them in syncs. It recognises artists, not a song by its sound: a minimum, and the list can be wrong. Songs known by the artist's name only are *to check*, apart from the sure ones. Before anything is removed it says what your syncs would make of it, and the last five changes can be undone. Also in the API (`/services/{service}/ai-songs`), as `trackhop ai-songs` and for assistants.
- ***Skip known AI artists* no longer leaves out a namesake with a name of one word**; where the service does not say who the artist is, only the whole name of two words or more counts, as in *AI-made songs*.
- **How much of my music is there?** (*Tools*, on the service your music is on): before you change service, the songs of your playlists and liked songs are looked for on another one, as a sync would, and you see the share found, those in doubt and those missing, which you can save as a File playlist. It only reads, goes at the pace the service allows, can be stopped and gone on with, and says when the estimate was made. Also in the API (`/services/{service}/coverage`), as `trackhop coverage`, and for assistants.
- **Add the song that is playing** (*Tools*): Trackhop asks your connected accounts what is playing (Last.fm, Libre.fm, ListenBrainz, Subsonic servers such as Navidrome, Jellyfin, Emby, Plex) and puts it into a playlist of any service. With nothing playing it shows the song played last. Also in the API (`/playing`, `/playing/add`), as `trackhop playing`, and for assistants. On Android there is a quick settings tile for it too.
- **After tidying your files** (*Tools*, on your own Navidrome, Jellyfin, Emby or Plex): renamed, moved or converted files get new ids, and the server's playlists and favourites lose them. Make a copy first, then *Look for lost songs*: every song is shown next to the one on the server now, and goes back to its place when you say so; songs somebody took out stay out. Also in the API (`/services/{service}/moved`), as `trackhop moved`, and for assistants.
- **Unplayable tracks: a song already replaced is not offered again**; once it is put right it leaves the news about your playlists too. A version put in its place that does not play either is said, and is not proposed again. A replacement, its undo and a check of the same playlist wait for each other. A long one has a page that says what it is doing. The choices are *Not now* (asked at the next scan), *Keep it, don't ask again* (until you press *Ask me again*) and *Remove it*; an undo brings the song back to the news. On TIDAL a version is chosen beforehand only when TIDAL says it plays.
- **Songs that play again**; a song that didn't play and that you kept or removed is looked for once a week, and you are asked when the service plays it again: *Yes* puts it back in its place, or puts the version that plays in the place of the one that doesn't; *No* never asks again (until *Ask me again*). Nothing changes without your yes, and a sync no longer puts back a song you removed because it didn't play. In *Tools › News about your playlists* and on your notification channels, with a switch of its own. `trackhop news yes|no`, `trackhop unplayable again on|off`. [Guide](https://trackhop.org/guide/unplayable-tracks#when-a-song-plays-again)
- **Playlists that make themselves** (*Tools › Playlists by rules*): several in one, recent likes, without some artists or explicit songs; six ready-made ones fill the rules in: Discover Weekly with only the songs you don't have (where your connection can read it; Spotify's official one cannot), several playlists in one, the likes of the last 90 days, a playlist without some artists, one without explicit songs. Choose the playlists, look at what comes out, save. [Guide](https://trackhop.org/guide/playlists-that-make-themselves). `trackhop rules recipes`, `rules make`. A playlist by rules can be saved as a file and opened on another phone or server, or by a friend: the rules and the names of the lists, never an account; a list that is not there is shown as *To choose*, and nothing is kept until *Save*.
- **Likes by the day you liked them**; a sync between Liked songs writes new likes from the oldest to the newest, those of several services woven together, so a first copy is in order on every service. TIDAL gets the day itself; Spotify too, where it lets your key. Elsewhere new likes go on top, and what you already like is never taken off to move it: *All my likes in a playlist, by date*, under a sync's options and among the ready-made playlists by rules, puts the likes of all your services in one playlist and keeps it up to date. On Navidrome and Subsonic a starred song has the day of its star, not the day its file came. [Guide](https://trackhop.org/guide/playlists-that-make-themselves#all-your-likes-by-date). `trackhop rules likes`, `POST /api/v1/rules/likes`.
- **Where is this song?** (Tools): type a title and see in which of your playlists it is, on every service; with its place in each, live versions and remixes told apart, and the playlists that go with those but lack it below. From there you take it out or add it: the playlist is read again first, and the question says when a sync may put the song back or take it out of other playlists too. The search looks in what Trackhop has read already, so it asks the services for nothing; a button reads the playlists again. [Guide](https://trackhop.org/guide/where-is-this-song). `trackhop where`, `/api/v1/where` and, for assistants, `where_is_song`.
- **Keep an eye on a playlist**, yours or somebody else's: one message a day says what came and what went; a new song can go into a playlist of yours on any service. Twenty at most. Lists that renew themselves are refused, and where a connection reads only your own playlists it says so before you choose. [Guide](https://trackhop.org/guide/watch-a-playlist). `trackhop watch`, `/api/v1/watched`.
- **Playlist folders** (*Playlists*): where a service's folders can be read (Apple Music, Spotify through the web sign-in, playlists brought in from iTunes and rekordbox) they show where you choose playlists; one tick takes all of a folder, the ones inside it too. The copies go in folders of the same names on Apple Music with your own key and in Trackhop's files; elsewhere the folder can be written before the name. *Keep the folder in sync* gives a sync to each playlist you add to it later; more than ten at once ask first, and nothing is ever removed. API: `/folders`; command line: `trackhop folders`.
- **Follow a public profile** (*News about your playlists*): paste the link of somebody's profile where a playlist's link goes, and tick which of its public playlists to copy; *Follow this profile* keeps the copies in sync and copies those made later too, with the same care as a folder. Deezer and SoundCloud without an account there, TIDAL, Audius and ListenBrainz when connected, YouTube with your own Google key; Spotify does not tell an app what somebody else's profile has. API: `POST /folders` with `link`, `GET /folders/profile`; command line: `trackhop folders add <link> --to <service>`.
- **Playlist time machine** (Tools): how a playlist was at earlier dates, what came and what left, and the way back; the songs that left added again, a copy as it was, or the playlist itself as it was. It is noted while syncs, copies and backups read the playlists, so it starts from this version and nothing more is asked of the services. Only the differences are saved (90 days, or 30, 365 or off). A playlist the service does not give whole is never written: only a copy is offered. [Guide](https://trackhop.org/guide/playlist-time-machine). `trackhop timemachine`, `/api/v1/timemachine` and three MCP tools.
- **Put it back as it was before this sync**: before every sync that changes a playlist, small ones too, Trackhop keeps a copy of it, from what the sync has read anyway; on that run's card one button shows what would come back and what would go, then does it. It says what the playlist's syncs would do next and can pause them first. The last 5 copies of each playlist are kept (*Copies before big syncs* sets how many, 20 MB at most). The runs can be saved as a CSV file too (*Tools › Statistics*). A copy that does not have the whole playlist never takes songs out: it only puts back or makes a new playlist. If the syncs it paused are still off later, the Syncs page asks about them. `trackhop timemachine before`, `trackhop statistics runs --format csv`, `before` in `/api/v1/runs/{run}`. In the API, MCP and command line `exact` now needs `seen`, which says you have looked at the songs it takes out: without it the answer lists them and nothing changes; `missing` and `copy` work as before. `pause` needs the `syncs.manage` permission too.
- **A chat becomes a playlist** (*Tools › Songs from a text*): open one exported from Telegram Desktop or WhatsApp and keep the songs it names; from Telegram Desktop in the JSON format. Its audio files, links to a song and names are listed in the order of the chat, to go through and keep. The file is read once and not kept; the other messages and people's names are never shown, saved or sent, and no AI is asked. A discussion or an article pasted there works too: your own AI is asked only when you tick it, for that one text, and the page says what it gets. [Guide](https://trackhop.org/guide/chat-to-playlist). `trackhop songs`, API `POST /tools/chat`, `/files/chat`, `/tools/songs` and `/files/songs`.
- **Coming from another Android app**: the backup of InnerTune, OuterTune, Metrolist, ViMusic, RiMusic or NewPipe opens where playlist files do; you tick the playlists to take, the liked songs too, and a sync to YouTube Music then uses the very same videos. The backup is only read. *Playlists for NewPipe* (in *File playlists*, not in the Microsoft Store's version) goes the other way: playlists of any service added to a copy of your own NewPipe backup, which NewPipe then imports; keep the original. `trackhop import`, `trackhop newpipe`.
- **Music in your own Telegram chat** (*Tools › Telegram chat*): write a song there, or send its link or its audio file, and it goes to the playlist you chose; the bot answers with a 👍, or with one line when it did not find it. The other way too: the bot writes the songs that are new in the playlists you choose, with links to your services. `/sync` and `/last` if you turn them on. The bot is your own, made with @BotFather; no port is opened, only the chat you chose is read, and only the songs in it are kept. [Guide](https://trackhop.org/guide/notification-channels#music-in-your-telegram-chat). `trackhop chats`, `/api/v1/chats` and, for assistants, `list_music_chats` and `set_music_chat`.
- **Playlists by rules** (Tools): lists put together or taken away from each other, then only the songs that pass your rules; by artist, year, genre, days since they were added, explicit or not, in an order and up to a number. A sync keeps the result up to date on any service. Songs whose service does not say enough are named, never dropped in silence, and when a list is not read whole nothing is added and nothing removed, and the report says which one it was. [Guide](https://trackhop.org/guide/playlists-by-rules). `trackhop rules`, `/api/v1/rules` and three MCP tools.
- **A merge kept up to date**; in *New playlist from this one › Merge*, tick *Keep it up to date* and choose how often; for playlists that are new every week or every day (Release Radar, Discover Weekly, the daily mixes, where your connection can read them). The new one holds the songs they have at that moment, or keeps every song and grows. One step makes a playlist by rules and its sync, which you can change later. [Guide](https://trackhop.org/guide/merge-playlists-remove-duplicates#merge-playlists-every-week-by-itself). `trackhop newfrom … merge --keep now|all`, `POST /api/v1/rules/merge` and, for assistants, `merge_playlists`.
- **Send it to someone on another service**: a link on a playlist's page, and whoever opens it can look for the songs on their own service; also without Trackhop. The link was there, now it says what it does.
- **The link you send opens the whole playlist too**; if your syncs keep it on several services, the page offers *Open on Spotify*, *Open on YouTube Music*, *Open on TIDAL*… above the songs. You choose which go in; private ones are pointed out and stay out unless you open them, one by one. Never your own servers, files or liked songs (#268).
- **Open music links on the service you use**; pick it once in *Settings › Open music links on…*: a link given to Trackhop opens there, the very same song where song.link knows it, else that service's search. For an iPhone there is a Shortcut in the [guide](https://trackhop.org/guide/shared-links); `trackhop open-on`, `POST /api/v1/tracks/open` and the MCP tool `open_link_on` do the same.
- **A wish list of records to share**; *My records › Wantlist › Share as a link* makes a page on [trackhop.org/wishlist](https://trackhop.org/wishlist) with the records you'd like and where to look for each. It can also be written by hand there, without Trackhop. The list is inside the link: no server keeps it, whoever has the link can read it, and about 100 records fit in one.
- **Notices from Trackhop**: when a service changes something and a fix is on its way, one sentence in the bell and on that service's card says so, until it is fixed. Once a day at most Trackhop reads a small signed file on GitHub; nothing about you is sent. On where the automatic update check is on, off in the F-Droid version; the switch is in *Settings › About*.
- **Let others follow your playlist from its link**; also a private one: whoever opens the link with Trackhop picks a service and gets a copy of their own, kept up to date with yours. Off until you turn it on for a playlist: whoever has that link can read it, only you can change it, and you can stop at any time. Encrypted over ntfy, or through your own Trackhop server. `trackhop link … --follow`, `POST …/follow` ([Guide](https://trackhop.org/guide/shared-links#let-others-follow-a-playlist), #268).
- **Tell people when a playlist you sent them changes**; turn it on under the playlist's link, and after a sync that finds changes Trackhop has a message ready (*Road trip: + 3, − 1*, and the link): you send it with the app you like, nothing goes out by itself. Whoever made a copy from your first link opens the new one with Trackhop, sees what it would add and take out, and says yes; songs they added themselves are never touched, and nobody else's link can update it. `trackhop link … --updates`, `trackhop open-link`, `…/updates` and `POST /links` ([Guide](https://trackhop.org/guide/shared-links#tell-them-when-a-playlist-changes), #268).
- **An album or an artist as a link too**; beside each song of a playlist's page, *Share* gives a `trackhop.org/open` link of the song, of its album and of its artist: it opens as a search on the service of whoever gets it. A Trackhop from before 2.6.0 says that it cannot read these two. `trackhop link … --song`, `GET …/link?song=` ([Guide](https://trackhop.org/guide/shared-links#send-a-song-an-album-or-an-artist)).
- **Sign in with the browser** (preview, tried on made-up pages only): Apple Music without a key, SoundCloud with your account and Amazon Music, all unofficial, are now on Desktop and Docker too; **on Docker and Linux Amazon Music works only after you accept a notice**: its player does not support Linux, so Trackhop presents itself as a Windows computer, at your own risk. YouTube Music, Spotify (web), Deezer (web), Audiomack, LiveOne, Tunefind, Gaana, Qobuz and Anghami can be signed in to the same way, with nothing to copy; pasting a session stays. On Desktop a window of your own Chrome, Edge, Brave or Chromium opens on the service's page, with a profile of its own. On Docker it needs the image with the browser, and a password on Trackhop (`SONGPORT_PASSWORD`): the browser's window is shown inside Trackhop's page, from a computer or a phone. The plain image stays as it is. Not in the Microsoft Store's version, nor in the Snap and the Flatpak, which cannot open the computer's browser. [Desktop](https://trackhop.org/guide/desktop#sign-in-with-the-browser), [Docker](https://trackhop.org/guide/docker#sign-in-with-the-browser)
- **The list of syncs as in the Android app**; chips show only the syncs up to date, with errors, to fix, running, never run or disabled, those of one service or of one colour (from five syncs on). *Settings › Card style* has the size of the cards (large, medium, small), small tiles in a grid, and the last runs as bars, a chart, dots or words; a settings file carries these choices to the app and back. Preview and Edit are on the card. A multi sync has a colour, a star and a place in the list too, and *Matches* has a menu on each song: choose another match, forget it, or never add the song or its artist.
- **New sync is one page**; *Classic sync* and *Multi sync* are a switch at its top, there and back, and what you had entered goes along: the name, the colour, the times and the two playlists. What the other kind has no place for is there again when you come back.
- **A sync's form as in the Android app**; the playlists with their covers, chosen from a page with a search, then the options in the app's words, for a multi sync too. The playlists of a sync you already have can be changed there.
- **A sync's matches: every song of the playlist**; *Read the playlist* lists them all, those no run spoke of included.
- **See matches for a multi sync too**; from its card's menu, its songs on one of its playlists at a time, chosen at the top; what was matched, how, and what is missing there.
- **Settings as in the Android app**; the same sections and rows in the same order, and a switch is saved when you touch it. New there: *Favourites always on top*, *Help buttons (?)* and the playlists' covers can be turned off; the status of a sync can be a badge on its logos; a row says how your logins are protected; *Show the introduction again*. On Desktop also *Coordinate with my server*, so a sync that runs there and on your Docker server never adds a song twice.
- **Tools as in the Android app**; the service they work on is chosen once at the top, and the tools have the app's groups, names and order (*Library scan* is now *Repeats across playlists*, *Playlist twins* *Duplicate playlists*). What the chosen service cannot do is greyed and says so. The search is still there.
- **Discover as in the Android app**; its cards in the app's order, *Universal link* among them, and *Order* at the end of the page to move them, or drag a card where you want it (on a phone, hold it first).
- **A welcome on a new Trackhop**, as in the Android app: what it does, the style, the three first moves and how sign-ins are kept; or bring in the set-up of another Trackhop. It can be skipped, and one already in use never shows it.
- **What's new inside Trackhop**; after an update its highlights open once over the first page, for each person. To read them again: *Settings › What's new*.
- **The guides are in the pages** (*Settings › How to*): the Android app's short guides with their search, in the twelve languages, saying what is true on Desktop and Docker.
- **A new multi sync has its Preview**, as in the app: what the first sync does on each playlist, counted from the songs there now, before anything is made.
- **When a service lists fewer songs than it holds, nothing is added twice**; some services now and then list fewer songs than they count, and a sync from one playlist to another then added the missing ones again. Now it reads the playlist once more and leaves out what was there before: the sync says how many songs wait and why. A song that has left the service's count too is added at once; one that is still counted waits, for days if need be, as adding it would put it there twice. So a song you took out of the destination comes back only once the service lists and counts the others again. Exact copies of a multi sync do the same. The first sync into a playlist that Trackhop has never read cannot tell. Multi syncs, and two-way syncs that follow removals, read a playlist once more in the same run when its count and its list do not agree, so a song you have just put back is seen sooner.
- **Playlists kept equal: a service that could not be asked removes nothing**; when a song leaves a playlist, Trackhop asks TIDAL, Deezer or Qobuz whether they still have it. When that question failed (too many requests, the service down), the song was taken off your other playlists all the same. Now it stays, the sync says so, and the next one asks again.
- **A File playlist updated from a newer file**; *Update from file*, next to each file, puts the new songs and their order in the place of the old ones in the same playlist, so its syncs, groups and matches go on. You see what would change first, and one step takes it back. An empty file or one cut short changes nothing, a file that looks like another playlist or would take many songs out is asked about, and an import with a name you already have asks whether to update that one or make a new one. API `PUT /files/{file}?update=`, `POST /files/{file}/undo`; `trackhop import FILE --update NAME`, `trackhop files undo`.
- **A folder of playlist files can be watched**; *Watched folder*, on the File playlists page: each playlist file in it becomes a File playlist, and one that changes updates its playlist by itself, looked at every minute. A file that is empty, cut short, of another playlist or that would take many songs out changes nothing: a notice opens the page that shows it, and waits for your answer. A file that is gone leaves its playlist as it is. One that lost only its end is read a second time, some minutes later, before its last songs go. The folder is only read, without the folders and links in it. Off until you choose one; with Docker, mount it (read-only is enough). `watchedFolder` in the API's settings, `trackhop settings set watchedFolder /playlists`. On a server shared by several people, each may watch only their own folder in the place the admin sets with `TRACKHOP_FOLDERS_BASE`.
- **Folders of a shared server**: whoever is not an admin now chooses the folders for the backups' copies, the missing songs, the games, Kodi, Clone Hero and a shared playlist's group only in their own folder of the place set with `TRACKHOP_FOLDERS_BASE` (`<it>/<user name>`); without it only the admin chooses folders. Those chosen before stay as they are. An AI assistant sets a folder only in that place, and none without it; your own API token and the page choose any, as before. Lidarr's address is no longer set by an assistant: save it on the page. An invite's address follows the same rules as that of a group you make.
- **Profiles for syncs** (*Settings › Sync profiles*): a schedule, what happens to removed songs, the matching rules and the rest under one name, to give to the syncs you select or to start a new one from. A sync takes a copy: change the profile later and no sync changes. Before applying it says what changes and on how many syncs, and what would let a sync remove songs is named and waits for a tick of its own. In the API (`/api/v1/profiles`), the command line (`trackhop sync-profiles`) and the assistants' tools too.
- **The stars of an iTunes library on Plex too**; *Copy star ratings* and *Copy stars for the whole library* reach Plex, for songs and albums. On Plex five stars also mean "loved", and the page says so where you turn it on. A song or an album you rated on Plex keeps your stars, unless you tick *Replace the stars I gave on Plex* (`replaceStars` in the API's settings). A liked song taken back from Plex gets the stars it had before, no longer none.
- **Hear the song before you choose its match**; in the review, *To fix*, the saved matches and a sync's matches, the song you started from opens on its own service, as the ones proposed for it do on theirs. In the app a name too long for its row can also be read whole: open the row, or hold it.
- **A sync turned off asks for nothing**; its songs to fix are no longer in *To fix* nor in `GET /api/v1/tofix`, and its card and a multi sync's page do not ask for them. *Missing on my server*, its saved files, Lidarr's list and what the app sends to the server leave its songs out too, as soon as it is turned off. The reports and the ticks stay, and all of it is back when you turn it on, now with a button on its card.
- **A sync's card counts what is in the playlist**; a run that found nothing says 0, no longer the whole source, a song not found is never part of a "100% matched", and a playlist with more songs than its source says how many it has (*281 in playlist · Source 50*).
- **Anghami: liked songs and playlists that arrive a part at a time are read again**; and song by song, until the list is whole. What still did not come is said in the run's report ("gave 120 of 170 songs this time") and nothing is removed for it.
- **Missing on my server: got the songs? The playlists are completed**; tick what you got, then *Read my library again and complete the playlists*: Navidrome and the other Subsonic servers, Jellyfin, Emby and Plex are asked to read their files, and the syncs that missed those songs run after. Where only an administrator may ask, the page says so. `POST /api/v1/wanted/rescan`, `trackhop wanted rescan`, and `rescan_my_server` for assistants.
- **Your month and your year from your own server**, in Hopback, for Navidrome, Jellyfin, Emby, Plex and Lyrion; they only keep a total, so Trackhop keeps a copy of the play counts once a month (on unless you turn it off, in Settings), and Hopback counts from it: last month, six months, twelve months. The copies stay here, also when the server's address changes; a backup carries the first of each year and the latest. `playHistory` in the API, `trackhop play-counts`.
- **A Hopback's songs become a playlist**; one made from what you played keeps its songs, up to fifty, and *Its songs as a playlist* under the story makes a new playlist of them on the service you choose; what is not found there is in *Recent transfers*. A Hopback of a month also says how many plays it had next to the month before and who you played most then, with Last.fm (its API) and ListenBrainz only: the other services do not count both months, so nothing is said. The lifetime stats and Hopback link to each other, and the lifetime stats have a picture to share, as in the app. `GET /api/v1/hopback/{hopback}/songs`, `POST /api/v1/hopback/{hopback}/playlist`, `trackhop hopback playlist`, `save_hopback_playlist` for the assistants. [Guide](https://trackhop.org/guide/hopback#its-songs-as-a-playlist).
- **One song, one row**, in Hopback and the lifetime stats; the single, the album and the deluxe count together where the service counts plays, and keep the best place, without a number, where it only ranks. A live take, a remix or an acoustic version stays apart. One line under a Hopback says what its figures cover: the service, from when to when, plays counted or a ranking.
- **Leave a song or an artist out of your Hopback** (children's songs, sleep sounds), from the menu of its row; out of the figures, the pictures and the playlists made from them, those already made too, and nothing changes on any service. *Left out of my Hopback* puts them back; the list is in the backup. `/api/v1/hopback/left-out`, `trackhop hopback leave-out`, `leave_out_of_hopback` for the assistants. [Guide](https://trackhop.org/guide/hopback#leave-songs-or-artists-out).
- **Lifetime stats look and work as in the app**; the three steps, the link to ask each service for your file, the figures side by side, the hours of the day, your artists with their bars, the years. *All-time playlist* opens a new sync from it. The name is *Lifetime stats* everywhere (it was also *All-time stats*), and a Hopback's playlist picks its service with the round tiles.
- **A reminder once a month that last month's Hopback can be made**, in the first days of the month; off until you turn it on, under *Tools › Hopback*. It is on the Notifications page and goes to your notification channels; nothing is read until you make the Hopback. `hopbackNotice` in the API, `trackhop hopback notice on`. [Guide](https://trackhop.org/guide/hopback#a-reminder-once-a-month).
- **A sync asked for just as its last run ends runs again**; for a moment after the result was shown the answer was that it had started, and it never did.
- **Three more webhook events**; `signin.expired` (a service asks you to sign in again), `removals.held` (a sync put removals on hold) and `songs.notfound` (songs not found that were not missing before). Off until you tick them in *Tools › API*; each is sent once when it happens, not at every sync, with no address, key or account name in it. [Guide](https://trackhop.org/guide/docker#api).
- **Lighter backups that keep more**; a large set-up no longer needs many times its size in memory: the file is written and read a piece at a time, and File playlists that made the backup or the restore stop now go through. Files up to 64 MB can be brought back on Desktop, and about 128 MB in Docker with 4 GB of memory: twice as much as before. The file is the same as before: 2.4.6 and 2.5.0 open what 2.6.0 writes, and the reverse. It now has the songs ticked *Got it* in Missing on my server, the playlists you removed Trackhop's sentence from, the total of songs added so far, the look of these pages and the country of the concerts. The encrypted one also has the webhook, with its secret and its events, and the API token when you tick it (off unless you do; `apiToken` in the API, `--api-token` for the command); what a server already has stays unless you choose to replace it. `trackhop config` takes `--history`. On Desktop and Docker the older copies in the backup folder can also go by themselves: *How long to keep the copies in that folder*, from 30 days to a year, off until you choose. Only files Trackhop wrote there go, never the newest copy of a playlist or of the set-up. `backupKeepDays` in the API and `trackhop settings set`.
- **Your own files in a Spotify playlist** (local files) can be looked for on the other service too; by title, artist and album. Off until you turn it on in the sync's options (**Your own files too**, API `ownFiles`, command line `--own-files`); the syncs you have go on as they were, and say it once. The files are never sent, changed or removed, and no song leaves the other side because a file is gone. An older version does not know the option: with a set-up from this one, or after going back to it, such a sync only adds there and removes nothing, and the app hands it over only to a server from 2.6.0 on.
- **Choose the edition of an album**: when the very same recording is on several editions, a sync can take the *Original album* or the *Deluxe or remaster*; *Whatever is there* is how it was, and how it stays until you choose. In *Settings › Album edition* for all, in a sync's options for that one. It never takes a concert, a remix or a compilation in the song's place, and the songs already in your playlists stay as they are.
- **On YouTube, the song or its video**: the same choice, *Song (audio)* or *Video*; with *Video* there is one more search for each new song, and the record's own audio may not be in the playlist.
- **Keep the description up to date** (a sync's options, off until you turn it on): when the source's description changes, the destination's changes too. One you wrote there is never replaced: the sync says so once and stops following. In a two-way sync the first playlist leads. `trackhop edit <sync> --follow-description`.
- **To fix has a search and filters**; from eight songs on, find songs by title or artist and see only those with a suggestion, not found, uncertain or refused, of one sync or one service; *Select all* ticks what is shown. An action brings you back to the same songs. `q`, `why`, `sync` and `on` in `GET /api/v1/tofix`.
- **Long menus of playlists have a search**; and playlists are found however you type them, without accents or capitals (*amelie* finds *Amélie*, *strasse* finds *Straße*), in full or half width, in either kana. The field is there from twenty playlists on. A service's playlists also say which syncs use each one.
- **Multi syncs: pause the whole run**; *Pause all* and *Resume all* are beside *Stop all*, and the same is in the API, the command line and the assistants' tools.
- **An exported CSV can bring the very same songs back**; it now has the service, each song's exact id there, the day it was added and, on Spotify, who added it. Upload it and sync it to the same service and those songs are taken as they are, without a search. Files exported before work as they did. Playlists read through Spotify's official access now have the day each song was added.
- **Plex: sign in from the command line**; `trackhop plex signin` prints a link to open on any device, waits for your approval there and connects your server; the same in the API, `POST /api/v1/plex/{account}/signin`.
- **Your own files for the concert diary and the lifetime stats**; in the diary, *Add concerts from a CSV file* takes a spreadsheet of the concerts you went to (a column for the date, one for the artist; venue, city, country and tour if there), beside setlist.fm's or without a setlist.fm account at all; a concert in both is counted once. `POST /api/v1/diary`, `trackhop diary import`. The stats read *Play Activity*, in what Apple sends when you ask for your data at privacy.apple.com (Apple Media Services information).
- **Shared playlists made here too** (*Tools › Shared playlists*); until now they were made in the app and Desktop and Docker could only join. A new group has nothing to set up: an encrypted channel on ntfy.sh is already chosen, and you send the invite; another ntfy server, a folder the others see too and this Trackhop server are the other choices. Each group has its page, with the invite, the members and what was changed. The same in the API and in `trackhop shared create`.
- **Shared playlists on ntfy.sh go further**: fewer messages, a very large playlist is sent in parts instead of being refused, and when ntfy.sh takes no more for the day the page says until when: the changes wait and go out by themselves. Groups with members on older versions go on as before.
- **A Telegram chat can feed a shared playlist**: on the group's page, *Songs from a Telegram chat*; what your friends write there reaches everybody, each on their own service.
- **Web plugins** (*Tools › Web plugins*): playlists from other sources, to read or to sync; the first ones have songs by year, genre and country, film and game music, song contests and covers, made every week from open data. Each asks before it does anything, and Trackhop never runs a plugin's code. In the app too (*Tools › Web plugins*). The store versions list the official ones, and take any other by its address. `trackhop plugins`, `/api/v1/plugins`. [Guide](https://trackhop.org/guide/web-plugins).
- **Report a problem without an account** (*Tools › Web plugins › Trackhop Community*): you read the whole text first and approve it, the answer comes back in Trackhop, and the report deletes itself within 30 days. Off until you add it; nothing is ever sent by itself. In the app from GitHub and F-Droid too. [Guide](https://trackhop.org/guide/reporting-a-problem#without-an-account-from-trackhop).
- **Audius: a song you add by hand while a sync writes stays**; Audius takes a playlist as a whole list, so the list is now read again before each write.
- **A sign-in stays with its service**: when a service's answer points to another site, nothing of your sign-in goes there.
- **Docker uses less memory**; 25 to 43 MB less in our measures of the server's image.
- **Updating with Chocolatey or Scoop closes only its own Trackhop**; if it does not close, that copy is stopped by its own path, and one in another folder keeps running.
- **Each service's sign-in page explains that service**; Audiomack, Tunefind, Qobuz, Gaana and Anghami had Deezer's or LiveOne's words.
- **Smaller things**; a sync cut short by a restart says how far it had got, on the first page and in its history, and the next one does not search again for the songs already matched. Koel takes star ratings: *Copy star ratings* is offered towards it too, for songs and albums. A song is no longer added twice when a playlist is put together again (Copies, Undo) and a service takes only some of a group. Where a service takes no playlist picture from an app, the sync's editor and page say so and give the source's picture to save and put there by hand. A song ListenBrainz does not find because MusicBrainz lacks it can be added there: *Add it to MusicBrainz* opens its page filled in, you check it and send it yourself. The calls made with a session carry the user agent and language of the browser it was made in, also after that browser is updated; for a session you paste, tick "I copied it from this same browser". Every field's name is tied to its field, for screen readers. *Playlists for NewPipe* opens from the *File playlists*, under *Other apps*, no longer from a tile of its own in Tools: the box of Tools and *Which service?* find it, and its address is the same. In Tools, what works on the service you choose stands together under its name; what holds for every service comes after. *Missing on my server* is easier to read: the songs first, each once under the sync that misses it, ticked at a tap, and *Where the list goes* (folder, Lidarr) on a page of its own; songs ticked in the list of a sync that is off are now kept, and the app says how *Complete* went. The pages of the other tools (duplicates, export, transfers, setlists, AI playlist, MusicBrainz tags, synced lyrics, songs not found) have the same look: what to do first, what was found as a number and a list, what the tool is about at the end.
- **Scripts: Hopback's old name is gone** from the API, the command line and MCP, as announced in 2.4; `GET` and `POST /api/v1/wrapped` answer 410 with the new address, `/api/v1/hopback`; `trackhop wrapped`, `get_wrapped` and `make_wrapped` are no longer there. The page's old address still opens Hopback.

## 2.5.1

- **Security fix**: names written by others were not always shown as plain text on Trackhop's own pages. Please update, on Docker and on Desktop. Until you have, do not open links to your Trackhop that somebody else sent you, and do not restore a settings file you did not make.

## 2.5.0

Released with the app's 2.5.0. The multi syncs you have stay as they are.

- **A new sync at a time of day starts by itself**, and those that never ran start at their next time after the update; before, one set for "daily at 07:30" or for chosen days waited for a first run by hand and never started without it, on the phone, on Desktop and in Docker. So did one handed over from the phone, which then ran nowhere. After the update they do not start all at once, each waits for its own time.
- **Multi syncs in plain words**: you choose at the top, *Copy from one* or *Keep them equal*; there, what you add or remove in any playlist reaches all the others; each playlist has one question, *If you change something in this playlist?*, and can be changed for another on the page. Adding one shows which services can be equal, which only receive and which can't be used, and why. Changing the choice says what the next sync does before you save, and the page asks before it makes an exact copy of a playlist that already has songs. The API's calls, fields and values and what the commands print stay as they were.
- **Multi syncs are quicker**: once the list is ready, up to three playlists are updated at the same time; never two on one service. The same in the app.
- **A copy stopped by YouTube's daily limit goes on by itself**, every day after the limit renews, until it is done; it is on from the start, and the sync's page says when it goes on, with a button to turn that off. Several that wait go on one after the other. New: `trackhop continue <sync> on|off`, `continues` in the API and the MCP tool `set_sync_continues`.
- **Stop on a multi sync stops the whole of it, and Stop all reaches the syncs that wait**; what is written stays, nothing is switched off, and the history says "stopped", not failed. The next run, by hand or by its schedule, goes on as usual, but a playlist stopped does not come back by itself after the day's limit. *Stop all* is on the home page while syncs run. New: `trackhop stop --all`, `trackhop multi stop <multi>`, `POST /api/v1/syncs/stop-all`, `POST /api/v1/multi/{multi}/stop` and, for assistants, `stop_all_syncs` and `stop_multi_sync`. `POST /api/v1/syncs/{sync}/stop` still stops that one sync only.
- **A song removed from a multi sync stays removed**, also when the multi sync starts anew; before, a service that never removes songs brought it back everywhere. One a service keeps after answering that it removed it no longer comes back on the others either. A multi sync whose list was lost or damaged no longer removes songs.
- **Copy from one only reads the playlist it starts from**, so it can be someone else's; in multi syncs made before, this starts when you change which playlist it starts from. `copyOnly` in the API.
- **Only playlists that can really be kept equal are**; for any other the page and the API (400) say why. A script that asks for `two_way` on such a playlist (Apple Music where it refuses removals, a playlist you follow, Kodi, the favourites of Gaana, Audius, Audiomack and Jamendo) now gets that answer. `exact` and `keep` work as before. Your multi syncs are not changed by the update: the page of one that has such a playlist says so.
- **An exact copy asked for by a script** on a playlist with songs of its own keeps those songs until you confirm; `"confirm": true` in the API, `--yes` in the command line, or the preview. The source's songs arrive at once, and the run says how many wait; the multi sync's card shows *To confirm*, with the list of the songs that would go. **An older server or app (2.4.6 and before) does not know this and removes them at once**: before you go back to one, or hand it such a multi sync, confirm the copy, or choose *It stays only here* for that playlist, which keeps its songs.
- **A song just added and shown late by its service is no longer taken as removed**; in two-way and multi syncs that took it off every playlist. After adding, the playlist is read back once, and a song not shown yet waits.
- **A song its service no longer has is not taken for removed**; in two-way and multi syncs, a song that left a playlist because its file was deleted, moved or not mounted on your own server, or because a service that can tell (Qobuz, TIDAL) withdrew it, was removed from all the other playlists. Now it stays there, the run says so, and the preview can confirm the removal. On Navidrome, Jellyfin, Emby, Plex and the like it is looked for again and comes back to the playlist when the file does. A song you take out of a playlist is removed from the others as before; your own server, when it cannot say whether it still has the song (Kodi, Lyrion, Mopidy, Synology), waits for the preview.
- **A change made right after a sync is seen by the next one**; for a short while (a minute on iBroadcast, two in the app for the services read through their web player) a sync could get the playlist as the one before had read it, and a song you added or put back in between had to wait.
- **Multi syncs: a deleted video no longer stops the removals**; YouTube goes on counting deleted and private videos, Spotify the files of your computer, and until now one of those stopped every removal of its playlist, both ways. Now removals pass; one can still wait for a later sync, and the run says so. A song that the service hides is not taken for removed and stays on the other playlists, also after its dead entry leaves the playlist (YouTube's "remove unavailable videos"). Where a song you removed and a hidden one can't be told apart, both stay: the run says so once, the multi sync's card says *To confirm* until it is settled, and the preview removes them if you confirm.
- **An exact copy may ask you once more before it removes songs**; this is for a multi sync where a playlist lists far fewer songs than it counts, as the songs that only the copy has may be the ones not listed. A multi sync made with 2.4.6 asks too, at its second run after the update (at least six hours after the first), also if you had already said yes. An exact copy that itself counts more songs than it lists stays *To confirm* until you say yes in its preview (on Desktop and Docker, the page of its removals), also when there is no song to show there.
- **Removals wait when a playlist suddenly counts more songs than it lists**, even by a few; they may be songs the service did not send. The run says so, and the preview can confirm them. In a one-way sync a song still missing six hours later is removed by the next run, and a playlist that always counts a few more (deleted videos) goes on being cleaned as before. A two-way sync outside a multi sync removes nothing for as long as a playlist counts more songs than it lists, as before. A source opened by its link is held to its count too: where it counts more and more songs, what is missing goes by the third daily run.
- **A playlist added to a multi sync keeps what you had settled**; songs you ignored, matched by hand or confirmed for the same service, in a sync of its own from one of the multi sync's playlists, are not searched or asked about again, also if you deleted that sync first. One already in a multi sync gets them at its next run.
- **Last.fm and Libre.fm loved tracks** can be kept equal in a multi sync; this needs the sign-in with the password, and a list that arrives short of the service's own count removes nothing.
- **The page on an iPhone**, iOS 15 included; buttons easier to tap, no zoom when you tap a field, cards with their background, the Support menu whole; Split and Hopback's cassette work there too. When the sign-in has ended there is a page with a way on.
- **Playlists, copied to another service**: Liked songs, saved albums and followed artists go to the same list there, as in the app; before, the liked songs became an ordinary playlist, and albums and artists an empty one. Where the other service has no such list, the page says so before anything is copied.
- **Long playlists on Navidrome, Gonic and other Subsonic servers** are no longer left at their first 100 songs when the connection drops; the next run finishes them, and the songs that were missing are not taken for removed.
- **"Keep the source's order" no longer loses the songs a service is late to list**; Deezer, Navidrome and the other Subsonic servers, Synology, SoundCloud (and Jellyfin when a playlist holds copies) take an order as the whole list of songs, and one that the service had not listed at that moment left the playlist. The order is now written only when the service has listed every song it counts, every song the sync saw there, and none that the sync has just removed (it came back). Otherwise it waits for the next run, and the report says so. Synology gives no count: there the order is written from a list that comes twice the same. The same for *Unplayable tracks*, for songs added or removed on Synology and Mopidy, and for removals on Apple Music.
- **A lost answer no longer sends a song twice**; a call that never ends is closed after ten minutes, so a sync no longer hangs on it.
- **Songs your own server has and its search does not give** are now looked for among the artist's songs; for [#220](https://github.com/xlollx/Trackhop/issues/220); on Plex, Jellyfin, Emby, Navidrome and the other Subsonic servers, Kodi, Mopidy, Lyrion and iBroadcast. The server is asked once per artist in a run, only when its search brings nothing close, and nothing is matched more loosely. *Find the right track* shows the wanted artist's songs first, then the others', and more than five. Songs a server missed before are searched once more.
- **A sign-in that fails, or has ended, says why and what to do**; *your own server* (Navidrome, Jellyfin, Emby, Plex…): an address typed without `http://` works, on the phone too. At home Trackhop finds out by itself whether the server has https; towards a public name it never falls back to http, so a password does not travel in clear unless you write `http://` yourself. When a sign-in fails, the addresses and the user name stay in the form (never the password), and a server that does not answer is named with its address. In Docker the page says that `localhost` is the container itself. *A session that ended* is said on the home page, in Services and on the service's page, with the button to sign in again; before, the service stayed "connected" while its syncs failed. *Spotify*: with Trackhop opened as `localhost`, which Spotify refuses, the sign-in comes back to `127.0.0.1` and the page says to open Trackhop there. Without Premium you are no longer sent to Spotify (web), which does not work on Desktop and Docker right now; its page says so first. *Behind a reverse proxy that changes the address*, every button answered "Cross-site request refused"; the check is the same, but the page now says why and which line puts it right. *After too many wrong passwords* the page says how long to wait (429 with `Retry-After`), also for the right password typed during the wait, which got "Password required" again. *Apple Music*: a 403 is Apple refusing the sign-in (expired or revoked), said so, with the subscription as the second thing to check; the page that signs in with your own key speaks your language, and its button tries again when Apple's script did not load. *Mopidy and Maloja* behind a proxy that asks for a password say so, instead of "not found" or a number, and take the extra headers in their sign-in form as the other home servers do. So does *Sign in with Plex*, the sign-in with a code (Pangolin, Cloudflare Access, Authelia, Authentik, basic auth).
- **Restoring a set-up no longer empties your lists**; the blocklist, the artists and venues you follow, the wantlist alerts and the file name patterns are joined with the file's. Before, the file's took their place without a word, and a blocked song could be added again. Matches Trackhop found by itself stay marked as such, so it can correct them later, and never replace one you chose. A file saved on a server no longer resets the look of the app. After a restore the page says what does not come back by itself (automatic backups, the folders you chose, playlists shared with other people), with a button to choose again when the backups run and where they are copied; `chooseAgain` in the API.
- **The encrypted backup carries the notification channels' keys**; so they travel between Desktop, Docker and the app, and the channels still wait, turned off, until you turn them on.
- **A large set-up can be brought back**; a server refused files over 20 MB, also its own. Now up to 32 MB on Desktop, and about 64 MB in Docker with 4 GB of memory. A file that cannot be read now says why: cut short, from a newer Trackhop, too large, or another program's.
- **Unplayable tracks never go by themselves**; on this page a song without a sure replacement is left as it is unless you choose *Remove it*, which used to be chosen beforehand. Before anything changes, the page now asks, and says how many songs are replaced and how many removed, and which. When the service asks for a pause or the connection drops half way, what was replaced can be undone, and the page says what is left and why. Applying again no longer adds a song twice.
- **Unplayable tracks, another version is yours to choose**; when Spotify plays another version in a song's place (live, a remix), it is still offered but no longer chosen beforehand, and the old song shows its own name. A deleted or private YouTube video, which has no name left, is no longer searched by the words "Deleted video": that cost one of the 100 searches a day.
- **Unplayable tracks on TIDAL**: the version that plays takes the greyed-out song's place; Undo puts the old one back. Where the order cannot be kept (YouTube with your own key: every move uses the daily quota), the result says so. Undo on TIDAL and YouTube now takes the replacement out too.
- **A playlist made or continued by a tool is far less likely to hold a song twice**; where a service took only part of a block of songs, the ones already in were added again. When a service asks for a pause, the copy stops there and names what is left, instead of asking on for every song. The same when a song in the middle has been deleted from the service, or an answer is lost: the playlist is read first, only the songs it lacks are added, and the one refused is named. A new playlist is read back once: some services answer "done" and leave a song out; those are named, and *Continue* adds them. *Continue* also knows a song that the service lists under another id. If the playlist cannot be read, or its list lacks three or more of the songs that are in it, nothing more is added and *Continue* stays on offer.
- **Shared playlists arrive sooner**: songs the others added come within about an hour; for a group on an ntfy channel or a Trackhop server they are looked for once an hour. Songs taken out wait for the usual run, and a sync set to run less often or at a time of day is left as it is.
- **Another version is asked about**; when the target has only another version of a song it held before (the original for a remix), the song stays and the review asks about it.
- **New sync with playlists from a file** works before any service is connected; the page says when one is needed to receive it. A new sync that the page refuses (two-way towards a playlist still to be made, a playlist onto itself, a link that is not public) comes back with the playlists, the name, the times and every box as you left them, and says why; it came back empty.
- **Playlist files in other alphabets are read right**; one that an old player wrote in the encoding of its country (Russian, Ukrainian, Greek, Hebrew, Arabic, Thai, Japanese, Korean, Chinese) is read with the right letters; it came out as rows of signs. Trackhop tells the encoding from the text itself. Central European, Turkish and Baltic files, whose accents the text alone does not tell apart, are read right on a computer set to one of those languages (Polish is told from the text too). A UTF-8 file with a name cut in the middle of a character loses that character only, not all that follows.
- **Your own key for a service**: a secret or a web address pasted in the Client ID's place is not saved; the page says so. An address with the ID in it still works.
- **Saved secrets are no longer removed in silence, nor sent to another address**; on a service's own key, an empty Client secret now keeps the one saved, and a box removes it; a script that posted an empty `clientSecret` to remove it must also send `clearsecret=on`. The webhook's secret has the same box. When you choose another AI service, or move a notification channel to another address, the page says that the saved key was not kept. The updater's token is kept only for the address it was saved with: another address asks for it again, on the page and in the API (400). The same for the key of an AI service on your own address. Google's AI key goes in a header and no longer in the address, and no AI key follows a redirect to another host.
- **Yandex Music, experimental**: read only, as a source, unofficial, with a token of your own. We have not been able to try it on a real account: [tell us how it goes](https://github.com/xlollx/Trackhop/issues); it is not in the Microsoft Store's version. Thanks to [ivan-s-2001](https://github.com/ivan-s-2001), whose fork gave the idea.
- **Exact recording via Deezer turned off** now also means no request to MusicBrainz during a sync; nor for the lists syncs fill (Missing on my server, Lidarr's list). They use what they already know, so if you keep it off, a sync to Navidrome, Jellyfin, Emby or Plex finds new songs by title, artists and length alone, and a few more may need your review or not be found. The pages you open yourself to ask MusicBrainz work as before.
- **Command line: `trackhop delete` wants the sync's whole name or its id**; a script that gives a piece of a name now needs `--yes`, or nothing is deleted. `--no-follows`, `--blocklist` and `--ai-filter` work on a sync, and an option a command does not use is said on stderr.
- **AI assistants** can set a sync's matching rules, order, cover, ratings, blocklist and AI filter; on Desktop you allow one by typing the code its page shows, under Tools › API, and requests are no longer listed there. Under a sub-path some assistants look for the sign-in at the root of the address: the page and the [Docker guide](https://trackhop.org/guide/docker#under-a-sub-path) name the two addresses your reverse proxy must pass. Cursor can register: one of the three addresses it gives to go back to is a link of its own (`cursor://anysphere…`), and Trackhop refused the whole registration for it; only Cursor's own is accepted, and the sign-in page says that it opens an app and not a website.
- **Desktop with a public address for AI assistants**; its pages open only in Trackhop's own window, or in the browser it opens; with a proxy on the same computer that does not say that it passes requests on (a bare nginx), whoever reached the proxy could open them.
- **Smaller fixes**; Koel: songs added to a playlist keep their order, and the first song of a playlist can be removed. YouTube and TIDAL: a song they list without its entry id cannot be taken off, and the run says so instead of counting it as removed. YouTube Music: liked videos that are not songs are counted and said, no longer left out in silence. Amazon Music: a playlist is not made twice when the answer to its creation is lost; Trackhop looks for the new one in the library. Deezer: the day of each like is read. A pause a service asks for as a date is respected; Trackhop read only a number of seconds, and tried again too soon. A song put back by a sync that was then stopped by force is removed as usual later (if it left the source again, it stayed on the target for a month). A sync that has ended is never shown as running: a step reported late by a run that was given up on brought its card back until the next restart. AI playlists are no longer cut short: a playlist that the model cut at its length limit is finished with another request, and an answer that ran out before its first word says so. The page of a playlist with more than 100 songs opens sooner: the table that shares its songs out among new playlists is drawn only when you ask for it, under *Split by* › *Songs you pick*. The compatibility page leaves out the other versions of songs both sides have. The Docker image is built on base images fixed by their digest. Undo of an old run no longer writes into a playlist that a multi sync only copies from; a radio sync turned off while it listens no longer runs once more; a target of a multi sync that runs on its own waits while the multi sync's list is being written, and copies it whole; Lidarr: what MusicBrainz answered is saved in groups, and when that memory is full the newest answers stay. An iTunes library picked on a phone with Android 12 or older was not recognized as one, and now is (phones only: Desktop and Docker always did). The API recipe that copies star ratings names Navidrome and the other Subsonic servers, which take them; it named Plex, which Trackhop does not write ratings to. The Grafana kit's guide uses a token that can only read, in a file that only Prometheus can open. A page that fails because the memory is finished says so. The Docker image's labels no longer say beta. The Flatpak shows the version installed.

## 2.4.6

Released with the app's 2.4.6. On Desktop and Docker, fixes only: scripts, API calls and files of earlier versions go on working, but for the one refusal under Multi syncs.

- **Removals only from a list read whole**: when a service sends a playlist only in part (a page lost on the way, rows of a public Last.fm page that cannot be read), a sync no longer takes the missing songs for removed ones. From Liked songs and from such pages the new songs still arrive and the removals wait, and the run says so. A playlist that comes shorter than the service counts it stops a mirror before anything is written, as before, and the preview asks. Liked songs are no longer cut without a word on long lists.
- **Changing a match**: replacing a wrong match in the review adds the right song first, and never removes the old one while another song of the sync still uses it.
- **Songs just added stay** on your own server (Navidrome, Jellyfin, Plex…) when its list does not show them yet: the target was written again without them, and no later run put them back. The same with "Keep the source's order". Entries that lead to no song still go.
- **Two-way sync**: a song one side holds twice (the album's and the single's) no longer comes back after you remove it on the other side.
- **A refused removal** ends the run with its error, as before, but what the run added and matched is now remembered.
- **Plex, Jellyfin, Emby behind a proxy**: an error page sent while the server restarts no longer wipes the saved matches and your choices in the review.
- **Deezer, SoundCloud, Spotify, Gaana and Audiomack by web sign-in**: when the connection drops, a new playlist or an added song is no longer sent twice.
- **Several servers of the same kind** (two Plex, two Navidrome…) each keep their own matches, ignored songs and review choices. The songs of the second server are searched once more after the update; what you chose by hand is found again.
- **Backups and the configuration file** carry the review's choices, and a match you corrected by hand is not put back by an older file. Files of earlier versions are read as before.
- **Hopback from your own server**: Jellyfin, Emby, Navidrome, Plex and Lyrion are read whole and no longer stop at the first 50 songs, so the totals are right (a large library takes longer, and the page says how far it is). "All time" stands where the server does not count by year. Playlists that could not be read are named, here and in Two subscriptions.
- **Several people on one server**: a person's Trackhop that was restarted or removed writes nothing more, so old data never comes back over the new. A `users.json` that cannot be read is kept aside, and the Users page says so.
- **Multi syncs**: a sync that is part of a multi sync is no longer deleted, or its two-way turned off, by itself, which left the others running without it (the API answers 409 and says what to call). A multi sync left without its source has a card to mend or delete it. New: `trackhop multi delete` and the MCP tool `delete_multi_sync`.
- **Review and To fix by number**: the lists print a code; with `--list CODE` a row's number is refused once the list has changed. Without it numbers work as before, with a line on stderr. The answers name the songs they were about.
- **AI assistants**: a refresh token sent twice within a minute renews instead of ending the connection, a wrong argument is an answer the assistant can read, and a bad sign-in request stays on a Trackhop page instead of leading elsewhere.
- **Under a sub-path** (`SONGPORT_URL=https://host/trackhop`): the sign-in with several people, and every button and script, keep the path.
- **YouTube's daily limit** stops the run at once and says when it ends, in the server's time zone (`TZ` in Docker).
- **Lidarr**: songs it could not take yet are sent again after a later sync, at most once an hour.
- **Saved matches and a sync's matches**: the search takes title, artist and album together, in any order.
- **Smaller fixes**: the update check no longer holds the scheduled syncs and waits an hour after no answer; Disconnect asks first; the rest of a sync's form is saved when two-way is refused; a sync edited while its run ends keeps the edit.
- **Technical reports** hide more: servers, keys, people's names and folders are recognised by their shape too. Read a report before you share it all the same.

## 2.4.5

Released with the app's 2.4.5.

- **Apostrophes written the other way**: a song whose title the library writes with a typographic apostrophe (`’`) while the playlist has a straight one (`'`), or the other way round, is now found on servers searched by name (Plex, issue #220). The title is also asked with every apostrophe straight and every one typographic, only while nothing close was found. Songs a personal server missed before are searched once more (search revision 5).
- **No other artist on "not available in your country"**: a song the service lists but doesn't offer in the account's country is no longer offered another artist's song of a close title as its fix, on the review and To fix pages.

## 2.4.4

Released with the app's 2.4.4.

- **"Not available in your country" in the review**: a song the target's service lists but refuses when added (Qobuz's "IN() condition" answer), with no other id or edition of its album found, now says "Not available in your country on <service>" with why, on the review and To fix pages, instead of "had no result at all". The To fix JSON carries `unavailable`. Ids a personal server lost to a library scan are told as before.

## 2.4.3

Released with the app's 2.4.3.

- **Qobuz, editions not offered in your country**: Qobuz's search can list a song only under an edition the account's country is not offered, while the album that plays there has other ids that never come up in a search; adding it failed with "You must pass at least one parameter when using an IN() condition". When such an id is refused and searching again finds nothing, the song is now looked for on the album's other editions (same-name albums from the search and the artist's albums, at most 3 read) and the one that plays is added, in a sync and when picking a song by hand. A song the other editions don't have says why in the log.
- **Qobuz album links in the review**: pasting a Qobuz album's link (`open.qobuz.com/album/<id>`, `play.qobuz.com/album/<id>` or a `www.qobuz.com` album page) lists its tracks; from the review, every song still to fix that the album matches is added at once and remembered.
- **A readable Qobuz refusal**: the "IN() condition" error now reads "Qobuz doesn't offer this track in your country, or no longer offers it", with what to do.
- **Desktop on Windows, the title bar**: it takes the colour of the page's bar, light or dark with the theme and style chosen.

## 2.4.2

Released with the app's 2.4.2.

- **Qobuz, albums released again**: Qobuz gives an album released again new track ids and refused the old ones when added ("You must pass at least one parameter when using an IN() condition"); five in a row stopped the adding and failed the sync on every run. The ids of a refused addition are now looked up on Qobuz, and those it no longer offers are forgotten and searched again in the same run (log: "ids it no longer offers"). Nothing is checked before adding.
- **Qobuz links**: a Qobuz track's link (`open.qobuz.com/track/<id>`, as its app shares it) can be pasted when matching a song by hand, and Qobuz tracks open on `open.qobuz.com` (exports with links included).

## 2.4.1

Released with the app's 2.4.1.

- **Hopback from several libraries**: Tools › Hopback is made from the plays of one listening service (with its period) or from the libraries of several music services together, never both. Under each library ticked, "Playlists" opens a filter: your liked songs and the playlists you made, with search, All and None. The same song on two services or in two playlists counts once (a YouTube Music copy of a Spotify song counted twice). The first card and the label's foot name what it was made from ("From Spotify (4 playlists) and YouTube Music"). In the API `{"libraries": [{"service": "spotify", "playlists": ["id"], "liked": true}, …]}` and `GET /api/v1/hopback/libraries/{service}`; `--playlists` in `trackhop hopback new` and the MCP tool `make_hopback`.
- **Hopback cassette**: the last card shows your top artists on the record label, or, with Songs, your top songs on a cassette in three styles (Cassette, Case, Player), shared as a 9:16 or 1:1 picture or a 6-second video where the reels turn.
- **Hopback cards**: every card, picture and video says trackhop.org/hopback; the top five come in one by one, from No. 5 to No. 1; under your No. 1 only a song of theirs, shown once the record stops; YouTube titles such as `"Sing" [Official Audio].` are made plain. The cards' animations, missing since 2.4.0 because of a CSS error, are back.
- **AI assistants in the cloud sign in with OAuth** (preview): Claude (and Claude Duet), ChatGPT (and its Dots), Grok and Muse connect to `https://your-server/mcp` and you allow them on Trackhop's own page, with no token to copy. Choose what each may do (Read only, Run syncs, Everything, or one by one), change it or take access back under Tools › API, *Connected assistants* (also `/api/v1/oauth/grants` and `trackhop assistants`). Needs the API on and an https address (`SONGPORT_URL`; on Desktop a public address on Tools › API); `SONGPORT_OAUTH=false` turns it off. Guide: trackhop.org/guide/ai-agents. This is new: please check what an assistant does and [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose).
- **Permissions for the API token** (preview): a token can be limited to reading, running syncs, managing syncs, writing playlists or settings (`GET /api/v1/scopes`, `trackhop scopes`). Existing tokens keep every permission.

## 2.4.0

Released with the app's 2.4.0.

- **Hopback** (once Wrapped; Year Rewind): Tools › Hopback plays it as a story of cards, as the app does: guess your No. 1, your No. 1 and their most played song, top songs, how much music (true counts only), your decades, record speed and musical age, side A and side B, and a record label with your top five. The label is shared as a 9:16 or 1:1 picture, or as a short video of the record turning (MP4 where the browser records it, else WebM), in the look you choose and keep (light or dark, six colours). Each service makes its own Hopback; one without plays shows "Most present artists". `/tools/wrapped` redirects, and `/api/v1/wrapped`, `trackhop wrapped` and the MCP tools `get_wrapped` and `make_wrapped` still answer for this release as deprecated aliases.
- **Vinyl is the default style**: the old default look is gone, and a page or a script that asks for it gets Vinyl; Classic, Satin aluminium and Walnut stay in Settings.
- **Split** in New playlist from…: by artist, album or songs you pick into two to five named parts (the rest in one more part, or left in the original), or a new playlist every N songs, with a live summary and a before/after preview. Sort takes a second key, and Group brings an artist's or an album's songs together. The same in the API (`op: "split"`, `parts`, `rest`, `then`, `group`, `preview`) and the CLI.
- **Statistics** (Tools › Statistics): your syncs over 7, 30, 90 or 365 days (runs, ended well, songs added and removed, not found), from a run history kept in the data folder (`run-history.json`); also in the API, the CLI and MCP. `/api/v1/metrics` uses the same numbers.
- **Grafana**: `packaging/grafana` has a ready dashboard for `/api/v1/metrics` and a Compose file with Prometheus and Grafana.
- **Docker updates with one click**: an optional updater beside Trackhop (`packaging/autoupdate`; the Docker socket never goes into Trackhop's container) installs a new version at night, or when you press Settings › Updates › Update now; also `POST /api/v1/updates/now` and the CLI.
- **Send to Lidarr** (preview): Missing on my server can add the albums of the missing songs to your own Lidarr, by hand or after each sync, with "Show what would be sent" first; songs found only in Spotify playlists are left out. Off until you save your Lidarr's address and API key; also in the API, the CLI and MCP.
- **Tools page** in six groups, one line per tile, the group headings as buttons.
- **Playlist descriptions**: Settings can add "Synced with Trackhop" to the descriptions of the playlists a sync writes, and remove the sentence from your playlists again (`descriptionSignature` in the API, `trackhop signature`). "Check now" in Settings › Updates is also `POST /api/v1/updates/check`.
- **Blocklist and AI-music filter per sync**: each sync follows the settings, always filters or never does.
- **Kodi** and **1001 Albums Generator** (preview): two new connectors.
- **AI playlists** keep at most two songs per artist and never put the same artist twice in a row.
- **Refused songs**: songs a service refused when added are counted as rejected, apart from not found and "already there".
- **Fixes**: two-way Liked songs (a lookup failing for one song holds back only that song; a song the service stops listing is not unliked); Last.fm without Pro reads the library's top tracks again; a Discogs record bought while Discogs asks to slow down still comes off the wantlist; Qobuz liked songs; your own server's songs whose ids change after a rescan, and a song matched before stays matched when its source id changes; artist credits are written back as the file had them ("AC/DC", "Simon & Garfunkel"); a redirect to another address never carries your credentials, while http to https on the same host keeps them (Jellyfin and Emby with Require HTTPS).

## 2.3.12

- **Beat Saber**: a BeatLeader profile link that ends in the player's alias (`beatleader.com/u/name`) connects; it was refused unless it ended in the numeric id (#180).
- **A link pasted for the wrong source** (a SoundCloud link in "Playlist file (link)") says which source to pick, or that this edition can't read that service's links, instead of "Not a link to a public playlist" (#163).

## 2.3.11

- **Spotify (and other https-only sign-ins) on a home server**: register `https://trackhop.org/oauth-return` once; after the sign-in the browser is sent back to the address you opened Trackhop at, so a plain LAN address works and a wrong `SONGPORT_URL` no longer matters. The setup page says where the address comes from (#168).
- **Keep source order**: a source whose order alone changed is aligned on the next run (#169).
- **Tools**: a grid of compact tiles with line icons, a filter box, a Most used row and foldable groups (Move, Records & concerts, Stats, Discover, Make, Clean up…).
- Shared playlists: a neutral hint in the name field.

## 2.3.10

- **New look**: the pages wear the 2.3 identity (icon and wordmark in the header, new home-screen and tray icons); the Docker server is out of beta like Desktop.
- **Missing on my server › Also save to a folder**: one click uses Trackhop's data folder (no Docker volume to add); a folder Docker does not see says which compose line to add; after Save the page lists the files written.
- **Lidarr list**: artists are looked up on MusicBrainz in the background, so the folder's `trackhop-missing-lidarr.json` and the download fill in over a few minutes instead of staying empty; the download answers at once with the artists known so far.

## 2.3.9

- **Last.fm**: the loved list is read whole (up to 200 pages, 10,000 tracks; it stopped at 20 pages, so loves beyond the first 1,000 looked missing and were sent again) (#134).

## 2.3.8

- **Last.fm**: songs are matched from their own page (`/music/<artist>/_/<title>`, canonical link) before the search page; the search page is read from any track links; a failed search leaves the rest for the next run instead of failing the sync; a 406 makes the next 6 hours start in the hidden page (Android) (#134).

## 2.3.7

- **Last.fm**: a 406 "Rate Limited" from the website slows requests down (3 s apart, growing pauses) instead of stopping; every failed web answer is logged with what the site said; the love POST sends browser headers; an unconfirmed love is retried once and the rest of the block goes on (#134).

## 2.3.6

- **Last.fm**: with a refused (non-Pro) key, songs are searched on the website (`/search/tracks`, with the website session), the refusal is remembered instead of asked again for every song, searches and loves are paced about one a second and stop cleanly at a 429 (#134).

## 2.3.5

- **Last.fm**: loved tracks and the other profile pages are read with the website session (its cookies and a browser User-Agent), and the log says what the site answered when a page is not the list (#134).
- **Export**: a playlist exported from a service carries each track's link (Soundiiz JSON, JSPF, XSPF and a `track_url` column in CSV) (#150).

## 2.3.4

- **Last.fm**: the answer "Pro Required" (a key without a Pro subscription) is recognised whatever its error code, so the public pages and the website session take over (#134).

## 2.3.3

- **Last.fm web session**: cookies the site rotates are saved back, a refused write first renews the session silently and retries once, and the session is kept alive every 12 hours; a session that truly ends asks to sign in again (#134).

## 2.3.2

- **Self-hosted servers behind an authenticating proxy** (Pangolin, Cloudflare Access, Authelia…): optional extra HTTP headers for Navidrome/Subsonic, Jellyfin, Emby and Plex, sent only to that server, stored encrypted, never logged; also `PUT /api/v1/services/{id}/headers` and `trackhop headers` (#135).
- **File playlists**: your own patterns read `{composer}`, `{genre}` and `{year}`; iTunes/rekordbox libraries keep genre, composer and year (#92, thanks @raykai).
- **Last.fm**: API keys now need a Last.fm Pro subscription; a refused key is said plainly, and without a working key Trackhop reads your public profile pages (loved, recent, top tracks, read only); loving tracks can use the website's session cookies (#134).

## 2.3.1

- **New sync**: File playlists are always offered as a source, also from "Send to a service", even when File was never added to the services (#138, thanks @carvalho-jefferson for the report).
- **Telegram notifications**: an optional topic id sends them to a topic of a group with topics; "Find my chat id" lists the topics too (#136/#137, thanks @Doggo785).
- **Amazon Music** (web): reading playlists, the playlist list, search and adding songs work again after Amazon changed its web player.

## 2.3.0 — 2026-12-04

- **Tunefind** (unofficial): the songs of a TV episode, season, film or game from its Tunefind link, with Tunefind's store links as exact matches where the destination is Spotify, Apple Music and the like; with your cookies (alpha), the songs you favourited and the new songs of titles you follow, read only.

## 2.2.6

Released with the app's 2.2.7.

- **YouTube Music with your own key**: the key's steps start with Google's Personal mode (project and client in one page, no test users, no publishing, no sign-out every 7 days); the long way is still there, under the quick steps, for Docker opened from another computer. Google's pages open through the account chooser, and the "Open Google's Audience page" link opens the project of your own client.
- **Personal servers**: songs whose titles start with a track number are found; songs not found are searched again after the server rescans its library; band names with "&" stay whole; a playlist emptied because the files moved says so and offers to rebuild it; two addresses (home and away) answer faster, both attempts are logged, and a clear message says when neither answers.
- **Messages**: a lost connection says so (and gives up after two tries when the address can't be found), instead of "the service limits requests"; a Google account without a YouTube channel gets a clear message; Spotify (web) says plainly that it doesn't work on Desktop and Docker for now (Spotify changed its page) and points to Spotify with your own key.
- **Missing on my server from the app**: `POST /api/v1/wanted/import` takes the phone's own missing list ("Send to my Trackhop server", with Coordinate with my server on); entries join the list once each, tagged `app`, and the server's folder is rewritten.
- **App logs on your server**: the app's Log › Send to my server (or after a failed sync, if turned on) sends its cleaned report to `POST /api/v1/device-logs`; Tools › Device logs shows them per phone (view, download, rename, delete) and keeps them 14 days by default (your choice).
- **Fixes**: the Library.xml import leaves out radio streams, cloud-only songs, podcasts and videos and says how many; "Missing on my server" says "Show ticked ones too"; a source track's album reaches the list of missing songs; Saved matches show a multi-sync's name. Thanks to raykai (#102, #103) and Echo-Phyber (#94).

## 2.2.5

Released with the app's 2.2.6.

- **Fixed**: on Navidrome and Subsonic, songs found on a later run stayed at the end of the playlist. "Keep the source's order" now works there too: the Subsonic API has no move, so Trackhop writes the playlist back whole in the source's order. Thanks to raykai (#96).

## 2.2.4

Released with the app's 2.2.5.

- **Fixed**: after a Navidrome, Subsonic, Jellyfin or Plex library was scanned again or re-imported, its songs got new ids and syncs kept adding the old ones, so playlists filled with entries that played nothing. Trackhop now checks the songs it remembers on these servers, searches again the ones that changed and repairs the playlists it wrote. Thanks to raykai (#95).
- **Forget every saved match to a service** at once: on Tools › Saved matches (with "To:" set) and on the service's page; also `DELETE /api/v1/matches?to=<service>`.

## 2.2.3

Released on its own (the app stays at 2.2.4).

- **Fixed**: Files › "Try the patterns" answered "Too large: files up to 20 MB" when a big file (an Apple Music/iTunes library) was already chosen for upload: the button sent the file too. It now sends only the patterns and the line to try. Thanks to raykai (#91).

## 2.2.2

Released with the app's 2.2.3.

- **Signed-in services stay signed in on their own**: twice a day the server renews the session of each signed-in account (the official sign-ins and the web connectors it runs), one after the other, with one line per account in the log. You are asked to sign in again (on your notification channels and on the Notifications page) only when a service really ended a session.
- **Reconnect**: a button on each service's page renews its session now; when that cannot work, the account is signed out and its sign-in opens. Also `POST /api/v1/services/{id}/reconnect` and `trackhop reconnect <service>`.
- **Fixed**: TIDAL and other official sign-ins could sign out by themselves when several syncs renewed the same access at once; renewals now go one at a time per account.
- **Fixed**: Deezer liked songs synced to another service's liked songs keep their order: the newest like ends on top. Thanks to @Doggo785 (#87).

## 2.2.1

Released with the app's 2.2.1.

- **Songs not found, for every service**: Tools › Songs not found lists what your syncs could not find on any service, not only on your own server; export it (CSV, M3U, text, JSON, Lidarr list) or save it as a File playlist to sync anywhere. Also `GET /api/v1/wanted?scope=all&on=<service>`, `POST /api/v1/wanted/file-playlist` and `trackhop wanted --everywhere [--missing-on <service>] [--save-as <name>]`. Missing on my server and the Lidarr link are unchanged.

## 2.2.0

Released with the app's 2.2.

- **Almost everything the app does**: review before adding, To fix, saved schedules, preview, covers, stats, the concert diary, shared playlists, the playlist roast, the YouTube quota and more now have their pages, with the REST API and the command line where it fits.
- **Several syncs at once**: run a group of syncs together from one page, the REST API (`/api/v1/multi`) or `trackhop multi`.
- **Which service?**: a chooser with search (other names work too), your own accounts first and categories.
- **Matching**: better with "feat." guests, remixes, versions ("Taylor's Version"), Deluxe and Remaster editions and names like AC/DC; traditional and simplified Chinese match each other; a source that has not changed is skipped; songs not found are searched again after a month; "Why wasn't it matched?" lists the candidates.
- **YouTube Music**: shows which profile or channel is connected, and warns if your music is on another one.
- **Deezer**: Family plans, choose the profile. The official Deezer sign-in is no longer offered to new users ("Why no Deezer?" explains).
- **ListenBrainz as a target**, **Plex** (five stars as liked songs, "Sounds like" and "Sonic adventure", copy a playlist to a Plex Home user), personal servers with a home and an away address, **Apple Music removals**, a link to a playlist file as a source, a **Soundiiz-compatible JSON** export, **Apprise** notifications, star ratings copied to Subsonic and Navidrome, and Select all / None above long lists.
- **Radio stations and Shazam as services**: each station is a service of its own on the Services page (as many as you like), Shazam one more; a sync uses them as its source, from the page, the REST API (`POST /api/v1/services/radio`, `"source": {"service": "radio@2"}`) or `trackhop services add radio` and `trackhop new radio@2 …`. Radio and Shazam syncs already here move over by themselves.
- **Notifications page**: what was sent to your notification channels, with the channels that took it and a link to the sync, its review or the page it is about (also `GET /api/v1/notifications/history` and `trackhop notifications`).
- **Linux**: the `.deb` also installs on systems without a desktop.
- **Windows**: the `.zip` runs again.

## 2.1.5

- **Linux `.deb` on older systems**: the `.deb` files (PC and ARM) install again on Debian 12, Raspberry Pi OS Bookworm and Ubuntu 22.04; 2.1.4's asked for a package those systems do not have.

## 2.1.4

- **Raspberry Pi and Linux on ARM**: Trackhop Desktop for 64-bit ARM, as a `.deb` and a `.tar.gz` (`-linux-arm64`), for a Raspberry Pi 4 or 5 with a 64-bit system and ARM laptops. The Docker image already ran there.

## 2.1.3

Docker fix.

- **Docker, a new data folder**: when Docker creates the data folder itself (a folder in a compose file, Unraid's appdata, a cloud volume), Trackhop can now write there; before, it could not save anything. The container starts as root only to give that folder to Trackhop's own user, then runs Trackhop as that user, never as root. New `PUID` and `PGID` pick another user, for example `99` and `100` on Unraid.
- **Render**: a "Deploy to Render" button in the README; Trackhop takes Render's address by itself.

## 2.1.2

Fixes, released with the app's 2.1.4.

- **Deezer liked songs**: likes go in at a steady pace, and when Deezer limits them Trackhop waits a little and goes on. The songs it could not add yet are reported as "to add next run" instead of not found, and the next run adds them. An expired session or a lost connection is still an error.

## 2.1.1

Fixes, released with the app's 2.1.2.

- **TIDAL**: search and ISRC results have their artists again, so suggestions show them and matching scores are fair.
- **Sessions renewed by themselves**: Qobuz, Anghami, Gaana and Apple Music renew a refused session from the still valid web session and try again; Deezer tries once more on a refused session. A sign-in no longer clears the site's cookies when it keeps the session read from the page.
- **YouTube Music**: a song refused on add no longer stops the others; the message is plain words, never YouTube's raw answer.

## 2.1.0

Released together with the app's 2.1. Apple Music/iTunes libraries and playlist files of any size, a server that
picks up cleanly after a restart, Saved matches, concert alerts with a calendar to subscribe to, Koel, Gaana,
Apple Music's daily and city charts, rekordbox XML, WPL and ZPL; then matching across alphabets, a richer
diagnostic log and security fixes. Thanks to JPMarcelino (#66), raykai (#67) and ingoau (#68, #69).

- **Libraries and playlist files of any size** (#67): the page's form, the API and `trackhop import` write an upload to the data folder as it arrives and read it a piece at a time, so the space on the disk is the only limit. An Apple Music/iTunes library (or a rekordbox collection) lists its playlists to tick, each becoming a file; the API takes `?playlists=` and `?whole=true`. A file or an upload cut short adds nothing and is said to be incomplete.
- **Interrupted by a restart**: a sync run by hand or a long tool cut short by a restart is said at the next start, with Retry on the page, in the API and in the command line's status; it is never started again by itself. A new playlist filled half way shows in Tools with **Continue**, which adds only the tracks that are missing; *Remove duplicates* cut short puts the song back in its playlist at the next start and says which.
- **Nothing half written**: sign-ins and settings that cannot be read are kept aside (readable by their owner only) and said on every page, a failed save too; copies to the backup folder, lyrics files and the files the command line saves are written whole or not at all. An error in one turn of the minute loop, or in one sync of it, is written in the log and the scheduled syncs go on.
- **Safer syncs**: a source that lists fewer tracks than it counts for the playlist (beyond the few hidden entries services always have) is read again; still short, a sync that removes stops before writing anything and says so. A playlist made by a run whose reply was lost is found and taken, not made a second time.
- **Saved matches**: a page that lists what Trackhop remembers across all syncs (matches, songs not found, ignored), to read and to forget.
- **Concert alerts and a calendar**: alerts for tickets going on sale, presales, and dates moved or called off, for the artists and venues followed, each kind with its switch; a calendar to subscribe to (`.ics`) behind a secret address that can be renewed.
- **Matching across alphabets**: a song listed in Cyrillic, Greek, kana, Hangul, Hebrew or Arabic matches its Latin name when the artist and the length agree; an artist written with consonants alone always goes to the review.
- **rekordbox XML**: a rekordbox collection (*File › Export Collection in xml format*) is read like an Apple Music library, of any size: its playlists are offered to tick, each becomes a file. It is read only: a list of songs has no file locations for rekordbox to load.
- **WPL and ZPL**: Windows Media Player, Groove and Zune playlists are read (by their paths, or by the title, artist and album Zune writes) and written. A file of either kind that was cut short is refused, as the other XML files are.
- **Apple Music daily and city charts**: the Charts source also lists Apple's Daily Top 100 (world and countries) and the cities' Top 25, from the Apple Music API's charts call, where an Apple Music developer token is set (Settings, or `APPLE_DEVELOPER_TOKEN`); without one the list is as before.
- **Koel** (beta): your Koel server as a source and a target, on the Subsonic connector (Koel speaks OpenSubsonic): playlists read and written, favourites as liked songs. Sign in with your Koel email and the Subsonic API key from your Koel profile, not your Koel password.
- **Gaana** (unofficial, alpha): your playlists and favourite songs with the session of a browser signed in to gaana.com, read and written (create, add, remove, rename, delete), matched by ISRC where the source has one; and public Gaana playlists as a source, from their link, with no account.
- **Richer diagnostic log**: counts only, never names, tokens or keys: how many playlists a read listed against the total the service declared, how each run matched its tracks and why the others were not found, the Discover pages' sources and results, the shared playlists' events. The report for asking for help no longer names the people of a shared server.
- **Security**: the text fields of an upload form are capped all together; a name typed at sign-in that is not a user name never reaches the log.

## 2.0.0

Released together with the app's 2.0. Discover from your music (new releases, concerts, setlists, records and
merch, Wrapped from what you really play, followed artists), shared playlists' mailboxes, syncs handed over from
the phone, podcasts, covers on more services and an encrypted full backup; then two-way pairs, favourites and
labels, Lyrion and Mopidy, Missing on my server and more.

- **New releases**: Tools › New releases lists the new albums, EPs and singles of a playlist's artists from Deezer and MusicBrainz, and what is announced; make them a playlist on any service, or a weekly *New releases* sync that keeps every track. `GET /api/v1/releases`, `trackhop releases` and the MCP tool `find_new_releases`; a new notification event tells when a weekly New releases sync found new music.
- **Concerts**: Tools › Concerts lists the upcoming dates of a playlist's artists in a country, from Ticketmaster and MusicBrainz, with ticket-site searches for artists without dates; your own Ticketmaster key in Settings or `TICKETMASTER_API_KEY`. `GET /api/v1/concerts`, `trackhop concerts` and the MCP tool `find_concerts`.
- **Setlists**: Tools › Setlists shows what a playlist's artists played live, from setlist.fm, and saves a setlist as a File playlist to send to any service. It needs your own free setlist.fm key, in Settings or `SETLISTFM_API_KEY`. `GET /api/v1/setlists`, `trackhop setlists` and the MCP tool `find_setlists`.
- **Records and merch**: Tools › Records and merch finds a playlist's artists' CDs, vinyl and cassettes on Discogs, the official sites and shops MusicBrainz links them to, and searches on Bandcamp, Discogs, eBay and the web; plain links. With your own Discogs token (Settings), the copies for sale and the lowest price. `GET /api/v1/records`, `trackhop records` and the MCP tool `find_records`.
- **Wrapped, playlist poster and followed artists**: Tools › Wrapped makes your Wrapped from what you really played (Last.fm, ListenBrainz, your own server's play counts, Spotify, Deezer, TIDAL, YouTube Music) with its card as a PNG; Tools › Playlist poster lists the songs you play most in the cover's colours, to print; Tools › Followed artists tells your notification channels of your artists' new releases, concerts, merch and records, checked every day. Concerts also reads Spotify's tour dates where Spotify (web) is connected. In the API, the `trackhop` command and MCP.
- **Shared playlists' mailboxes**: a group sharing a playlist can meet on your server. The app makes the group's mailbox with your API token and gets the group's key, shown once; that key only reads and writes the signed items of its own group, nothing else on the server, and a new key ends the old one. `GET`/`POST /api/v1/groups`, `GET`/`DELETE /api/v1/groups/{group}`, `POST /api/v1/groups/{group}/key` and `GET`/`POST /api/v1/groups/{group}/items`.
- **Hand-over from the app**: a phone can hand a sync over to your server and bring it back. `POST /api/v1/syncs` takes an `id` of your own, which makes the call safe to repeat: sent again, it answers the sync made the first time.
- **Review choices shared with the app**: `GET`/`POST /api/v1/syncs/{sync}/decisions` give and take in the review's choices (ignored, matched by hand, kept), each with its time; for each track the newest choice wins on both sides.
- **Podcasts**: YouTube Music's followed podcasts as a source; followed podcasts exported as OPML, with their feeds looked up.
- **Playlist covers on more services**: Spotify (web), YouTube Music, TIDAL, YouTube, Jellyfin, Emby and Plex take the source's cover.
- **More of your library**: TIDAL liked tracks, Apple Music favorites and recent plays, ListenBrainz's playlists made for you.
- **Encrypted full backup**: Backup & restore › Your set-up can save the file with the sign-ins (`tokens.json`), client secrets and pasted web cookies, locked with a password (AES-256-GCM, PBKDF2 with 600,000 rounds); restoring one asks its password and whether this server replaces the other device. `POST /api/v1/config/encrypted`, `POST /api/v1/config` with the `X-Backup-Password` header, `trackhop config --encrypted` and `trackhop config import <file> --replaces-device --replace-sign-ins`. A phone's Bridge sessions are not used on a server, and the other way round.
- **Synced lyrics from your server**: Tools › Synced lyrics lists the songs of a connected Navidrome (and other Subsonic servers), Jellyfin, Emby, Plex or Lyrion server without lyrics, looks them up on LRCLIB and shows what it found before anything is written. Jellyfin takes them through its API; for Navidrome, Emby and Plex they are saved as `.lrc` (synced) or `.txt` (plain) next to the audio file, once the server's music folder is mapped to a folder here (mounted read-write on Docker). Nothing is ever replaced. Mopidy has no lyrics. `GET /api/v1/tools/nolyrics`, `POST /api/v1/tools/nolyrics/lookup` and `/save`, `trackhop nolyrics` and the MCP tool `find_songs_without_lyrics`.
- **Two-way pairs on the web page**: make a two-way pair from the page; the pair is turned on or off and deleted as one. A pair can follow removals too: a track removed on one side goes from the other, and removals held back for a check are confirmed from the page. A playlist renamed on either side updates both halves of the pair.
- **Favourites, labels and tags**: star a sync, name a colour as a label, add key/value tags; filter and search by them on the page, and in the API (filters, run a group by tag or label), the `trackhop` command and the MCP tools.
- **No more doubles from two devices**: a set-up brought in from another device keeps its scheduled syncs paused, shown as *Scheduled on* and the device's name; a playlist is read again just before it is written; a track a sync added twice is removed by the next run.
- **MusicBrainz matching for your own server**: Navidrome, Jellyfin, Emby and Plex answer with the file tagged with the source track's recording; the *MusicBrainz tags* report in Tools, the API, the CLI and MCP lists the songs without those tags.
- **Lyrion Music Server and Mopidy** (beta): playlists read, created, filled and mirrored on your own Lyrion or Mopidy server.
- **Missing on my server**: one list of the tracks your syncs to your own server could not find, by album, ticked when you get them, exported as CSV, M3U, text, JSON or a Lidarr Custom List (with a read-only list key). `GET /api/v1/wanted`, `trackhop wanted`, the MCP tool `list_missing_on_server` and the `wanted.added` webhook.
- **Quicker review**: removing a wrong match reads the target playlist only as far as needed, or not at all right after a run.
- **Diagnostics**: a report with a ready GitHub issue, secrets and names left out, which first looks for the same issue on GitHub; from the API, `trackhop diagnostics` and MCP.
- **Crowded schedules on the page**: when many syncs reach one service at once, a card proposes new times to confirm; the same through the API, CLI and MCP; a two-way pair counts once.
- **Safer notification channels**: a channel that comes with a set-up file stays off until you turn it on; saved keys stay with a channel only while its server or webhook address is the same; the ntfy topic is kept as a secret; failures and technical reports leave out webhook addresses, tokens and keys.
- **Official APIs**: Spotify apps in Development Mode find relinked tracks again; YouTube's searches are counted in their own daily allowance; Jellyfin is asked on its current routes first (the older ones as a fallback) and a playlist's order is kept there too; the Deezer texts say new developer apps can no longer be made (an existing one keeps working); Navidrome and other OpenSubsonic servers sign in with an API key; TIDAL lists your own playlists with its current filter.

## 1.9.2

- **TIDAL saved albums and followed artists sync again**: TIDAL's API no longer has the collection paths Trackhop used (reads and writes answered "Resource not found"); they now go through its new saved-albums and followed-artists resources.
- **Better matching of numbered parts and remastered titles** (#57): a bare number after a title is its part when the other title names one ("Magnetic Fields III" is Part 3, never Part 2), another part is never matched nor proposed; more remaster forms leave the search ("Digital Remaster", "24-bit", "Remasterizado"); an album named "A / B" matches either name; Jellyfin and Emby also search the artist's own songs when no title is close.

## 1.9.1

- **Better matching on your own media servers** (#57): Jellyfin, Emby, Plex and Navidrome/Subsonic also search the bare title (without "Pt. 4", subtitles or "- Remastered", with and without accents) when the first answers bring only other songs; dotted initials are one word ("U.S.A" is "USA"); tracks missed before an update to matching are searched again on the next run instead of staying "not found" for a week. Different parts of a piece are still never matched to each other.

## 1.9.0

- **Files your way** (#49): artist and album read from file names and folders ("Artist - Album - Title", phone library paths), or from your own patterns (templates or `re:`) with a Try button; tick files to delete them or download them as a .zip; *Send to a service* on each File playlist.
- **Last.fm loved tracks as a target** (#51): sign in with the password too and Trackhop loves and unloves tracks; only the session key is kept.
- **Anghami signs in with Google** (#53); *Start over* resets a web sign-in.
- **Qobuz** (#56): a read the site refuses is asked again after 15 s and 45 s, and calls are paced across syncs; the error says what happened.
- **Matching** (#57): "Pt. 4", "Part IV" and "Part 4" are one title; different part numbers are different pieces; Jellyfin also searches by the bare title.
- **Gentler with busy services**: a service that refuses a burst of searches is asked more slowly; Apple Music gets the songs again when a new playlist is not visible yet.
- **Support**: a small menu at the top and in the footer to choose Ko-fi or GitHub Sponsors.
- **The API does what the page does**: syncs made, changed (timing, removals, colour), deleted, moved, stopped, paused and resumed; a preview of what a run would do; every run, page by page, with its tracks and notes; a run's review from a script (ignore, keep, discard, pick, replace, restore); File playlists deleted or zipped, and the name patterns for imported files (#49) read, set and tried; a set-up brought back in (with a dry run first); notification channels added, changed and removed; the settings; a search on a service; tracks found on another service; duplicates found and removed; a playlist exported as a file; your numbers; the background tasks. Every call is described in `/api/v1/openapi.json`.
- **Webhook events**: `sync.started` and `sync.failed` next to `sync.finished` and `backup.finished`, chosen in Tools › API.
- **The `trackhop` command** has a command for each of them (`new`, `edit`, `delete`, `move`, `stop`, `preview`, `runs`, `report`, `review`, `search`, `convert`, `duplicates`, `export`, `patterns`, `config import`, `notify add`, `webhook`, `settings`, `stats`…), `trackhop help <command>`, and Tab completion for bash, zsh and fish (`trackhop completion`). The MCP server offers the same to AI assistants.

## 1.8.1

- **YouTube Music channel** (#41): on the YouTube Music service page, choose which channel the account acts as, its own or a brand account under it; syncs, playlists and likes then use that channel.

## 1.8.0

- **More than one account per service** (#48): on the Services page, *Add another account* for Spotify, YouTube, TIDAL and Deezer (official), Navidrome/Subsonic, Jellyfin, Emby, Plex, Last.fm, ListenBrainz, and the pasted-cookie connectors (YouTube Music, Spotify web, Deezer web, Qobuz, Anghami, LiveOne), each with its own sign-in, name and caches. Two Jellyfin servers can sync with each other. An extra account a sync uses can't be removed. `GET /api/v1/services` adds `serviceId` and `slot`.
- **Jellyfin Quick Connect** on the web page: enter the server address, approve the code from a device already signed in (#45).
- Between two accounts of the same streaming service, tracks are copied as they are, with no search.
- **Weekly on a chosen day**: a weekly sync runs on the day ticked (today if none); older weekly syncs keep the day they last ran on.
- **Order of the syncs**: ↑ ↓ on each card and a position field on the sync's page; Run all follows the order.
- **Any colour** for a sync (the last swatch), shown on its card.
- An add to a playlist answered with a server error is not sent again (the next run adds only what is missing; idea from #42).
- Two people of a multi-user server no longer share the Spotify (web) player page in memory.

## 1.7.1

- **Spotify**: with your own developer key, searches go one at a time and spaced, so a first big sync no longer gets the key blocked for a day; when Spotify still asks for a pause of hours, the sync stops at once and says until when. Playlists Spotify makes (daylist, Discover Weekly…) are never written to. With the browser sign-in, liked songs can keep the source's order.
- **YouTube Music**: searches are asked again with your session when YouTube shows visitors no results.
- **Exact recordings found far more often**: the lookup of a song's ISRC (and Deezer search) no longer uses Deezer's artist filter, which answers nothing.
- **Apple Music**: an empty library playlist is read as empty instead of failing the run; when Apple refuses searches for a while, the sync stops with a clear message saying it is Apple's limit and when to try again.
- Review: a song's link pasted on an album or artist row finds its album or artist.
- A sync's colour changed before its first run is no longer reset when that run ends.

## 1.7.0

- **Keep every track (archive)**: a sync whose target only grows, for playlists that change by themselves (Discover Weekly, daylist, charts). The sync forms ask what to do when the source changes: only add, copy the latest version, or keep every track. API `archive` and `followsChanges` fields; `trackhop show` says it.
- Syncs between two playlists of the same account (for example Discover Weekly into a playlist of yours) take the tracks as they are, with no search.
- TIDAL: tracks listed without their artists are asked for again with them.

## 1.6.0

- **Playlist generator with no AI key**: from artists you pick or one of your playlists, with ListenBrainz/MusicBrainz data (Deezer's public catalogue fills in an artist's top tracks). Tools › AI playlists.

- Spotify liked songs keep the source's order (saved one a second; a big first sync says it will be slow).
- YouTube (Google API): an add refused with "operation aborted" is tried again.

## 1.5.0

- **Qobuz** (alpha, unofficial): your playlists and favourite tracks, read and written, through play.qobuz.com's own web player; paste a request of a signed-in browser. [How](https://trackhop.org/guide/docker#qobuz-unofficial)

## 1.4.0

- **Charts as a source**: Apple Music's Top 100 of a country and Deezer's charts (by country and worldwide), from their public feeds, no account: a sync keeps a playlist of yours up to date as the chart changes.
- **TikTok "original sound"**: when a video's page names no song, Trackhop listens to the sound and often finds the song in it (an audio signature, as SongRec does; not in the Microsoft Store build).

- **Notifications** (Settings › Notifications): Telegram, ntfy, Gotify, Discord, Slack, Matrix and Pushover, any number at once, each with its events (changes, a failed sync or an expired sign-in, tracks to review, removals waiting) and a *Send test* button; tokens masked and kept out of the set-up file; `trackhop notify` and `/api/v1/notifications`. [How](https://trackhop.org/guide/docker#notifications)
- Spotify: Liked Songs, saved albums, followed artists and podcasts written through Spotify's new library address (the old one is closed to personal apps since February 2026); a target refusing every addition stops the sync with its answer instead of "not found".
- Amazon Music: the region of the account's own store (an amazon.nl account on music.amazon.com).
- A source that renames itself often (a Spotify daylist) no longer renames the sync each time.

## 1.3.0

- **MCP**: an AI assistant (Claude Desktop, Claude Code, any MCP client) can list, run and turn on or off your syncs, read playlists, create them and add or remove tracks: `trackhop mcp` on the same computer, or `/mcp` on the server with the API's token. [How](https://trackhop.org/guide/cli#with-an-ai-assistant-mcp)
- Deezer's own mark next to its name.

## 1.2.0

- A search that fails is no longer counted as "not found": many failures stop the search with the reason, in the log too.
- Spotify searches go at a steady pace: a first sync of many songs into Spotify (from YouTube, with no ISRC) no longer runs into Spotify's half-hour blocks (issue #30).
- Anghami: public playlists from a link, read-only, no account; and Anghami (web), unofficial and alpha: your playlists and liked songs, read and written, with the session of a browser signed in to Anghami.
- A source that renames itself (a Spotify daylist) renames the target too, unless you gave the target a name of your own; a new cover is copied too, where the target takes covers (Spotify) (issue #32).
- YouTube (Google API) Liked songs leave out Music videos that are not songs.
- Your own schedules: any interval from an hour to a week, a time of day, the days of the week.
- Emby (beta): your Emby server as a source and a target, like Jellyfin (playlists, favourites).
- "The source changes by itself" next to Mirror removals: for a daylist or Discover Weekly, big removals go through with no confirmation.
- A source playlist's description is copied as plain text (a Spotify daylist's is HTML, which YouTube refused).

## 1.1.0

- **Review several tracks at once**: tick tracks in the review page (or "Tick all"), then keep, remove
  or ignore them together. An uncertain match can now be **removed**: the wrong track leaves the
  playlist (where the service allows removals) and this sync no longer adds the song (issue #26).
- **Songs from TikTok**: paste a TikTok video's link in a review search and its song is found on the
  service, read from the video's public page. A creator's own sound names no song, and the page says
  so. Not in the Microsoft Store build.
- **License**: from this version Trackhop is under the **AGPL-3.0-only** (it was GPL-3.0-only): a
  modified Trackhop server offered to others over a network must offer them its source code too.
  The page footer links to the source code.

## 1.0.0

- **Trackhop Desktop is out of beta**, hence 1.0. The unofficial connectors stay an alpha; the server on Docker
  stays a beta for now.
- **Invitation links** for several people on one server: the admin picks a name and what they may use,
  and sends a link; the person opens it and chooses their own password. A link works once, for 7 days,
  and can be renewed or cancelled. Adding someone with a password chosen by the admin still works.
- **`SONGPORT_USER`**: the user name that goes with `SONGPORT_PASSWORD`. Set, only that name signs in
  (otherwise any name will do, as before); with several people, it is the admin's name instead of `admin`.
- **New-version notice**: it now sees the server's releases (0.8.0 missed them, being marked as pre-releases on GitHub).

## 0.8.0

- **Syncs writing to the same playlist** run one after the other, and skip removals there (each would
  take away what the other adds); a warning when saving a duplicate sync or a shared playlist with mirror on.
- **TIDAL** is out of beta.
- **LiveOne (web)**, unofficial and alpha: signed in with the web player's refresh token, pasted
  once; a free account's presets as liked songs (read and add), search. Not in the Microsoft Store build.
- **Home page side column** on a wide screen (not on a phone): tracks added in the last two weeks (chart), the
  numbers, the latest runs and the services in use. On the left by default; in **Settings › Home page**
  on the right or hidden, and which cards to show.
- **Radio syncs: Mediaset stations** (Virgin Radio, R101, Radio 105) send title and artist as a
  "~" record: they are now read as songs, and the card shows "Artist - Title".
- **Settings**: a new tab with the page's look (the system's, light or dark, kept for each person)
  and **updates**: a line under the header when a new version is out, with how to update. Twice a
  day at most Trackhop asks GitHub's public API; off in Settings or with `SONGPORT_UPDATE_CHECK=false`,
  and not done where the Microsoft Store, Flathub, Homebrew, Scoop or Chocolatey update Trackhop.
- **Lyrics: LRCLIB busy is waited out.** When LRCLIB answers "busy", Trackhop waits a few seconds
  and asks again before counting the file as not found for a week.

## 0.7.0

- **Lyrics for your music library** (Docker only): mount the music folder, set `SONGPORT_MUSIC`, and
  Tools › Lyrics saves the lyrics of each file next to it (`.lrc` synced, `.txt` plain) from LRCLIB,
  where Navidrome, Jellyfin and Plex show them. Nothing is overwritten; a weekly pass for new files;
  `GET`/`POST /api/v1/lyrics`.
- **Fewer tracks not found**: before searching, titles also lose credits ("(with X)", "(con X)",
  "(prod. X)"), localised remaster notes and "- <Album> Version"; "Don't" is searched as one word; an
  artist field holding several names is also searched by the first one; ListenBrainz tries the title
  without its decorations.
- **Navidrome/Subsonic, Jellyfin, Plex and Last.fm are out of beta**, used against real servers and
  accounts.
- The guide, the links in the page and the release notes point to the new site, **trackhop.org**.

## 0.6.3

- **ListenBrainz works as a target again**: its track lookup now wants the user token (and a new path),
  so every search failed; it sends the token, and when two syncs spend the rate-limit window together
  it waits for the window instead of ending in "429".
- **TIDAL**: saved albums and followed artists get the access they need (collection scopes), and the
  setup steps say which scopes to tick on developer.tidal.com, where a new app has them all off.
- **Last.fm** lists are named as on Last.fm ("Loved tracks"), with a new one: the most played tracks
  of the last month.
- **A source read empty** (no loved tracks yet, an emptied playlist) is said on the sync's card
  instead of a silent +0.
- **Jellyfin** users without a password can sign in.
- A connection dropped during the TLS handshake ("connection closed") is waited out and tried again.

## 0.6.2

- **A target read in part no longer makes a sync write everything again**: when a service lists far
  fewer tracks than the last run left on the target (under half, from 20 tracks: YouTube Music once
  sent a few songs of a Liked music of thousands), the target is read again and, still that small,
  the run stops before writing anything, with both counts in the error. If the playlist really was
  emptied, **Sync anyway** on the sync's card runs it once regardless; scheduled runs never do.
- **YouTube Music**: a playlist listing under half of the song count in its own header is refused
  instead of taken as the whole.

## 0.6.1

- **What each person may use**, on a server shared by several people: in **Users** the admin ticks,
  for each person, co-admin (manages the others), the unofficial connectors, radio syncs, folders on
  the server and the API with the command line. A new person gets everything but co-admin, and so do
  the people added with 0.6.0. Each person sees theirs under their name.
  [How](https://trackhop.org/guide/docker#several-people-on-one-server).
- **A forgotten password**: the Users page sets a new one for anyone (*Forgot the password?*), and
  says where the admin's own is (`SONGPORT_PASSWORD` in the container's settings).
- Trackhop Desktop: no changes.

## 0.6.0

- **Several people on one server** (Docker): with `SONGPORT_MULTIUSER=true` each person signs in
  with their own user name and password and has a Trackhop of their own, with their own services,
  syncs, files, backups and log; nobody sees the others'. The admin (`admin`, with
  `SONGPORT_PASSWORD`) adds and removes people in **Users** and keeps what the server had before.
  A real sign-in page with a sign-out, scheduled syncs for everyone, `trackhop --user <name>` on the
  command line, an API token per person. Without the setting nothing changes.
  [How](https://trackhop.org/guide/docker#several-people-on-one-server).
- Trackhop Desktop: no changes.

## 0.5.6

- **NetEase Cloud Music and QQ Music as sources**: a public playlist link of 网易云音乐 or QQ音乐 as
  the source of a sync, read-only and with no Chinese account, like SoundCloud's links. Not in the
  Microsoft Store build, which carries official connectors only.
  [How](https://trackhop.org/guide/netease-qq-music).

## 0.5.5

- **On the phone, as an app**: the server's page can be added to the home screen and opens full
  screen, like an app (a PWA: manifest, icons, a service worker that keeps nothing and says so when
  the server cannot be reached). [How](https://trackhop.org/guide/docker#on-your-phone-as-an-app).
- **Fixed**: a radio sync could find its playlist empty when a new song was being saved at the
  same moment, and add nothing that run. Playlist files are now written whole and swapped in.

## 0.5.4

- **The `trackhop` command**: run syncs (`trackhop run --all --wait`), read their results, list
  playlists, add and remove tracks, import playlist files, back up, from a terminal, cron or Task
  Scheduler. It talks to the Trackhop running on the same computer or in the same container with
  nothing to set up (a key Trackhop leaves in its data folder, accepted from this machine only),
  or to a server elsewhere with its API token. Desktop: `trackhop-cli` (`trackhop` with Scoop and
  Chocolatey); Docker: `docker exec trackhop trackhop …`. [The guide](https://trackhop.org/guide/cli).
- **macOS**: Trackhop Desktop for Apple silicon and Intel Macs, as a `.dmg`. Not signed by Apple:
  the first time, *System Settings › Privacy & Security › Open Anyway*. On the Mac its pages open in
  the browser, with its icon in the menu bar.
- **Linux: a Flatpak** among the release's files (`Trackhop-Desktop-v<version>-linux.flatpak`),
  built from source as Flathub would: `flatpak install --user` it. Its data lives in
  `~/.var/app/io.github.xlollx.Trackhop/data/trackhop`, apart from the .deb's and the tar.gz's.

## 0.5.3

- **Microsoft Store**: the package for the Store (the release's `.msix`) is built with the Store's
  identity, "Trackhop Desktop". Inside it, Desktop offers only the official connections, the
  personal servers, Last.fm, ListenBrainz and files (store rules, as for the app on Google Play), and
  starting with the computer is Windows' own switch (Settings › Apps › Startup) instead of the
  tray's. The installer, the ZIP, Linux and Docker are unchanged.

## 0.5.2

- **Finding a radio by name** works again when the station directory's usual servers are down:
  Trackhop asks radio-browser.info's live servers first instead of four fixed ones (two of which no
  longer exist), and when none answers it says so plainly and suggests pasting the stream.

## 0.5.1

- **Shazam syncs**: every song you Shazam, in a playlist of your choice on any service. Shazam keeps
  your Shazams in a "My Shazam Tracks" playlist on Spotify once you connect it in Shazam's settings;
  New Shazam sync (on the home page) finds that playlist on your connected Spotify, or says how to
  turn it on, and syncs it every hour. Its card wears Shazam's mark, and the API's syncs say
  `"shazam": true`.

## 0.5.0

- **Radio syncs**: Trackhop listens to an internet radio on the days and in the hours you choose
  and saves the songs it plays to a playlist on any service. Find the station by name (the
  radio-browser.info directory) or paste its stream; the songs are read from the titles the
  station sends (Icecast/Shoutcast), the audio is never kept; announcements, adverts and news are
  left out. Its card wears a radio and shows what is on air. On the home page: New radio sync.

## 0.4.3

- **Playlists and tracks through the API**: a connected service's playlists and their tracks;
  create, rename and delete playlists; add tracks by title and artist, by a link from any service
  or by id (searched and matched as a sync does, already-present ones skipped); remove tracks by id
  or by title and artist.

## 0.4.2

- **More API calls**: Prometheus metrics (`/api/v1/metrics`, for Grafana), turn a sync on or off,
  start a full backup and follow it, download the set-up as a .trackhop file, push a playlist file
  in the body. The webhook also announces finished backups (`backup.finished`).

## 0.4.1

- **Trackhop Desktop is now a beta** too, like the server on Docker. The unofficial connectors stay an
  alpha.

## 0.4.0

- **The server on Docker is now a beta**: it has run scheduled syncs for days without trouble.
  Trackhop Desktop, newer, stays an alpha; the unofficial connectors too.
- **Backup & restore** in one place (Tools): your whole set-up (syncs, services added, matches you
  chose, ignored tracks, settings, File playlists; never sign-ins) saved to a .trackhop file and
  restored here or in the app (1.3.9) or the other Trackhop; the playlists backed up now or on a
  schedule; the backup folder also gets the set-up of the day.
- **Spotify and Deezer without a key** (unofficial, alpha): through their web players, signed in
  with the cookies of a browser where you are signed in, as YouTube Music already was.

## 0.3.0

- **Trackhop Desktop has its own window**: the pages in a window of their own with Trackhop's icon,
  on the system's web engine (Edge's WebView2 on Windows, WebKitGTK on Linux), no browser tab.
  Closing it leaves Trackhop in the tray, where scheduled syncs keep running; "Open in the browser"
  is in the tray's menu. Links to other sites open in your browser.
- **Playlists** tab: each service's playlists and their tracks; rename, delete, take tracks out; or
  tick several and copy them to another service at once (optionally kept in sync daily).
- **API and webhook** (Tools › API): a token for Home Assistant, n8n or scripts to list the syncs,
  start them and read their runs, and a webhook (HMAC-signed) called when a run ends.
- **Back** at the top of every inner page.
- **Report an issue on GitHub** from the Log page, with the version and the last lines of the log
  filled in.

## 0.2.0

The app's Tools on the page.

- **Full backup**: every playlist and the library of a service (or all of them) as dated File
  playlists, the last 5 versions kept; by hand, or every day or week; optionally copied to a folder.
- **Duplicates**: the tracks a playlist has more than once, and the extra copies removed.
- **Unplayable tracks**: the entries a service no longer plays, replaced by a playable version or
  removed, with an undo.
- **AI playlist**: your own AI (free keys from OpenRouter, Groq or Gemini, or a local model with
  Ollama, no key at all) writes a playlist from a description; Trackhop creates it on a service or
  in File.
- **Your numbers**: what the syncs did, as the app's Stats (Tools, or from the home page).
- **Buy me a coffee** in the footer: optional, nothing is unlocked.

## 0.1.0

The first release with its own version, and the first of Trackhop Desktop (alpha).

- **Trackhop Desktop** for Windows (MSI, no administrator needed, or a portable ZIP) and Linux (.deb
  or tar.gz): the engine and its web page as a program, with its own Java runtime, an icon next to
  the clock (open, start with the computer, quit) and nothing reachable from other computers.
- **The app's look**: its colours, cards and pill buttons, the services' marks, the brand beam, the
  syncs' colours (picked in a sync's settings), and **Sync all now** on the home page.
- **Review after a run**, as in the app: tracks not found (take the closest candidate, search by hand
  and pick, or ignore), uncertain matches (keep, or replace), tracks a mirror sync removed (put back).
- **File playlists**: upload a playlist file in any format Trackhop reads; download each one as CSV,
  M3U, XSPF, JSPF or plain text; a sync that writes to File has a **Download CSV** button.
- **Tools › Export a playlist**: any connected service's playlist to those formats, or into File.
- A sync can be renamed.
