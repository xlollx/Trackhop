---
bridge: false
title: Sync playlists from the command line (the trackhop command)
description: Make, run and review playlist syncs, edit playlists and files, and set up notifications from a terminal, a script or a scheduled task, with the trackhop command of Trackhop Desktop and the Docker server. Free and open source.
---

# The `trackhop` command

Trackhop Desktop and the Docker server come with a command line, `trackhop`: start syncs, see how
they went, list playlists, add and remove tracks, from a terminal, a script, a cron job or Windows'
Task Scheduler ([ready-made scripts](api-recipes)). It talks to the Trackhop that is running: on the same computer, or inside the same
container, it needs nothing set up.

```
trackhop syncs                     # every sync, with its last result
trackhop run "Road trip" --wait    # run one and wait for the result
trackhop run --all                 # run every sync that is turned on
trackhop add spotify "Focus" "Bonobo - Kerala" https://music.youtube.com/watch?v=…
```

## Where it is

| Where Trackhop runs | The command |
|---|---|
| Docker | `docker exec trackhop trackhop …` (the container's name, then the command) |
| Windows, Scoop | `trackhop …` |
| Windows, Chocolatey | `trackhop …` |
| Windows, Microsoft Store | `trackhop …` (an app alias; *Settings › Apps › Advanced app settings › App execution aliases* can turn it off) |
| Windows, installer (.msi) | `trackhop-cli …` after choosing **Use trackhop-cli in terminals** in Trackhop's tray menu; otherwise `"%LOCALAPPDATA%\Trackhop\trackhop-cli.exe" …` |
| Windows, portable (.zip) | `trackhop-cli.exe` in the `Trackhop` folder (the same tray menu entry puts it on the PATH) |
| macOS, Homebrew | `trackhop …` |
| macOS, .dmg | `/Applications/Trackhop.app/Contents/MacOS/trackhop-cli …` |
| Linux, .deb | `trackhop …` (also `trackhop-cli`; both in `/usr/bin`) |
| Linux, AUR | `trackhop …` or `trackhop-cli …` |
| Linux, snap | `trackhop.cli …` (the snap's own command; `snap alias trackhop.cli trackhop-cli` makes it `trackhop-cli`) |
| Linux, Flatpak | `flatpak run --command=trackhop-cli io.github.xlollx.Trackhop …` (add `alias trackhop='flatpak run --command=trackhop-cli io.github.xlollx.Trackhop'` to `~/.bashrc` to type `trackhop`) |
| Linux, .tar.gz | `Trackhop/bin/trackhop-cli` where you unpacked it; `sudo ln -s "$PWD/Trackhop/bin/trackhop-cli" /usr/local/bin/trackhop` puts it on the PATH |

On Windows the program itself is `Trackhop.exe`, so with the installer or the portable version the command is
`trackhop-cli`. To type just `trackhop`, add an alias: in PowerShell, `Set-Alias trackhop "$env:LOCALAPPDATA\Trackhop\trackhop-cli.exe"`
in your profile; in bash, `alias trackhop=/opt/trackhop/bin/trackhop-cli` in `~/.bashrc`.

Trackhop has to be running: Desktop next to the clock, or the container. The command finds it
through a key Trackhop makes at each start and leaves in its data folder (`cli.json`, readable by
your user only), accepted from this computer only. When Trackhop is not running, the command says so.

On a server shared by [several people](docker#several-people-on-one-server), `--user NAME` (or
`TRACKHOP_USER`) picks whose Trackhop: `docker exec trackhop trackhop --user anna run --all`.
Without it, the admin's.

## Commands

**Syncs**

| Command | What it does |
|---|---|
| `trackhop syncs` (or `trackhop list`) | Every sync: its route, schedule, label and tags, last run and result, next run. `--tag genre=metal` lists only the syncs with that tag (`--tag genre`: that key, whatever its value; given twice, both are wanted), `--label Gym` those wearing a label, `--favorite` the starred ones. |
| `trackhop show <sync>` | One sync, with its last runs. |
| `trackhop run <sync>…` | Starts these syncs. `--wait` waits until they end and prints the result; `--anyway` runs one that stopped because its destination looked much smaller than before (you say the smaller one is right); `--confirm-removals` makes the removals a run held back, this once (see them first with `trackhop preview <sync>`; a scheduled run never makes them); `--retry-not-found` searches again the tracks the last run did not find (a track not found is otherwise not searched again for a month: use it after your server rescanned its library). |
| `trackhop run --all` | Starts every sync that is turned on (with `--wait` too). |
| `trackhop run --tag genre=metal` | Starts a group: the syncs with that tag that are turned on (with `--wait` too). `--label Gym` and `--favorite` choose the group the same way. |
| `trackhop new <service> <playlist> <service> [<playlist>]` | Makes a sync from a playlist (or a link to a public one) to a playlist; without the second playlist, a new one is made at the first run. Options below. |
| `trackhop edit <sync> [options]` | Changes a sync: only what you name. |
| `trackhop sync-profiles` | The profiles for syncs: options with a name ([what they are](organise-syncs#profiles-the-same-options-for-many-syncs)). `sync-profiles show <profile>` one of them; `sync-profiles rm <profile>` deletes it, and no sync changes. |
| `trackhop sync-profiles add <name> [options]` | Saves one, with the options of `edit`, or those of a sync you have: `--from-sync <sync>`. `sync-profiles edit <profile> [options]` changes it (`--leave <option>` takes one out). |
| `trackhop sync-profiles apply <profile> <sync> [<sync>…]` | Copies its options onto those syncs. `--dry-run` only says what would change and on how many. Syncs that would start removing songs are named and their removals left out, unless `--allow-removals`. `trackhop new … --profile <profile>` starts a new sync from it. |
| `trackhop enable <sync>`, `trackhop disable <sync>` | Turns a sync's schedule on or off. |
| `trackhop continue <sync> on` (or `off`) | A sync stopped by a service's daily limit goes on by itself a few minutes after the limit renews, every day until the copy is done. `off` keeps it waiting for you. |
| `trackhop delete <sync>` | Deletes a sync (its whole name, or its id); its playlists stay as they are. A piece of a name deletes nothing and says what to type (`--yes`: delete the one it finds). |
| `trackhop move <sync> <position>` | Moves it in the list (the order of *Sync all* and of the widgets): a number from 1, or `up`, `down`, `top`, `bottom`. |
| `trackhop stop <sync>`, `pause`, `resume` | Stops, pauses or resumes a sync that is running. |
| `trackhop stop --all` | Stops every sync: the ones at work, and the ones that wait for their place, which do not start. |
| `trackhop pause --all`, `trackhop resume --all` | Holds every sync where it is, or lets them go on. A sync its schedule starts later is not held. |
| `trackhop crowded` | Whether many syncs reach one service at about the same time (the service can turn some of them away). |
| `trackhop spread` | New times for those syncs, each a little after the one before; shown only, saved with `--apply`. |
| `trackhop multi` | The multi syncs (one playlist on several services, copied from one or all kept equal): route, timing, last run. `trackhop multi show <multi>` adds each playlist's way, songs and id. |
| `trackhop multi run <multi>` | Runs a multi sync, as one run: the changes of the playlists that update the others first, then every playlist gets them, up to three at once (`--wait` until it ends). |
| `trackhop multi stop <multi>` | Stops its run whole: the playlists at work stop, the ones that wait do not start. What is written stays, and the next run goes on as usual. |
| `trackhop multi pause <multi>`, `trackhop multi resume <multi>` | Holds its run whole, the playlists at work and the ones that come after, or lets it go on. |
| `trackhop multi add-target <multi> <service> [<playlist>]` | Adds a playlist: one of yours, or a new one named after the multi sync. `--way` says what happens when you change something in it: `two_way` (it reaches all the others), `keep` (it stays only there, the default) or `exact` (it goes back like the others). An exact copy of a playlist that exists keeps the songs only it has until you confirm: `--yes` says they may go. |
| `trackhop multi remove-target <multi> <target>` | Removes a playlist from the multi sync (its service, or its id from `show`); the playlist stays as it is. |
| `trackhop multi way <multi> <target> exact\|keep\|two_way` | Changes what a playlist does; `--yes` with `exact` as above, also later. |
| `trackhop multi delete <multi>` | Deletes a multi sync and its syncs (its whole name, or its id); every playlist stays as it is. `trackhop delete` refuses a sync that is part of one. |
| `trackhop preview <sync>` | What a run would add, remove, not find and want checked now, changing nothing. |
| `trackhop why <sync> "Artist - Title"` | Why a track was not matched: the closest candidates on the target, each with its score against the sync's threshold and the parts of it (title, artist, length, version, album). |

The options of `new` and `edit`: `--name NAME`; `--schedule manual|hourly|every_6h|daily|weekly` or
`--every MINUTES`; `--at 07:30`; `--days mon,fri` (or `1,5`); `--changes add|mirror|archive` (only
add, also remove what leaves the source, or keep every track ever seen); `--follows` (with mirror:
the source changes by itself, a daylist; `--no-follows` turns it off); `--color teal` or `--color '#12A594'` (`none` takes it off);
`--label Gym` (a label's name or id: the card takes its colour; `none` takes it off); `--tag genre=metal`
(or `--tag kids`, a key alone; as many as you like; on `edit` it adds or changes that tag, and
`--untag genre` takes one off); `--favorite` stars the sync (`edit … --unfavorite` takes the star off);
`--two-way` also makes the reverse sync (marked ↔) between two existing playlists of yours, so what
you add on either side reaches the other, and `--two-way-removals` lets removals travel too
(`edit … --one-way` deletes the reverse sync, `--no-two-way-removals` keeps the pair adding only);
`--copy-ratings` copies the stars of an iTunes library's playlist file to a server that takes them
(`--no-copy-ratings`), and `--copy-computed-ratings` also the stars iTunes derived from the album for
songs you never rated (shown hollow there; `--no-copy-computed-ratings`);
`--blocklist follow|always|never` and `--ai-filter follow|always|never`, this sync's own choice instead of the settings'.
`--edition any|original|deluxe` which edition of an album a new song is taken from when they are the very
same recording, and `--media any|song|video` the same on YouTube for the song or its video (`settings`,
the default: as in Settings); `--follow-description` lets the destination's description follow the source's,
never one you wrote there (`--no-follow-description`).
`trackhop help new` has the matching rules and the rest.

```
trackhop new spotify "Discover Weekly" ytm --name "Discover Weekly" --schedule weekly --days mon --at 08:00 --changes archive
trackhop edit "Road trip" --every 180
trackhop edit "Road trip" --tag mood=gym --favorite
trackhop run --tag mood=gym --wait
trackhop new spotify "Road trip" tidal "Road trip" --two-way
trackhop run "Road trip" --confirm-removals --wait
```

A `<sync>` is its name, the start of its name, or its id. When a name could mean more than one sync,
the command lists them and asks you to say which.

**Runs and review**

| Command | What it does |
|---|---|
| `trackhop runs [<sync>]` | The runs, newest first (`--limit`, `--offset` for more). |
| `trackhop report <run>` | One run: what it added and removed, what it could not find or wants checked, its notes. |
| `trackhop review <sync>` | The newest run with something to review (or `--run ID`): the tracks not found, the matches to check, the tracks removed, numbered, and under them the list's code. `<n>` is a number from the list, or a track's id (from `--json`). The numbers change after every action, so `--list <code>` is recommended: once the list has changed the code is refused and nothing is done, so a command never reaches another song. Without it a number is a row of the list as it is now, and a line on stderr says so. |
| `trackhop review <sync> ignore <n>… [--list <code>]` | Tracks not found, not searched for again (`all` for every one). |
| `trackhop review <sync> keep <n>… [--list <code>]`, `discard <n>… [--list <code>]` | A match to check is right, or wrong (then removed). |
| `trackhop review <sync> pick <n> <track> [--list <code>]` | The track to add for one not found: `"Artist - Title"`, a link, or its id on the destination. |
| `trackhop review <sync> replace <n> <track> [--list <code>]` | The right track for a match to check. |
| `trackhop review <sync> pick <n> <track> <track>… --parts`, also `replace` | The two to four tracks that together are the song, in order, each in quotes. |
| `trackhop review <sync> together <n> [--list <code>]`, `not-together <n>` | A proposal of the list: one song that is several tracks there, or the other way round. Adds them, or never proposes it again. |
| `trackhop review <sync> restore` | Puts back what the run removed. |

The choices made here (ignored, picked, kept) reach the phone too, for a sync the app handed over to
this server or the same sync on both, and the app's reach here: see
[Coordinate with my server](docker#coordinate-with-my-server).

**Services and playlists**

| Command | What it does |
|---|---|
| `trackhop services` | The services you added, and whether they are connected. |
| `trackhop catalog [words] [--category regional]` | Every service you can add, with its category; words also match other names (`trackhop catalog navidrome` finds Subsonic). |
| `trackhop address <service> [<url> \| none]` | A personal server's second address, for away from home: tried when the first one does not answer, the one that worked last first. Without `<url>` it shows both. |
| `trackhop headers <service> ["Name: value" ... \| none]` | A personal server's extra HTTP headers, for a server behind an authenticating proxy (Cloudflare Access, Pangolin, Authelia…): one per argument, replacing the ones before. Without any it shows their names, never their values. |
| `trackhop playlists <service>` | A service's playlists, with their ids. |
| `trackhop tracks <service> <playlist>` | A playlist's tracks. |
| `trackhop add <service> <playlist> <track>…` | Adds tracks. A track is `"Artist - Title"` (searched and matched as a sync does), a link from any service, or its id on that service. Tracks already there are not added again. |
| `trackhop remove <service> <playlist> <track>…` | Removes tracks, named the same way. |
| `trackhop create <service> <name>` | A new playlist. |
| `trackhop search <service> <words>…` | Looks for a track on a service, with how well each result matches. |
| `trackhop convert <service> <track>…` | The same tracks on another service: their ids there, and how sure each match is. |
| `trackhop duplicates <service> <playlist>` | The tracks a playlist has more than once; `--remove` takes the extra copies out (`--wait` to wait for the end). |
| `trackhop chats` | Your Telegram chats used for music ([how](notification-channels#music-in-your-telegram-chat)): how many songs, which syncs take them, what is wrong with one. `chats show <chat>` lists the songs; `chats rm <chat>` stops using it. |
| `trackhop chats set <chat> [--listen on\|off] [--commands on\|off] [--diary <service>:<playlist>]…` | Whether the songs written there are taken, whether `/sync` and `/last` answer, and the playlists whose new songs the bot writes there (`--no-diary`: none). |
| `trackhop chats find --channel <channel>`, `chats add <chat id> --channel <channel>` | A new one, with the bot of a Telegram notification channel you have: the chats that wrote to it, then the one to use. The songs go on with `trackhop new chat <chat> <service>`. |
| `trackhop shared` | The [shared playlists](shared-playlists) this Trackhop is in, with their members. `shared show <group>` prints one's invite and code, `shared leave <group>` leaves it. |
| `trackhop shared create <name> <service> [--playlist ID] [--name NAME]` | Make one of a playlist of yours (none: a new, empty one) and print its invite. It meets on an encrypted ntfy.sh channel, with nothing to set up; `--ntfy SERVER` takes another ntfy server, `--folder PATH` a folder the others see too, `--here` this Trackhop server. |
| `trackhop shared chat <group> <chat>` | Let a Telegram chat (`trackhop chats`) feed the group. |
| `trackhop shared join <link> <service> [--name NAME]` | Join one from its invite, in a new playlist on that service. |
| `trackhop rules` | Your playlists by rules; `rules show <name>` says what one gives now and names the songs that could not be judged; `rules rm <name>` deletes it. |
| `trackhop rules set <name> --from <service>:<playlist>… [--minus <service>:<playlist>]…` | Makes one, or changes it: `--in any\|all`, `--artist`, `--not-artist`, `--genre`, `--year 1980-1989`, `--added-days 30`, `--explicit only\|none\|any`, `--unjudged leave\|keep`, `--order added_new`, `--limit 100`. In a sync its service is `rules`. |
| `trackhop rules recipes` | Ready-made ones for the services you have connected (Discover Weekly less what you have, several playlists in one, the last months' likes…), each with its id and the playlists it asks for; one that cannot be used says why. |
| `trackhop rules make <recipe> [<service>:<playlist>…] [--name <name>]` | Makes one of them. `rules show` then says what it gives. |
| `trackhop rules likes <service> [--name <name>]` | The Liked songs of all your services in a new playlist on that one, by the day you liked them, made now and kept up to date. |
| `trackhop ai-songs <service> [--playlist <playlist>] [--again]` | How many of your songs are by artists on the public list of AI-made music, and which ([more](ai-made-songs)). It only reads; one that was stopped goes on where it was, unless `--again`. `ai-songs show <service>` prints the last look, `ai-songs stop <service>` stops one |
| `trackhop ai-songs remove <service> <number>… --look <mark>\|all [--by-name] [--to <playlist>\|--new <name>] [--yes]` | Takes the numbered songs out of their playlists, or moves them; `--look` is the mark printed under the numbers, which belong to that look only. `all`: those that are sure, with `--by-name` those to check too. Without `--yes` it only says which, and what your syncs would make of it. `ai-songs undo <service>` puts them back, one change at a time; `ai-songs not-ai <artist>`: the list is wrong about this artist |
| `trackhop coverage <service> <other service> [--playlist <playlist>] [--again]` | Before you move: the share of the first one's songs the other one has, an estimate, and which are missing ([more](how-much-of-my-music)). It only reads, at the pace the other service allows; stopped, the same command goes on. `coverage show <service> [<other service>]` prints the last look, `coverage stop <service>` stops one |
| `trackhop playing`, `trackhop playing add <service> <playlist> [--last]` | The song playing now, as your accounts say, and into one of your playlists when that service has it for sure ([more](add-playing-song)). With nothing playing it shows the song played last; `--last` adds that one |
| `trackhop moved copy <server>` | Before you rename, move or convert the files of your own server: a dated copy of its playlists and favourites, kept here ([more](moved-files)). |
| `trackhop moved <server> [--as-of <copy>]` | After it: the songs its lists lost with the files, numbered, each with the same song on the server now. It only reads. `moved show <server>` prints the last look, `moved stop <server>` stops one |
| `trackhop moved put <server> <number>…\|all [--yes]` | Puts them back; `all`: those found for sure. Without `--yes` it only says which. |
| `trackhop where <title, artist>` | Where is this song: in which of your playlists, on every service, with its place in each, other versions told apart, and the playlists that lack it. It looks in what Trackhop has read already and says when. |
| `trackhop where <title, artist> --take-from\|--add-to <service>:<playlist> [--yes]` | Takes it out of that playlist, or adds it: the playlist is read as it is now and what would happen is said; with `--yes` it is done. |
| `trackhop where --read-again [<service>]` | Reads your playlists again for these searches (`--wait` to wait for the end). On YouTube at most a fifth of the day's quota. |
| `trackhop watch` | The playlists you keep an eye on, and the last look at each. `watch add <service> <playlist>` or `watch add <link>`; `watch rm <playlist>`; `watch look` looks now. |
| `trackhop folders` | The folders of playlists [kept in sync](sync-playlists#playlists-in-folders): the last look at each and the playlists that wait for your answer (`folders yes\|no <folder>`). `folders rm <folder>` stops; `folders look` looks now. `trackhop playlists <service> --folders` shows which folder each playlist is in. |
| `trackhop folders add <service> <folder> --to <service>` | Keeps one in sync: each playlist in it, and each one that comes to it later, gets a sync to a new playlist. `--schedule daily`, `--placing folder\|prefix\|none`. |
| `trackhop folders add <link of a profile> --to <service>` | [Follows a public profile](sync-playlists#follow-a-public-profile) the same way: the playlists it lets anyone see, and those made later. `folders show <link>` lists them first. |
| `trackhop newfrom <service> <playlist> merge --with <playlist>… --keep now\|all` | Merges playlists into a new one and keeps it up to date, every day unless `--schedule weekly`, `--every`, `--at` or `--days` say otherwise. `now`: only the songs they have at that moment; `all`: every song stays. |
| `trackhop nolyrics [<service>]` | The songs on your Navidrome, Jellyfin, Emby, Plex or Lyrion server without lyrics. Nothing is changed; to add lyrics from LRCLIB, use Tools › Synced lyrics on the page. |
| `trackhop plex signin [--pick "<server>"] [--service plex@2] [--header "Name: value"]` | Signs in to Plex without the web page: it prints a link to open on any device, waits until you approve Trackhop there, and connects your server. With several servers it asks which; `--pick` names it beforehand (needed in a script, or in `docker exec` without `-it`). |
| `trackhop plex sounds-like "<song>"`, `plex adventure "<from>" "<to>"`, `plex users`, `plex copy "<playlist>" --to <user>` | Plex: songs that sound like one, a sonic adventure from one song to another (both need a Plex Pass server that analysed its music), the users the server is shared with, and a playlist copied into one's library. `--service plex@2` picks another Plex account. |
| `trackhop mbtags [<service>]` | The songs on your Navidrome, Jellyfin, Emby or Plex server without MusicBrainz tags (with them a sync finds the exact recording). Nothing is changed; `<service>` can be left out when only one such server is connected. |
| `trackhop releases <service> <playlist> [--days 7\|30\|90] [--upcoming]` | The new albums, EPs and singles of a playlist's artists (Deezer and MusicBrainz, no account), with the date and a link: released in the last 30 days, or `--days 7` / `90`; `--upcoming` adds what is announced. A first search takes about a second per artist. |
| `trackhop wanted [--format json\|csv\|simple\|m3u\|text\|lidarr] [--albums] [--all] [--sync S] [--service S] [--since 7d]` | The tracks of your playlists missing on your own server (Navidrome, Jellyfin, Emby, Plex, Lyrion, Mopidy), each once, with the syncs that miss them. `--format` prints it as a file (`> list.csv`), `lidarr` as Lidarr's Custom List; `--albums` groups by album, `--all` shows the ticked ones too; `--sync`, `--service` and `--since` (`24h`, `7d`, `2026-11-01`) narrow it. `--everywhere` lists the tracks not found by all your syncs, on any service (`--missing-on spotify`: only those missing there); `--save-as NAME` saves the list as a new File playlist. |
| `trackhop wanted lidarr-send [--dry-run] [--research] [--sync S]` | (preview) Tells your own Lidarr to look for the single or album that holds each missing song, and nothing else (an artist Lidarr does not have is added with none of its albums, one it has is left as it is). Set up first on the page (Tools › Missing on my server › Send to Lidarr) or with `settings set lidarrUrl` and `lidarrApiKey`. `--dry-run` lists what would be sent and changes nothing; `--research` searches again what Lidarr already has monitored and the songs sent before; `--sync` narrows it to one sync. It asks MusicBrainz for about 45 seconds at most: what is left is marked "not done yet", and the same command again goes on. Exit status 1 when Lidarr could not be reached or a song failed. This is new: please check the result in Lidarr and [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose). |
| `trackhop wanted rescan [--wait]` | For the songs you ticked as got: your server reads its files again, then the syncs that missed them run. |
| `trackhop setlists <service> <playlist>` | The latest setlist.fm setlists of a playlist's artists (date, venue, city, number of songs, link); `--json` adds the songs (encores, tapes, covers) and each setlist's tracks, ready to add to a playlist. Asked only now, cached a week. Needs a setlist.fm key: Settings › setlist.fm key, or `SETLISTFM_API_KEY`. |
| `trackhop concerts <service> <playlist> [--country IT]` | The upcoming concerts of a playlist's artists in a country (date, city, venue, link), from Ticketmaster and MusicBrainz; the artists without dates are named (`--json` for their search links). Asked only now, cached a day. Ticketmaster needs a key: Settings › Ticketmaster key, or `TICKETMASTER_API_KEY`. |
| `trackhop records <service> <playlist> [--currency EUR]` | The records (CD, vinyl, cassette) of a playlist's artists from Discogs, and their official site, shop and Bandcamp from MusicBrainz (`--json` for the shop searches too). With the server's Discogs token (Settings › Discogs token), the copies for sale and the lowest price. Plain links; Discogs kept six hours, the links a week. |
| `trackhop plugins [add <id\|address>]` | The [web plugins](web-plugins) installed and the list; `add` shows what one asks for, `plugins allow <token> playlists` installs it, `plugins on\|off\|rm <id>`. The admin's. |
| `trackhop export <service> <playlist> [<file>]` | A playlist as a file: `--format csv`, `m3u`, `xspf`, `jspf`, `wpl`, `zpl`, `txt` or `json` (for Soundiiz) (or from the file's extension); to the screen without `<file>`. |

A `<service>` is its name or id (`spotify`, `tidal`, `subsonic`, `csv` for File…, as `trackhop services`
shows); a `<playlist>` its name or id.

**Discover**

| Command | What it does |
|---|---|
| `trackhop hopback` | The listening services connected and your latest Hopback: top artists and songs, musical age, decades. `hopback list` lists the ones made before, `hopback show <id>` reads one. `trackhop wrapped` still works for one release (deprecated, the old name). |
| `trackhop hopback new [--source lastfm] [--playlists spotify:liked,…] [--period month\|half_year\|year]` | Makes a Hopback from what you played on Last.fm, ListenBrainz, your own server's play counts, Spotify, Deezer, TIDAL or YouTube Music (the best one connected without `--source`), or from the playlists and liked songs of one or more music services (`--source qobuz`, or several split by commas, `--source library:spotify,ytmusic`: the same song on two counts once; `--playlists spotify:liked,spotify:<playlist id>,ytmusic` picks what each library reads: the whole library, `:all` playlists, `:liked` songs or your own playlists by id); kept in your history. |
| `trackhop hopback card <file.png> [<hopback>]` | Saves a Hopback's card (the latest without `<hopback>`) as a PNG image. |
| `trackhop hopback songs [<hopback>]` | The songs kept with a Hopback made from plays, the most played first. |
| `trackhop hopback notice`, `hopback notice on`, `hopback notice off` | Whether you are told once a month, in its first days, that last month's Hopback can be made (the same as `settings set hopbackNotice true\|false`). Off by default. |
| `trackhop hopback left-out`, `hopback leave-out <artist> [<song title>]`, `hopback put-back <entry>` | The songs and artists left out of your Hopback and lifetime stats; one more (without a title, the artist with every song); one back, by the id in the list. Nothing changes on any service. |
| `trackhop hopback playlist [<hopback>] [--to <service>] [--name NAME]` | Makes a new playlist of those songs on a service (`trackhop transfers` says how it went), or a File playlist without `--to`. |
| `trackhop poster <service> <playlist> [--layout classic\|minimal\|bold]` | What a poster of the playlist shows: the songs you play most first (marked `*`), its lineup and its colours; `--json` for everything needed to draw it. The page draws it: **Tools › Playlist poster**. |
| `trackhop followed` | The artists you follow, what each is checked for, the schedule and the latest news. `followed check [--wait]` looks them up now; `followed mute <artist>`, `unmute`; `followed on`, `off`, `daily`, `weekly` set the scheduled look. |
| `trackhop follow <artist> [--kinds releases,concerts,merch,records]` | Follows an artist: their news goes to your notification channels that take New releases. |
| `trackhop unfollow <artist>` | Stops following an artist. |

**Files and backups**

| Command | What it does |
|---|---|
| `trackhop files` | The playlist files of the File service. |
| `trackhop files get <name> [<file>]` | One, in a format (`--format`); to the screen without `<file>`. |
| `trackhop files rm <name>…` | Deletes them. |
| `trackhop files undo <name>` | Takes back the last update from a file (`import --update`). |
| `trackhop files zip <file.zip> [<name>…]` | Several (all without names) in one .zip, in a format. |
| `trackhop songs <file>\|-` | The songs named in a text (a discussion, a chat, an article you copied); `--save-as NAME` keeps the sure ones as a File playlist (`--all`: every one), `--ask-ai` asks your own AI too, which gets the text. `<file>` can also be an exported chat, Telegram Desktop's `result.json` or WhatsApp's `.txt` or `.zip`: its audio files, links and names, in the order of the chat ([how](chat-to-playlist)); never with an AI. |
| `trackhop newpipe <backup.zip> <service> <playlist>…` | Playlists added to a copy of your NewPipe backup, written beside it (`--save-as FILE`). Your backup is not changed: keep it. |
| `trackhop import <file>` | A playlist file into the File service: CSV, M3U, PLS, XSPF, JSPF, WPL/ZPL, iTunes XML, rekordbox XML, JSON or text, of any size (it is read a piece at a time). From a whole Apple Music/iTunes library or a rekordbox collection each of your playlists becomes a file; `--playlists "A,B"` takes only those, `--whole` the library as one file. The backup of InnerTune, OuterTune, Metrolist, ViMusic, RiMusic or NewPipe works the same way, its liked songs included ([more](export-playlist-csv#and-back-in)). |
| `trackhop import <file> --update <name>` | The file's songs in the place of those of a File playlist you have: its syncs, groups and matches go on. `--preview` only shows what would change; a file with none of its songs, or that would take many out, needs `--anyway`. |
| `trackhop patterns` | How track names in imported files are read, and your own patterns ([how they work](export-playlist-csv#and-back-in)). |
| `trackhop patterns set <pattern>…`, `patterns clear` | Your own patterns, tried in order (each in quotes: `'{artist}/{album}/{track} {title}'`), or back to automatic. |
| `trackhop patterns layout <layout>` | `auto`, `artist_title`, `artist_album_title` or `custom`. |
| `trackhop patterns try <line>` | Reads a line or a path from a file with your patterns (or with `--pattern P`, repeated): what is the artist, the album, the title. Saves nothing. |
| `trackhop backup` | Backs up every playlist now (`--wait` to wait for the end). |
| `trackhop news` | What came, went or was swapped in your playlists without you ([more](swapped-songs)). `news mine <notice> <song>` puts your version of a swapped song back, `news fine <notice> [<song>]` leaves it as it is and does not bring it up again. `news yes <notice> [<song>]` and `news no <notice> [<song>]` answer about songs that play again ([more](unplayable-tracks)). `trackhop unplayable weekly on\|off\|now` is the look that finds them, `trackhop unplayable again on\|off` the one for songs that play again. |
| `trackhop timemachine` | The playlists whose earlier versions are known, noted as syncs and backups read them. `timemachine keep 0\|30\|90\|365`: for how many days (0: off, and deletes them). |
| `trackhop timemachine show <service> <playlist> [<version>] [--compare now\|<version>]` | A playlist's versions; one version's songs; with `--compare`, what left and what came since. |
| `trackhop timemachine restore <service> <playlist> <version> missing\|copy\|exact [--seen <seen>]` | The way back: `missing` adds the songs that left, `copy` makes a new private playlist as it was, `exact` makes the playlist itself what it was. `exact` takes songs out: without `--seen` it only lists them, changes nothing, exits with 1 and says what to add (`--wait` to wait for the end, `--pause` to turn off first the scheduled syncs that would undo it). `timemachine forget <service> <playlist>` deletes its versions. |
| `trackhop timemachine before <run>` | What a run's playlist was just before it, and which songs would come back and go; `--restore` lists them and then puts it back. It stops, with exit code 1, when only an older version is left or the copy does not have the whole playlist: `--nearest` goes on all the same (`--pause` and `--wait` as above). The run's id: `trackhop runs --json`. |
| `trackhop config [<file>]` | Your whole set-up as one file, as Backup & restore makes it; to the screen without `<file>`. `--history` adds the past runs. `--encrypted` adds your sign-ins and the webhook, locked with a password it asks for, and `--api-token` the API token. |
| `trackhop reset --yes` | Start from scratch: deletes everything Trackhop keeps on this computer (syncs, history, settings, sign-ins, files, log) and stops it. Without `--yes` it only explains; `--backup <file>` saves the set-up first. From this computer only. [Details](desktop#start-from-scratch) |
| `trackhop config import <file>` | Brings a set-up back in: syncs with the same id are replaced, the others added. `--dry-run` only says what the file holds. |

**Notifications**

| Command | What it does |
|---|---|
| `trackhop notify` | The [notification channels](docker#notifications), their tokens masked. |
| `trackhop notify kinds` | The kinds of channel (Telegram, ntfy, Gotify, Discord, Slack, Matrix, Pushover, Apprise) and their settings. |
| `trackhop notify add <kind> --set key=value…` | Adds a channel: `--name`, `--set` for each setting (`--set topic=trackhop-…`), `--events changes,failed,review,removals`. |
| `trackhop notify edit <channel> …` | Changes one; a token left out keeps its value. |
| `trackhop notify on <channel>`, `off`, `rm` | Turns it on or off, or removes it. |
| `trackhop notify test <channel>` | Sends a test message through a channel, named by its name or id; fails (exit 1) with the service's answer if it did not arrive. |
| `trackhop webhook` | The [webhook](docker#api): its address, whether it is signed, its events. |
| `trackhop webhook set <url>` | Sets it: `--secret S` to sign, `--events sync.started,sync.finished,sync.failed,backup.finished,wanted.added,multi.finished,signin.expired,removals.held,songs.notfound`. |
| `trackhop webhook off` | Turns it off. |

**Other**

| Command | What it does |
|---|---|
| `trackhop status` | Version, syncs, what is running. |
| `trackhop stats` | Your numbers: tracks moved, time saved, busiest route, top artists. |
| `trackhop statistics` | Your syncs over time, as Tools › Statistics: runs that ended well or failed, tracks added and removed, the share not found now, the syncs that fail most, each sync, the last backup. `--days N` (30 unless said, up to 366), `--sync S`. `trackhop statistics runs [<sync>]` lists the run history itself (`--since 7d`, `--limit N`, `--offset N`); `--format csv` gives it as a CSV file, one line a run (`--out FILE` saves it). |
| `trackhop settings`, `settings set <key> <value>` | The settings: `theme` (`system`, `light`, `dark`), `backupSchedule` (`manual`, `daily`, `weekly`), `backupFolder`, `backupKeepDays` (days the copies there are kept; `0`, the default, for ever), `wantedFolder`, `wantedFolderFormats` (`csv,simple_csv,m3u,text,json,lidarr`), `wantedFolderPerSync`, `watchedFolder`, `updatesCheck`, and Send to Lidarr's `lidarrUrl`, `lidarrApiKey` (never shown again: `lidarrApiKeySet` tells whether it is saved; changing `lidarrUrl` removes it), `lidarrQualityProfile`, `lidarrMetadataProfile`, `lidarrRootFolder` and `lidarrAutoSend`. |
| `trackhop update` | Whether a new version is out and whether [one click](docker#update-with-one-click) can install it (Docker, the admin's). `--now` asks the updater beside Trackhop to install it: Trackhop restarts in a moment, and a sync that is running stops. |
| `trackhop tasks`, `trackhop task <id>` | The background tasks (backups, duplicates) and one of them. |
| `trackhop assistants` | (preview) The AI assistants that signed in with OAuth: what each may do, when it was connected and last used. `assistants revoke <assistant>` takes access back (`all`: from every one); `assistants allow <assistant> read,syncs.run` changes what it may do, wider or narrower, with no new sign-in. |
| `trackhop scopes`, `scopes token <scopes>` | (preview) The permissions (`read`, `syncs.run`, `syncs.manage`, `playlists.write`, `settings`); limits the API token to some of them (`all` gives it everything again). |
| `trackhop log` | The server's last log lines (`--lines N`); the admin's only on a shared server. |
| `trackhop play-counts`, `play-counts on`, `play-counts off` | Whether a copy a month of the play counts of your Navidrome, Jellyfin, Emby, Plex and Lyrion is kept here, for [Hopback](hopback)'s month and year, and how many are; turns it on or off (the same as `settings set playHistory true\|false`). On by default. |
| `trackhop play-counts delete --yes` | Deletes the copies kept. They cannot be made again: a server only knows today's total. |
| `trackhop signature`, `signature on`, `signature off` | Whether "Synced with Trackhop" is added as the last line of the description of the playlists Trackhop writes to, and turns it on or off (the same as `settings set descriptionSignature true\|false`). On by default; the line goes after the text already there, once, and never where it would not fit. |
| `trackhop signature remove` | Takes that line off the end of the descriptions it was added to (the rest of each stays) and turns it off. A background task: `--wait` follows it. |
| `trackhop diagnostics` | A report for asking for help: version, system, services, syncs, the last runs and the log, without the keys, addresses and account names it recognizes: read it before you post it. `--since 24h` (or `90m`, `7d`, `2w`), `--names` keeps the names of syncs, playlists and tracks, `--out <file>` saves it. The admin's. |
| `trackhop report` | A GitHub issue made ready from that report (`--title`, `--description`, `--since`, `--names`) and the link that opens it prefilled. Nothing is sent. If the same error is already reported, it says where to comment instead, or to update. (`trackhop report <run>` is one run's result.) |
| `trackhop help [<command>]` | Every command, or all about one (`trackhop review --help` too). |
| `trackhop completion bash\|zsh\|fish` | Tab completion for your shell (below). |
| `trackhop --version` | The version. |

## In scripts

- `--json` prints what the API answers, for `jq` or your own code, with every command.
- Options take their value after a space or an `=` (`--every=180`); after `--`, every word is a
  word, even one that starts with dashes.
- The exit code: `0` done, `1` failed (a sync that ended with an error, a call refused, a sync or
  playlist not found), `2` wrong use, `3` no Trackhop reached, `4` partly done (`run --wait`: some syncs ended well and
  others failed, or a run held its removals back for you to see first).

```
# Every night at 3, in cron: run everything and keep a log.
0 3 * * * docker exec trackhop trackhop run --all --wait >> /var/log/trackhop.log 2>&1
```

## Tab completion

`trackhop completion` prints what your shell needs to complete the commands and options with Tab:

```
trackhop completion bash > /etc/bash_completion.d/trackhop        # bash (or source it from ~/.bashrc)
trackhop completion zsh > "${fpath[1]}/_trackhop"                 # zsh
trackhop completion fish > ~/.config/fish/completions/trackhop.fish
```

## A server elsewhere

To drive a Trackhop server from another computer, make a token on its page (**Tools › API**) and
give the command its address and the token:

```
trackhop --url https://trackhop.example.org --token th_… syncs
```

or set `TRACKHOP_URL` and `TRACKHOP_TOKEN`. The command is the same program as on the server, so
any Trackhop Desktop has it; or call the [API](docker#api) directly.

(preview) The token can be limited to what the command needs: *Read only*, *Run syncs* and more, chosen when
you make it, or later with `trackhop scopes token read,syncs.run`.

## With an AI assistant (MCP)

Trackhop speaks the [Model Context Protocol](https://modelcontextprotocol.io), so an AI assistant
(Claude Desktop, Claude Code, or any other MCP client) can use it on your word: "which of my syncs
failed this week?", "run Road trip and tell me what it couldn't find", "add these five songs to my
Focus playlist on Spotify". The assistant sees what you see in Trackhop and does only what these
tools allow:

| Tool | What it does |
|---|---|
| `status`, `get_stats` | Version, syncs, what is running; your numbers |
| `get_sync_statistics` | Your syncs over time: runs that ended well or failed, tracks added and removed, the share not found, the syncs that fail most, the last backup ("which of my syncs failed most this month?") |
| `list_syncs`, `get_sync` | The syncs, their schedule, labels and tags, and their last results; `list_syncs` can list only those with a tag, a label or a star |
| `run_sync`, `run_all_syncs`, `run_syncs_by_tag` | Run one, all those turned on, or a group: "sync the playlists tagged gym" (by tag, label or star; optionally waiting for the result). `run_sync` can confirm the removals a run held back (`confirm_removals`) |
| `create_sync`, `edit_sync`, `move_sync` | Make a sync, change it (name, timing, removals, matching rules, order, ratings, colour, label, tags, star, two-way), move it in the list |
| `list_sync_profiles`, `save_sync_profile`, `delete_sync_profile`, `apply_sync_profile` | Options with a name, to copy onto one or many syncs: it first says what would change, and what would start removing songs waits for your yes |
| `set_sync_continues` | Whether a sync stopped by a service's daily limit goes on by itself |
| `set_sync_enabled`, `stop_sync`, `pause_sync`, `resume_sync` | Turn a sync's schedule on or off; stop, pause or resume a run |
| `stop_multi_sync`, `stop_all_syncs` | Stop the whole run of a multi sync, or every sync |
| `pause_multi_sync`, `resume_multi_sync`, `pause_all_syncs`, `resume_all_syncs` | Pause the whole run of a multi sync, or every sync, and let it go on |
| `preview_sync` | What a run would do now, changing nothing |
| `list_runs`, `get_run`, `get_review` | The runs, one run's tracks and notes, what it left to review |
| `list_services`, `list_playlists`, `get_playlist_tracks` | Services, playlists, tracks |
| `search_tracks`, `convert_tracks` | Look for a track on a service; find tracks on another service |
| `list_music_chats`, `set_music_chat` | Your Telegram chats used for music, and what each does; a new one is set up on the page |
| `merge_playlists` | Two or more playlists of one service merged into a new one that is made again by itself, every day unless told otherwise |
| `list_playlist_recipes`, `make_playlist_from_recipe` | Ready-made playlists that make themselves ("Discover Weekly without what I already have"), filled in with your playlists |
| `where_is_song` | In which of your playlists a song is, on every service, and which ones lack it |
| `remove_song_from_playlist`, `add_song_where_missing` | Takes that song out of one playlist, or adds it to one; first it says what would happen, then does it when you confirm |
| `list_watched_playlists`, `watch_playlist`, `stop_watching_playlist` | The playlists you keep an eye on: what came and went, once a day |
| `show_profile`, `follow_profile` | The playlists of somebody's public profile, and following it: those made later get their copy too |
| `list_kept_folders`, `keep_folder_in_sync`, `answer_folder_playlists`, `stop_keeping_folder` | Folders of playlists kept in sync: a playlist added to one later gets its sync too |
| `create_playlist`, `add_tracks` | A new playlist; tracks found and added ("Artist - Title", a link, an id) |
| `find_duplicates`, `find_untagged_songs`, `export_playlist` | A playlist's duplicates; the songs on your own server without MusicBrainz tags; a playlist as a file's text |
| `find_new_releases` | The new albums, EPs and singles of a playlist's artists (7, 30 or 90 days, and what is announced) |
| `list_missing_on_server` | The tracks of your playlists missing on your own server, each once ("what should I buy for my Navidrome?"); also as CSV, M3U, text or a Lidarr list |
| `send_missing_to_lidarr` | (preview) Tells your own Lidarr to look for the album or single of each missing song (`dryRun` first: it lists what would be sent and changes nothing). Works once you saved Lidarr's address and key on the page; the assistant never sees the key. This is new: please check the result in Lidarr and [report any problem](https://github.com/xlollx/Trackhop/issues/new/choose). |
| `rescan_my_server` | For the songs ticked as got: your own server reads its files again, then the syncs that missed them run |
| `find_setlists` | The latest setlists of a playlist's artists from setlist.fm, with the songs ready to make one a playlist ("make me a playlist of what Muse played last week") |
| `find_ai_made_songs` | How many songs of your playlists are by artists on the public list of AI-made music, and which ("is there AI music in my playlists?"); it only reads |
| `how_much_of_my_music_is_there` | The share of one service's songs that another one has, and the missing ones ("what would I lose if I moved to TIDAL?"); it only reads |
| `what_is_playing`, `add_playing_song` | The song playing now, as the connected accounts say, and into one of your playlists |
| `find_songs_lost_with_files` | The songs the playlists and favourites of your own server lost because their files were renamed, moved or converted; it only reads |
| `put_back_songs_lost_with_files` | Puts back the ones you say |
| `find_records` | The records and official shops of a playlist's artists, with shop searches ("where can I buy vinyl of the bands in my running playlist?") |
| `find_concerts` | The upcoming concerts of a playlist's artists in a country, with ticket links ("is anyone from my road-trip playlist playing in Italy?") |
| `save_hopback_playlist` | The songs of a Hopback made from plays, as a new playlist on a service (or a File playlist): "put my last month in a playlist on Deezer". |
| `list_left_out_of_hopback`, `leave_out_of_hopback`, `put_back_in_hopback` | The songs and artists left out of your Hopback: "leave the sleep sounds out of my Hopback". |
| `get_hopback`, `make_hopback` | Your Hopback from what you really played ("what did I listen to most this year?"), and a new one from a listening service and a period, or from the libraries of several music services (`playlists`: `spotify`, `spotify:liked`, `spotify:<playlist id>`). The old names `get_wrapped` and `make_wrapped` still answer for one release (deprecated, not listed) |
| `get_playlist_poster` | What a poster of a playlist shows: the songs you play most first, its artists and its colours |
| `list_followed_artists`, `follow_artist`, `check_followed_artists` | The artists you follow and their latest news; follow one ("tell me when Muse announces a concert"); look for news now |
| `list_files`, `get_file_patterns`, `set_file_patterns`, `try_file_patterns` | The File playlists, and how names in imported files are read |
| `get_settings`, `change_setting` | The settings |
| `list_notification_channels`, `test_notification` | The notification channels, and a test message |
| `list_tasks`, `get_task` | The background tasks |
| `get_crowded_syncs`, `spread_syncs` | Many syncs reaching one service at once, and new times for them (saved only with `apply`, after asking you) |
| `get_diagnostics`, `prepare_issue` | The report for asking for help, so the assistant can read the log and explain an error; a GitHub issue made ready for you to send (never sent by Trackhop; an assistant with its own GitHub tool creates it only after you confirm) |
| `backup_playlists` | Back up every playlist now |
| `remove_tracks`, `review_tracks`, `remove_duplicates`, `delete_sync`, `delete_multi_sync`, `delete_files`, `unfollow_artist` | Changes that remove something (marked as destructive: assistants ask before) |

**On the same computer** (Trackhop Desktop, or Docker on this machine), the assistant starts the
command itself, `trackhop mcp`. In Claude Desktop, *Settings › Developer › Edit config*, add:

```json
{
  "mcpServers": {
    "trackhop": { "command": "/opt/trackhop/bin/trackhop-cli", "args": ["mcp"] }
  }
}
```

with the command's path from [the table above](#where-it-is) (on Windows, write the backslashes twice:
`"C:\\Users\\you\\AppData\\Local\\Trackhop\\trackhop-cli.exe"`). For Docker on this machine:
`"command": "docker", "args": ["exec", "-i", "trackhop", "trackhop", "mcp"]`. In Claude Code:
`claude mcp add trackhop -- /opt/trackhop/bin/trackhop-cli mcp`. Trackhop has to be running when the
assistant uses a tool; it can be started after the assistant.

**A server elsewhere**: the server answers MCP at `https://your-server/mcp` (Streamable HTTP).
The easy way for assistants in the cloud (claude.ai and Claude Duet, ChatGPT, Grok, Muse) is to add
that address as a custom connector and sign in on Trackhop's own page, where you choose what the
assistant may do; no token to copy. Step by step: [Use Trackhop from AI agents](ai-agents).
This sign-in is a preview, new: please check what an assistant does, and
[report any problem](https://github.com/xlollx/Trackhop/issues/new/choose). Or send
the API's token from **Tools › API** as `Authorization: Bearer th_…`. In Claude Code:
`claude mcp add --transport http trackhop https://your-server/mcp --header "Authorization: Bearer th_…"`.
Or run the command locally against it: `"args": ["--url", "https://your-server", "--token", "th_…", "mcp"]`.

The token is as good as your password for Trackhop, within what you let it do: give it only to
assistants you trust, and limit it to *Read only* or *Run syncs* when that is all they need. An
assistant sees only the tools it is allowed. Nothing
goes to the assistant unless it calls a tool, and Trackhop sends nothing anywhere by itself.
