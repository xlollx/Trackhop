---
title: Hopback, your year in review any time, from Spotify, Apple Music, YouTube Music or any service
description: 'Your year in review whenever you want, not just in December: a story of cards with your No. 1, top songs, decades and musical age, and a record label to share as a picture or a video. From Spotify, Apple Music, YouTube Music, TIDAL or Deezer. Free.'
full_title: "Hopback in the app: your music year in review · Trackhop"
i18n: hopback
og_image: /assets/og/hopback.png
og_image_alt: "Hopback by Trackhop: your year in music, any time"
---

# Hopback: your year in review, whenever you want

A year-end recap comes once, in December, and only on some services. **Hopback** (Year Rewind),
in Trackhop, makes your year in review **any day you like**, from any service you use: Spotify, Apple Music, YouTube
Music, Amazon Music, TIDAL, Deezer, Qobuz, or your own Navidrome, Jellyfin or Plex. Make one now,
another in three months, and compare them. It is free, open source, and nothing is uploaded: your
Hopback is made on your phone.

## What's in it?

**Play your Hopback** shows it as a story, one card at a time, as if pressed onto records:

- **Guess your No. 1**: three records, your top three artists shuffled; tap the one you think it is
  (or skip the guess).
- **Your No. 1**, and the song of theirs you played most.
- **Your top songs** and your **most played artists**, counting down from No. 5 to No. 1. Made from
  playlists and liked songs instead of plays, it shows your **most present artists**.
- **How much music**: the different songs and artists, only where the service really counts them.
- **Your decades**: how your music splits across the 60s, 70s, 80s and on.
- **Record speed**: your musical age ("you listen like someone born in…") as a turntable says it,
  33⅓, 45 or 78 rpm.
- **Side A and side B**: the songs you kept spinning, and the new or oldest ones.
- **The label**: a record label with your top five artists, to keep; or your top songs on a
  **cassette**.

The label is shared as a tall picture for **stories**, a **square** one for posts, or a short
**video** of the record turning. Choose its look first: a light or dark background and one of six
label colours. **Artists** and **Songs** choose what the picture shows: your top artists on the
record, or your top songs on a cassette in one of three styles, **Cassette** (a printed label),
**Case** (a handwritten card next to the tape) or **Player** (a walkman with the track list); its
video turns the reels. Every card, picture and video says trackhop.org/hopback. Below the story the page keeps every figure: top artists, decades, the numbers, the
oldest song and the latest addition.

## How is it different from a service's year-end recap?

A streaming service's year-end recap counts what you **played** during the year, from its own
listening data. Hopback made from your playlists reads **what you keep**, your liked songs and the playlists you made, and makes your
Hopback from that. So it is not a replacement for the year-end recap; it is a portrait of your library,
available whenever you want and on any service. The upside is that it works the same on services
that have no year-end recap at all, and it can mix several of them into one Hopback if you use more than one.

## How do I make my Hopback?

1. **Install Trackhop** on Android ([download](/)). On [Desktop](desktop) or [Docker](docker) Hopback is under
   *Tools › Hopback*.
2. **Connect your service**: *Accounts → Add connector*, signing in on the service's own page.
   One service is enough.

   With the **Google Play** or **AppGallery** app, services connect through their official interfaces:
   Spotify and YouTube Music ask for a free developer key of your own (Spotify requires Premium for
   it), and Amazon Music, Qobuz, and Spotify or YouTube Music without a key, need the
   [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest). The GitHub and
   F-Droid builds have them built in: [which Trackhop?](versions)
3. Open the **Discover** tab and tap **Hopback**.
4. **Made from** says what your Hopback will be made from. To change it, tap **Change**: under
   **Make a new Hopback from**, pick
   - **From your listening** (one at a time): a service that knows what you play, and the period;
   - or **From your library** (more than one too): tick the services to read. Under each one,
     **Playlists** opens the list of your liked songs and the playlists you made, with search,
     **All** and **None**: keep the ones you want. A song on two services or in two playlists
     counts once.

   Your choice is remembered for next time.
5. Tap **Make Hopback** (or, on the page, **Make my card**, then **Make a new one**). Trackhop
   reads, counts, and makes your Hopback.
6. Tap **Play your Hopback** to watch the story, and share the label on the last card as a story,
   a square picture or a video, or just keep it.

A big library takes a little while to read; the page shows how many songs it has found so far.

## From what you really play

Since Trackhop 2.0 your Hopback is made from what you really **play**, when a connected service knows it.
Trackhop picks the best one you have:

1. **Last.fm** or **ListenBrainz**: every play counted (scrobbles), for the **last month**, **6
   months** or **12 months**.
2. **Your own server** (Navidrome and the other Subsonic servers, Jellyfin, Emby, Plex, Lyrion):
   every play it served, counted song by song, over all time. These servers only keep a total: from
   Trackhop 2.6.0 a copy of the counts is kept once a month on your phone (or on your Desktop or
   Docker server), so that Hopback can tell your month and your year. See
   [below](#your-servers-counts-month-by-month).
3. **Spotify**: your top songs and artists for the same three periods, ranked by Spotify (no play
   counts). **Spotify (web)** (GitHub and F-Droid version) reads the same ranking the way your
   Spotify profile page shows it.
4. **Deezer**: your top songs and artists as Deezer ranks them.
5. **YouTube Music** (GitHub and F-Droid version): your recent plays, a weaker guide, since it keeps
   no counts.
6. **Apple Music**: your recent plays and Replay.

Your Hopback then adds your **top songs** of the period with their covers, and, with Last.fm, the
**discovery of the period**: the artist you played most who was not in your previous period. Under
**From your listening** you pick one service and the period: each service makes its own Hopback.
**From your library** makes it from what you keep instead, from one service or several together
(Spotify's library too, and TIDAL's in the GitHub and F-Droid version); plays and saved songs are
never mixed, since they are counted differently. Your Hopback always says what it was made from, on
its first card and on the label ("From Spotify (4 playlists) and YouTube Music").

## Its songs as a playlist

A Hopback made **from your listening** keeps its songs, up to fifty, the most played first. On its page, under the
story, **Its songs as a playlist** makes a new playlist of them: pick the service and tap **Create the playlist**. It
is made once and nothing else on the service changes; the songs not found there are listed for you to review. On
Desktop and Docker *File*, among the same round tiles, keeps them as a File playlist only. A Hopback made before Trackhop 2.6 has
no songs kept: make a new one.

A Hopback of the **last month** also says how it compares with the month before: how many plays, more or fewer, and
the artist you played most then. Only **Last.fm** (through its API) and **ListenBrainz** count every play of both
months; with the other services nothing is said, rather than a number made up. For ListenBrainz a month is the
calendar month that ended last, for Last.fm the last thirty days.

**Lifetime stats**, linked from the same page, reads every listen since the beginning from the file your service
sends you, and links back to Hopback.

## One song, one row

A service often lists the same song twice, once on its single and once on its album. Hopback and *Lifetime stats* show it
once. Where the service counts plays, they are added up; where it only ranks your songs (Spotify, Deezer), the song keeps its
best place and no number is made up. A live take, a remix or an acoustic version stays a song of its own.

Under the story one line says what the figures cover: the service, from when to when, and whether plays were counted.

## Leave songs or artists out

Children's songs or sleep sounds at the top? Open the menu of the row, in a Hopback or in *Lifetime stats*, and choose *Leave
this song out of my Hopback* or *Leave this artist out of my Hopback*. They go from the figures, the pictures and the playlists
made from them, also in the Hopbacks you already have. Nothing changes on any service.

- *Left out of my Hopback*, under the story, lists them, with *Put back* for each.
- With something left out, a month is not compared with the one before: nobody says how many of those plays were theirs.
- The list is part of the backup of your settings.
- In *Lifetime stats* the lists change; the totals stay those of your file.

## A reminder once a month

Under *Make Hopback*, **Remind me of my Hopback every month** is off until you turn it on. Then, in the first days of each
month, one notice says that the month is over and its Hopback can be made; a tap opens Hopback. If you already made one in the new month,
nothing is said. The notice reads nothing and asks no service: that happens only when you make the Hopback.

- On Android it is a notification, with a channel of its own in Android's settings, and it stays in the bell.
- On Desktop and Docker it is on the *Notifications* page. It also goes to your notification channels (Telegram, ntfy…), as it does in the app,
  unless you untick it there.
- On an iPhone, Trackhop works only while it is open: the notice comes when you open it.

It starts with the month after the one you turn it on in, and the choice is part of the backup of your settings.

## Your server's counts, month by month

Navidrome, Jellyfin, Emby, Plex and Lyrion know how often you played a song, not when. With **Keep my
server's play counts month by month** (on by default, where you choose what a Hopback is made from; in
*Settings* on Desktop and Docker) Trackhop takes a copy of the counts on the first day it can of each
month: what you played in between is the difference. Once a copy is a month old you can pick **Last
month**, **6 months** and **12 months** for your server too, beside **All time**; while the copies do not go back
that far, your Hopback counts from the first one and says since when. Start before the new year and your whole year is there
at its end; a copy that was not taken can't be made later.

Your phone asks the server once a day until it has the month's copy, again some hours later when it does not
answer, and also after a sync with it or when you open Hopback. When your server moves to another address
the copies go on, as long as it is clearly the same library and the same user.

The copies stay on your device or server. Only a backup file you make yourself carries some of them (the
first of each year and the latest). Switched off, nothing more is read and the copies stay until you
press **Delete the copies kept**.

## Does it keep my old ones?

Yes. Every Hopback you make goes into the **History** under it, with the date it was **Made on**. Tap
an older one to see it again, or **Delete this Hopback** to drop it (with Undo). **Make a new one**
whenever your playlists have changed: after a summer of new music, the musical age and the decades
often move more than you would expect.

## No Android phone?

[Trackhop Desktop](desktop) (Windows, macOS, Linux) and [Docker](docker) make it too, under *Tools › Hopback*, also
from your own Navidrome, Jellyfin or Plex server.

On an iPhone or a computer, [trackhop.org/hopback](/hopback) makes the same story in your browser,
from the data export of Spotify, Apple Music or YouTube Music, or straight from your ListenBrainz
username. Nothing is uploaded there either. On an iPhone a card you share opens on a sheet: press and
hold it to save it to Photos.

## Is my data sent anywhere?

No. Your Hopback is computed on your phone from what your services already return to Trackhop.
Trackhop has no server; nothing leaves the phone unless you share the image yourself. When the
service does not say when songs came out, their titles are looked up anonymously in Deezer's
public catalogue.

## More in the Discover tab

- **Playlist roast**: a ruthless (and affectionate) take on your taste, written by your own AI, if
  you have set up a key in *Tools → Playlist generator*.
- **Universal link**: a playlist or a song that opens on the service of whoever receives it.
- **How compatible are we?**: you and a friend, even on different services, with a playlist of the
  songs you share. See [Compatibility cards and posters](cards).
- **Playlist poster**: covers, title and a QR code that opens the playlist, to print or share.
- **Vanished songs**: the songs that left your playlists, from your [backups](backup-spotify-playlists).

And in *Tools*, the **Playlist generator** builds a new playlist from artists you like, with no
key needed.

## More you can do with one service

- [Save Discover Weekly before it changes](save-discover-weekly)
- [Back up all your playlists](backup-spotify-playlists)
- [Remove duplicate songs](remove-duplicates-spotify)
- [Fix greyed-out songs](fix-greyed-out-songs)

[Download Trackhop](/) · [Getting started](getting-started) · [All guide pages](./)
