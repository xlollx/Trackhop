---
bridge: false
title: An old Android phone as your music sync server
description: Got an iPhone and an old Android phone in a drawer? Leave it charging at home with Trackhop - it keeps your playlists in sync day and night, no computer or NAS needed. What to set, what you can and can't do from the iPhone, and how to keep the battery safe.
i18n: android-server
---

# An old Android phone as your music sync server

{% if site.data.iphone_alpha.show %}The [alpha of Trackhop for iPhone](iphone-alpha) cannot sync by itself every night, and a [server](docker) needs{% else %}There is no Trackhop app for iPhone, and a [server](docker) needs{% endif %} a computer or a NAS that stays on. If
you have an old Android phone in a drawer, there is an easier way: leave it at home on a charger, with
Trackhop on it. It syncs your playlists on its own, and your iPhone sees the result in the music apps
you already use.

{% include iphone-alpha.html %}

It is the normal Trackhop app, free, with nothing special to install and no address to open to the internet.

## What you gain with an iPhone

- **You change a playlist on the iPhone, the others follow.** Add a song in Spotify on your iPhone: at the
  next scheduled run the old phone copies it to Apple Music, YouTube Music or wherever you chose.
- **Sign-ins as on any phone.** You sign in on each service's own page inside the app, with no developer
  key and no cookies to copy.
- **Amazon Music, and Apple Music with your usual Apple ID**, signed in inside the app. [Desktop](desktop) and [Docker](docker)
  have them in preview, [through a browser](desktop#sign-in-with-the-browser); on Linux and in Docker, Amazon Music works only after you accept a notice.
- **News on the iPhone.** A message on Telegram or ntfy when a sync changes something or fails.

## What you need

- A phone with **Android 8.0 or newer** that still charges and holds its charge.
- Wi-Fi at home and a charger.
- Trackhop from **[GitHub](https://github.com/xlollx/Trackhop/releases/latest)** or
  **[F-Droid](https://f-droid.org/packages/com.xlollx.songport/)**: these builds have the sign-ins above built in. The
  Google Play and AppGallery ones use the official interfaces only, unless you add a plugin
  ([Which Trackhop?](versions)).

Between the two, the **GitHub** one suits a phone nobody looks at: it can install its own updates.
F-Droid's can be several versions behind.

## Set it up

1. **Clean the phone.** Best is a factory reset, then only Trackhop on it. Keep a screen lock: the phone holds your
   sign-ins.
2. **Install Trackhop** and connect your services: *Accounts › Add connector*.
3. **Make your syncs** and run each one once by hand, looking at the preview first.
4. **Give each sync a schedule**: every hour, every 6 hours, daily, weekly or on the days you choose. Android picks
   the exact moment, so a run can start a few minutes late.
5. **Turn on the news for your iPhone**: *Settings › Notifications › Notification channels › Add a channel*. Choose **Telegram**, or
   **ntfy** with the ntfy app on the iPhone, tick *A sync failed*, *Tracks to review* and *Removals waiting for your confirmation*, tap
   **Send test** and, when the message has arrived, **Save** ([all the steps](notification-channels)).
6. **Let it update itself** (GitHub build, Android 12 or newer): install the first update by hand, then turn on *Settings ›
   About › Install updates by itself*. It installs a new version three days after it comes out, on Wi-Fi
   while the phone charges, with Trackhop closed and never during a sync.

## So that Android does not stop it

A phone that nobody touches is what Android likes to put to sleep. Four things to set once:

- **Battery optimisation**: in Trackhop, *Settings › Syncing › Scheduled syncs not running? › Open battery settings*, and
  exclude Trackhop.
- **Unused apps**: on Android 12 and newer, open Android's settings, *Apps › Trackhop*, and turn off *Pause app activity if unused* (the name changes
  with the version). Otherwise, after some months in which nobody opens Trackhop, Android stops it.
- **Battery saver**: off. It delays the syncs.
- **The maker's own savers**: Xiaomi, Huawei, Oppo and Samsung phones have their own lists of apps to stop. Take Trackhop
  off them, and allow it to start by itself where the phone asks.

After a **restart**, a power cut or a system update, unlock the phone once: until then Android does not start Trackhop, and no
sync runs. After a day, open *Settings › Advanced › Log* to see that the syncs ran by themselves.

## Keep the battery safe

A phone battery does not like to stay at 100% and warm for months: it ages sooner, and an old one can swell.

- **Limit the charge** to about 80% if the phone can: look for *Battery protection*, *Charging optimisation* or
  similar in the battery settings.
- **If it can't, use a timer socket** that gives power for a few hours a day, enough to keep the phone from running out.
- **Keep it cool**: no case, out of the sun, not under a pillow or in a closed drawer, and on a surface that does not burn. Use a good
  charger and a cable that is not damaged.
- **Look at it now and then.** If the back lifts, the screen comes away or the phone gets hot, unplug it, stop using it and take it to
  a place that recycles batteries. Don't press it or open it.

If you don't feel easy leaving an old phone plugged in, use a [Raspberry Pi or a NAS](playlist-sync-nas) instead.

## What you can and can't do from the iPhone

| From the iPhone | |
|---|---|
| Change your playlists in Spotify, Apple Music and the others | yes: the next run copies the songs you added. For the songs you removed, turn on *Mirror removals* in the sync; for changes made on the other service too, *Two-way*, where the services allow it |
| Know that a sync added songs, or failed | yes, through Telegram, ntfy or [another channel](notification-channels) |
| Start a sync, change its schedule, make a new one | no: on the Android phone |
| Choose the right song when one was not found, confirm many removals | no: the message says so, then you do it on the Android phone |
| Sign in again when a service ends the session | no: on the Android phone |

The Android app has no page you can open from another device. If you want to command everything
from the iPhone, you need the [Trackhop server](iphone), whose page sits on its home screen like an app.

You can also have both: [the phone and the server](phone-and-server) take turns on each playlist, so the
old phone keeps the services that the server does not have.

## Honest limits

- **It is as reliable as an old phone.** Without Wi-Fi or power nothing runs. When they are back, the syncs
  start again by themselves; after a power cut that turned it off, you have to switch it on and unlock it.
- **The quick sign-ins are not official interfaces.** They can stop working when a service changes its site, until
  a new version of Trackhop.
- **Sessions can end.** Trackhop renews them twice a day, but a service can still ask you to sign in again. You
  find out on the iPhone when the next sync fails, if you ticked *A sync failed*.
- **An old Android no longer gets security updates.** Use the phone for nothing else, don't install other apps, and
  leave it on your home Wi-Fi.
- **One place for each sync.** If you also use Trackhop elsewhere, don't run the same sync in both.

[Italiano](vecchio-telefono-android-server) · [Trackhop on iPhone and iPad](iphone) · [All guide pages](./)
