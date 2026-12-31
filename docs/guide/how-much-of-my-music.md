---
title: "Is my music on the other service? Check before you switch"
description: "Thinking of leaving Spotify, Apple Music, YouTube Music or another service? See how many of your songs the new one has, and which are missing, before you move."
---

# How much of my music is there?

Before you change service, see how many of the songs in your playlists and liked songs the other one has, and which it
lacks. **Trackhop** looks for them there with the same matching a sync uses. It only reads: nothing changes on either service.

1. Connect both services. A service can be searched only when you are signed in there.
2. Open *Tools*, choose the service your music is on now, then **How much of my music is there?**
3. Choose where to look, all your playlists or one, and **Look for my songs**.

You get:

- the share of your songs found for sure, each song counted once however many playlists it is in;
- **Perhaps another version**: songs a sync would ask you about, such as a live take or a remix;
- **Not found**, song by song. **Save the missing songs** keeps them as a [File playlist](export-playlist-csv);
- the playlists that would lose songs, the most first.

Look on more than one service, and the shares are next to their names.

## It is an estimate

The page says when it was made. Catalogues change every day, some songs are not offered in every country, and a match
can be wrong. A missing song may be there under a name Trackhop did not recognise.

## It takes a while, and can be stopped

It goes at the pace the other service allows. Stop it when you like, or close the page: **Continue** goes on where it
was. When the service has had enough of searches, the page says so and you continue later. YouTube's official connection
allows a hundred searches a day; half of them are left to your syncs, so a large library takes many days there.

What is found for sure is remembered, as with a sync's preview: if you then move, those songs are not searched again.

## From the command line and the API

`trackhop coverage <service> <other service>` ([the command](cli)); `/api/v1/services/{service}/coverage` ([API](docker#api)).

[Transfer liked songs](transfer-liked-songs) · [Back to the guide](./)
