# The browser of Trackhop Desktop and Docker

On the phone the web connectors sign in on the service's real page in a WebView, and some let that
page hand out what their calls need. Desktop and Docker had no browser: the user copied cookies by
hand, and the services that need a page (Amazon Music, Apple Music, the SoundCloud account) were not
there at all. This page is the design of their browser, what it can do service by service, and what
is not known yet.

**State (24 December 2026).** Being written on branch `desktop-browser`, for 2.6.0. The ways of
starting and reading the browser below were tried as prototypes, on made-up sites only. Nothing here
was tried with a real account: where a line depends on how a service answers, it says so.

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

**It is never disguised.** Its name, version, system, language and size are its own, no answer is
faked, no CAPTCHA or check is solved or avoided by Trackhop (the user answers it in the window). A
service that refuses it is told as it is, and pasting stays.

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
| **Amazon Music** | **Page at each run on Windows and macOS. Not possible on Linux, so not on Docker** | The cookies change within hours, and since October 2026 the values that sign each call (the CSRF triple) are no longer in the page's configuration: only the running player has them. The app reads them again after 30 minutes | The player opened in the same profile and its own calls read. The player refuses to start on Linux ("Update Chrome"): it asks for a system other than Linux, FLAC through MSE and Widevine. The app passes that check by answering "Windows" and "yes" for the WebView; a browser that is never disguised does not. Still to be tried with a real account: whether `config.json` has the triple where the page no longer does, which would make Linux and Docker possible |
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
