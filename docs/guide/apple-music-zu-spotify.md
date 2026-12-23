---
title: Apple-Music-Playlists zu Spotify übertragen
description: Übertrage deine Apple-Music-Playlists und deine Mediathek zu Spotify oder halte sie synchron – mit einer kostenlosen Open-Source-App für Android. Kein Mac oder iPhone erforderlich.
lang: de
i18n: apple-spotify
faq: transfer
---

# Apple-Music-Playlists zu Spotify übertragen

Du steigst von Apple Music um oder nutzt beide Dienste? Trackhop überträgt deine Apple-Music-Playlists zu
Spotify und **hält sie anschließend auf Wunsch synchron**. Die App läuft auf einem Android-Smartphone: kein Mac,
kein iPhone und kein kostenpflichtiger Übertragungsdienst nötig. (Die Anmeldung bei Apple Music erfolgt über eine
Webseite innerhalb der App, daher funktioniert dies nur auf dem Smartphone: Trackhop Desktop und Docker haben
keinen Zugriff auf Apple Music.)

## Das brauchst du

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) auf Android 8.0 oder neuer.
- Dein Apple-Music-Abo und ein Spotify-Konto.
  Ein kostenloses Spotify-Konto reicht in der Android-App: von GitHub oder F-Droid ohne Weiteres, von
  Google Play oder AppGallery zusammen mit der kostenlosen [Trackhop Bridge](google-play-version). Sonst
  brauchst du einen eigenen Spotify-Schlüssel, den Spotify nur Premium-Konten gibt.

## Schritt für Schritt

1. **Apple Music verbinden.** *Konten → Connector hinzufügen → Apple Music.* Bei der Schnellverbindung meldest du
   dich mit deiner Apple-ID auf der offiziellen Apple-Seite an; nichts Weiteres einzurichten.
2. **Spotify verbinden** – per Schnellverbindung oder mit deinem eigenen kostenlosen Entwickler-Key.
3. **Eine Playlist:** *Syncs → Neuer Sync*, Quelle *Apple Music* und die Playlist, Ziel *Spotify* und
   *Neue Playlist erstellen*. **Viele auf einmal:** Mit *Werkzeuge → Viele Playlists übertragen* überträgst du eine
   ganze Auswahl in einem Schritt.
4. **Prüfe die Vorschau**, starte die Übertragung und sieh dir unter **Überprüfung** die wenigen Titel an, bei
   denen du eine Auswahl treffen musst.

## Gut zu wissen

- Beim Abgleich wird der ISRC-Code der Aufnahme verwendet, sofern beide Dienste ihn bereitstellen. Dadurch werden
  die meisten Titel exakt zugeordnet; die übrigen werden anhand von Songtitel, Künstlern und Dauer abgeglichen.
- Auch deine **Mediathek** (Songs, die du zu Apple Music hinzugefügt hast, ohne sie in eine Playlist aufzunehmen)
  kann als Quelle dienen, ebenso deine gespeicherten Alben.
- Lässt du den Sync nach Zeitplan laufen, werden neue Songs, die du bei Apple Music hinzufügst, automatisch zu
  Spotify übernommen.

## Andere Übertragungsrichtungen

Von Spotify zu Apple Music funktioniert genauso, ebenso wie mit YouTube Music, TIDAL, Deezer, Amazon Music und
deinem eigenen Navidrome-, Jellyfin- oder Plex-Server: von jeder Quelle zu jedem Ziel.

[Erste Schritte](getting-started) · [Fehlerbehebung](troubleshooting) · [Alle Anleitungen](./)

{% include related-transfers.html %}
