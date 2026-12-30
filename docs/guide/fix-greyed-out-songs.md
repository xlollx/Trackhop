---
title: "Greyed-out songs on Spotify: why, and what to do"
description: "Why songs go grey or vanish on Spotify, YouTube Music, TIDAL or Apple Music, what you can do by hand, and how to swap them for a version that plays."
i18n: greyed-out
faq: page
questions:
  - q: "Can a greyed-out song be brought back?"
    a: "Only by whoever holds its rights, or by the service. What you can do is look for the same recording under another entry: a single, a deluxe edition, a compilation, a re-issue. When there is one, you put it in the old one's place."
  - q: "Why is a song grey in my playlist but playable from the album?"
    a: "The playlist points to an older copy. When an album is published again its songs often get new entries, and the old ones stop playing. Add the song from the album and take the grey one out."
  - q: "Does Trackhop replace songs without asking me?"
    a: "No. It proposes, you decide, and nothing changes until you press Apply. The weekly check only tells you what it found."
  - q: "Can I find out which songs vanished from a playlist?"
    a: "Yes, if Trackhop backed up the playlist while the songs were still there, or if one of its syncs took them out: the Vanished songs page lists them. Otherwise no, the services don't tell."
  - q: "Is it free?"
    a: "Yes. Trackhop is free and open source, with no paid plan and no Trackhop account."
---

# Greyed-out or missing songs in your playlists

Scroll through an old playlist and some songs are grey: you tap them and nothing plays. Others are not there
at all, and you only notice because the playlist got shorter. Here is why it happens, what you can do by hand, and
what **Trackhop**, a free and open source app, can and can't do about it.

## Why songs go grey

- **Removed**: the label or the artist took the track off the service.
- **Not in your country**: the rights for your region ended, or never existed. Travelling, or changing the
  country of your account, can have the same effect.
- **Published again**: the album came out as a new edition. Your playlist still points to the old copy, while
  the same song plays from the new one.
- **Hidden by a setting or a plan**: Spotify's explicit-content filter, for example, or a track your plan
  doesn't include.
- **On YouTube Music, a video that is gone**: the person who uploaded it deleted it, made it private, or blocked it
  in your country.

## Why songs vanish altogether

- **The app hides them.** Spotify has a setting, *Show unplayable songs*, in the playback settings. When it is
  off, grey songs are not shown, so they look deleted. Turn it on before you worry.
- **Somebody removed them**: in a shared playlist, or in one made by another person that you follow.
- **The playlist changes by design**: a daylist, Discover Weekly, a chart.
- **A sync or another app removed them**, because it was set to copy removals too.

## What you can do by hand

1. **Look at the settings**: the explicit filter, and on Spotify *Show unplayable songs*.
2. **Search for the song** in the same service. Look at the album, the single and the compilations, and check
   that the length is the same: a shorter or longer one is often another version.
3. **Add the version that plays**, move it next to the grey one, then remove the grey one.
4. **If no copy plays**, adding the same one again doesn't help. Remove it, or leave it there: a song
   sometimes comes back when the rights are renewed.

For three songs this is enough. For a library of years, finding them is the long part, and that is where a tool
helps.

## How Trackhop finds and replaces them

1. **Install Trackhop** on Android ([download](/)), or [Trackhop Desktop](desktop) on a computer.
2. **Connect your service**: *Accounts → Add connector*.
3. Open **Tools**, pick your service under *Service for the tools*, and under **Clean up** tap
   **Unplayable tracks**.
4. Choose one of your playlists or **All my playlists** and tap **Check**.
5. For each grey entry Trackhop searches the same service and proposes a **Replacement** with a match
   percentage. A sure one is already selected; a doubtful one waits for you.
6. Decide entry by entry: accept the proposal, open it to **search another version** or paste a link, or choose
   **Not now** (it stays, and the next check asks again), **Keep it, don't ask again** or **Remove it**.
7. Tap **Apply** and confirm. Replacements are added first, then the dead entries are removed.

Trackhop asks the service which entries no longer play: nothing is guessed from the titles. The copy that plays
is looked for the way a sync matches songs: the recording's code (ISRC) where the service gives it, then title,
artists and length. Live, karaoke and sped-up versions are pushed down when the original is not one.

On Desktop and Docker the tool has the same name, with *Scan* instead of *Check*, and the choices are *Replace
with*, *Remove it*, *Not now* and *Keep it, don't ask again*. A sure replacement is already selected; without one,
*Not now* is. *Apply to* first shows which songs are replaced and which removed, and nothing changes until you
confirm.

## What it can see on each service

| Service | What it finds | Good to know |
|---|---|---|
| Spotify | Songs you can't play, liked songs included | With a Spotify key of your own it also shows the reason (country, plan, explicit filter) and the edition Spotify already plays in its place. The sign-in without a key says only that it doesn't play |
| YouTube Music | Greyed-out entries | In the Android app: from GitHub or F-Droid, or from the stores with the free [Trackhop Bridge](google-play-version) |
| YouTube Music with your own Google key | Private and deleted videos, not among the liked songs | YouTube no longer gives their name, so there is usually nothing to search for: you can remove them |
| TIDAL | Songs no longer available, liked songs included | The replacement takes the old entry's place |
| Apple Music | Songs in your library's playlists | In the Android app. With the Apple ID sign-in the grey one is replaced; with a developer token the playable one is added and the grey one stays |
| Deezer | Songs no longer available | Only with a Deezer developer app you already have. The ordinary Deezer sign-in can't check |

In a Spotify, YouTube Music, TIDAL or Deezer playlist the replacement takes the place of the old entry. With a Google
key and on Apple Music it goes to the end. In liked songs the replacement is simply a new like.

## What Trackhop doesn't do

- It **can't bring back** a song the service no longer has, and it doesn't get around country limits. When no
  convincing version exists it says so, and the choice is yours.
- It **can't check** Amazon Music, Qobuz or a personal server such as Navidrome, Jellyfin and Plex: there
  it has no way to ask which songs no longer play.
- It looks at **your own playlists**, not at those of others that you follow.
- **Undo last fix** puts the removed entries back and takes the replacements out, but with a Google key and on
  Apple Music the old entries go to the end of the playlist, not to their old place.

## Get told when it happens

In *Settings*, turn on **Tell me when a song disappears or is swapped**. Once a week Trackhop looks through your
playlists and sends one notice when something no longer plays, or when the service put
[another version in its place](swapped-songs). It changes nothing on its own: you decide. On Desktop and Docker the
switch is under *Tools › News about your playlists*, and the news comes through a
[notification channel](notification-channels) that takes *News about your playlists*.

## Find the songs that vanished

The **Vanished songs** page, in the app's **Discover** tab and among the tools on Desktop and Docker, lists the
songs that were in an older backup of a playlist and are missing from the newest one, with the date they were last
seen. It also lists what a sync with *Mirror removals* took away.

- **For the rest it needs copies made before the loss.** Turn on the [automatic backup](backup-spotify-playlists) now, so
  that next time there is something to compare. The last five versions of each playlist are kept.
- **A grey song that is still listed has not vanished**: that one is for *Unplayable tracks*.
- **It doesn't put songs back by itself.** You search for each one again, or bring a whole playlist back from
  [its backup file](backup-spotify-playlists#how-do-i-restore-a-deleted-playlist).
- **Playlists that change on their own are left out**, and so are the older copies of a playlist that lost more
  than half of its songs at once.

If you keep two services in step, remember that *Mirror removals* copies losses too. With *New songs only*, a song
that leaves one service stays on the other.

[Unplayable tracks, in detail](unplayable-tracks) · [Remove duplicate songs](remove-duplicates-spotify) · [Back up your playlists](backup-spotify-playlists) · [YouTube Music to Spotify](youtube-music-to-spotify) · [All guide pages](./)
