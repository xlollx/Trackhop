---
published: false
title: Try the Trackhop alpha on iPhone
description: How to install the first Trackhop alpha for iPhone with SideStore, what works and what does not, the renewal every 7 days without a computer, and what to send when something fails.
i18n: iphone-alpha
---

# Try the Trackhop alpha on iPhone

> **Draft, not published.** The points marked *(to be confirmed)* have not been tried on a real iPhone yet.

This is an **alpha**: a first try, for people who like trying things. It can stop, get things wrong or lose its data.
Use test playlists, not the ones you care about.

## What works, and what does not

It is Trackhop as on Android: the same five places at the bottom, the same tools, running on the iPhone itself. Nothing of yours goes through a server of
ours.

Works in our tests on four real iPhones (SE 2022 with iOS 15.4, 16 with 18.6, 17 with 26.5, 18 Pro with 27.2), with a made-up
music server:

- signing in to your own music server (Navidrome and others that speak Subsonic), with its address and password;
- syncs from a list to a server, with the songs it did not find;
- a list typed or pasted;
- a long sync after you leave the app: on iOS 26.6 and 27.2 it went on for the whole ten-minute test; on iOS 18 iOS
  stops it after about half a minute, and it goes on from there when you come back ([more below](#when-you-leave-the-app));
- the light and the dark theme.

Only on a simulated iPhone so far: the sign-in page of a music service (a made-up one), duplicates, a list brought in as a file,
locking the app (never with a real Face ID or code).

Not tried yet with a real account of any music service. If one does not sign in, that is what we want to hear about.

Does not work, or not yet:

- **syncs that start by themselves at a set time**: iOS lets no app do that. A sync that is due starts when you open Trackhop. For syncs
  every night, use [Trackhop on Docker](docker) or [Desktop](desktop), and the iPhone to look at them;
- **official sign-ins without a key**: Spotify, TIDAL, Deezer and YouTube Music ask for a free developer key of your own, as on
  Docker. Each service's page in Trackhop says how to get it. **Apple Music's** official way is not there yet;
- **languages**: many pages are in English only;
- the Android app's widgets and shortcuts.

## When you leave the app

What happens to a sync you started when you go to the Home screen or lock the iPhone depends on its iOS:

- **iOS 26 and later**: it goes on. iOS itself shows how far it is, at the top of the screen and on the lock screen, with a button to stop
  it. How long it goes on is up to iOS, which can stop it at any time, for example when it needs the memory.
  Measured on iOS 26.6 and 27.2: it was still going at the end of a ten-minute test; on 26.6 also of three more minutes with the iPhone locked. Longer
  than that we have not tried.
- During a long sync iOS may ask on the lock screen: **"Do you want to continue running this task in the background?"** Tap **Continue**. If nobody
  answers, iOS may stop it *(to be confirmed)*: do not count on it for a long sync at night.
- **iOS 15 to 18**: iOS stops every app about half a minute after you leave it. Leave Trackhop open: it can keep the screen on for you,
  black and as dark as it gets. Best on the charger: under 20% of battery it lets the screen turn off.

Either way, a sync that is stopped waits at the song it was at, a notification says so, and it goes on when you open Trackhop. Nothing is
added twice.

If you installed Trackhop with **SideStore 0.6.3 or earlier**, syncs stop after half a minute on iOS 26 and later too: update SideStore to 0.6.4 or
later and install Trackhop again. Also check that **Settings › General › Background App Refresh** is on for Trackhop.

**With Apple's Shortcuts** (iOS 16 and later): Trackhop has an action, **Sync now**, for an automation of yours, such as a time of day or
the charger. Without opening the app iOS gives it about half a minute. That is enough when little has changed; the rest waits for the next time, or for when
you open Trackhop *(to be confirmed on a real iPhone)*.

## Before you start

The app is not on the App Store. You install it with [SideStore](https://sidestore.io), a free app made by other people,
not by us. Leave yourself some time for the first install: it does not always work at the first try. You need:

- an iPhone or iPad with a passcode. SideStore asks for **iOS 15 or later**, but people report trouble on iOS 16, and
  iOS 27 is *(to be confirmed)*;
- a **computer** (Windows, Mac or Linux) and a cable, for the first install only;
- **Wi-Fi**: mobile data is not enough;
- an **Apple Account**, free. You type its password in iloader and in SideStore, so we suggest a second account made for
  this. Always use the same one: with another account the app starts again from empty;
- a free place: Apple allows **3 apps** installed this way, and SideStore is one of them.

### The VPN app

SideStore needs a small VPN app to talk to your own iPhone. Nothing leaves the phone. Its guide asks for **LocalDevVPN**,
but Apple has removed it from the App Store.

- **You had it before**: download it again from your purchases in the App Store.
- **You never had it**: use the free **WireGuard** app from the App Store, set up as in step 4 *(to be confirmed)*.
- **Or without any VPN**: [AltStore Classic](https://faq.altstore.io/altstore-classic/how-to-install-altstore-windows), from
  which SideStore was born, installs apps the same way with a program on your computer, AltServer. The renewal then needs that
  computer on, with AltServer open, on the same Wi-Fi *(to be confirmed: we have not tried Trackhop with it)*.

## Install SideStore

These are the steps of [SideStore's guide](https://docs.sidestore.io/docs/installation/prerequisites): if the two differ,
follow theirs.

1. **On the computer**, install [iloader](https://iloader.app). On Windows install
   [iTunes](https://www.apple.com/itunes/download/win64) first.
2. Connect the iPhone with the cable and tap **Trust**. In iloader sign in with the Apple Account, choose your iPhone, then
   **Install SideStore (Stable)**. iloader also puts the *pairing file* on the phone: it is what lets SideStore install apps.
3. **On the iPhone**, open **Settings › General › VPN & Device Management**, tap your Apple Account, then **Trust**. On iOS 18
   and later the button is **Allow & Restart**. From iOS 16, also turn on **Settings › Privacy & Security › Developer Mode**:
   the iPhone restarts.
4. **The VPN.** With LocalDevVPN: open it and tap **Connect**. With WireGuard *(to be confirmed)*:
   1. in SideStore open **Settings › User Customizations** and use **Export WireGuard Config** to send the file to WireGuard;
   2. in the same place turn on **EMProxy (WireGuard) Server**: SideStore closes, open it again;
   3. in **Settings › Connection Config**, under **User Configuration**, write `10.7.0.1` in **Device IP**;
   4. turn the tunnel on in WireGuard.
5. Open SideStore and sign in with **the same Apple Account**. In **My Apps** tap the **7 DAYS** counter next to SideStore.
   If it asks about the certificate, say yes. SideStore closes and comes back after a few seconds.

## Install Trackhop

1. With the VPN on, open this link on the iPhone: `sidestore://source?url=https://trackhop.org/ios/source.json`
   *(not online yet)*. It adds Trackhop to SideStore.
2. Open **Trackhop** in SideStore and install it.
3. The first time you add a server at home, the iPhone asks if Trackhop may find devices on your **local network**: allow it.
   You can change it in **Settings › Privacy & Security › Local Network**.

## Every 7 days

Apple lets apps installed this way work for **7 days**. Then they no longer open until you renew them. It is Apple's rule for
free accounts, and we cannot change it. **You renew it on the iPhone itself, without a computer**:

- **By hand**: on Wi-Fi, turn the VPN on, open SideStore, **My Apps › Refresh All**. Do it every five or six days. If it fails
  with WireGuard, close SideStore completely, open it and try again.
- **By itself**: SideStore tries in the background, but iOS decides when. Do not count on it. In Apple's Shortcuts app there
  is also **Refresh All Apps**, which you can run on a schedule; Wi-Fi and the VPN still have to be on.
- **Trackhop reminds you** from two days before, with one line at the top, and with a notification if you allow them. After a renewal by
  SideStore it cannot see the new date: close the line. From the second week on it says nothing, so keep a reminder of your own.
- **Your data stays** when you renew. If the 7 days have passed, do not delete the app: renew it
  *(to be confirmed on a real iPhone)*.
- The computer comes back only if the pairing file stops working: after an iOS update, sometimes on other days too. Connect the iPhone to the computer and
  [replace it with iloader](https://docs.sidestore.io/docs/advanced/pairing-file).

## Updates

SideStore shows an **update** next to Trackhop when there is one. Do not delete the app first: deleting it deletes its data.

## When something fails

**SideStore does not install, sign in or renew?** We cannot fix that: see
[its list of common problems](https://docs.sidestore.io/docs/troubleshooting/common-issues).

**Trackhop does something wrong?** Tell us in an
[issue](https://github.com/xlollx/Trackhop/issues/new/choose), in English or Italian. Write:

- SideStore's version (the log already says the iPhone model, the iOS version and Trackhop's);
- which music services or server you use (for example Navidrome 0.58), and whether the iPhone was at home or away;
- what you did, what you expected and what you saw. A picture helps;
- the log: **Settings › Log**, then **Report on GitHub**, which fills in the issue for you. When the log is too long for it, the whole
  of it is in your clipboard, to paste.

Rather not on GitHub? **Settings › Log › Share the log** makes a text file and opens iOS's share
sheet: Mail, Messages, Files. If Trackhop does not start, or its page stays blank, **Share the log** is there too, on that same
screen. If Trackhop closes by itself, the next time you open it one line at the top offers the log.

**Nothing is ever sent without your tap.** Trackhop takes out of the log the keys, addresses and account names it recognizes; names of
playlists, songs and artists stay. Issues are public: read the log, look at the picture, and take out what is yours before you
send them. Never send passwords, your server's address or your Apple Account.

It works? Tell us that too, with the iPhone model and the iOS version. We have no iPhone of our own, so it is how we learn
where it runs.

## Stop trying it

Delete Trackhop like any other app. The playlists it made stay on your services. If you have no other app from SideStore,
delete SideStore and the VPN app too, and turn off Developer Mode.

[Italiano](alpha-su-iphone)
