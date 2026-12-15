---
title: Jamendo with Trackhop, with your own Jamendo app
description: 'Connect Jamendo to Trackhop through Jamendo''s official API with a developer app of your own (client ID and secret): read your playlists and favourites, add favourites, step by step. Free and open source.'
---

# Jamendo: official API, your own free app

Jamendo has a public, official API and a standard OAuth sign-in, so this is an **official** connector,
in every build (Google Play and F-Droid included). Nothing is shipped in the app: like Spotify and
YouTube, you register a developer app of your own on Jamendo, paste its **client ID and client secret**
in Trackhop and sign in. The secret stays on your device (or in your server's data folder).

## What it does

| | |
|---|---|
| Read | Your Jamendo playlists and the tracks of each, your favourites (as *Liked songs*), a search of Jamendo's catalogue by title and artist |
| Write | Add tracks to your favourites (*Liked songs* as the destination of a sync) |
| Not possible | Creating or changing playlists, removing a favourite: Jamendo's published API documents no call for them, so Trackhop makes none |

**Jamendo's catalogue is Creative Commons music.** Most mainstream songs are not there, so a sync from
Spotify or another commercial service will report many tracks as *not found*. That is expected; the
connector is most useful for reading your Jamendo playlists and favourites into other services, or for
syncing music you know is on Jamendo.

## Connect it

1. In Trackhop open *Accounts › Add › Jamendo*.
2. Sign in at [devportal.jamendo.com](https://devportal.jamendo.com) with your Jamendo account.
3. **Create an application** (any name, for example Trackhop).
4. Choose the plan **Read & write**. Jamendo approves it by hand; until it does, adding favourites is
   refused (error 13 or 101).
5. As the application's **Redirect URL** put exactly the address Trackhop shows you, and save:
   - on the phone it is `songport://callback`;
   - on Docker and Desktop it is the server's own `/callback` address, shown on the key page.
6. Copy the **Client ID** and the **Client secret** into Trackhop, press *Save and connect* and allow
   the access on Jamendo's page.

## Good to know

- **The sign-in is checked.** Trackhop sends a random `state` with the request and refuses an answer
  that does not return it unchanged.
- **Tokens.** Jamendo's access lasts two hours. Each renewal returns a new refresh token that replaces
  the old one; Trackhop stores it at once. If you use the same Jamendo app in two places, the second
  place's refresh token stops working after the first renews: use one Trackhop install per app.
- **Rate limit.** Jamendo answers *error 6* when an app or address makes too many requests. Trackhop
  stops the add, keeps the tracks it did not add for the next run and says why.
- **Favourites are added one by one** and cannot be removed through the API, so a two-way sync does not
  delete favourites on Jamendo.
- **Sign out** with *Disconnect*; to end the app's access on Jamendo too, revoke it in your Jamendo
  account preferences.

Sources: developer.jamendo.com/v3.0 (*Authentication*, *Write methods*, *tracks*, *playlists*,
*users*, *Response codes*).
