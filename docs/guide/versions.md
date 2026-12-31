---
title: Which Trackhop? Versions, plugins and community
description: "Which Trackhop to use: the Android, desktop and Docker versions, what is new in each, and the connector plugins that add more services."
---
# Which Trackhop? Versions, plugins and community

## Which one to choose

- **To move playlists between the big streaming services** without setting anything up, take the
  [GitHub or F-Droid build](https://github.com/xlollx/Trackhop/releases/latest): everything is inside.
- **To sync with your own music server**, with files, or through the services' official APIs, the store
  builds (Google Play, Huawei AppGallery) are enough, if you prefer installing from your phone's store.
- **On a computer or a server that stays on**, take [Trackhop Desktop](desktop) (Windows, macOS, Linux) or
  [Docker](docker).

Trackhop comes in two kinds of builds for phones, with the same code and the same look. What changes
is which services they can reach, and how.

| | GitHub and F-Droid | Stores: Google Play, Huawei AppGallery |
|---|---|---|
| Spotify, YouTube Music, Apple Music, Amazon Music, Deezer, SoundCloud through their web players | **built in**: sign in and go | through the optional Trackhop Bridge plugin |
| Spotify, YouTube Music, Apple Music, TIDAL, iBroadcast through their official APIs | yes | yes |
| Deezer through its official API (only with an app id you already have: Trackhop has none of its own and Deezer no longer creates new ones) | only with your own app id | only with your own app id |
| Navidrome/Subsonic, Koel, Funkwhale, Synology Audio Station (experimental), Jellyfin, Emby, Plex, ListenBrainz, files | yes | yes |
| Last.fm | with your user name | only with your own API key from a Last.fm Pro account |
| SoundCloud public links | yes | through the plugin |
| LiveOne, Anghami, Qobuz (web player), NetEase Cloud Music, QQ Music and JioSaavn links, TikTok | yes | through the plugin |
| Gaana: quick sign-in (experimental) and public links | yes | through the plugin |
| Yandex Music, read only, with a token of your own (experimental, unofficial, not yet tried by us on a real account; [guide](yandex-music)) | yes | no |
| Audiomack: sign-in on its own page (experimental, unofficial: Audiomack has no public API) | yes | through the plugin |
| Browse setlist.fm without a key (Discover › Setlists) | yes | through an optional connector plugin |
| Concerts in Italy: Vivaticket's and TicketOne's dates (unofficial; Discover › Concerts) | yes | through an optional connector plugin |
| Gemini Nano (AI on the phone, no key) | GitHub: yes · F-Droid: no (no Google libraries there) | Play: yes · AppGallery: no |
| Playlists for NewPipe (added to a copy of your NewPipe backup) | yes | no |
| Ads | none | none |
| Updates | GitHub APK: installs its own updates with one tap, or by itself if you turn it on · F-Droid and Obtainium: by those apps | the store |

Huawei phones: [AppGallery](https://appgallery.huawei.com/app/C119677919). Samsung phones: Google Play, GitHub or F-Droid (the Galaxy
Store takes Android apps from companies only).

The official APIs have limits that are not Trackhop's choice: Spotify accepts five users per
developer app unless you register your own (the app guides you, and Spotify requires Premium for
it), YouTube's daily quota is shared by everyone using the same key, Apple Music needs a
developer token and cannot remove tracks that way (the Apple ID sign-in can), Amazon Music has no open API at all.

## Official downloads

Trackhop's official versions are only these: the ones this project publishes or looks after.

- **Android**: [Google Play](https://play.google.com/store/apps/details?id=com.xlollx.songport),
  [Huawei AppGallery](https://appgallery.huawei.com/app/C119677919), [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) and
  the APK on [GitHub](https://github.com/xlollx/Trackhop/releases/latest), which
  [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/xlollx/Trackhop) follows. The
  plugin [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) is on GitHub only.
{% if site.data.iphone_alpha.show %}- **iPhone, alpha**: the .ipa file from [our iPhone page](/ios/), installed from a computer or through SideStore as [our guide](iphone-alpha) says.
{% endif %}- **Windows**: the [Microsoft Store](https://apps.microsoft.com/detail/9PFX74Q2XN9P), the installer and the .zip on
  [GitHub](https://github.com/xlollx/Trackhop/releases?q=server-v&expanded=true), winget (`xlollx.Trackhop`),
  [Chocolatey](https://community.chocolatey.org/packages/trackhop) and [Scoop](https://github.com/xlollx/scoop-bucket).
- **macOS**: the .dmg on [GitHub](https://github.com/xlollx/Trackhop/releases?q=server-v&expanded=true) and
  [Homebrew](https://github.com/xlollx/homebrew-tap).
- **Linux and Raspberry Pi**: the .deb, .tar.gz and Flatpak file on
  [GitHub](https://github.com/xlollx/Trackhop/releases?q=server-v&expanded=true) and the [Snap Store](https://snapcraft.io/trackhop).
- **Mirrors of the GitHub files**: [itch.io](https://xlollx.itch.io/trackhop) and
  [SourceForge](https://sourceforge.net/projects/trackhop/).
- **Docker**: `ghcr.io/xlollx/trackhop` (also under its former name, `ghcr.io/xlollx/songport`) and
  [Docker Hub](https://hub.docker.com/r/xlollx/trackhop), `xlollx/trackhop`. The same image is in the app stores of
  [Umbrel, Unraid, CapRover and Dokploy](docker#one-click-installs).
- **In the cloud, in your own account**: [Azure](docker#on-azure), [Render and Railway](docker#on-render-or-railway).

Trackhop is free software: anyone may build it, change it and share it, a changed version under a name of its own.

## What's new in 2.6

*In the app and in Desktop and Docker. Every release is on [What's new](../whats-new).*

- **Matches that make more sense**: title, artist, album, length and track number are looked at together, and another version is asked about, with the reason. Your matches stay, and songs not found before are looked for once more.
- **A multi sync says what it did**, playlist by playlist, with what needs you first and the songs an earlier choice keeps out.
- **Songs a service swapped or took out**: the two versions side by side, and *Put mine back*, if the service still has yours. A swap that keeps the title, the length and the code cannot be seen ([guide](swapped-songs)).
- **Playlists that make themselves**: several in one, your likes of the last 90 days, without some artists or without explicit songs ([guide](playlists-that-make-themselves)). You can write the rules yourself too ([guide](playlists-by-rules)), and a merge can be kept up to date ([guide](merge-playlists-remove-duplicates#merge-playlists-every-week-by-itself)).
- **Where is this song?** In which of your playlists it is, on every service, and where it is missing ([guide](where-is-this-song)).
- **AI-made songs**: how many of your songs are by artists on a public list of AI-made music, and which ([guide](ai-made-songs)).
- **How much of my music is there?**: before you change service, the share of your songs the other one has, and the missing ones ([guide](how-much-of-my-music)).
- **Add the song that is playing**: what Last.fm, ListenBrainz or your own server says is playing, into a playlist of any service; with a quick settings tile ([guide](add-playing-song)).
- **After tidying your files**: a personal server's playlists and favourites get back the songs they lost when you renamed, moved or converted the files ([guide](moved-files)).
- **Keep an eye on a playlist**: once a day, what came and what went ([guide](watch-a-playlist)).
- **Playlist folders**: shown where a service lets them be read, ticked whole, copied and kept in sync ([guide](sync-playlists#playlists-in-folders)).
- **Follow a public profile**: from its link, the playlists somebody lets anyone see, and those they make later, as copies kept in sync ([guide](sync-playlists#follow-a-public-profile)).
- **Send a playlist to someone on another service**: a link opens the whole playlist there, a private one too if you say so, and whoever follows it gets a copy that stays up to date ([guide](shared-links)).
- **Web plugins**: songs by year or country, film music, song contests and covers as playlists to read or sync; you can add others by their address ([guide](web-plugins)).
- **Which edition of an album** a sync takes, and on YouTube the song or its video.
- **Playlist time machine**: how a playlist was at earlier dates, and the way back ([guide](playlist-time-machine)).
- **A chat becomes a playlist**: the songs of an exported Telegram or WhatsApp chat ([guide](chat-to-playlist)). Your own Telegram chat can fill a playlist too, with a bot of your own ([guide](notification-channels#music-in-your-telegram-chat)).
- **Backups of other apps** (InnerTune, OuterTune, Metrolist, ViMusic, RiMusic, NewPipe) open where playlist files do ([guide](export-playlist-csv#and-back-in)).
- **Desktop and Docker: the pages speak your language**, twelve of them, and on a phone they look like the app.
- **Desktop and Docker: sign in with the browser**, in preview, tried by us on made-up pages only. Apple Music without a key, SoundCloud with your account and Amazon Music, all unofficial, can be used there too. On Docker and Linux, Amazon Music works only after you accept a notice ([Desktop](desktop#sign-in-with-the-browser), [Docker](docker#sign-in-with-the-browser)).
- **Sync profiles**: a schedule, the matching rules and the other options under one name, to give to many syncs at once or to start a new one from ([guide](organise-syncs#profiles-the-same-options-for-many-syncs)).
- **The stars of your iTunes library on Plex too**: those you gave on Plex stay, unless you say otherwise ([guide](self-hosted-playlist-sync#the-stars-of-your-itunes-library)).
- **Lighter backups that keep more**. On Desktop and Docker, old copies in the backup folder can be deleted by themselves, if you choose for how long to keep them.
- **Smaller things**: a search and filters in *To fix*, star ratings on Koel, a File playlist updated from a newer file, long titles read whole, the song to match opened on its own service, and nothing asked for a sync that is off.

## What's new in 2.5

*Out since 25 December 2026, in the app and in Desktop and Docker.*

- **Multi syncs in plain words**: copy from one playlist, or keep them all equal ([on Desktop and Docker](docker#multi-syncs)). They are quicker too: however many playlists they have, up to three are updated at the same time. The multi syncs you have stay as they are.
- **Syncs at a time of day**: a new one starts by itself at its first time. Before, it waited until you ran it once by hand; those still waiting start at their next set time after the update.
- **YouTube's daily limit**: a copy it stops goes on by itself, every day after the limit renews, until it is done. You can turn that off.
- **Songs your own server's search misses** are looked for among the artist's songs, and a search by hand shows more results ([guide](self-hosted-playlist-sync)).
- **A restored backup** joins your blocklist and the artists and venues you follow with the file's, instead of replacing them, and says what does not come back by itself.
- **Safer removals**: a song Trackhop has just added is no longer taken as removed when its service takes a while to show it, and removals wait also when a list is only a few songs short. In a multi sync, a deleted video no longer stops the other removals ([guide](two-way-sync)).
- **Songs your own server no longer has** (a deleted file, a disk that is not mounted), or that a service that can tell has withdrawn, are no longer taken off your other playlists by a two-way or multi sync: the sync says so, and its preview can confirm the removal ([guide](two-way-sync)).
- **A change made right after a sync** is seen by the next one.
- **App lock**: asked again after five minutes away.
- **Stop** on a multi sync stops the whole of it, and *Stop all* also stops the syncs that wait.
- **Shared playlists**: for a group on a channel or a Trackhop server, songs the others added come within about an hour ([guide](shared-playlists)).
- **Unplayable tracks**: on TIDAL the version that plays takes the greyed-out song's place ([guide](unplayable-tracks)).
- **Yandex Music**, experimental, unofficial and read only, not yet tried by us on a real account: in the GitHub and F-Droid builds, in Docker and on Desktop, but not in the Microsoft Store's version ([guide](yandex-music)).

## What's new in 2.4

*Out since 16 December 2026, in the app and in Desktop and Docker.*

- **Hopback**, your Year Rewind: a story of cards, from guessing your No. 1 to your decades, ending on a record label to share as a picture or a short video ([guide](hopback)). Since 2.4.1 it can be made from several libraries together, and your top songs come on a cassette too.
- **Vinyl is the default style**, and the accents can come from your wallpaper (Android 12 and later). Classic, Satin aluminium and Walnut are still in Settings › Appearance › Style.
- **Split a playlist** by artist, by album, by songs you pick or into equal parts, with a preview before anything is made.
- **A two-step service chooser:** first the kind of service, then the service.
- **New connectors**, both in preview: **Kodi** ([guide](kodi)) and **1001 Albums Generator** ([guide](albums-1001)).
- **Desktop and Docker:** a Statistics page for your syncs, and one-click updates for Docker ([guide](docker#update-with-one-click)).
- **Qobuz fixes** (2.4.2 and 2.4.3): songs of an album released again under new ids, or offered in your country only on another edition, are found and added instead of failing.
- **Clearer review** (2.4.4 and 2.4.5): a song the service doesn't offer in your country says so, and a song whose apostrophe your library writes the other way is found.
- **Amazon Music** (2.4.6): saved albums and followed artists work again, and a sync can add to your liked songs ([guide](spotify-to-amazon-music)).
- **Safer removals** (2.4.6): when Trackhop sees that a service sent only part of a list, a sync with *Mirror removals* removes nothing until you confirm it in the preview. A small gap can still go unnoticed.

## What's new in 2.3

*Out since 4 December 2026.*

### Looks

- Five styles, each light and dark (Default, Classic, Satin aluminium, Vinyl and Walnut), with a new icon and a new opening. In 2.4 Vinyl took the place of Default.

### Syncing

- **Match by file path** on your own server: a song is found by its file path where the server reports real paths, and by file name alone where its folders differ.
- **Coordinate with my server** takes an optional second address (home and away), and Trackhop tries both.
- **Network that comes and goes:** a sync keeps retrying a DNS failure for about 30 seconds, and a network change ends the wait early. Scheduled syncs that missed their time run once when you are back online.
- **"Library changed" and Rebuild:** if a library scan empties part of a playlist on your server, Trackhop says the library changed and offers Rebuild.
- **Full metadata:** ISRC, album and length are filled in for tracks that lack them, and MusicBrainz ids for songs not found.
- **Safety copy of the destination:** before a big sync, Tools › Backup keeps a copy of the destination playlists. Restoring it only adds missing songs back.
- **Blacklist:** block artists and songs, and blacklist a song or artist straight from a preview's track lists.
- **"Only this version":** pick the clean or the explicit version for a sync.
- **Labels:** connectors marked **Preview** (beta before) or **Experimental** (alpha before). Deezer web, Qobuz and LiveOne are stable now.

### New connectors

- **Jamendo**, with your own Jamendo app: reads playlists and favourites, adds favourites ([guide](jamendo-key)).
- **Audius**, through its official API with your own free key: playlists and favourites, read and write ([guide](audius)).
- **Funkwhale** (preview), through its Subsonic API ([guide](self-hosted-playlist-sync#funkwhale)).
- **iBroadcast** (preview), playlists read and written ([guide](ibroadcast)).
- **Libre.fm** (preview): loved tracks as a source, and love tracks on it as a target ([guide](libre-fm)).
- **Maloja** (preview): your scrobbles as a source ([guide](maloja)).
- **KKBOX**: a public playlist or chart from its link, with your own free Open API key ([guide](kkbox)).
- **osu! and Beat Saber** (preview), as a source and as a target ([guide](games)).
- **Tunefind**: the songs of a show, season, episode, film or game from its link ([guide](tunefind)).
- **Synology Audio Station** (experimental): playlists read and written ([guide](synology-audio-station)).
- **Audiomack** on the web, sign-in on its own page (experimental).
- **Spotify Charts** as a source (full app and Desktop/Docker only).
- **Amazon:** choose the Amazon store in Trackhop before you sign in. The dropdown starts on your phone's country.

### Missing songs

- **Save the list to a folder:** on Desktop and Docker, Tools › Missing on my server › Also save to a folder keeps the list up to date for Lidarr or an importer. The app can do the same with a folder on your phone or in a synced folder.
- **Send to my Trackhop server:** with Coordinate with my server on, the app sends its missing list to your server.
- **Lidarr list and Simple CSV** (`artist,title,album,length`) as export formats.

See [Missing on my server](missing-on-my-server).

### Desktop and Docker

- **App logs on your own server:** opt-in upload of the redacted app log, kept with a retention limit.
- **Start from scratch:** in Settings, or with `trackhop reset` and the API. The Android app has it too.
- **Synology:** Trackhop warns before it writes to a Synology server.

### Widgets and automations

- Tapping a widget opens that sync's own card. A running sync shows a live progress bar, and the last run shows as a relative time.
- Run a multi-sync by name in an automation, with a `GROUP_FINISHED` event and totals. Each multi-sync can have its own launcher shortcut.

See [Automation](automation).

### Universal link

- The universal link and **Search on** cover 21 services, including SoundCloud, Qobuz, Bandcamp, Audiomack, Audius, Pandora and Jamendo. The most used come first, the rest sit behind **More services**.

### Multi-sync

- The multi-sync editor has an **All main** shortcut that links every main sync with all the others.

### Updates

- **The GitHub APK updates itself:** a new release shows its notes and installs with one tap, after Trackhop checks the file's SHA-256 against the release and its signature against the installed app. Android asks once to allow it. If you turn on *Install updates by itself* (Settings › About, off by default), Android 12 and newer install releases that have been out for 3 days on Wi-Fi while charging, while Trackhop is closed and never during a sync. F-Droid, Obtainium and the stores keep updating their own copies.

## Switching between builds

The GitHub, F-Droid and AppGallery builds share the same signing key: one installs
over the other. Google Play signs with its own key, so Play and the others cannot update each other.
To move to or from Play, take your set-up with you in a backup: the file is the same in every build
(and in Trackhop Desktop and Docker).

1. **Export a backup** (Settings › Backup & restore) and keep the `.trackhop` file outside the app, in
   Downloads or a cloud drive: uninstalling deletes the app's own data.
2. **Uninstall** the build you have.
3. **Install the other build** and restore the backup from Settings › Backup & restore.
4. **Sign in to your services again.** Moving to GitHub or F-Droid: the web connectors are built in,
   so the connector plugin is no longer needed. Moving to Play or AppGallery: install the plugin
   for the services that need it.

What comes back: syncs, services added, matches you chose by hand, ignored tracks, settings, File
playlists and, if you included it, the history. What never travels: sign-ins, passwords and client
secrets. Scheduled syncs arrive turned off ("Scheduled on …"), so they never run on two devices at
once: turn them back on with one tap.

## Connector plugins

Trackhop has an open connector interface: a separate app can hold the sign-in to a service and
answer Trackhop's requests for playlists and tracks. The store builds list the plugins installed on
the phone in Settings › Plugins and offer their services in Accounts; they never name, link or
download one. How the interface works, and the plugins known so far, are on the
[connector plugins](../plugins) page.

The reference plugin is **[Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest)**, by the
same author: it gives the store builds the same web connectors the GitHub build carries inside. It is
distributed on GitHub only. Read its notes before installing: those web interfaces are not official
APIs, they are against the services' terms, and they can stop working without notice.

## Community

- **Questions, ideas, problems:** [GitHub issues](https://github.com/xlollx/Trackhop/issues/new/choose).
  The diagnostic report in the app makes a report useful; see
  [Reporting a problem](reporting-a-problem).
- **Bridge problems:** [Trackhop Bridge issues](https://github.com/xlollx/Trackhop-Bridge/issues/new/choose).
- **Writing a plugin:** the [connector plugins](../plugins) page documents the interface; open an
  issue to have yours listed there.
- **Translations:** corrections to any of the twelve languages are welcome as issues or pull requests.

[Back to the guide](./)
