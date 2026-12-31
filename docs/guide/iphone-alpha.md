---
published: false
title: Try the Trackhop alpha on iPhone
description: Two ways to install the first Trackhop alpha for iPhone with a free Apple Account, what works and what does not, the renewal every 7 days, and what to send when something fails.
i18n: iphone-alpha
bridge: false
---

# Try the Trackhop alpha on iPhone

> The steps below come from the tools' own pages, read on 30 December 2026. **Nobody of us has done them on a real iPhone
> yet.** What only that can settle is marked *(not tried by us)*.

This is an **alpha**: a first try, for people who like trying things. It can stop, get things wrong or lose its data.
Use test playlists, not the ones you care about.

## What works, and what does not

It is Trackhop as on Android: the same five places at the bottom, the same tools, running on the iPhone itself. Nothing of
yours goes through a server of ours.

Works in our tests on four real iPhones (SE 2022 with iOS 15.4, 16 with 18.6, 17 with 26.6, 18 Pro with 27.2), with a
made-up music server:

- signing in to your own music server (Navidrome and others that speak Subsonic), with its address and password;
- syncs from a list to a server, with the songs it did not find;
- a list typed or pasted;
- a long sync after you leave the app: on iOS 26.6 and 27.2 it went on for the whole ten-minute test; on iOS 18 iOS
  stops it after about half a minute, and it goes on from there when you come back ([more below](#when-you-leave-the-app));
- the light and the dark theme.

Only on a simulated iPhone so far: the sign-in page of a music service (a made-up one), duplicates, a list brought in as a
file, locking the app (never with a real Face ID or code).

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
  A sync goes on for at least ten minutes with the app closed on iOS 26.6 and 27.2: that is how long we measured.
- After a while iOS may ask on the lock screen whether to continue: tap **Continue**. In our tests on iOS 26.6 it asked after about four minutes, and
  with no answer the sync was still going twenty minutes later; we cannot say that it always does.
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

The app is **not on the App Store yet**. Apple lets you put an app on your own iPhone with a free Apple Account, through a
computer. The tools that do it are free and open source, and made by other people, not by us. You need:

- an **iPhone or iPad with a passcode**, with iOS 15 or later;
- a **computer** (Windows, Mac or Linux) and a **cable**. There is no way without a computer;
- an **Apple Account**, free. You type its password into these tools. They say they send it only to Apple, but we cannot
  check that for you, so we suggest **a second Apple Account made for this**. Apple asks for a phone number and a code on
  every new account; the number can be the one you already use. Always use the same account: with another one the app
  starts again from empty;
- **Wi-Fi**;
- a **free place**: Apple allows 3 apps installed this way on one iPhone.

**What you risk.** Apple allows this for developers who try their own apps; these tools use it for everybody's. We found no
report of an account closed for it. SideStore's own help says that some accounts were locked when the sign-in went through
old helper servers: one more reason for a second account. To install, you turn on *Developer Mode* (from iOS 16), which makes the iPhone a little less protected: turn it off
when you stop.

### Which way?

| | **A. The short way** | **B. With SideStore** |
|---|---|---|
| On the computer | iloader | iloader |
| On the iPhone | nothing more | SideStore and WireGuard |
| Steps | 4 | 7 |
| Time, about *(not tried by us)* | 15 minutes | 30 to 40 minutes |
| Every 7 days | cable and computer again, 3 minutes | on the iPhone, on Wi-Fi, 1 minute |
| Updates | you download the new file | SideStore shows them |
| Places used, of 3 | 1 | 2 |
| Password typed | once, on the computer | twice: computer and iPhone |

**Take A** to try Trackhop for a week or two. **Take B** if you want to keep it and renew without the computer.
You can go from A to B later and keep your data, if you use the same Apple Account and do not delete Trackhop
*(not tried by us)*.

{% if site.data.iphone_alpha.sidestore_broken %}
> **State on 30 December 2026.** Since 26 December many people cannot sign in **inside SideStore**: it answers *"Your
> account information was entered incorrectly (-20970)"* with the right password
> ([their issue 1861](https://github.com/SideStore/SideStore/issues/1861)). No corrected SideStore is out yet. iloader was
> corrected on 26 December (version 2.4.8). **Until SideStore is corrected, take way A.** We update this line.
{% endif %}

Your computer and your iOS change only these points:

- **Windows**: install [iTunes](https://www.apple.com/itunes/download/win64) first, from Apple's site. iloader needs its
  drivers. 32-bit Windows and Windows 10 on Arm do not work. **Mac**: nothing more. **Linux**: `usbmuxd`, often there already.
- **iOS 15**: no Developer Mode to turn on. **iOS 16 and 17**: Developer Mode. **iOS 18 and later**: Developer Mode, and
  the iPhone restarts once more when you trust the app.
- **iOS 16**: several people report that SideStore cannot reach the iPhone
  ([issue 1466](https://github.com/SideStore/SideStore/issues/1466)), a few on iOS 18 and 26 too. On iOS 16 take way A.
- **iOS 27 and iPadOS 27**: some reports of renewals that fail in SideStore. If it happens, take way A and tell us.

## A. The short way

1. **On the computer**, install [iloader](https://iloader.app) (on Windows: iTunes first). Download **Trackhop.ipa** from
   [our iPhone page](/ios/).
2. Connect the iPhone with the cable and unlock it. Tap **Trust** on the iPhone and type your passcode. In iloader sign in
   with the Apple Account and choose your iPhone.
3. Click **Import IPA** and choose the file you downloaded (its name is `Trackhop-iphone-` and the
   version). Wait for the end.
4. **On the iPhone**, open **Settings › General › VPN & Device Management**, tap your Apple Account under *Developer App*,
   then **Trust**. On iOS 18 and later the button is **Allow & Restart**. From iOS 16, also turn on
   **Settings › Privacy & Security › Developer Mode** (at the bottom): the iPhone restarts and asks once more.

Open Trackhop. Steps 3 and 4 are *(not tried by us)* with Trackhop.

**Every 7 days**, and for every update: connect the iPhone, open iloader, **Import IPA** with the newest file from
[our iPhone page](/ios/).
Do **not** delete Trackhop first: your data stays only if you install over it *(not tried by us)*.

**Too often?** A Mac or PC that is always on can renew it by itself, without the cable: [Renew by itself](#renew-by-itself).

## B. With SideStore

These are the steps of [SideStore's guide](https://docs.sidestore.io/docs/installation/prerequisites), as it is since
26 December 2026. If the two differ, follow theirs.

SideStore talks to your own iPhone through a small VPN. Nothing leaves the phone. Its guide now uses the free **WireGuard**
app. The apps it used before, LocalDevVPN and StosVPN, are no longer in the App Store: if you still have one of them, turn
it on in place of WireGuard and skip steps 1 and 5.

1. **On the iPhone**, install [WireGuard](https://apps.apple.com/app/wireguard/id1441195209) from the App Store. Download
   [SideStore's tunnel file](https://github.com/SideStore/SideStore/releases/download/0.3.1/SideStore.conf). In WireGuard tap
   **+**, **Create from file or archive**, choose `SideStore.conf`, and **Allow** the VPN. Turn the **SideStore** tunnel on.
2. **On the computer**, install [iloader](https://iloader.app) (on Windows: iTunes first).
3. Connect the iPhone with the cable and unlock it. Tap **Trust** on the iPhone. In iloader sign in with the Apple Account,
   choose your iPhone, then **SideStore (Stable)**. iloader also puts the *pairing file* on the phone: it is what lets
   SideStore install apps.
4. **On the iPhone**, trust the app and turn on Developer Mode, as in step 4 of way A.
5. With the WireGuard tunnel on, open **SideStore** and allow the local network if it asks. Go to
   **Settings › User Customizations**, turn on **EMProxy (WireGuard) Server**, tap **Restart Now**, and open SideStore again.
6. In SideStore sign in with **the same Apple Account**. In **My Apps** tap the **7 DAYS** counter next to SideStore. If it
   asks about the certificate, say **Yes** or **Refresh Now**. SideStore closes and comes back after a few seconds.

7. With the tunnel on, open [our iPhone page](/ios/) on the iPhone and tap
   **Add to SideStore**. Open **Trackhop** in SideStore and install it.

All of way B is *(not tried by us)*.

**You already use WireGuard** for your server at home? Then you have the app and know step 1. Two things to know:
iOS runs one tunnel at a time, so your home tunnel is off while the SideStore one is on. You need the SideStore tunnel only
while you install, update or renew: a minute. And if your home tunnel turns itself on (*On-Demand*), it can take the place
back in the middle: turn On-Demand off for that minute *(not tried by us)*. Do not put the two tunnels into one.

**Every 7 days**, on the iPhone itself:

- **By hand**: on Wi-Fi (mobile data is not enough), turn the SideStore tunnel on, open SideStore, **My Apps › Refresh All**.
  Do it every five or six days. If it fails, close SideStore completely, open it and try again: with WireGuard this is a
  known fault ([issue 1839](https://github.com/SideStore/SideStore/issues/1839)).
- **By itself**: SideStore tries in the background, but iOS decides when. Do not count on it. In Apple's Shortcuts app there
  is also **Refresh All Apps**, which you can run on a schedule; Wi-Fi and the tunnel still have to be on.
- **Trackhop reminds you** from two days before, with one line at the top, and with a notification if you allow them. After a renewal by
  SideStore it cannot see the new date: close the line. From the second week on it says nothing, so keep a reminder of your own.
- **Do not let the 7 days run out.** SideStore runs out together with Trackhop, and then it does not open either. You then
  need the computer: do step 3 again **without deleting anything**, and renew *(not tried by us)*.
- The computer also comes back if the pairing file stops working: after an iOS update, sometimes on other days too.
  [Replace it with iloader](https://docs.sidestore.io/docs/advanced/pairing-file).

**Updates**: SideStore shows **Update** next to Trackhop when there is one.

## Renew by itself

Apple's 7 days cannot be made longer with a free account. What you can do is let something renew for you. **All of this
is *(not tried by us)***: keep looking at the days left once a week until you have seen it work twice.

### On the iPhone, with SideStore (way B)

No computer, and no password stored anywhere new. You need way B working, and iOS 17 or later for step 3 as written.

1. **Keep the tunnel ready.** If you use no other VPN: in WireGuard open the **SideStore** tunnel, tap **Edit**, and under
   **On-Demand Activation** turn on **Wi-Fi**. The tunnel then comes on by itself on Wi-Fi. It only reaches your own
   iPhone, so it changes nothing else. If you do use another VPN (your home WireGuard, Tailscale), skip this and see below.
2. Open Apple's **Shortcuts** app, **Automation**, **+**, **Time of Day**. Choose a time when the iPhone is at home on Wi-Fi,
   for example 04:00, **Weekly**, on two days (say Monday and Thursday). Choose **Run Immediately**.
3. Add the action **Refresh All Apps** (it is SideStore's). Tap **Done**.
4. The day after the first run, open SideStore: next to Trackhop it should say **7 DAYS** or **6 DAYS**.

**You use another VPN.** iOS runs one at a time. In step 3 put three actions in this order: Apple's own **Set VPN** (Connect,
*SideStore*), then **Refresh All Apps**, then **Set VPN** again (Disconnect, *SideStore*). If your home tunnel is
*On-Demand*, it may take the place back before the renewal ends.

**If it stops working**: close SideStore completely and open it again (a known fault with WireGuard,
[issue 1839](https://github.com/SideStore/SideStore/issues/1839)). Whether it runs with the iPhone locked is not known to us:
tell us what you see.

### Without SideStore

Then a computer has to do it: it must stay on, on the same Wi-Fi as the iPhone, and it keeps a sign-in to your Apple
Account. Use the **second Apple Account** for this, never your main one.

- **A Mac or a Windows PC that is always on**: [AltStore Classic](https://faq.altstore.io/altstore-classic/how-to-install-altstore-windows)
  with its program AltServer renews in the background. It needs **iOS 17.4 or later** and uses 2 of your 3 places. Add
  Trackhop to AltStore from [our iPhone page](/ios/).
- **A home server without a screen** (NAS, Raspberry Pi, Docker): there are command-line tools that sign and install, but
  none we can recommend today, and we publish no ready-made setup: it would keep a sign-in to your Apple Account on the
  server, and Apple changed its sign-in three times in the last weeks. If you build one that works for a month, tell us in
  the discussions.

### Longer than 7 days

Only with a paid Apple Developer account of your own: apps then last a year. Trackhop is not on the App Store yet.

## With both ways

- **The first time you add a server at home**, the iPhone asks if Trackhop may find devices on your **local network**: allow
  it. You can change it in **Settings › Privacy & Security › Local Network**.
- **After 7 days without a renewal** Trackhop no longer opens. Your data is still there: renew, do not delete
  *(not tried by us)*.
- **Never delete Trackhop to "fix" something**: deleting it deletes its servers, syncs and passwords.

## When something fails

**iloader or SideStore does not install, sign in or renew?** We cannot fix that, but tell us where you stopped: it is what we
most need to know. Their own help: [SideStore's common problems](https://docs.sidestore.io/docs/troubleshooting/common-issues)
and [error codes](https://docs.sidestore.io/docs/troubleshooting/error-codes); for iloader, the *idevice* Discord linked from
[its page](https://iloader.app).

**Trackhop does something wrong?** Tell us with [this form](https://github.com/xlollx/Trackhop/issues/new?template=iphone_alpha.yml),
in English or Italian. It asks for:

- how you installed it (A or B), and the versions of iloader and SideStore (the log already says the iPhone model, the iOS version and
  Trackhop's);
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

It works? [Tell us that too](https://github.com/xlollx/Trackhop/issues/new?template=iphone_alpha.yml), with the iPhone model, the iOS version and the way you took. We have no iPhone of our own, so it
is how we learn where it runs.

## Stop trying it

Delete Trackhop like any other app. The playlists it made stay on your services. If you have no other app installed this
way, delete SideStore too, delete the **SideStore** tunnel in WireGuard, and turn off Developer Mode.

[Italiano](alpha-su-iphone)
