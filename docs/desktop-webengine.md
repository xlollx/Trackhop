# The browser of Trackhop Desktop and Docker

On the phone the web connectors sign in on the service's real page in a WebView, and some let that
page hand out what their calls need. Desktop and Docker had no browser: the user copied cookies by
hand, and the services that need a page (Amazon Music, Apple Music, the SoundCloud account) were not
there at all. This page is the design of their browser, what it can do service by service, and what
is not known yet.

**State (24 December 2026).** Written for 2.6.0. The whole way, from the button to a call with the
session, runs in `BrowserRealTest` with a real Chromium (and Google Chrome on GitHub) on made-up sites:
Apple Music and SoundCloud on Desktop, Amazon Music on Linux and as it is elsewhere, sessions kept in a
page's storage or shown only in its requests, and Apple Music on Docker through Trackhop's page. Nothing
here was tried with a real account: where a line depends on how a service answers, it says so.

## What it is

An ordinary Chromium browser, with a window and a profile of its own per account.

- **Desktop**: the one already on the computer (Chrome, Edge, Brave, Chromium). Nothing is added to
  the packages. Its window opens on the user's screen.
- **Docker**: a Chromium in the `browser` image, on a virtual display, shown inside Trackhop's own
  page. The user signs in there with their own taps and keys.

**While the user signs in, nothing is attached to the browser**: no debugging port, no automation
switch, no script in the page. When the user says "I have signed in", or closes the window, the
browser is closed and only then its profile is read, by the same browser started without a window
and without a connection (no name resolves in it): the site is not contacted. What is found goes
through the connector's own check before it is saved, as pasted cookies always did.

**It is not disguised.** Its name, version, system, language and size are its own, no answer is
faked, no CAPTCHA or check is solved or avoided by Trackhop (the user answers it in the window). When a
service refuses it, the user is told so, and pasting stays. One exception, decided by the owner on
24 December 2026: Amazon Music on Linux, [below](#amazon-music-on-linux).

**One identity from the sign-in on.** The calls made afterwards carry the same user agent, client
hints and language as the browser that signed in, written down from what that browser really sends
and kept beside the session; they are written down again when the browser is updated.

## Service by service

Three answers are possible. **Read once**: the session is read after the sign-in and the calls need
nothing else until the service ends it. **Page at each run**: something the calls need lasts minutes,
so the service's page has to open again in the same browser and profile. **Not possible**: with the
reason.

| Service | Answer | What the calls need, and for how long | How it is renewed |
|---|---|---|---|
| **Apple Music** | **Read once**, Desktop and Docker | The `media-user-token` cookie of music.apple.com, and the web player's own developer token, which is in the player's public script (its expiry is written in it). Every call is then plain HTTPS to the player's backend, in the app too. Apple publishes no lifetime for the user token; developers report anything from days to about six months | Only when Apple refuses it (401): music.apple.com opened for some seconds in the same profile, then the closed profile read again. The developer token: the script read again; if it moved, the page's own calls show it |
| **Amazon Music** | **Page at each run.** On Windows and macOS as it is; on Linux, Docker included, only with the phone app's own method and after a notice ([below](#amazon-music-on-linux)) | The cookies change within hours, and since October 2026 the values that sign each call (the CSRF triple) are no longer in the page's configuration: only the running player has them. The app reads them again after 30 minutes | The player opened out of sight in the same profile, with the app's own script (`AmazonScripts`), and what it sends to its backend read; kept open some minutes for the calls that follow. A call the backend refuses from Trackhop is sent by the page itself, as in the app. Still to be tried with a real account: whether `config.json` has the triple where the page no longer does, which would make the hidden page unnecessary |
| **SoundCloud** (the account) | **Page at each run**, Desktop and Docker | The `oauth_token` cookie, which lasts about an hour, and the web app's client id, from its public scripts | soundcloud.com opened in an ordinary window with nothing attached, when the token is older than 50 minutes and twice a day so the site's own session does not lapse; then the closed profile read. The site is behind a bot check (DataDome): if it shows a puzzle the renewal stops and the user is asked to sign in again |
| Spotify (web) | **Page at each run** | The player's access token, about an hour | The player opened in a window Trackhop reads the network of; the token kept to its end |
| YouTube Music | **Read once** | The cookies | The page opened in an ordinary window on a 401 and by the twice-daily check |
| Deezer (web) | **Read once** | The `arl` cookie | Not needed until Deezer ends it |
| Audiomack | **Read once** | The `otoken` and `osecret` cookies | None known: sign in again |
| LiveOne | **Read once** | The token in the site's local storage | None known: sign in again |
| Tunefind | **Read once** | The site's cookies | None known: sign in again |
| Gaana | **Read once** | The token in the site's local storage | On a refusal, the site opened again |
| Qobuz (web) | **Read once** | The user token and app id, which only the player's own requests show: its page is opened once more right after the sign-in to read them | On a refusal, the same |
| Anghami | **Read once**, if its gateway takes the calls | The session id in the player's request addresses, read as Qobuz's | On a refusal, the same. Its gateway has answered 406 to calls that do not come from a page: then the calls have to be made from the page, which is phase two |

Apple Music with the user's own Apple developer key (the official way) stays as it is.

What each line rests on: the app's connectors, which do these things today on real accounts, and
their code. What it does not rest on: a real sign-in in this browser. Google, Spotify, Apple and
SoundCloud may still refuse one, the container's most of all.

A session **pasted by hand** goes on working as before, browser or not. SoundCloud's, pasted where there
is no browser, lasts about an hour: the pages say so. Amazon Music takes no paste: its cookies alone are
not enough for its calls.

## How the browser is started

Three ways, never two at once on one profile:

| | What for | How |
|---|---|---|
| **Window** | The sign-in; renewing Apple Music, SoundCloud and YouTube Music | A window, the profile, a first address. No debugging port or pipe. `navigator.webdriver` is false because nothing drives it |
| **Read** | Taking the session out of the closed profile | Without a window, over a pipe, with every name made unresolvable: cookies and local storage, in about 0.6 s. The site is not contacted, and none of its pages runs: the last session's cookies are taken up again but not its tabs (`--no-startup-window`), and a page opened to read the storage passes the site's service worker by. Both would otherwise run the page the browser had kept, in a browser that says "HeadlessChrome" (found by the security review; `BrowserRealTest` has a page that leaves a mark when that happens) |
| **Driven** | What needs the page's own requests: Spotify's token, Qobuz's and Anghami's session, Amazon's player, the do-it-yourself connector | A window out of sight, over a pipe. `navigator.webdriver` is **true** there, and is left true |

- Many sites sign in with cookies that end when the browser is closed, and here it is closed after every
  use. Before it closes, Trackhop gives those cookies an end of their own (30 days), as a phone app's
  WebView and Chrome's "Continue where you left off" keep them. Without this the renewals found nobody
  signed in (found with the made-up site). So every sign-in is followed by a *read*, also for a service
  whose session is not in the cookies.
- On Windows a program cannot be given a pipe on two extra file descriptors from Java, so *read* and
  *driven* use a port on 127.0.0.1 that the browser chooses. While it is open another user or program of the
  same computer could connect to it: some seconds, but up to minutes for Amazon's page, which stays open
  for the calls that follow. *Window* has none.
- Closing is asked as a person would (SIGINT, `taskkill`), then waited for. SIGTERM makes Chromium
  leave without writing the cookies of the last half minute: found with the prototypes.
- One profile per account, in Trackhop's data folder under a name that says neither the service nor
  the person. Signing out deletes it. A browser that is itself a Snap cannot open hidden folders, so
  its profiles are in `~/snap/<name>/common/trackhop-browser`.
- The first page of every window is Trackhop's own, on 127.0.0.1 with a random path: it is there that
  the browser says who it is, in the headers of an ordinary request, and is sent on to the service.
- A window kept out of the user's sight on Desktop is a hidden page for its site (`visibilityState`, no
  outer size): the players tried so far do not mind. In the container nobody looks at the display, so
  the window is there like any other.
- On Desktop a window opens by itself only for an account that was signed in with the browser, never
  for a pasted session. On Docker also for a pasted one: somebody added that browser for this.

### Desktop's packages

| Package | Browser |
|---|---|
| Windows (installer, zip), macOS, Linux (.deb, .rpm, AppImage, AUR) | The one found on the computer: Chrome, Edge, Brave, Chromium. `TRACKHOP_BROWSER` names another, `off` turns it off |
| Snap, Flatpak | None: a closed package cannot start the computer's programs. Said on the page; pasting stays |
| Microsoft Store | None, and no unofficial connector: Amazon Music and its notice are not in it at all |

No browser found: the page says which ones work, and pasting stays. Firefox and Safari cannot be used:
there is no way to read a closed profile of theirs that is the same everywhere.

## Docker: the browser container

The `browser` image has the whole server and, beside it, Debian's Chromium on a virtual display
(TigerVNC's Xvnc). It runs in one of two ways:

1. **One container**: `ghcr.io/xlollx/trackhop:browser` instead of `:latest`, the same volume and
   settings. For CapRover, Dokploy, Unraid, Umbrel and any NAS where one container is one app.
2. **Two containers**: the plain image as before, and the `browser` image started with the command
   `browser` on an internal network. The browser's container then has no way to the internet of its own
   and cannot see Trackhop's data. This is the better one where a compose file is possible.

**Why a second image, not Chromium in everybody's.** Measured on 24 December 2026 (amd64): about 480 MB to
download instead of 128, and 1.1 GB on disk. Most people run the server without web connectors, and a
browser needs a security update every one or two weeks, when the server has none. A tag of its own is
chosen by who wants it, and is built again every week from the last release with Debian's updates,
without a new version of Trackhop. Each platform is built, started and tried on a machine of its own kind
(`scripts/try_browser_image.sh`), and what was tried is what goes out, by its digest.

**What it takes in memory**, measured with a window on an empty page (a service's page takes more):

| | Nobody signing in | With a window |
|---|---|---|
| One container, server included | 118 MB | 369 MB |
| The second container alone | 28 MB | 276 MB |

**Why a real window and not the screencast.** The first plan was a browser without a screen, its picture
taken through the DevTools protocol (`Page.startScreencast`) and taps sent back with `Input.*`. Compared:

| | Screencast | Window on a virtual display (chosen) |
|---|---|---|
| While the user signs in | A program drives the browser: `navigator.webdriver` is true, and services look for it | Nothing is attached |
| Taps and keys | Events made by a program | Events of a display, as from a mouse and a keyboard |
| Size of the picture on the network | JPEG frames, whole page | JPEG of what changed only |
| Added to the image | Nothing | The X server, about 10 MB with its keyboard tables |
| Memory | The browser | The browser and the display, 4 bytes a pixel and some 40 MB |
| Safety | A debugging port in the container that can do everything, open for the whole sign-in | The display's socket file, with a pointer and keys; the DevTools pipe only when nobody is looking |

The page shows the picture on a canvas and asks for the next change with a request that waits up to 15 s
(the server's HTTP has no WebSocket, and a waiting request goes through every reverse proxy). Input goes
the other way in small batches. The window is as wide as the page of the person who opened it, never
under 500 pixels, and twice as sharp on a phone's screen. Text from a phone's keyboard goes in a field of
the page and is typed on the display, accents and other alphabets included: a letter the display's
keyboard has not is given a key first, by pressing it once with Control. Without that
11 test texts of 12 lost a letter, because the browser reads a changed keyboard a moment late; with it
none of 36 did.
The display starts with a small American keyboard, which leaves room for some 130 such letters.

**The address.** The browser's own address bar is in the picture, above the service's page: it is the
real one, drawn by the browser and not by Trackhop, with its padlock, back and reload.

### The gate

The browser has one way out: an HTTP proxy inside Trackhop (`BrowserGate`), reached through the
connections that Trackhop itself opens to the container. The gate resolves each name, refuses it when
**any** of its addresses is not a public one (home network, this machine, link-local, a cloud's metadata,
also written as numbers), and connects to the very address it checked, so an answer that changes in
between gains nothing. **By IPv4 only**: with IPv6 a router or a printer of the home has an address like any
other of the internet's, which is closed to the outside and not to who is at home, as the gate is. Ports
80 and 443 only. Trackhop's own names are refused, and so is the address
they point to. `--proxy-bypass-list=<-loopback>` sends 127.0.0.1 through it too, and WebRTC has no way
around it. One opening may bring in 1 GB.

## The same identity everywhere

`BrowserIdentity` keeps, beside the session, what the browser really sent on its first page:
`User-Agent`, `Sec-CH-UA`, `-Mobile`, `-Platform`, `Accept-Language`. Every call made with that session
says the same, whichever client makes it. When the browser is updated (another version of the program, a
new container), the first check after it opens a window on Trackhop's own empty page and writes them down
again; the service is not visited for it.

A pasted session has no browser to ask. The form has a box, ticked, "I copied it from this same browser":
then the headers of the browser that shows Trackhop's page are the session's.

What a made-up site saw, with the real Chromium of this repository's tests (`BrowserRealTest`), and what
the test requires:

| | Sign-in window | Calls after it | Driven window |
|---|---|---|---|
| `User-Agent`, `navigator.userAgent` | same, no "Headless" | same | same, no "Headless" |
| `Sec-CH-UA*`, `navigator.userAgentData` | same brands, version, system | same | same |
| `Accept-Language`, `navigator.languages` | same, the user's | same | same |
| Time zone | the user's (on Docker: of the page they opened) | not sent | same, kept with the session |
| Window and screen | the window fits the screen | not sent | same on Docker; hidden on Desktop |
| `navigator.webdriver` | false | not sent | true |

What differs and is left as it is: the TLS handshake of Trackhop's own calls is Java's, not Chrome's, as
in the phone app; the container has no sound card, and its WebGL is Mesa's, drawn by the processor.

## Amazon Music on Linux

Amazon's web player does not start on Linux ("Update Chrome"): it asks for another system, for FLAC in
the page and for Widevine. The phone app answers those questions for its WebView (`AmazonScripts.HOOK`:
Windows, yes, yes) and the owner decided that Linux does the same, on Desktop and on Docker, after a
notice. The rule above holds for every other connector, and for Amazon on Windows and macOS.

- **Where**: only in Amazon's hidden page (`AmazonPage`), which nobody sees. The sign-in window is as it
  is: Linux. The script is the app's own file, shared and not copied.
- **What**: the answers the player needs to start and to list. Nothing is played or decrypted, no audio
  is asked for, no CAPTCHA is answered, no address is changed.
- **What the calls say**: the same as that page, so Windows with the browser's real version. What is kept
  beside the session is the browser as it is.
- **The notice** comes before the first sign-in, and nothing opens until its box is ticked by hand, also
  for an account brought by a backup. Kept: the day and the version of its text, in this server's own
  settings, not in backups nor in reports: another server asks again, and so does a new text. A line
  stays on the connector's page with *Turn off Amazon Music here*, which signs out and withdraws it.
- **A refusal is final.** The sign-in page again, a CAPTCHA, "this browser is not supported", or a no to
  what the player itself had just used: the connector stops, says which of these it was, and opens
  nothing until the user signs in again. A page that showed nothing at all is tried again after ten
  minutes at the earliest.
- **Not consistent, and known**: service workers keep saying Linux (the protocol's override does not
  reach them), and the account's sign-in was made by a browser that said Linux.

## The do-it-yourself connector

Its engine (`com.xlollx.songport.diy`) is the same on every platform; what it needs of a browser is here,
in two parts, for the pages `/connectors/missing` and `/connectors/custom.N` (`DiyWeb`, `ServerDiy`). Behind
`DiySwitch`. There is no other way in: a computer without a browser, or a server without its container, reads
no such service, and the iPhone app does not show it.

- **The guide** (`SiteGuide`, `SiteCapture`). The user signs in to the site in an ordinary window with
  nothing attached, and none of it is captured. After "I have signed in" the same profile is opened again
  on the site, now read by Trackhop, and the user opens their playlists: on Desktop in a window, on Docker
  in Trackhop's page. Each call the site's page makes becomes a `Captured`, in the order they left: method,
  address, the names of its headers, bodies as text up to 5 MB, and the page itself. Only what pages of
  the site opened by the user ask, no pictures, no scripts. In memory only. That second window is a driven
  one, and says so (`navigator.webdriver`): a site that refuses it cannot be read this way. When the user has
  seen both lists that window closes, and the songs are read again from their start as a sync will read them:
  the user says whether they are theirs, and only that makes the service.
- **A password is never typed in a window that Trackhop reads.** Four times a second, and before anything
  with a body is kept, every page and frame is asked whether a field for a password, a code, a user name
  or a card is in sight (`SecretFields`): by the field's kind, by what the page marks it for
  (`autocomplete`) and by whether it hides what is typed, not by what the site calls it. If one is, what
  was under way is dropped, that window closes and the first kind opens again; after three times the guide
  gives up. A list of words for "password" is only the second net. Not seen: a field in a closed shadow
  tree, or one that does not hide what is typed and is not marked.
- **The calls** (`SitePage`, `BrowserRecipeTransport`). A recipe's calls are made by the site's own page,
  open out of sight in that profile, from a world of its own that the page's script does not see: with the
  site's cookies and with the values its script last sent for the headers the recipe names, taken from the
  network and kept in memory only, for at most 60 hosts and 80 headers each. No redirect is followed, an
  answer over the limit is dropped, nothing of an answer runs. The page stays open 3 minutes on Desktop and
  15 seconds on Docker after the last call.
- **Addresses at home.** On Docker the gate refuses them. On Desktop there is no gate: the host is looked up
  before the call, and refused when it is this computer, the home network, or an IPv6 address that begins
  as this computer's own. What is left: a name that changes between that look and the browser's own, or
  that only a proxy knows. Then the answer is refused, but the request has arrived.

In the vault there is only a random name, from which the profile is worked out together with the person's
own data folder: a vault that came with somebody's file can name no profile of another person's on the
same server. The sign-in never leaves the browser: a trial that becomes a service moves by its name, and
taking a service away deletes its profile. A backup holds a service's name and its first page alone: brought
back in, it is shown again by its user before anything is asked of the site.

## Security

What is protected: the password while it is typed, the session afterwards, the home network, and one
person's window from another's.

- **Who can open the page.** The routes are under the connector's page, so behind Trackhop's own
  sign-in, its origin check and the permission for unofficial connectors. **On a server without a password
  they are refused**, and the button is not there: whoever reaches it would have the accounts of the
  browser. On Desktop, whose pages answer every user and program of the computer, opening the window and
  saying yes to Amazon's notice are for Trackhop's own window or the browser it opened (`LocalOwner`). The
  page that shows a window asks for a random ticket, with a request no other site can make, and sends it in
  a header with every request; a second page that does the same takes the window over, and the first one
  stops. Each person has their own engine, so there is no address by which a person could ask for someone
  else's window.
- **The container's port** (9333) is for Trackhop alone. Every connection says a key first; the first
  key ever said is the only one taken from then on, compared in constant time, kept as a hash. The key
  is made by Trackhop in its data folder (`browser.key`, readable by its owner only), or given to both as
  `TRACKHOP_BROWSER_KEY`, and Trackhop says it at its start, not at the first sign-in. In one container it is
  made new at each start and the port is on 127.0.0.1. Between the two containers nothing is encrypted:
  they belong on one machine and on a network of their own.
- **No DevTools port on Linux or in the container**, for nobody: a pipe between two processes. The
  display listens on a socket file, not on a port, nor on the system's hidden sockets.
- **The shown page** has no files (`file://` blocked, no file dialogs, no downloads), no clipboard in or
  out (the user's paste is typed as text), no camera, microphone, location, USB or Bluetooth, no
  extensions, no browser settings: Chromium's managed policies, in the image. Shortcuts of the browser do
  not get through: only the keys a form needs.
- **SSRF**: the gate, above.
- **Never written**: pictures, keys, addresses, cookies. The log says "signed in in the browser", or the
  kind of failure. The browser's own output is thrown away.
- **Without https** the page warns before the picture is shown, because the password would cross the
  network readable; the user decides. On 127.0.0.1 there is no warning.
- **Backups**: a profile, the key and Amazon's notice are in none. The sessions are, as pasted ones
  always were, only in the backup with a password. *Start from scratch* deletes the profiles too.
- **Limits**: one browser at a time in a container; a shown window closes after 5 minutes without a tap,
  1 minute after its page is gone, and after 30 minutes whatever happens. Pages opened for Trackhop's own
  work have their own limit, 12 to 75 s.
- **Several people on one server** share the container, one after the other, with a profile and a gate
  each. The connections of one opening are never given to another.
- **Processes.** In one container the browser runs as a user of its own, started without the server's
  settings (they may hold passwords); its profiles are in a folder only that user opens, and what the
  server writes is closed to it.
- **Chromium's sandbox** needs namespaces of its own, which Docker's default filter of system calls refuses
  (seen with Docker 28.0, 29.4 and 29.9, with AppArmor and without: off by default and with
  `no-new-privileges`, on with `seccomp=unconfined`). Where
  they are refused it runs with `--no-sandbox`, the container is the only wall, and that is said: in both
  logs, in `browser check` (which looks at the browser's processes), and on the page before the sign-in.
  Chromium's own yellow bar about it stays off: it would say the same in the service's window, in English.
  What a page that breaks out finds: in two containers, the profiles of everybody and no network; in one
  container also that container's network, so the home's, past the gate. The guide says which to choose and
  how to turn the sandbox on.
- **What is in a profile** is the whole sign-in to an account (Google, Apple, Amazon), not only what
  Trackhop uses, readable by who has the files: a copy of the volume has it. The browser does not offer to
  keep the password in it, and on Desktop it does not sign in itself or sync.

## Not sure

For the security review, the least sure first:

1. One container without Chromium's sandbox, the usual case on a NAS: a page that breaks out of Chromium
   has the profiles of everybody, the container's network and the server's port. The server's files are
   closed to it (their own user and group, checked when the image is tried).
2. The gate refuses Trackhop's public address, whichever of its names is used. A home reached by a name of
   another service at another public address is not known to it.
3. On Windows, the loopback port of *read* and *driven* while it is open.
4. The first key said is the one kept: another container on the same internal network that speaks before
   Trackhop's start would own the browser. It would get an empty browser, and Trackhop would say the key is
   wrong.
5. Amazon on Linux, all of it: a decision of the owner, with its inconsistencies above.
6. Minimised windows on Desktop: some systems may show them for a moment. Not tried on Windows or macOS,
   and neither is closing the browser there (`taskkill`, SIGINT).
7. Java's TLS handshake beside a session born in Chrome. The phone app has the same.
8. In Amazon's hidden page the protocol's `Runtime` is on, the only way the page's script can call back.
   A site can notice it, as it can `navigator.webdriver`. The other driven pages do not use it.
9. SoundCloud's calls carry the `datadome` cookie, the pass its guard gave the browser after the user
   answered it, as the phone app's do.
10. "I copied it from this same browser" is ticked from the start: who pastes from another browser and leaves
    it ticked gives the session the wrong identity.

Never tried: real accounts, all of them.
