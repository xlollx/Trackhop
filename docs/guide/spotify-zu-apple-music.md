---
title: Spotify-Playlists zu Apple Music übertragen
description: Übertrage Spotify-Playlists und Lieblingssongs kostenlos zu Apple Music und halte sie mit einer Open-Source-Android-App synchron. Kein Konto, keine Limits, kein Mac erforderlich.
lang: de
i18n: spotify-apple
faq: transfer
---

# Spotify-Playlists zu Apple Music übertragen

Du wechselst zu Apple Music oder nutzt beides? Trackhop kopiert deine Spotify-Playlists und
Lieblingssongs zu Apple Music und **hält sie auf Wunsch anschließend synchron**. Die App läuft auf
einem Android-Smartphone: kostenlos, Open Source, ohne Trackhop-Konto und ohne Begrenzung der Titelanzahl.

## Das brauchst du

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) auf Android 8.0 oder neuer (auch auf
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)).
- Ein Apple-Music-Abo und ein Spotify-Konto.
  Ein kostenloses Spotify-Konto reicht in der Android-App: von GitHub oder F-Droid ohne Weiteres, von
  Google Play oder AppGallery zusammen mit der kostenlosen [Trackhop Bridge](google-play-version). Sonst
  brauchst du einen eigenen Spotify-Schlüssel, den Spotify nur Premium-Konten gibt. Mit einem eigenen
  Schlüssel zeigt Spotify Trackhop nur die Playlists, die du erstellt hast oder an denen du mitarbeitest.

## Schritt für Schritt

1. **Spotify verbinden** (*Konten → Connector hinzufügen → Spotify*).
2. **Apple Music verbinden**: Melde dich auf Apples eigener Seite direkt in der App mit deiner Apple-ID an.
3. **Eine Playlist:** *Syncs → Neuer Sync*, Quelle *Spotify* und die Playlist (oder *Lieblingssongs*),
   Ziel *Apple Music* und *Neue Playlist erstellen*. **Viele auf einmal:** *Werkzeuge → Viele Playlists
   übertragen*.
4. **Prüfe die Vorschau**, starte die Übertragung und sieh dir die **Prüfung** für die wenigen Titel an, bei denen du eine Auswahl treffen musst.

## Gut zu wissen

- Titel werden anhand des ISRC-Codes der Aufnahme abgeglichen, sofern Apple Music diesen hat, danach anhand
  von Titel, Interpret und Dauer. Auch ein unsicherer Treffer kann hinzugefügt werden: Er steht danach in
  der Prüfung, ebenso wie nicht gefundene Titel, mit Vorschlägen.
- Wenn du dich mit der Apple-ID anmeldest, entfernt ein Sync zu Apple Music auch die Songs, die nicht mehr in
  der Spotify-Playlist sind. Mit einem Developer-Token ist das nicht möglich: Über Apples API können Apps Songs
  zu einer Playlist hinzufügen, aber nicht daraus entfernen. Deshalb fügt der Sync neue Songs hinzu und weist
  im Bericht darauf hin, wenn ein Song entfernt wurde.
- Am Computer melden sich [Trackhop Desktop](desktop) und [Docker](docker) [über einen Browser](desktop#sign-in-with-the-browser) bei Apple Music an, als Vorschau.

[Erste Schritte](erste-schritte) · [Apple Music zu Spotify](apple-music-zu-spotify) · [Alle Anleitungen](./)

{% include related-transfers.html %}
