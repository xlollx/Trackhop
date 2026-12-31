---
title: "Add the song that is playing to a playlist"
description: "Hear a song you like and put it into a playlist of any of your music services: from a quick settings tile on Android, from your Trackhop server, or with one call to its API."
---

# Add the song that is playing

A song you like is on, and you want it in one of your playlists, perhaps on another service. **Trackhop** asks your
connected accounts what is playing and takes it from there.

1. Open *Tools* and choose **Add the song that is playing**.
2. The song is there, with the account that said so. Press **Add to playlist…**.
3. Choose the service and the playlist. The song is looked for there with the same matching a sync uses.

On Android there is a quick settings tile, **Add this song**, that opens this page from any app. The page offers to add
it; you can also drag it in yourself, from the edit button of the quick settings panel.

## Who says what is playing

Trackhop does not listen to your device, and it does not ask for access to its notifications. It asks the accounts you
connected:

- **playing now**: Last.fm (read from its public profile pages, only the last song played), Libre.fm,
  ListenBrainz, Subsonic servers such as Navidrome, Jellyfin, Emby and Plex (only to the owner of the server);
- **played last**: the other services that keep your latest plays. The page says so, with the time where the service gives it.

So the player has to tell one of them. Most players can send what they play to Last.fm or ListenBrainz: look for
"scrobbling" in their settings.

## On an iPhone, and from scripts

The iPhone app has the same page. iOS does not let an app like this one add a tile of its own. With a Trackhop server
you can make one: in Apple's Shortcuts app, *Get Contents of URL* can send the call below, and a shortcut can go on the
home screen.

- API: `GET /api/v1/playing` and `POST /api/v1/playing/add` with `{"service", "playlist"}` ([the API](docker)).
- Command line: `trackhop playing` and `trackhop playing add <service> <playlist>` ([the commands](cli)).
- Assistants: `what_is_playing` and `add_playing_song`.

There nobody can answer a question, so the song is added only when the service has it for sure, and only when it is
playing now. To take the song played last instead, add `"last": true` (`--last`).
