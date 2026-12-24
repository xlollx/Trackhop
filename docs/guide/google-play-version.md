---
title: Spotify and more on the Google Play version, in three steps
description: Trackhop from Google Play cannot sign in to Spotify, YouTube Music or Amazon Music? Add the free Trackhop Bridge in three steps, or switch to the GitHub version that has everything inside.
bridge: false
i18n: google-play-version
---

# Spotify and more on the Google Play version, in three steps

Trackhop from Google Play uses only the services' official interfaces. Some of them ask for things a
normal person does not have: Spotify wants a developer app of your own, YouTube Music a Google Cloud
key, Amazon Music has no open interface at all. The free **Trackhop Bridge** app adds the quick
sign-in for all of them: you sign in on the service's own page, as in a browser, and nothing else.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Download Trackhop Bridge</a></p>

## Before you start

The quick sign-in uses the same web interfaces the services' own web players use, not their official
APIs. That is against those services' terms of use, it can stop working when a service changes
something, and in the worst case a service could restrict the account you sign in with. Your password
is typed only on the service's page and never stored. Details: [Connector plugins](../plugins).

## 1. Download

Open this page on your phone and tap **Download Trackhop Bridge**. On the page that opens, tap the
file whose name ends in `.apk` (under *Assets*). Your browser may say the file can be harmful: that is
the warning every app from outside Google Play gets. The Bridge is open source: its code is on
[GitHub](https://github.com/xlollx/Trackhop-Bridge).

## 2. Allow the installation, once

Open the downloaded file. Android asks whether your browser may install apps: tap **Settings**, turn
on **Allow from this source**, go back and tap **Install**. You only do this once; you can turn the
switch off again afterwards.

## 3. Open it and sign in

Open **Trackhop Bridge** and tap the service, for example **Spotify**. Read the notice, sign in on
Spotify's own page, and you are done: back in Trackhop, *Accounts › Add connector* now shows Spotify
with the quick sign-in. The Bridge tells you when a new version of itself is out.

## Or: one app with everything inside

The [Trackhop APK from GitHub](https://github.com/xlollx/Trackhop/releases/latest) (and the
[F-Droid](https://f-droid.org/packages/com.xlollx.songport/) version) already include these sign-ins,
so no Bridge is needed, and the GitHub version installs its own updates with one tap. Before you uninstall the
Google Play version, save a backup (*Settings › Backup & restore*) and keep the file outside the app: uninstalling
deletes the app's data. Then uninstall it, install this one and restore the backup, step by step in
[Switching between builds](versions#switching-between-builds).
