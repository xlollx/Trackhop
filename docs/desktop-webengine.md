# The hidden browser of Trackhop Desktop and Docker

On the phone the web connectors (the Bridge's) sign in on the service's real page in a WebView and,
for some services, let that page's own JavaScript hand out the tokens and headers the calls need
(Spotify's access token from its web player, YouTube Music's renewed session, Amazon's headers).
Desktop and Docker had no browser: the user pasted the cookies of their own browser, and Spotify (web)
stopped working there in November 2026, when open.spotify.com stopped putting the token in its HTML.

This page is the design of the desktop and server equivalent, and the state of each connector.

## The engine: the computer's own Chromium, over the DevTools Protocol

| Option | Size added to the packages | Sign-in on Google / Spotify | Reads HttpOnly cookies | Sees the page's requests | Docker | Licence |
|---|---|---|---|---|---|---|
| **CDP: the installed Chrome / Edge (chosen)** | **0** (java.net.http is already in the runtime) | real Chrome: accepted | yes (`Storage.getCookies`) | yes (`Network.*` events, response bodies) | a Chromium container next to Trackhop | the user's browser; nothing shipped |
| SWT Browser (already used for the window) | 0 | WebView2 on Windows ok; WebKitGTK on Linux: Google refuses embedded engines, old WebKit on some distros | only by name, per engine | no request interception, no document-start scripts in SWT's API | no (needs a display) | EPL |
| JCEF (jcefmaven) | ~100–150 MB per system | Chromium: ok, but Google flags CEF as embedded | yes | yes | ~300 MB more in the image | BSD + Chromium |
| JavaFX WebView | ~40 MB | old WebKit: Spotify's player and Google's sign-in refuse it | no | no | no | GPL+CE |

Why CDP:

- **Reliability.** The sign-in happens in a real, up-to-date Chrome or Edge window (its own profile
  in Trackhop's data folder): the services' anti-bot checks see the browser they expect, which is the
  lesson of the phone's WebView (identity consistent with a real browser). Nothing touches the page
  during the sign-in: Trackhop only asks the browser for its cookie store and its tabs' addresses.
- **Capability.** The protocol gives every cookie (HttpOnly too, the ones that name the account), the
  headers of the page's own requests and the bodies of its answers: exactly what the app's
  `shouldInterceptRequest` and fetch hooks read.
- **Size.** Zero: Windows always has Edge; most Macs and Linux desktops have Chrome, Chromium, Edge or
  Brave. Where none is found, the cookie paste stays, as today.
- **One engine for Desktop and Docker.** The same code drives a Chromium container next to Trackhop.
- **Licensing.** Nothing is bundled.

The trade-offs: it needs a Chromium-family browser (Firefox and Safari have no compatible protocol);
the Flatpak and Snap sandboxes cannot start the host's browser (they keep the cookie paste unless
`TRACKHOP_BROWSER` points to a browser inside the sandbox); the Microsoft Store build offers only the
official connectors, so it has no engine.

## How it works

Code: `server/src/main/kotlin/com/xlollx/songport/server/`

- `Cdp.kt`: the DevTools Protocol over one WebSocket (`java.net.http`, no new dependency).
- `BrowserEngine.kt`: finds the browser (Chrome first, then Edge, Chromium, Brave; `TRACKHOP_BROWSER`
  names another, `TRACKHOP_BROWSER=off` none), starts it on the connector's profile
  (`<data>/browser/<connector id>`, one per account like the app's WebView profiles) with
  `--remote-debugging-port=0`, reads the socket from `DevToolsActivePort`. `TRACKHOP_BROWSER_CDP`
  connects to a browser already running elsewhere instead (Docker), each use in a fresh browser
  context. Also the site table (`WebSites`) and the cookie conversion (`WebCookieJar`).
- `EngineSessions.kt`: the three things the connectors do with it:
  1. **Sign-in window** (Desktop): *Sign in with the browser* on the connector's page opens the
     browser on the service's login page. When the session cookie is there and the site's own page
     is reached, the cookies of the site (as a `Cookie` header) and the browser's user agent go
     through the connector's usual `connect`, which checks them with a signed-in call and stores them
     where pasted cookies always went (`tokens.json`, owner-only, like every other secret on the
     server). The window then closes. The paste form stays below, folded, as the fallback.
  2. **Renewal without a window**: the profile opened headless on the site's page, the site renews
     its own cookies as an open tab would, the fresh ones are stored. A browser with no profile
     (Docker's) is seeded with the stored cookies first.
  3. **Spotify's token**: the real web player runs headless with the session; its own requests are
     read on the way: the answer to its start-up token request, or the `Authorization` bearer, the
     `client-token` and the app version its API calls carry. Trackhop never asks Spotify for a token
     itself: the player does, with the parameters its own JavaScript computes (as in the app).
- *Disconnect* deletes the connector's profile, so the next sign-in starts clean and can pick another
  account (roadmap: "scelta dell'account a ogni accesso").

## Desktop and Docker, per connector

| Connector | Desktop with Chrome/Edge | Docker with the Chromium container | Without an engine |
|---|---|---|---|
| Spotify (web) | **sign-in window; token from the hidden player** | paste cookies; **token from the hidden player** | paste cookies; no token since 11/2026 ("use Spotify with your key") |
| YouTube Music | **sign-in window; session renewed headless on a 401** | paste cookies; renewed headless on a 401 | paste cookies |
| Deezer (web) | **sign-in window** (the `arl` cookie is all the client needs) | paste cookies | paste cookies |
| Amazon Music, Apple Music web, SoundCloud | not on Desktop/Docker yet (app only) | — | — |
| Qobuz web, Anghami, LiveOne, Gaana, Audiomack web, Tunefind | paste (phase 2: add to `WebSites`; Anghami's gateway answers 406 to plain HTTP and needs its calls made from the page, like the app's `AnghamiWeb`) | paste | paste |

Phase 2, in order: the other cookie connectors in `WebSites` (sign-in window and renewal are
generic: a login URL, a home URL, the cookie that says signed in); calls made from the page for the
services whose anti-bot refuses plain HTTP (Anghami, then YouTube Music through `YtmWebTransport`);
Amazon and Apple Music web, which need the page's headers on each call.

Not verified against real accounts yet (only with local pages and fixtures): the first runs on a
real Desktop should check each sign-in, the headless player's token (Spotify may treat headless
Chrome differently from a window), and the logs (`browser` tag: which browser, renewals; never a
cookie or a token).

## Docker

There is no screen, so no sign-in window: the session is still the pasted cookies. A Chromium
container next to Trackhop lets the hidden player hand out Spotify's token and renews YouTube
Music's session:

```yaml
services:
  trackhop:
    image: xlollx/trackhop
    environment:
      TRACKHOP_BROWSER_CDP: http://chromium:9222
  chromium:
    image: chromedp/headless-shell:latest
    shm_size: 1gb
```

The browser is reached by address (Chromium answers its DevTools endpoint only to an IP or
localhost); keep it on the compose network, never publish port 9222. Its image is about 300 MB and
uses 200–400 MB of memory while a page runs (a few seconds per token, about once an hour). Installing
a Chromium inside Trackhop's own image instead also works (`TRACKHOP_BROWSER=/path/to/chromium`,
`TRACKHOP_BROWSER_ARGS=--no-sandbox` when the container has no user namespaces) but is not the
default: it would add ~300 MB for everyone.

## Package size

Desktop packages: no new dependency, a few tens of KB of classes. The Docker image: unchanged (the
Chromium container is optional).
