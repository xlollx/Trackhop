---
title: YouTube-Music-Playlists zu Spotify übertragen
description: Übertrage YouTube-Music-Playlists und Lieblingssongs kostenlos zu Spotify und halte sie synchron. Open Source, auf Android, Windows, macOS, Linux und Docker, ganz ohne Konto.
lang: de
i18n: ytm-spotify
faq: transfer
---

# YouTube-Music-Playlists zu Spotify übertragen

Trackhop überträgt deine YouTube-Music-Playlists und Lieblingssongs zu Spotify und kann sie anschließend
manuell oder nach Zeitplan **synchron halten**. Kostenlos und Open Source, ohne Trackhop-Konto: Alles
läuft auf deinem Smartphone oder Computer.

## Das brauchst du

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) auf Android 8.0 oder neuer (auch über
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), oder [Trackhop Desktop](desktop) für
  Windows, macOS und Linux, oder den [Docker-Server](docker).
- Dein Google-Konto für YouTube Music und ein Spotify-Konto.
  Ein kostenloses Spotify-Konto reicht in der Android-App: von GitHub oder F-Droid ohne Weiteres, von
  Google Play oder AppGallery zusammen mit der kostenlosen [Trackhop Bridge](google-play-version). Sonst
  brauchst du einen eigenen Spotify-Schlüssel, den Spotify nur Premium-Konten gibt.

## Schritt für Schritt

1. **YouTube Music verbinden** (*Konten → Connector hinzufügen → YouTube Music*): Melde dich auf der Seite von Google an.
2. **Spotify verbinden**.
3. **Eine Playlist:** *Syncs → Neuer Sync*, Quelle *YouTube Music* und die Playlist (oder *Lieblingssongs*),
   Ziel *Spotify* und *Neue Playlist erstellen*. **Mehrere auf einmal:** *Werkzeuge → Viele Playlists
   übertragen*.
   Das gibt es in der Android-App; in Desktop und Docker öffnest du den Dienst unter *Playlists*, hakst
   die Playlists an und klickst auf *Copy*.
4. Sieh dir die **Vorschau** an, starte den Sync und prüfe in der **Überprüfung**, was bei Spotify nicht verfügbar ist.

## Gut zu wissen

- YouTube Music mischt Songs und Videos: Der Titel eines Videos wird als "Interpret - Titel" gelesen, um den
  Song bei Spotify zu finden. Unsichere Treffer landen in der Überprüfung, statt hinzugefügt zu werden.
- Ein geplanter Sync hält Spotify auf dem neuesten Stand, wenn die YouTube-Music-Playlist wächst; **Entfernungen spiegeln**
  übernimmt auch Löschungen.
- Umgekehrt geht es hier: [Spotify zu YouTube Music](spotify-to-youtube-music).

[Erste Schritte](getting-started) · [Fehlerbehebung](troubleshooting) · [Alle Guide-Seiten](./)

{% include related-transfers.html %}
