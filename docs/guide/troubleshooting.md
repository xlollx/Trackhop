---
title: "Troubleshooting: Spotify, Apple Music and sync errors"
description: "Fixes for the errors Trackhop shows in its log, by service: Spotify, Apple Music and others, with the steps to get a sync working again."
i18n: troubleshooting
---
# Troubleshooting

Every error shown in the app is also in *Settings → Advanced → Log*. If what you see is not here, see
[Reporting a problem](reporting-a-problem).

## Spotify

**"Spotify refused the request (Forbidden)" with your own key.** Since February 2026, apps in
Spotify's *Development Mode* can only read the playlists the signed-in account created or
collaborates on: not those of other users, nor those made by Spotify itself (Discover Weekly,
Release Radar, editorial mixes). Your own playlists and liked songs work. They also serve only the
accounts listed in the app's *User Management* on developer.spotify.com. For someone else's
playlist, copy its tracks into a playlist of your own in Spotify and sync that one, or use the quick
route (*Spotify (web)*), which reads any playlist the account can open.

**"Spotify did not hand out a token".** The web session needs a fresh sign-in: *Accounts → Spotify
(web) → Disconnect*, then connect again.

## Apple Music

**"The library needs an active Apple Music subscription".** Apple only lets
subscribers read and edit a library. Without a subscription Apple Music cannot be a source or a target.

**Tracks are not removed from Apple Music.** With a developer token, Trackhop uses Apple's API,
which cannot remove tracks from a playlist: mirror syncs towards Apple Music only add, and the
report says so. Connect Apple Music with the Apple ID sign-in instead and removals go through.

## Amazon Music

**"The Amazon session has expired" / "served the player to a signed-out visitor".** *Accounts → Amazon
Music → Disconnect*, then connect again. If the sign-in screen does not close by itself, tap *Done*.

**"Amazon Music updated its web player (… is no longer known)".** Amazon changed its player; the
connector needs an update. See [Amazon Music capture](amazon-music-capture) and open an issue.

**An Amazon playlist cannot be made public or private from Trackhop.** Change that in Amazon Music.
Renaming works: with the GitHub and F-Droid app, or with Trackhop Bridge 1.11.0 or newer.

## YouTube Music

**Long pauses during a big first sync.** Google slows down an address after many searches; the app
waits the time it is told and resumes. A first sync of a thousand tracks can take an hour or two;
later runs only search what is new.

**Official route: "Access blocked: Trackhop has not completed the Google verification process".**
With your own Google key, your Gmail must be listed as a **test user** of the key (Google Auth
Platform › Audience › Test users), and you must sign in with that same account. This and every other
Google error (redirect_uri_mismatch, invalid_client, signed out every week…), with the fix:
[YouTube Music with your own Google key](youtube-google-key).

**Official route: "quota exceeded".** The YouTube Data API allows about 100 searches a day per key.
Use the quick route for big playlists.

## Personal servers {#personal-servers}

**Ampache: "Ampache refused the password".** Trackhop connects to Ampache through its Subsonic
API, with *Subsonic / Navidrome*. Ampache checks those sign-ins against a separate **Subsonic
password**, never against the password you use on its web page. In Ampache open *Preferences →
Account*, set a *Subsonic Password* (or copy your *API key*), save with *Update Account*, and enter
that in Trackhop as the password. The username stays the same.

**Plex: where does a new playlist go?** A sync to "create a new playlist" makes a music playlist on
the server, as Plex's own apps do; it shows up under *Playlists* in Plex.

## Names in Thai, Hindi or Japanese {#marks}

A tone, a vowel sign or a voicing mark makes another word (カラス and ガラス), so two songs that only it tells apart are
asked about in the review, never taken for one. Accents (é, ё), the short vowels of Arabic and the points of Hebrew make no
difference. In a multi sync or a shared group two such songs still count as one.

## One song that is several tracks {#several-tracks}

A service can have as one track ("Lantern Street / Copper Rain", 8:13) what your server, or another service, has as
two. Trackhop can keep them together: one song on one side, two to four tracks on the other.

- **It proposes them itself** when nothing is in doubt: the title joins two to four titles with " / ", each is a track
  by the same artist, in the same version, on one album, in a row where the tracks have numbers, and the lengths add up.
  The review and *To fix* show them with **Add both**; *Not this* and it is not proposed again. Two or more songs that are one longer track on the other side are proposed the same way.
- **On your own server it does it by itself** (Navidrome, Jellyfin, Emby, Plex…), only when all of that agrees and the tracks
  have their numbers on the album. The run says so, and *Tools › Saved matches* lists each one with **Undo**: the added tracks leave the playlist
  and it is not done again. To be asked every time: *Settings › Syncing › One song that is several tracks: always ask me*. On a
  streaming service, without track numbers, or for several songs that are one track, it always asks.
- **You choose them yourself**: in the review search for the song (*Search*, or *Change* on a match), tick two to four results in the order they are played, then
  *Use the 2 ticked as one song*.

From then on the song counts as there only when all its tracks are. If you take **one** of them out of a playlist kept in
two-way sync, the song stays on the other side, the track is not put back, and the run says so once; take them all out and the
song goes too. *Tools › Saved matches* shows the song with its tracks, and undoes it.

**Going back to version 2.5** undoes these songs. It knows the first track only: an add-only sync leaves the others where they are, a
*Mirror* takes them off the playlist, a two-way or multi sync copies them to the other side as songs of their own. Before
going back, undo them in *Tools › Saved matches*, or turn those syncs off. The same goes for a sync that a server still on 2.5 runs.

## A web sign-in does not connect

The quick routes sign in on the service's own page. If the page remembers an old account (often one
signed in with Google) and the connector stays not connected, use *⋮ → Start over* on the connector:
it signs out and forgets what Trackhop kept of that site, then connect again. Your account on the
service is not touched. If it still does not connect, [report it](reporting-a-problem) from
*Settings → Advanced → Log*: the report says how far the sign-in got.

## Scheduled syncs do not run

Some phones (Samsung, Xiaomi, Huawei, Oppo) stop background apps. Open *Settings → Syncing → Scheduled
syncs not running? → Open battery settings* and exclude Trackhop from battery optimisation. A scheduled run the system
interrupts resumes by itself ("paused by the system … will resume" in the log is normal).

**Is background sync steady?** A schedule runs with the app closed, and starts again after the phone
is restarted. Android decides the exact moment: a run can begin a few minutes late, and later than
that on battery saver. The *Syncs* page shows when each sync ran last and when it runs next. If you
want syncs at fixed times, day and night, run them on a computer that stays on, with
[Docker](docker) or [Trackhop Desktop](desktop).

Since 2.6, when Android starts a sync more than 12 hours after its time, or has not started it yet, the *Syncs* page says
so when you open Trackhop: which sync, when it was due, when it started, and a button to the battery settings. It says nothing
for a sync you turned off, one that waits for Wi-Fi because you asked for it, or the time the phone was off.

## A sync wants to remove many tracks

With *mirror removals* on, when a run would remove more than 10 tracks, and more than a quarter of the
target, those removals are held back and new songs are still added (the sync's status reads "Removals on hold"). In a
*Two-way* sync, two are enough when they are a quarter of the songs the two sides share. Tap the
status to open the **preview**: if the source really lost those tracks, tick *Remove these … tracks from the target*
(for liked songs, *Unlike these … songs*)
and run it from there; if not, the service listed the source incompletely and nothing should be
removed. Only a one-way sync with *The source renews itself* on removes that many without asking. Duplicates in the
target (the same song twice, in two versions) also show up here. When the service itself counts more songs than it
gave, the run may stop without changing anything, and says so.

Already ran, and the songs are gone? [How to undo a sync](undo-a-sync).

A sync set to **Keep every track (archive)** never removes anything, so no removal ever waits there: its
target only grows.

## A pasted link is not recognised

Use the playlist's share link (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…,
music.apple.com/…, short spotify links too). Album and artist links are not playlists.

## Pause and stop do not react at once

They act between steps. While one long step runs (reading a big playlist, starting a web player) the
card says "after the current step".

[All guide pages](./)
