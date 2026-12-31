---
title: "How many AI-made songs are in your playlists?"
description: "Trackhop looks through your playlists and liked songs for artists on a public community list of AI-made music: at least how many, which ones, and what you can do."
---

# AI-made songs in your playlists

Music made with AI ends up in playlists without anybody noticing: a recommended song, a playlist
somebody shared, an artist nobody has ever seen. **Trackhop** can look through your playlists and
liked songs and tell you **at least** how many of the songs are by artists that people have listed as
AI-made, and which ones.

## Where

**Tools** → pick the service → **AI-made songs**. Choose one playlist, or all of yours and the liked
songs, and tap **Check**. It is in the Android app and on [Desktop and Docker](docker), so on an
iPhone too, through your own server ([iPhone and iPad](iphone)).

The look only reads. You can leave the page or stop it: **Continue** goes on from the playlist where
it was.

## How it knows

It does **not** listen to the songs. It looks for their artists on a public list kept by a community,
the same one the *Skip known AI artists* switch uses, renewed once a week
([the sources and their licences](../ai-artists-sources)). So:

- **The number is a minimum.** An artist nobody has listed yet is not found.
- **The list can be wrong.** It holds people's judgements, not proof. If an artist you know is on it
  by mistake, choose **Not AI**: Trackhop does not bring them up again, on any service.
- **No service helps here yet.** Some of them mark AI-made music in their own apps, but none gives
  that mark to other programs, so Trackhop does not show it, and does not guess it.

Every song says why it is there:

| It says | It means | Counted |
|---|---|---|
| Artist on the community's list | The service gives the artist's own id, and that id is on the list. Another artist with the same name is not taken for it. Spotify only: the list holds Spotify's ids | Yes |
| Artist on the community's list, found by name | The service gives no id the list knows: the whole name is the same, it has two words or more, and only one artist on the list has it | Yes |
| Same name as a listed artist | A name of one word: often somebody else. Look for yourself | No |
| Featuring a listed artist | The main artist is not on the list, a guest is | No |

The *Skip known AI artists* switch goes by the same rule: a name of one word alone never keeps a song out.

Very short names, and names that several listed artists share, are left out where there is no id.

## What you can do

Nothing happens by itself. Tick songs, then:

- **Remove** takes them out of their playlists. It asks first, and **Undo** puts them back.
- **Move to a playlist** puts them in another playlist of yours, or in a new one, and only then takes
  them out of where they were. A new playlist stays, empty, if you undo the move.
- **Not AI**: the list is wrong about this artist. For good; you can take it back in
  **Settings › Blocklist**.
- **Block in syncs**: Trackhop's syncs do not add this artist's songs any more. What is in your
  playlists stays.

On a service that lets no app take songs out of a playlist, you see the list and can block artists or
mark them as not AI.

**Report a missing artist** opens the community list's own public form on GitHub, with the name filled
in. Nothing is sent unless you submit it there.

## From the terminal and the API

`trackhop ai-songs spotify` looks and prints the songs, numbered;
`trackhop ai-songs remove spotify 1 3 --yes` takes two of them out, `--new "To hear again"` moves them
to a new playlist, `trackhop ai-songs undo spotify` puts them back ([the command](cli)). The API has
the same under `/api/v1/services/{service}/ai-songs` ([API](docker#api)).

[Unplayable tracks](unplayable-tracks) · [Remove duplicate songs](remove-duplicates-spotify) · [Back to the guide](./)
