# Use Trackhop Desktop from a phone: design and threat model

Status: built on branch `phone-access` for 2.5.0, before its security review. Steps 1 (home network) and 2
(away from home, through Tailscale). Push notifications are not part of it.

## What the person gets

Settings › **Use from your phone**. Off, Trackhop Desktop is exactly what it was. On, the phone opens the
Trackhop of the computer: scan a code, tap "Pair", put it on the home screen. The computer has to be on.

## The shape: a second door, not an open front door

The page on `127.0.0.1:8642` does not change at all: same socket, same Host check, same refusal of proxied
requests, no password. Phones use a **second listener** ("the door", port 8643: the page's port + 1), which exists
only while the switch is on, with rules of its own:

```
the computer  -> 127.0.0.1:8642  -> Web.handle                          (as in 2.4.6)
a phone       -> 192.168.1.20:8643 --\
                                      PhoneDoor (peer, Host, Origin, session, what a phone may do) -> Web.handle
Tailscale     -> 127.0.0.1:8643 -----/
```

Why not `loopbackOnly = false` on the one listener, as first planned:

- "off = as today" is then true by construction: no socket, no thread, no file, no command run.
- the owner's page never restarts, so turning it on or off cannot break the window that is showing it;
- "is this the owner or a phone?" is answered by *which socket* the request came in on, never by an address or a
  header. A bug in the door cannot make the front door ask for less;
- the door has its own few threads: somebody flooding it does not stop the computer's own pages.

The door binds **one address at a time** (the computer's private IPv4 on the network that was approved), never
`0.0.0.0` and never IPv6. A home IPv6 address is often a public one; nothing listens there.

## Files

| File | What |
|---|---|
| `PhoneAccess.kt` | the switch and its state (`phone.json` in the data folder, owner-only): on/off, password hash, networks, phones |
| `PhoneDoor.kt` | the listeners, the gate in front of `Web.handle`, the watch on the network |
| `PhoneRules.kt` | what a phone may not do |
| `PhoneNetwork.kt` | which network this is (address, gateway, the gateway's hardware address) |
| `Tailnet.kt` | Tailscale, if it is installed |
| `PhoneAccessWeb.kt` | the page in Settings, and the phone's own pages (pair, sign in, home screen) |
| `PasswordWeb.kt` | Docker only: the sign-in page next to the browser's password box (see "Docker") |

## Getting a phone in

**Pairing is the main way.** The QR code carries `http://<address>:8643/phone/pair?c=<code>`. The code is random
(128 bits), works **once**, for **five minutes**, and only the owner's window can make one (`LocalOwner`). Opening
the link shows one button; the press (a POST) uses the code, so a camera app that fetches the link to preview it
does not burn it. The phone gets its own session: 256 random bits in a cookie, of which the computer keeps only the
SHA-256. Each phone is in a list with its name, when it was last here and from which address, and a "Sign out" button.

**No camera?** The same page shows a short code to type (8 characters, about 40 bits), same life, same one use, with
the password limit in front of it.

**The password** is compulsory to turn the switch on (a strong one is proposed) and is the spare key: for a phone
that cannot scan while nobody is at the computer. It is kept as a salted PBKDF2 hash. The QR code never carries it: a
QR code is photographed, shared, seen over a shoulder, and a password is for ever and for every phone.

**The home-screen app.** iOS may give it a cookie jar of its own, so a phone paired in Safari could be asked to sign in
again. The page after pairing therefore has an address with a second one-time code (15 minutes, bound to that same
phone); it is what the home-screen icon opens first. Used or expired, it does nothing. If iOS does otherwise, the
person sees the sign-in page and types the short code or the password, once.

Sessions end after 30 days without use, or 180 days after pairing. A session made on the home network is not good on the
Tailscale address, nor the reverse: one read off the Wi-Fi opens nothing from outside.

## Threat model

Who we defend from: other devices on the same network, web pages open in any browser of the house, strangers in a
café, other users and programs of the computer, somebody who picks up a paired phone. What we protect: the sign-ins to
the music services first, then the computer, then the playlists.

| Attack | Answer |
|---|---|
| Never turned on | No door. Tests pin it: no second port, no `phone.json`, 2.4.6's answers |
| A device on the network opens the pages | Nothing without a session, but the sign-in page, the icons and "ok" on `/health` |
| Guessing the password | `LoginLimit`: 5 free tries, then waits that double up to 15 minutes per device, up to 1 minute for everybody together. Phones already in, and pairing by QR, are not slowed. One hash at a time |
| Guessing the short code | The same limit; 40 bits for 5 minutes |
| Guessing the QR code or a session | 128 and 256 bits |
| DNS rebinding | The `Host` must be the very address and port of that listener, the computer's own `.local` name, or the Tailscale name. Not "any private address", not "any local name" |
| CSRF from a page open on the phone | Cookie `HttpOnly; SameSite=Strict`; every POST must carry an `Origin` equal to the door's own address, a missing one is refused; `Sec-Fetch-Site: cross-site` is refused for anything but opening a page |
| Clickjacking, injected forms | `X-Frame-Options: DENY`, CSP with `frame-ancestors 'none'; form-action 'self'; base-uri 'none'; object-src 'none'` |
| A request from a public address (a forwarded port on the router) | The peer must be in a private IPv4 range. A router that hides the source address behind its own cannot be told apart: then the session is what stands |
| Somebody puts a tunnel or proxy in front of the door | Requests with forwarding headers are refused on the home address |
| **The laptop goes to a café** | The switch belongs to the *network*, not to the computer: see below |
| A stolen or lost phone | "Sign out" on the computer, for one or for all; and what a phone may not do, below |
| Another user or program of the computer | Turning on, codes, the list's buttons need Trackhop's own window (`LocalOwner`), as the API token does |
| Another server on the same computer, another port | Browsers do not separate cookies by port: it would receive the cookie. Said here, not solved on http. On Tailscale the cookie is `__Host-` and `Secure` |
| **Somebody listening on the Wi-Fi** | Not solved at home: see "http" |
| Flooding the door | Its own 8 threads and connections; the computer's pages go on. No attempt to survive a determined one |
| The data folder is copied | Hashes only: no session, code or password can be made from `phone.json` |

### http at home, said honestly

At home the page is plain http: whoever can listen on the Wi-Fi (a guest with the Wi-Fi password and the skill, a hacked
device) can read the pages and the phone's cookie, and use Trackhop as that phone until it is signed out. Pairing makes this smaller, not
nothing: no password is sent, the cookie opens one phone's limited view, it can be revoked, and it is no good outside
that network. The page says so, next to the switch.

Is https within reach at home? Looked at, no:

- *A certificate of our own*: Safari shows a full-page warning, and the person learns to tap through warnings.
- *Our own authority installed on the iPhone*: a profile, then a second hidden switch in the settings. Whoever steals its
  key can read all of that phone's traffic. Worse than the problem.
- *Real certificates for `*.something.trackhop.org` pointing at private addresses* (Plex does it): needs a service of
  ours, always on, that knows every home's address. "Nothing of ours on the internet" rules it out.
- *Encryption in the page's script*: the script itself comes over http, and browsers switch WebCrypto off there.
- *Tailscale*: real https with a real certificate, free for personal use, at home too. This is the answer, and the page
  offers it to whoever wants the wire closed.

### Another network

A café also hands out 192.168.1.x. So the switch remembers the **networks** it was turned on in, each known by its
gateway: IP address and hardware (MAC) address, hashed. The door opens an address only on a network in the list.

- On another network it closes by itself, and the page says: "You are on another network, phones are off here", with a
  button to allow this one too. Back home it opens again, with nobody doing anything.
- The addresses are looked at every 5 seconds, the gateway every minute and at once when an address changes or the clock
  jumps (sleep). A request that finds the last look older than 90 seconds waits for a new one, so a laptop
  that wakes in a café answers nobody first.
- Where the gateway's hardware address cannot be read (some sandboxes, phone hotspots), the network cannot be
  recognised: "on" then lasts until the address changes, the computer sleeps or Trackhop restarts. It fails closed.
- Somebody who knows the home router's MAC address could imitate it in a café. They would still face the sign-in page.

VPNs, Docker, WSL and virtual machines: an address counts only if a default gateway is in its own subnet, and
point-to-point and virtual interfaces are left out. Ethernet and Wi-Fi on the same router are one network with two addresses.

### Away from home

`tailscale serve --bg 8643` on the computer (typed by the person: we show it, we do not run it) gives
`https://<computer>.<tailnet>.ts.net`, reachable only by the person's own devices. With "Away from home" on, the door also
listens on 127.0.0.1 and accepts exactly that name. **Funnel** would put it on the public internet: requests it
brings carry `Tailscale-Funnel-Request` (read in Tailscale's `serve.go`), and the client address must be a tailnet
one (100.64/10 or fd7a:115c:a1e0::/48); both checks refuse it. A phone signs in there as at home.

## What a phone may not do

A phone gets the whole program *minus* what would turn a borrowed phone into the owner's sign-ins or computer. The door
refuses, with a page that says to do it on the computer:

- **sign-ins to services**: connecting, disconnecting, keys, addresses, headers. Not only typing: changing the *address* of a server
  while its saved password stays would send that password anywhere. Their return page is 127.0.0.1 anyway;
- **export and restore**: Backup & restore, the `.trackhop` file (with or without sign-ins), "Start from scratch";
- **addresses that carry a saved secret or receive data**: notification channels, webhook, Lidarr, AI provider;
- **folders of the computer**: every form that sets one;
- **code**: plugins and updates;
- **the program**: Quit, Show, `/unlock`, this switch, new codes;
- **the API, MCP, OAuth and calendar addresses**: the door does not serve them at all. The API token and the command line go on as
  before on 127.0.0.1. (Siri Shortcuts would want the API: a later, separate decision.)

Rules are allow-lists where it matters: an unknown page or tool is refused until somebody lists it, and a test fails if a new
tool is in neither list. `ownerHere()` is false for any request from the door, whatever cookies it has: a second lock on the
same things.

## Turning it off

"Turn off" closes the sockets and open connections at once; the phones stay in the list, for the next time. "Sign out all phones" ends
every session. "Start from scratch" deletes `phone.json` with the rest.

## Things that go wrong

- **Port taken**: when turning on, the next free port of ten is taken and remembered (the home-screen icon holds it). Taken
  later by another program: the page says so, and the door tries again every few seconds.
- **The address changes** (the router gives another one): the icon stops working. The page shows the `.local` name as a
  second address, which follows the computer, and "The phone does not open the page?" suggests a fixed address in the router.
- **Windows Firewall** asks the first time something listens on the network. If the person cancels, or is not an administrator,
  Windows writes *block* rules and does not ask again (Microsoft Learn, "Windows Firewall rules"). The page says it before
  the switch, and how to undo it after. macOS asks only if its firewall is on.
- **Sleep**: a sleeping computer answers nobody. Said on the page.

## Seen working, and where

The tests (`PhoneDoorTest`, `PhoneNetworkTest`, `PasswordWebTest`) use real sockets. The whole way was also driven with two real
browsers and the real program on a pretend home network (Linux network namespaces: a computer, a router, a phone): off, on, the QR code
read from a picture, pairing, the home-screen app with cookies of its own, another router with the same numbers (closed within a minute), home
again (open by itself), off. Not seen: a real iPhone, Windows, macOS, Tailscale.

## Docker

Nothing changes in who gets in: the same password. What changes is how a browser can give it (`PasswordWeb.kt`).

With `SONGPORT_PASSWORD` alone the server used only the browser's own password box (HTTP Basic). Others report that an app on
an iPhone's home screen never shows that box: a dead end there. So there is a sign-in page too, `/login`, with a session:

- **Basic is untouched**: a request with the password in it is answered as before, on every address, and makes no session. Scripts get the
  same bare 401 with the same header. The API, the MCP and the command line keep their own token.
- **A browser with the box still gets the box** (401 and `WWW-Authenticate`), so a password saved there goes on working; what is
  under it, if the box is cancelled, is now the sign-in page. Only iPhones, iPads and Apple's web views that are not Safari are sent to
  `/login` at once, without the box.
- The session is the shared server's (`Sessions`, `sessions.json`: hashes, 30 days, over when the password changes), not a third kind. The
  phones' own (`phone.json`) stays apart: it belongs to a listener and to a list of phones, which a server has not.
- Cookie `HttpOnly; SameSite=Lax` (Strict would show the sign-in page to whoever arrives by a link), `Secure` when that request came over
  https, with the port in its name, since browsers send cookies to every port of a host. Every POST still passes `sameOrigin`.
- One `LoginLimit` for both ways: the page is no way around the box's waits, nor the reverse.
- Sign out, for this browser or for every one: in Settings.

Nothing else changes in how it is protected. Settings › Use from your phone shows the address the browser is using, its QR code (address
only: Docker has `SONGPORT_PASSWORD`), the home-screen steps, a warning without a password, and the Tailscale command.

## Several people

Desktop is one person's. Every paired phone is that person's Trackhop. Families who want their own: Docker with `SONGPORT_MULTIUSER`.
