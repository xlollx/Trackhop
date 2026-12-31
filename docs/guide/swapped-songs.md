---
title: "This is not the song I added: when a service swaps or removes a song"
description: "A song in your playlist turned into another version, or disappeared? Trackhop tells you once a week, shows the two versions side by side and can put yours back."
---

# When a service swaps a song, or takes it out

You add the studio version of a song. Months later the playlist plays a live take, a remix, the
clean version, or another song altogether. The services do this when an album is withdrawn and
released again, or when their catalogue is tidied up, and they do not tell you. Other songs simply
stop playing. **Trackhop** notices both and tells you. It never corrects anything by itself.

## Turn it on

- After your first sync that went well, Trackhop offers it on the Syncs page: **Yes, tell me**, or
  **No, thanks**, and it does not ask again.
- Later: **Tools › News about your playlists**, or **Settings › Notifications**: **Tell me when a
  song disappears or is swapped**.
- On [Desktop and Docker](docker) the same switch is on the page **Tools › News about your
  playlists**, with your [notification channels](notification-channels).

There is one notice for all your playlists, once a day at most, and only when there is something new.

## What you see

For a song that was swapped, the two versions side by side: title, artist, album, length, and
whether it is the explicit or the clean one. What differs is in bold. Two answers:

- **Put mine back**: your version goes back in its place, if the service still has it. If it does
  not, Trackhop says so and changes nothing. It can be undone.
- **It's fine like this**: today's version stays, and Trackhop does not bring that song up again,
  unless the service changes it once more.

For a song that no longer plays: **It's fine like this**, or **Replace**, which looks for a version
that plays ([Unplayable tracks](unplayable-tracks)). One you leave as it is is looked for again: when it plays
once more, [you are asked](unplayable-tracks#when-a-song-plays-again).

## What does not count as a swap

- **The same recording on another album** (a reissue, a deluxe edition, a compilation): the same
  recording code, or the same title and nearly the same length.
- **A change you made**, or one of your syncs. The services that give each entry of a playlist its
  own number (TIDAL, YouTube Music, Qobuz, Apple Music) or the date it was added (Spotify, Deezer)
  let Trackhop tell the two apart. Where a service gives neither, nobody can: the song is shown on
  the page as "maybe you changed it yourself", and no notice is sent for it.

## What it cannot see

- What happened before Trackhop first read the playlist. It compares each reading with the one before.
- Swaps when the [Playlist time machine](playlist-time-machine) is off: that is where the earlier version is kept.
- A service that changes the sound of a song and leaves title, length and code as they were.
- Playlists that are not yours, albums, podcasts, and the files of your own music server.

## What it costs

Very little. A playlist that a sync or a backup has read in the last days is not read again. The
others are read one at a time, with a pause between them, 10,000 songs of a service in one week at
most: a bigger library is looked at in turns. When a service asks to slow down, Trackhop stops there
until the next week. With your own YouTube key, a look uses a tenth of the daily quota at most.

[Unplayable tracks](unplayable-tracks) · [Fix greyed-out songs](fix-greyed-out-songs) · [Back to the guide](./)
