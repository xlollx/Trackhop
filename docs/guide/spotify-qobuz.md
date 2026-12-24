---
title: "Spotify and Qobuz: transfer and sync playlists both ways"
description: Move your Spotify playlists and liked songs to Qobuz, or Qobuz favourites to Spotify, and keep both in sync while you try hi-res. Songs it is not sure about are listed for you to check. Free and open source.
faq: transfer
---

# Spotify and Qobuz: playlists both ways

Trying Qobuz for its hi-res sound, but not ready to leave Spotify? Trackhop copies your playlists
and liked songs to Qobuz, and can keep **both sides in step** while you decide: edit on either
service and the other follows. Free and open source, no Trackhop account.

## What you need

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) from GitHub or
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), [Trackhop Desktop](desktop) or the
  [Docker server](docker). The Google Play and AppGallery apps reach Qobuz through the
  [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) plugin.
- Your Qobuz account (also one made with Google) and a Spotify account.

## Step by step

1. **Connect Qobuz** (*Accounts → Add connector → Qobuz*). On Android, sign in on Qobuz's own page.
   On Desktop and Docker, paste the session from a browser signed in to Qobuz
   ([how](docker#qobuz-unofficial)).
2. **Connect Spotify**. In the GitHub and F-Droid apps, sign in on Spotify's page. Desktop
   and Docker need your own free developer key, which Spotify gives only to Premium accounts:
   *Spotify (web)*, the way with a browser's cookie, doesn't work there right now because of a change
   on Spotify's side. The Google Play and AppGallery apps need your own key too, or the Bridge.
3. *Syncs → New sync*: source *Spotify* and a playlist or *Liked songs*, target *Qobuz* and *create
   a new playlist*. Liked songs can go to your Qobuz **favourite tracks** instead.
4. For your whole library at once: *Tools → Transfer many playlists*.
   That is in the Android app; on Desktop and Docker, open the service in *Playlists*, tick the playlists, choose where to copy them
   and press *Copy*.
5. **Preview**, run, and check the **review**.

## While you try both: a two-way sync

Turn the sync into a [two-way sync](two-way-sync) and the playlist stays the same whichever side
you add to or remove from. When you settle on one service, delete the sync: both playlists stay as
they are.

## Good to know

- Qobuz is searched **by ISRC**, the code of the recording, first: when there is one, the same recording
  is found if Qobuz has it. Spotify gives the code with your own developer key; the quick sign-in gives
  none, so Trackhop looks it up in Deezer's public catalogue (no account; you can turn it off in Settings).
  Otherwise songs are matched by title, artists and length, and the doubtful ones go to the review.
- Desktop from the Microsoft Store has the official connections only, so no Qobuz sign-in there.
- Qobuz is reached through its web player, not an official interface: it may need an
  update when Qobuz changes its player.
- No Qobuz account? A **public Qobuz playlist link** can be the source of a sync to Spotify.

[Getting started](getting-started) · [Two-way sync](two-way-sync) · [All guide pages](./)

{% include related-transfers.html %}
