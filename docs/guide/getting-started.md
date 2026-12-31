---
title: "How to install Trackhop and start your first sync"
description: "Where to get the free app for Android or computer, how to connect Spotify, YouTube Music or Apple Music, and how to set up your first playlist sync."
i18n: start
---

# Getting started

**Songport is now Trackhop**: the same app with a new name (an unrelated service called "SongPort" works in the same space); it updates normally, keeps all its data, and old links keep working.

## Install

| Where | Notes |
|---|---|
| [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Built by F-Droid from source, signed with the same key as the GitHub APK (reproducible build), so the two update each other. It can be several versions behind GitHub. |
| [Obtainium](https://github.com/ImranR98/Obtainium) | Add `https://github.com/xlollx/Trackhop`: every GitHub release reaches the phone by itself. |
| [GitHub Releases](https://github.com/xlollx/Trackhop/releases/latest) | The signed APK of every version. |
| [Google Play](https://play.google.com/store/apps/details?id=com.xlollx.songport) | The store version: official APIs only. The free Trackhop Bridge plugin adds the quick routes ([how, in three steps](google-play-version)). |
| [Huawei AppGallery](https://appgallery.huawei.com/app/C119677919) | The store version: official APIs only. The free [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) plugin adds the quick routes ([Which Trackhop?](versions)). |

Android 8.0 or newer. On a computer: [Trackhop Desktop](desktop) (Windows, macOS, Linux).

## Connect a service

*Accounts → Add connector.* Many services can be reached two ways:

- **Quick route** (Spotify, Apple Music, YouTube Music, Amazon Music, Deezer, SoundCloud and more): you sign in on the service's own
  page inside the app, as in a browser. Nothing to create. It is not an official interface, so it can
  stop working when the site changes (the app warns before the first sign-in).
  On YouTube Music, if your playlists live on a brand account (a channel of its own), pick it under
  *YouTube Music channel* in the connector's menu on the Accounts page once signed in.
  On a Deezer **Family** plan the app asks which profile to use right after the sign-in; change it
  later under *Deezer profile* in the same menu.
- **Official route** (Spotify, YouTube Music, TIDAL, Apple Music): you create a free developer
  key in your own name (Spotify gives one only to Premium accounts, and Apple Music needs Apple's paid
  developer program); the app walks you through it in a few minutes, step by step (for YouTube,
  every click and every Google error are also in [this guide](youtube-google-key)). With a Google key made the long way, add your own Gmail under *Google Auth Platform › Audience › Test users*, or Google answers "Access blocked: has not completed the Google verification process"; Google's Personal mode needs no test user).
  Trackhop has no Deezer app of its own and Deezer no longer accepts new ones: its official route is offered only to those
  who already have an app id of their own (*Why is there no Deezer?* in the app explains).

Personal servers (Navidrome/Subsonic, Jellyfin, Emby, Plex) need only the server address and your login.
On **Jellyfin** you can also sign in with **Quick Connect**: enter the server address, then approve the
code from a device where you are already signed in (no password, so it works with single sign-on).
On **Plex**, choose **Sign in with Plex**: approve Trackhop on Plex's page, then pick your server. You can
also type its address and token.
On **Ampache**, connected as a Subsonic server, the password is not your account password: see
[Troubleshooting](troubleshooting#personal-servers).
Files need nothing.

After connecting, *⋮ → Test the connection* on the account checks sign-in, playlists and search in one go.

**Start over**: a web sign-in can remember an earlier account (for example one signed in with Google)
and take you straight back into it. *⋮ → Start over* on the connector signs out and forgets what
Trackhop kept of that site, even when the connector shows as not connected; then connect again. Your
account on the service is not touched.

**Last.fm**: since December 2026 a Last.fm API key works only while the account that made it has
**Last.fm Pro**. The GitHub and F-Droid builds, Desktop and Docker can read a public profile with just
your user name, without a key. The Google Play, AppGallery and Microsoft Store versions need the API key
(and shared secret) of a Pro account. With that key, add your password too and *Loved tracks* becomes a
target: a sync from your liked songs elsewhere loves the same tracks on Last.fm (the password is used
once to get a session and is not kept). Without a key, the GitHub and F-Droid builds, Desktop and Docker
can do the same if you sign in on the last.fm website (not an official way; on Desktop and Docker you
paste your browser's cookies).

**More than one account of a service**: add the same service again (*Accounts → Add connector*), for
example two Spotify accounts or two Jellyfin servers, and give each a name. A sync between two
accounts of the same streaming service copies the tracks as they are, with no search; between two
servers of your own the tracks are matched as usual. On Desktop and Docker the same is on the
*Services* page (*Add another account*).

## The first sync

*Syncs → New sync*: pick the source (a playlist, your liked songs, a library section, or a link), the
target (an existing playlist or "create a new playlist"; leave the name empty to reuse the source's),
and a schedule: every few hours, daily, **weekly on the day you pick** ("Every Saturday at 09:00"), or
on chosen days. Options worth knowing:

- **Mirror removals**: tracks removed from the source are removed from the target too. A run that
  would remove a large part of the target stops and waits for you to confirm it in the preview.
- **Keep every track (archive)**: nothing is ever removed from the target; only new tracks are
  added, at the end. Made for playlists that change by themselves (Discover Weekly, Release Radar,
  a daylist, a chart): the target keeps every song they ever had. When the source is one of them,
  the editor asks right under it: *Copy the latest version (replace)* (mirror removals, big turnovers
  expected) or *Keep every track (archive)*. An archive hides the removal and order options.
- **Keep the source order**: after adding, the target is put in the source's order (Spotify, YouTube
  Music, TIDAL, Deezer, Jellyfin, Navidrome/Subsonic).
- **Keep the description up to date**: the target's description changes when the source's does; one
  you wrote there is never replaced.
- **Wi-Fi only**, **Enabled**, and the matching rules. Among them, **Album edition** (*Original album*,
  *Deluxe or remaster*, or whatever is there) and, towards YouTube, **song or video**: they choose
  only between tracks that are the same recording, for songs not yet in the playlist.

Saving opens the **preview**: at the top, where the tracks go from and to, and the steps while it works
them out; then the numbers (to add, to remove, already there, not found) and the lists themselves.
*Run now* stays at the bottom. Tracks that were not found go to the **review**, where you search the
target yourself or pick a suggestion; the app remembers your choice.

**Are the versions of a song mixed up?** Trackhop looks for the same version. If the target has your
song only as a live take, a remix, an acoustic or a karaoke version, it does not add it by itself:
it shows it to you as a suggestion, and you choose. When it is a little unsure (an edition it does
not know, or your live song that is there only in studio), it adds the song and marks it *To
review*: *Looks right* keeps it, *Change* swaps it. A remaster counts as the same song. One limit:
when a service does not say that a track is another version, Trackhop cannot know.

**Live versions**: a song that names a concert in its subtitle counts as live, even without the word
"live": iTunes Festival, BBC Session, Live Lounge, MTV, On Tour, and in other languages en vivo, ao
vivo, dal vivo, en directo, en concert or Konzert. A track from a live album (Live at…, Unplugged,
iTunes Festival…) in place of the source's studio album counts against it, so the studio take wins.
Titles such as "Live Forever", collections such as Greatest Hits, and the same album on both sides are
not affected. With **Studio versions only** a live take is never used. A match made earlier that is
live where the source is not now shows up in the review: *Change* swaps it, *Looks right* keeps it and
it is not asked again. Nothing is removed by itself.

## With one service

Trackhop is useful with a single service too. With one connected, the empty *Syncs* tab (and the
message after the first sign-in) offers ready-made ideas; each opens its page filled in, to check and
save:

- **Save your weekly playlist every week**: Discover Weekly on Spotify (quick route), Discover Mix
  on YouTube Music (quick route), New Music Mix on Apple Music (once added to your library), kept as
  an archive in a playlist of your own on the same account.
- **Back up all your playlists**, on a schedule (the Backup page).
- **Liked songs as a playlist you can share**, on the same service, kept up to date.
- **Your country's chart in your library**: Apple Music's Top 100 of your country (or Deezer's
  worldwide chart) as a playlist on your service, the latest version every day.
- **Clean up duplicates** (Tools) and **Hopback** (Discover).

A sync between two playlists of the same account adds the source's own tracks, with no search. A
small *Ideas* card stays on the Syncs tab while you have only one service and a few syncs; close it
with ×.

Spotify does not let the official connection (your own developer key) read the playlists Spotify
makes itself (Discover Weekly, Release Radar, daylist): they look empty or missing. That is Spotify's
rule, not an error; the quick route reads them. See [Troubleshooting](troubleshooting#spotify).

[All guide pages](./)

## Appearance

Settings › Appearance has the theme (follow the system, light or dark) and the **Style**: Vinyl by default, or Classic,
Satin aluminium and Walnut. **Accents from your wallpaper** (Android 12 and newer, off by default) gives the buttons,
selections and links your wallpaper's colours (Material You); the style keeps the rest. The app follows the system font size, and above
130% the bottom bar shows the name of the selected tab only. **Card style** groups how the sync cards look:
colours, status, past runs, **Card size** (Large, Medium, Small) and **Minimal view** (small tiles in a grid), which
fit more syncs on the screen. On a tablet or a phone on its side the tabs move to a rail and the cards sit in columns.

## Order and colours

Sync all and the widgets follow the order of the list. Hold a card and drag it to its place, or use
*⋮ → Move to position* and type the number. *⋮ → Style* gives a card one of the ready colours or any colour
of your own (the last circle), and a name for that colour makes it a label. *⋮ → Add to favourites* stars a
sync, and the editor's **Tags** group syncs your way. The search above the list is there from the first sync,
and the filters from five syncs on: they show only the cards you want. More in
[Favourites, labels and tags](organise-syncs). On Desktop and Docker: the arrows on each card, or the position
field on the sync's page.
