# Trackhop 2.5.0: the texts, ready to paste

App 2.5.0 (versionCode 209), server 2.5.0, Bridge 1.15.7 (73). Checked again on 24 December, after the decision to
release everything with 2.5.0, against the code of `int-250` (a7552688d). On 25 December the release went to that same day,
with the fixes made since (branch `rc-250`) and a wish for the holidays: sections 2 and 3, the 24 notes and the guide are up to
date; the GitHub and Telegram texts (sections 5 and 7) were written anew for the owner, outside the repository.
Already files on this branch: `play/whatsnew/209/` (Google Play and AppGallery) and `fastlane/metadata/android/*/changelogs/209.txt`
(F-Droid, the site and the automatic Telegram post for the app). In the code of this branch too, from this document: the
What's new items (section 2), the list of `server/CHANGELOG.md` (section 3), the numbers 2.5.0 and 209, and *What's new in 2.5*
in `docs/guide/versions.md`. The other sections are to paste by hand.

Plugins and *Report a problem* are off in 2.5.0: no text here names them. Keep it so.

## 1. What is in

Every branch of 2.5.0 is in `int-250`: `queue-250b`, `queue-250c`, `queue-250d`, `plex-220` (for #220), `server-iphone`,
`yandex-music`, `backup-complete`, `backup-told`, `signin-hints`, `equal-sync-ui`, `mbids-setting`, `unplayable-250`,
`order-250`, `small-250`, `equal-sync-gap` and `equal-sync-ui2`. No line has to be taken out.

`signin-hints`' four lines are one bullet in section 3 ("A sign-in that fails, or has ended"), because the
Telegram post makes a line of every bullet, nested ones too.

The 24 notes say nothing of `unplayable-250`, `order-250` and `equal-sync-gap`, for lack of room; if they ever do, those of
Play and AppGallery name no service for the order and for the hidden songs.

Never write that a removal always passes at once: it can wait for a later sync, and the run says so. "Stopped every removal"
is true of the published 2.4.6 (`listedShort` in its `SyncEngine.kt`), for two-way syncs and multi syncs.

2.4.7 does not go out: all it had is in 2.5.0 and in these texts. Its four fixes are in `int-250`. `release-247` must not be merged: its 24 notes have the same names and numbers as ours.

`fdroid-repro` changes nothing people see: no text.

## 2. What's new in the app

**Done on this branch**: strings and items are in the code. If a text changes, change it here too. The strings are two
files next to this one, valid XML, one block a language:

- `docs-dev/whats-new-2.5.0.xml`: seven items and the wish for the holidays, for every build. Each block is at the end of
  `android/app/src/main/res/<folder>/strings.xml`.
- `docs-dev/whats-new-2.5.0-yandex.xml`: the Yandex Music item. **Nothing to do**: `int-250` has these same strings in
  `android/yandex/src/texts/` and the item in `ownWhatsNew("2.5")`, for the GitHub and F-Droid builds only. Never in
  `main`: the Play APK carries every string of `main`.

This pasted the first one in all 12 folders at once, from the top of the repository (run again, it changes nothing):

```sh
python3 - <<'PY'
import re
for l, b in re.findall(r'<resources folder="(.+?)">\n(.*?)\n</resources>', open("docs-dev/whats-new-2.5.0.xml", encoding="utf-8").read(), re.S):
    p = f"android/app/src/main/res/{l}/strings.xml"; t = open(p, encoding="utf-8").read()
    if "whats_new_25_timed_title" not in t: open(p, "w", encoding="utf-8").write(t.replace("\n</resources>", "\n" + b + "\n</resources>"))
PY
```

The line *Happy holidays from Trackhop* (`whats_new_holidays`) is over the 2.5 sheet until 6 January 2027 by the phone's date
(`WhatsNew.holidays`), then goes by itself: nothing to take out.

The item about multi syncs was already in `int-250`. These are after it, in `Release("2.5", …)` of `WhatsNew.kt`:

```kotlin
Item(Icons.Filled.Shield, JobColor.YELLOW, R.string.whats_new_25_kept_title, R.string.whats_new_25_kept_body),
Item(Icons.Filled.Schedule, JobColor.PINK, R.string.whats_new_25_timed_title, R.string.whats_new_25_timed_body),
Item(Icons.Filled.Autorenew, JobColor.RED, R.string.whats_new_25_resume_title, R.string.whats_new_25_resume_body),
Item(Icons.Filled.Speed, JobColor.BLUE, R.string.whats_new_25_faster_title, R.string.whats_new_25_faster_body),
Item(Icons.Filled.Groups, JobColor.PURPLE, R.string.whats_new_25_shared_title, R.string.whats_new_25_shared_body),
Item(Icons.Filled.Dns, JobColor.GREEN, R.string.whats_new_25_server_title, R.string.whats_new_25_server_body),
Item(Icons.Filled.SettingsBackupRestore, JobColor.ORANGE, R.string.whats_new_25_backup_title, R.string.whats_new_25_backup_body),
```

Desktop and Docker have no What's new page: *What's new* there opens the release on GitHub, which is section 3.

## 3. Changelog of Desktop and Docker

**Done on this branch**: `server/CHANGELOG.md` has this list. If another branch brings a 2.5.0 line of its own, write it
here first, then paste again, from the top of the repository:

```bash
python3 - <<'PY'
import re
new = re.search(r"````markdown\n(## 2\.5\.0\n.*?)````", open("docs-dev/release-2.5.0.md", encoding="utf-8").read(), re.S)[1]
p = "server/CHANGELOG.md"; t = open(p, encoding="utf-8").read()
t, n = re.subn(r"## 2\.5\.0\n.*?(?=## 2\.4\.6\n)", lambda _: new + "\n", t, flags=re.S); assert n == 1
open(p, "w", encoding="utf-8").write(t)
PY
```

It replaces the whole `## 2.5.0` section of `server/CHANGELOG.md`: the same facts as the branches wrote,
what people notice first at the top, scripts at the bottom. It is also the text of the GitHub release
`server-v2.5.0` and of the automatic Telegram post, where each bullet stops at its first "; ". The post takes
4,096 characters, and a longer one is cut in the middle of a tag and refused: this section makes 4,050 on
25 December, so 46 are free (keep 40). Check again if you add bullets.

````markdown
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
- **A playlist added to a multi sync keeps what you had settled**: songs you ignored, matched by hand or confirmed for the same service, in a sync of its own from one of the multi sync's playlists, are not searched or asked about again, also if you deleted that sync first. One already in a multi sync gets them at its next run.
- **Last.fm and Libre.fm loved tracks** can be kept equal in a multi sync, once signed in with the password; a list that arrives short of the service's own count removes nothing.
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
- **Smaller fixes, service by service**; Koel: songs added to a playlist keep their order, and the first song of a playlist can be removed. YouTube and TIDAL: a song they list without its entry id cannot be taken off, and the run says so instead of counting it as removed. YouTube Music: liked videos that are not songs are counted and said, no longer left out in silence. Amazon Music: a playlist is not made twice when the answer to its creation is lost; Trackhop looks for the new one in the library. Deezer: the day of each like is read. A pause a service asks for as a date is respected; Trackhop read only a number of seconds, and tried again too soon.
- **Smaller fixes**; a song put back by a sync that was then stopped by force is removed as usual later (if it left the source again, it stayed on the target for a month). A sync that has ended is never shown as running: a step reported late by a run that was given up on brought its card back until the next restart. AI playlists are no longer cut short: a playlist that the model cut at its length limit is finished with another request, and an answer that ran out before its first word says so. The page of a playlist with more than 100 songs opens sooner: the table that shares its songs out among new playlists is drawn only when you ask for it, under *Split by* › *Songs you pick*. The compatibility page leaves out the other versions of songs both sides have. The Docker image is built on base images fixed by their digest. Undo of an old run no longer writes into a playlist that a multi sync only copies from; a radio sync turned off while it listens no longer runs once more; a target of a multi sync that runs on its own waits while the multi sync's list is being written, and copies it whole; Lidarr: what MusicBrainz answered is saved in groups, and when that memory is full the newest answers stay. An iTunes library picked on a phone with Android 12 or older was not recognized as one, and now is (phones only: Desktop and Docker always did). The API recipe that copies star ratings names Navidrome and the other Subsonic servers, which take them; it named Plex, which Trackhop does not write ratings to. The Grafana kit's guide uses a token that can only read, in a file that only Prometheus can open. A page that fails because the memory is finished says so. The Docker image's labels no longer say beta. The Flatpak shows the version installed.
````

## 4. Microsoft Store: what's new

Without Yandex Music, which that package does not have. 1,440 characters (the limit is 1,500).

```text
• A new sync set for a time of day starts by itself; before, it waited until you ran it once by hand. Syncs that never ran start at their next time after the update.
• Multi syncs in plain words: copy from one playlist, or keep them all equal. You choose at the top, and each playlist says what happens when you change it. The multi syncs you have stay as they are.
• Multi syncs are quicker: up to three services are updated at the same time.
• A copy stopped by YouTube's daily limit goes on by itself, every day, until it is done.
• Stop on a multi sync stops the whole of it, and Stop all also stops the syncs that wait.
• Playlists: liked songs, saved albums and followed artists are copied to the same list of the other service.
• Songs your own server's search misses are looked for among the artist's songs, and a search by hand shows more results.
• A restored backup no longer replaces your blocklist and the artists you follow: they are joined.
• Long playlists on Navidrome and other Subsonic servers are no longer left half written when the connection drops.
• "Keep the source's order" no longer loses the songs a service is late to list: the order waits for the next run.
• Unplayable tracks: on TIDAL the version that plays takes the old song's place.
• New songs in shared playlists arrive within about an hour.
• Command line: "trackhop delete" wants the sync's whole name or its id. With a piece of a name it needs --yes.
```

## 5. GitHub release of the app (v2.5.0)

Of 24 December: the text to paste is the owner's newer one.

To put above the automatic "What's Changed". This is the app's changelog too: the repository has no other file for it.

````markdown
**What you notice first**

- **A new sync set for a time of day starts by itself.** Before, it waited until you ran it once by hand. Syncs that never ran start at their next set time after the update.
- **Multi syncs in plain words.** Copy from one playlist to the others, or keep them all equal: you choose at the top, and tap a playlist to say what happens when you change it. The multi syncs you have stay as they are.
- **A copy stopped by YouTube's daily limit goes on by itself**, every day after the limit renews, until it is done. The sync's card says when, and can turn it off. A copy that was already stopped before the update starts again only if you tap *Continue by itself*.
- **Multi syncs take less time**: up to three services at once, never two on one service. On phones with little memory they still go one at a time.
- **Stop on a multi sync stops the whole of it**, and *Stop all* in the notification also stops the syncs that wait.
- **Songs your own server has and its search does not give** are looked for among the artist's songs, on Plex, Jellyfin, Emby, Navidrome, Kodi, Lyrion, Mopidy and others. A search by hand shows that artist's songs first, and more results (for [#220](https://github.com/xlollx/Trackhop/issues/220)).
- **A restored backup no longer empties your lists**: on a Trackhop already in use, the blocklist and the artists and venues you follow are joined with the file's. After a restore the app also says what does not come back by itself, like automatic backups and their folder, with buttons to choose them again.
- **The app opens without a blank screen** when there are many syncs.
- **New sync**: choosing a service that is not connected goes straight to its sign-in or key, then back to the sync. The question about notifications comes after the first sync that went well.

**Also new**

- New songs in shared playlists arrive within about an hour, for groups on a channel or a Trackhop server.
- Unplayable tracks: on TIDAL the version that plays takes the old song's place, and Undo puts it back. When a service asks for a pause half way, what was replaced can be undone and the app says what is left.
- The encrypted backup carries the notification channels' keys to and from Desktop and Docker.
- Your own server: an address typed without `http://` works at home, and when https does not answer the app says what to write.
- Accounts: when the phone's secure storage does not open and a sign-in is kept unencrypted, its card says so.

**Fixed**

- Unplayable tracks: when Spotify plays another version in a song's place (live, a remix), Trackhop still offers it but no longer chooses it for you, and a deleted or private YouTube video is no longer searched as "Deleted video".
- Two-way syncs and multi syncs: a song Trackhop has just added is no longer removed from your other playlists when its service takes a while to show it.
- *Keep the source order* no longer loses the songs a service is late to list: if the whole playlist is not there at that moment, the order waits for the next run and the report says so.
- A playlist filled by a tool is far less likely to hold a song twice when the service refuses some, or when one song in it has been deleted from the service.
- Long playlists on Navidrome, Gonic and other Subsonic servers no longer stay at their first 100 songs when the connection drops, and the missing ones are not taken for removed.
- Multi syncs: a deleted video, or a file of your computer, that a service goes on counting no longer stops every removal. A song that the service hides stays on your other playlists. Where a song you removed and a hidden one can't be told apart, both stay: the run says so once, the card says *To confirm* until it is settled, and the preview removes them if you confirm. A removal can wait for a later sync, and the run says so.
- *Mirror removals*: when a playlist suddenly counts more songs than it lists, even by a few, removals wait, since the service may not have sent them all. The run says so, and the preview can confirm them.
- With *Exact recording via Deezer* off, a sync no longer asks MusicBrainz either.
- A lost answer no longer sends a song twice, and a call that never ends no longer holds a sync.
- Amazon Music: an answer without the list is an error, no longer an empty playlist.
- An iTunes library is recognized on Android 12 and older too.
- "Search it on Qobuz" opens Qobuz's store: its web player turns phones away.
- Tab names and choices are readable on narrow screens and with large text.

**If a multi sync of yours has exact copies**, one may ask you again before it removes songs, also if you had already said yes. It happens when a playlist of the multi sync lists far fewer songs than its service counts: the songs that only the copy has may be the ones not listed. The question comes at the second run after the update, at least six hours after the first; until you answer, those songs stay. An exact copy that itself counts more songs than it lists shows *To confirm* until you say yes in its preview, also when there is no song to show there.

**If you also use Desktop or Docker**: update them to 2.5.0 before you hand them a multi sync. An exact copy that still waits for your confirmation keeps the playlist's own songs in 2.5.0, but 2.4.6 and earlier do not know that and remove them at once. The same if you go back to an older app. Before either, confirm the copy, or choose *It stays only here* for that playlist, which keeps its songs.

**Experimental: Yandex Music**, in this APK and on F-Droid. Read only, as a source, unofficial, with a token of your own. We have not been able to try it on a real account: if you do, please [tell us how it goes](https://github.com/xlollx/Trackhop/issues).

Thanks to [ivan-s-2001](https://github.com/ivan-s-2001), whose fork gave the idea of reading Yandex Music playlists and likes.
````

## 6. Bridge 1.15.7 (73)

For the release in the Bridge's repository, under the `bridge.json` line, which must stay first. Never in a
Google Play or AppGallery text.

````markdown
Sync from Trackhop 2.5.0. It works with Trackhop 1.3.0 and later, as before.

- **Amazon Music**: an answer that comes without the list is an error, no longer an empty playlist.
- **Signing out** while a request is on its way no longer brings the session back.
- **A session the phone could not encrypt** is now said to Trackhop, which shows it on the account's card (Trackhop 2.5.0).
- **Less memory**: hidden pages are closed when they are not used, YouTube Music's after three minutes.
````

## 7. Telegram

Of 24 December: the text to paste is the owner's newer one.

By hand, one message for all, in place of the two automatic ones or as the caption of a picture
(975 characters; a caption takes 1,024).

```text
🎉 Trackhop 2.5.0 is out, for Android, Desktop and Docker.

• A new sync set for a time of day starts by itself, and those that never ran start after the update.
• Multi syncs in plain words: copy from one playlist, or keep them all equal. The ones you have stay as they are.
• They take less time: up to three services at once.
• A copy stopped by YouTube's daily limit goes on by itself, every day, until it is done.
• Songs your own server's search misses are looked for among the artist's songs.
• A restored backup joins your blocklist and followed artists, no longer replaces them.
• Stop all also stops the syncs that wait.

🧪 Experimental: Yandex Music, read only and unofficial, with a token of your own. Not in the Google Play, AppGallery and Microsoft Store versions. We have not been able to try it on a real account: if you do, please tell us how it goes.

⌨️ On the command line, "trackhop delete" with a piece of a name now needs --yes.

⬇️ https://trackhop.org
```

## 8. For people who use the command line or scripts

> `trackhop delete` with a piece of a sync's name now needs `--yes`. Without it nothing is deleted, the command says
> what to type and ends with exit code 2. A sync's whole name or its id works as before.

> On the server's key pages an empty Client secret now keeps the saved one. A script that posted an empty
> `clientSecret` to remove it must also send `clearsecret=on`.

> An exact copy of a multi sync that a script asks for on a playlist with songs of its own keeps those songs until it
> is confirmed: `--yes`, `"confirm": true` in the API, or the preview. A server of 2.4.6 or earlier does not know this
> and removes them at once: confirm the copy, or set `way` to `keep`, before you go back to one.

> An exact copy that was confirmed can ask once more (`"unconfirmed": true` in the API, `to confirm` in the command
> line): where a playlist of the multi sync lists far fewer songs than it counts, at the second run after the update.
> Confirm it in the same ways.

## 9. README, contributors

Already on `yandex-music`, in the list "Code": "[ivan-s-2001](https://github.com/ivan-s-2001) (from their fork: the
idea of reading Yandex Music playlists and likes, and the order of the likes)". No code was copied: the texts say
"idea" on purpose.

## 10. Le 8 prove sul telefono (per il proprietario)

The APK must be the signed one, with the same key and the same name as 2.4.6 from GitHub. The *Preview* build
installs next to Trackhop, with its own data, and cannot show check 1.

Prima di iniziare: nella 2.4.6 salva un backup completo e fai una foto alle pagine Sync e Account. Se Android dice "App non installata", non disinstallare niente: fermati e scrivimelo.

1. **Aggiornamento.** Installa l'APK sopra la 2.4.6 e apri. Deve esserci tutto come nelle foto: stesse sync, stessi account collegati, stessi orari.
2. **Sync che hai già.** Avvia a mano una sync normale e una multipla. Devono finire senza errori, e nelle playlist non deve sparire o raddoppiare niente.
3. **Tieni uguali.** Crea una sync multipla con due playlist di prova e sincronizza. Poi aggiungi un brano in una, togline un altro nell'altra e sincronizza di nuovo. Alla fine le due playlist devono essere uguali, con entrambe le modifiche.
4. **Copia da una.** Crea una sync multipla da una playlist di prova verso altre due e sincronizza. Le due la ricevono, e quella di partenza non cambia.
5. **Interrompi.** Avvia una sync multipla e tocca Interrompi. Si ferma tutta, senza avviso di errore, e il suo orario resta acceso. Poi tocca "Sincronizza tutto ora" e, nella notifica, "Interrompi tutte": non ne parte nessun'altra.
6. **Orari.** Crea una sync nuova a un orario di stanotte e non avviarla a mano. Chiudi l'app e lasciala chiusa fino al mattino. Il Log deve mostrare che è partita da sola, come le altre sync programmate.
7. **YouTube.** Con la tua chiave, copia su YouTube una playlist di prova di oltre 100 brani. Quando si ferma, la scheda deve dire quando continua, e il giorno dopo deve aver continuato da sola.
8. **Apertura e nuova sync.** Chiudi l'app dalle app recenti e riaprila: niente schermata vuota. Poi, in una nuova sync, scegli un servizio non collegato: deve portarti all'accesso e riportarti alla sync.

## 11. Testo per l'approvazione (per il proprietario)

1. Trackhop 2.5.0 è pronta: app 2.5.0 (209), Desktop e Docker 2.5.0, Bridge 1.15.7.
2. La novità: la sync multipla in parole semplici. Scegli "Copia da una" o "Tieni uguali". Quelle che hai già restano come sono; in alcune, una copia esatta può chiederti di nuovo conferma prima di togliere brani.
3. Le sync multiple aggiornano fino a tre servizi insieme. Interrompi ferma tutta la sync multipla, e "Interrompi tutte" anche quelle in attesa.
4. Una copia fermata dal limite giornaliero di YouTube continua da sola, ogni giorno, finché è finita. Si può spegnere.
5. Correzioni: le sync nuove a un orario partono da sole (dalla 1.7.3 aspettavano un primo avvio a mano), brani che la ricerca del server di casa non dava (#220), backup che non sostituiscono più blacklist e artisti seguiti.
6. Yandex Music entra come sperimentale, solo lettura, mai provata con un account vero. Non è su Play, AppGallery e Microsoft Store.
7. Cambia per chi usa la riga di comando: "trackhop delete" con un pezzo di nome ora chiede --yes, e un Client secret vuoto non cancella più quello salvato. È scritto nelle note.
8. Plugin e "Segnala un problema" restano spenti, e le note non ne parlano.
9. Se dici sì escono: GitHub, Play, F-Droid, AppGallery, Docker, Desktop, Microsoft Store, il Bridge e il messaggio su Telegram.
10. Hai fatto le 8 prove sul telefono? Rispondi "OK 2.5.0", oppure scrivi che cosa non va.
