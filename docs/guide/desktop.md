---
title: Trackhop Desktop for Windows, macOS and Linux
description: "Sync playlists between Spotify, YouTube Music, Apple Music, TIDAL, Deezer and home servers from your computer. Free, open source, nothing else to install."
bridge: false
---
# Trackhop Desktop (Windows, macOS, Linux)

> Out of beta since 0.8.1. Keep a copy of the data folder (or save the set-up from *Tools › Backup &
> restore*) and [report](reporting-a-problem) what goes wrong. The unofficial connectors stay experimental.

The same sync engine as the Android app, as a program on your computer, with nothing else to
install: no Docker, no Java. It runs in the background with an icon next to the clock, shows its
pages in your browser, and runs scheduled syncs while the computer is on. It is the
[Docker version](docker) packed as an app, so what works there works here, and the other way round.

## Install

The current version is **2.4.5** ([what's in it](https://github.com/xlollx/Trackhop/releases/tag/server-v2.4.5)); every version is in the
[Desktop & Server releases](https://github.com/xlollx/Trackhop/releases?q=server-v&expanded=true)
(tagged `server-v…`: Desktop and Docker have their own version, separate from the app's).

| System | Download | How |
|---|---|---|
| Windows 10 or 11 | [Installer (.msi)](https://github.com/xlollx/Trackhop/releases/download/server-v2.4.5/Trackhop-Desktop-v2.4.5-windows.msi) | Open it. It installs for your user only, no administrator needed, with a Start menu entry. |
| Windows, no install | [Portable (.zip)](https://github.com/xlollx/Trackhop/releases/download/server-v2.4.5/Trackhop-Desktop-v2.4.5-windows.zip) | Unzip anywhere (Documents, a USB stick) and run `Trackhop\Trackhop.exe`. |
| macOS 11 or later, Apple silicon | [.dmg (arm64)](https://github.com/xlollx/Trackhop/releases/download/server-v2.4.5/Trackhop-Desktop-v2.4.5-macos-arm64.dmg) | Open it, drag *Trackhop* into *Applications*; the first time, [Open Anyway](#macos). |
| macOS 11 or later, Intel | [.dmg (x64)](https://github.com/xlollx/Trackhop/releases/download/server-v2.4.5/Trackhop-Desktop-v2.4.5-macos-x64.dmg) | The same, for Intel Macs. |
| Debian, Ubuntu, Mint… | [.deb](https://github.com/xlollx/Trackhop/releases/download/server-v2.4.5/Trackhop-Desktop-v2.4.5-linux.deb) | `sudo apt install ./Trackhop-Desktop-v2.4.5-linux.deb`, then *Trackhop* in the menu. |
| Any other Linux (x86-64) | [.tar.gz](https://github.com/xlollx/Trackhop/releases/download/server-v2.4.5/Trackhop-Desktop-v2.4.5-linux.tar.gz) | Unpack and run `Trackhop/bin/Trackhop`. |
| Raspberry Pi 4/5 (64-bit system), Linux on ARM | [.deb](https://github.com/xlollx/Trackhop/releases/download/server-v2.4.5/Trackhop-Desktop-v2.4.5-linux-arm64.deb) · [.tar.gz](https://github.com/xlollx/Trackhop/releases/download/server-v2.4.5/Trackhop-Desktop-v2.4.5-linux-arm64.tar.gz) | `sudo apt install ./Trackhop-Desktop-v2.4.5-linux-arm64.deb`, then *Trackhop* in the menu; or unpack the .tar.gz and run `Trackhop/bin/Trackhop`. |
| Linux with Flatpak | [.flatpak](https://github.com/xlollx/Trackhop/releases/download/server-v2.4.5/Trackhop-Desktop-v2.4.5-linux.flatpak) | `flatpak install --user Trackhop-Desktop-v2.4.5-linux.flatpak` (Flatpak offers GNOME's runtime from Flathub), then *Trackhop* in the menu. |

### Package managers and stores

Scoop, Chocolatey, Homebrew, the Microsoft Store, the Snap Store, itch.io and SourceForge have Trackhop Desktop already; the others are on their way,
and their commands do not work until the *(soon)* goes away here:

| Where | Command |
|---|---|
| winget (Windows) | `winget install xlollx.Trackhop` *(soon, in review)* |
| Chocolatey (Windows) | `choco install trackhop` |
| Scoop (Windows) | `scoop bucket add xlollx https://github.com/xlollx/scoop-bucket`, then `scoop install xlollx/trackhop` |
| Homebrew (macOS) | `brew install --cask xlollx/tap/trackhop` |
| Microsoft Store (Windows) | [Trackhop Desktop on the Store](https://apps.microsoft.com/detail/9PFX74Q2XN9P), or `winget install 9PFX74Q2XN9P` (official connections only, see [Services](#services)) |
| Flathub (Linux) | `flatpak install flathub io.github.xlollx.Trackhop` *(soon)* |
| Snap Store (Ubuntu and others) | `sudo snap install trackhop`, or *Trackhop* in Ubuntu's App Center |
| itch.io | [xlollx.itch.io/trackhop](https://xlollx.itch.io/trackhop): the Windows .zip, the macOS .dmg and the Linux .tar.gz of each release, also through the itch app |
| SourceForge | [sourceforge.net/projects/trackhop](https://sourceforge.net/projects/trackhop/): a mirror of every release's files |

**Windows warns about an unrecognised app** ("Windows protected your PC"): the installer is not
signed with a paid certificate, as is usual for open-source projects. Choose *More info*, then
*Run anyway*. The files are built by GitHub from this repository's code, in the
[Desktop workflow](https://github.com/xlollx/Trackhop/actions/workflows/desktop.yml).

To update, quit Trackhop first (tray icon › *Quit Trackhop*), then install the newer file over the
old one: your syncs and sign-ins stay. A Trackhop left running keeps its files in use, and Windows
then replaces them only at the next restart. Trackhop says when a new version is out
(**Settings › Updates**, where it can be turned off); installed from a store or a package manager,
that updates it instead (Chocolatey and Scoop ask a running Trackhop to quit first).

### macOS

From 0.5.4, each release has two disk images: `-macos-arm64.dmg` for Apple silicon (M1 and later)
and `-macos-x64.dmg` for Intel Macs (*Apple menu › About This Mac* says which). Open the `.dmg` and
drag **Trackhop** into *Applications*.

**macOS refuses to open it the first time**: Trackhop is not signed with Apple's paid developer
certificate, as is usual for free open-source apps. Once, after that first refusal: *System
Settings › Privacy & Security*, scroll down to "Trackhop was blocked…" and choose **Open Anyway**,
then confirm. From then on it opens normally. (In Terminal, `xattr -dr com.apple.quarantine
/Applications/Trackhop.app` does the same.)

On the Mac, Trackhop shows its pages in your browser (no window of its own yet) and puts its icon
in the menu bar, with **Open Trackhop** and **Quit Trackhop**; it has no *Start with the computer*
yet: add it in *System Settings › General › Login Items* if you want it. Its data is in
`~/Library/Application Support/Trackhop`. The command line is
`/Applications/Trackhop.app/Contents/MacOS/trackhop-cli` ([the trackhop command](cli)).

## Use it

Start **Trackhop**: its window opens (from 0.3.0; it uses the system's web engine, Edge's WebView2
on Windows and WebKitGTK on Linux). Add services, create syncs, run them, as in the
[Docker guide](docker#services): the pages are the same. The same pages are also at
`http://127.0.0.1:8642` in any browser on this computer (*Open in the browser* in the tray's menu).
Closing the window leaves Trackhop running in the tray, for the scheduled syncs.

[Multi syncs](docker#multi-syncs), one playlist kept on several services (*New sync › Several
targets*), are here too, as in the app: one card each, run as one on their schedule.

**Settings** (the last tab): a light or dark look, the home page's side column (the last two weeks,
the numbers, the latest runs; on the left, on the right or hidden), and the notice when a new
version is out. Installed from a store (Microsoft Store, Flathub, Snap Store, Homebrew, Scoop,
Chocolatey), that store updates Trackhop and the notice stays off.

The icon next to the clock has **Open Trackhop**, **Open in the browser**, **Start with the
computer** (it then starts hidden when you sign in, and scheduled syncs keep running) and **Quit**.
Starting Trackhop again while it runs just brings its window up. Some Linux desktops (GNOME without the *AppIndicator*
extension) have no icons there: use **Quit Trackhop** at the bottom of the page instead. On GNOME and
in Wayland sessions, closing the window minimises it to the dock rather than hiding it, so it can
always be brought back.

Only this computer can reach the page: it listens on `127.0.0.1` and asks for no password.

## Services

As on the [server](docker#services): Spotify, YouTube and TIDAL with your own key, Deezer only with an app
id you already have (it wants an `https` redirect); Navidrome and other Subsonic servers, Jellyfin, Emby, Plex;
Last.fm (a source, and a target for loved tracks) and ListenBrainz (a source, and a target with your
user token); SoundCloud, NetEase
Cloud Music, QQ Music and Anghami public links; CSV files; YouTube Music, Deezer (web), Spotify (web),
Apple Music, Amazon Music, SoundCloud with your account, LiveOne, Audiomack, Tunefind, Gaana, Qobuz and
Anghami (all unofficial) by signing in with the browser, below; [Yandex Music](yandex-music), read only,
with a token of your own (unofficial, experimental).

### Sign in with the browser

*(Preview: tried by us on made-up pages only, not yet on real accounts. A service may refuse a sign-in
there: Trackhop then says so.)*

With Chrome, Edge, Brave or Chromium on the computer, press **Sign in with the browser** on the
service's page in Trackhop. A window of that browser opens on the service's own sign-in page, with a
profile of its own: your usual browser, its accounts and its history are not touched. Sign in as you
always do, then close the window or press **I have signed in**. While it is open nothing controls it,
and Trackhop never sees your password: only afterwards it reads the session from that profile and keeps
it on this computer.

- When a session has to be renewed, Trackhop opens the service's page for some seconds in that browser,
  minimised, only for the accounts you signed in to this way.
- For most services **pasting a session** is still there, folded below the button. Apple Music and
  Amazon Music have no session to paste.
- **Amazon Music on Linux** shows a notice first, and does nothing until you accept it. Its player does
  not support Linux, and Trackhop presents itself to it as a Windows computer, at your own risk:
  [the whole text](docker#amazon-music-on-linux). On Windows and macOS there is nothing of the kind.
- Signing out of the service in Trackhop deletes that profile.
- Turn it off in **Settings**, or with `TRACKHOP_BROWSER=off`; `TRACKHOP_BROWSER` with the path of a
  program picks another browser. Firefox and Safari cannot be used for this.
- **Snap and Flatpak**: a closed package cannot open the computer's browser. Paste the session there, or
  use another package from this page. The **Microsoft Store** version has no unofficial connector.

A service can be added more than once (two Jellyfin servers, two Spotify accounts), each with its
own sign-in and name, and synced to each other; Jellyfin also signs in with Quick Connect. See
[more than one account](docker#more-than-one-account-or-server) and
[Quick Connect](docker#jellyfin-quick-connect).

The **Microsoft Store** version offers only the official connections, the personal servers,
Last.fm (only with an API key from a Last.fm Pro account), ListenBrainz and files (store rules, as for the app on Google Play): for the unofficial ones
(everything under *Sign in with the browser*; SoundCloud, NetEase, QQ
Music and Anghami links; Yandex Music) use the installer or the ZIP.

**Your own key.** Register this redirect with the service: `http://127.0.0.1:8642/callback`
(Spotify and Google both accept plain `http` for `127.0.0.1`). The service's page in Trackhop
shows the exact address and the steps; for YouTube, every click and every Google error are in
[YouTube Music with your own Google key](youtube-google-key) (with a [guided version in Google Cloud Shell](https://console.cloud.google.com/?cloudshell=true&cloudshell_git_repo=https://github.com/xlollx/trackhop&cloudshell_tutorial=cloudshell/youtube-google-key.md&cloudshell_workspace=cloudshell)). If Google answers "Access blocked: has not completed the Google verification process", add your own Gmail under *Google Auth Platform › Audience › Test users* (Google's Personal mode needs no test user).

## Notifications

Settings › Notifications sends a short message to Telegram, ntfy, Gotify, Discord, Slack, Matrix,
Pushover or Apprise when a sync changes something, fails or waits for you, while Trackhop Desktop runs. How to
set up each one: [Notifications](docker#notifications), the same as on Docker.

## Command line

Desktop comes with a command line (`trackhop` with the .deb, Scoop, Chocolatey, the Microsoft Store and Homebrew, `trackhop-cli` elsewhere), to run syncs, read their results and add or remove tracks from a
terminal, a script or Task Scheduler while Trackhop is running: `trackhop-cli run --all --wait`.
Where it is and every command: [the trackhop command](cli). It also lets an AI assistant (Claude Desktop, Claude Code…) use Trackhop through MCP: [how](cli#with-an-ai-assistant-mcp).

## Where things are

| | Windows | Linux |
|---|---|---|
| Data (syncs, sign-ins, log) | `%APPDATA%\Trackhop` | `~/.local/share/trackhop` (`~/snap/trackhop/common` with the snap) |
| The program | `%LOCALAPPDATA%\Trackhop` (MSI) | `/opt/trackhop` (deb) |

Back up the data folder and you have backed up Trackhop. The log is `songport.log` there, and in
the page under *Log*.

**Settings** are the [server's variables](docker#settings), for whoever needs them: for example
`SONGPORT_PORT` if another program already uses port 8642 (then register the new address with the
services), or `SONGPORT_DATA` for another data folder. A password does not apply here.

## Start from scratch

*Settings → Start from scratch* deletes everything Trackhop keeps on this computer and starts it empty,
as on the first day: syncs and their history, settings, every sign-in and key, saved matches, the
playlist files you added, the log. It asks first: the page lists what goes, offers to download a
`.trackhop` backup (syncs and settings; sign-ins are not in it), and wants the word `RESET` typed and a
box ticked. Then Trackhop closes; open it again.

It touches only Trackhop's data folder (see *Where things are*). Not deleted: your playlists on the
services, the backup or wanted-songs folders you chose, the program itself. A data folder that is not
named for Trackhop is refused (a mistaken `SONGPORT_DATA` cannot make it empty your Documents).
From a terminal: `trackhop-cli reset --yes` (`--backup file.trackhop` saves the set-up first), from
this computer only.

## Remove it

The program and its data are separate: removing the program keeps your syncs and sign-ins, so a
later install picks up where you left off. To remove everything, remove the program, then the data
(or use *Start from scratch* first, which deletes the data and leaves nothing to find later).

| | Remove the program | Remove the data too |
|---|---|---|
| Windows (installer) | *Settings → Apps → Trackhop → Uninstall* | delete `%APPDATA%\Trackhop`, or run [`remove-trackhop-data.ps1`](https://github.com/xlollx/Trackhop/blob/main/packaging/uninstall/remove-trackhop-data.ps1) |
| Windows (Chocolatey) | `choco uninstall trackhop` | the same |
| Linux (.deb) | `sudo apt remove trackhop` | `sudo env TRACKHOP_PURGE_DATA=yes apt purge trackhop` removes `~/.local/share/trackhop` of each user; a plain `apt purge` keeps it and says so |
| Linux (snap) | `sudo snap remove trackhop` (keeps a snapshot for a month; `--purge` for none) | included: the snap's data goes with it |
| Linux (.tar.gz) | delete the `Trackhop` folder | `rm -r ~/.local/share/trackhop`, or [`remove-trackhop-data.sh`](https://github.com/xlollx/Trackhop/blob/main/packaging/uninstall/remove-trackhop-data.sh) |
| macOS | drag *Trackhop* from *Applications* to the Bin | `~/Library/Application Support/Trackhop`, or [`remove-trackhop-data.sh`](https://github.com/xlollx/Trackhop/blob/main/packaging/uninstall/remove-trackhop-data.sh) |

The scripts print what they will delete, ask you to type `DELETE`, and touch that one folder only
(plus, on Windows and Linux, the "start with the computer" entry). Quit Trackhop first.
With Docker: `docker rm -f trackhop`, then remove the volume (`docker volume rm trackhop-data`, or
the folder you mounted): [Docker](docker#remove-it).

[Back to the guide](./)
