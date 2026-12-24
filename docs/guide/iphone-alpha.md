---
published: false
title: Try the Trackhop alpha on iPhone
description: How to install the first Trackhop alpha for iPhone with SideStore, what it does and does not do, the renewal every 7 days, and what to send when something fails.
i18n: iphone-alpha
---

# Try the Trackhop alpha on iPhone

> **Draft, not published.** The points marked *(to be confirmed)* have not been tried on a real iPhone yet.

This is an **alpha**: a first try, for people who like trying things. It can stop, get things wrong or lose its data.
Use test playlists, not the ones you care about.

## What it does, and what it does not

It does:

- make a playlist on **your own Navidrome** (or another Subsonic server) from a list of songs: a file (CSV, M3U and
  others) or text you paste;
- copy a playlist from one such server to another;
- show the songs it did not find.

It does not:

- work with Spotify, YouTube Music, Apple Music, Jellyfin or any other service;
- sync by itself: you start each sync, and the app stays open and in front until it ends;
- remove songs, or keep two playlists the same in both directions;
- speak Italian: this version is in English only.

No server of your own? Then this alpha has nothing for you yet. [Trackhop on iPhone](iphone) says what works today.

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
2. Open **Trackhop Alpha** in SideStore and install it.
3. The first time you add a server at home, the iPhone asks if Trackhop may find devices on your **local network**: allow it.
   You can change it in **Settings › Privacy & Security › Local Network**.

## Every 7 days

Apple lets apps installed this way work for **7 days**. Then they no longer open until you renew them. It is Apple's rule for
free accounts, and we cannot change it.

- **By hand**: on Wi-Fi, turn the VPN on, open SideStore, **My Apps › Refresh All**. Do it every five or six days. If it fails
  with WireGuard, close SideStore completely, open it and try again.
- **By itself**: SideStore tries in the background, but iOS decides when. Do not count on it. In Apple's Shortcuts app there
  is also **Refresh All Apps**, which you can run on a schedule; Wi-Fi and the VPN still have to be on.
- **Your data stays** when you renew. If the 7 days have passed, do not delete the app: renew it
  *(to be confirmed on a real iPhone)*.
- After an iOS update the pairing file may stop working, sometimes on other days too. Connect the iPhone to the computer and
  [replace it with iloader](https://docs.sidestore.io/docs/advanced/pairing-file).

## Updates

SideStore shows an **update** next to Trackhop when there is one. Do not delete the app first: deleting it deletes its data.

## When something fails

**SideStore does not install, sign in or renew?** We cannot fix that: see
[its list of common problems](https://docs.sidestore.io/docs/troubleshooting/common-issues).

**Trackhop does something wrong?** Tell us in an
[issue](https://github.com/xlollx/Trackhop/issues/new/choose), in English or Italian. Write:

- the iPhone model and the iOS version;
- Trackhop's version, at the bottom of the page about the alpha, and SideStore's;
- which server you use (for example Navidrome 0.58), and whether the iPhone was at home or away;
- what you did, what you expected and what you saw. A picture helps;
- the log: on the page about the alpha, **Share the log**.

**Never send passwords, your server's address or your Apple Account.** The app takes passwords, addresses and user names out
of the log, but names of songs and playlists stay. Issues are public: read the log, and look at the picture, before you send
them.

It works? Tell us that too, with the iPhone model and the iOS version. We have no iPhone of our own, so it is how we learn
where it runs.

## Stop trying it

Delete Trackhop Alpha like any other app. The playlists it made stay on your server. If you have no other app from SideStore,
delete SideStore and the VPN app too, and turn off Developer Mode.

[Italiano](alpha-su-iphone)
