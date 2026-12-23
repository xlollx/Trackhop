---
title: Use the Trackhop of your computer from your iPhone or Android phone
description: "Open the Trackhop Desktop of your computer from an iPhone, iPad or Android phone and keep it on the home screen, free: how to turn it on, what is safe and what is not, and away from home with Tailscale."
published: false
bridge: false
lang: en
i18n: phone-desktop
---

# Use the Trackhop of your computer from your phone

There is [no Trackhop in the App Store](iphone). Your iPhone can use the Trackhop that runs on **your computer**
(Windows, Mac, Linux) or on **your home server** (Docker), and keep it on the home screen like an app: your
syncs, playlists and tools, free. The same steps work on an Android phone.

The computer does the work, so it has to be **on and awake** while you use it. Syncs that run by
themselves run there, with the phone in your pocket.

## With Trackhop on your computer

You need Trackhop Desktop 2.5.0 or newer, and the iPhone on the **same Wi-Fi** as the computer. Do this **at home**,
on your own Wi-Fi: not in a café, a hotel or an office.

1. On the computer open **Settings › Use from your phone**. It is off until you turn it on.
2. Keep the proposed password somewhere safe, or write your own. You need it only for a phone that cannot scan the code.
3. Press **Turn on and show the code**. If Windows asks whether Trackhop can use your network, choose **Allow**, for
   private networks: if you cancel, Windows blocks phones and does not ask again.
4. Point the iPhone's **camera** at the code, open the link and tap **Pair**.
5. The page that opens shows how to add Trackhop to the home screen. In **Safari**: **Share › Add to Home Screen › Add**.
   On the newest iOS, Share may be inside **•••**.
6. Open **Trackhop** from the home screen. If it asks to sign in, type a new code from the computer, once.
7. On the computer press **Done**: a code nobody used stops working.

The code works once, for five minutes. For another phone, press **Add a phone**.

### What a phone can do, and what stays on the computer

A phone let in can see, run, change and delete your syncs, playlists and files. A phone can also be lost, so
some things are done on the computer only: adding a service or a radio station, signing in to a service, backups,
choosing folders, plugins, updates, and where notifications and keys point to. A phone can follow a playlist by its
link, but not a link that leads to an address inside your home.

### Signing a phone out

On the computer, **Settings › Use from your phone** lists the phones let in. **Sign out** ends one, **Sign out all
phones** ends them all, **Turn off** closes the door to everyone. A phone is signed out by itself after 30 days
without use, and in any case after 180 days. The same page says if somebody tried a wrong code or password.

### On another Wi-Fi

Trackhop lets phones in only on the networks you chose. In a café or an office it closes by itself, and at home it opens
again. For a second home of yours, open the same page there and press **Let phones in here too**.

### Is it safe?

Without the code or the password nobody gets past the sign-in page. But at home the page travels as plain `http`,
**without encryption**, and it is right that you know what that means:

- Somebody on your Wi-Fi who knows how can **read** what the phone sees and **change** it on the way, and use
  Trackhop as that phone until you sign it out. That is a guest with your Wi-Fi password and the skill, or a hacked
  device in the house; not the neighbour, if your Wi-Fi has a good password.
- They do not get your services' sign-ins: a phone never sees them. They get the phones' password only if it is typed on a
  phone, so pair with the code. If a page that says it is Trackhop asks on the phone for your Spotify or Google
  password, it is not Trackhop.
- The phone's own key goes to whoever has the address in the icon. **Do not open the home icon on somebody else's
  Wi-Fi**: another device there may have the same number. The key is of use only to somebody who can also reach
  your home network; if you did open it, sign the phone out and pair it again.
- A name ending in `.local` can be answered by any device on the Wi-Fi. If people you do not know use it, open the
  address with the number.

For a page nobody can read or change on the way, use Tailscale, below: it works at home too.

## Away from home, with Tailscale

[Tailscale](https://tailscale.com) joins your own devices in a private network, free for personal use. Nothing is put on the
internet, and the address is `https`, encrypted.

1. Install Tailscale on the computer and on the iPhone, and sign in to both with the same account.
2. On the computer, **Settings › Use from your phone › Away from home**: press **Let my phones in from Tailscale**.
3. Type the command the page shows, once (`tailscale serve --bg 8643`). The first time Tailscale may give you a link to turn on https.
4. Press **Add a phone**, choose **Tailscale**, and scan the code: this address needs a code of its own.

Every device of your Tailscale network can open the sign-in page, and so can people you shared the computer with there. They
still need a code or the password. Do not use Tailscale **Funnel**: it opens the address to the whole internet.
Trackhop refuses those visitors.

## With Trackhop on a server (Docker)

Open **Settings › Use from your phone** on the server's page, scan the code (it holds the address only), sign in with your password, then
**Share › Add to Home Screen**. The home-screen app may ask for the password again, once. On a plain `http` address the
password crosses your Wi-Fi without encryption: at home that may be fine for you, from outside use https.
[More about Docker](docker#on-your-phone-as-an-app).

## The iPhone does not open the page

- Is it on the same Wi-Fi? Not on mobile data, not on the guest Wi-Fi.
- **Windows**: *Windows Security › Firewall & network protection › Allow an app through firewall*. Tick Trackhop for **Private**. If it is
  there twice or blocked, remove it, then turn the feature off and on again and choose **Allow**. If Windows calls your
  home Wi-Fi *Public*, do not tick Public, which would let Trackhop through in every café: change the Wi-Fi to
  *Private* in *Settings › Network & internet › Wi-Fi*, under your network's properties.
- **Mac**, if its firewall is on: *System Settings › Network › Firewall › Options*.
- Some routers keep devices apart ("AP isolation"): turn that off for your own Wi-Fi.
- A repeater or a second router may put its own number in place of the phone's: connect the phone to the main Wi-Fi.
- Pause a VPN on the phone or on the computer.
- It worked and then stopped: the router may have given the computer another number. The page on the computer shows the address of
  now; reserve it in the router's settings so it stays.

[Italiano](telefono-computer) · [All guide pages](./)
