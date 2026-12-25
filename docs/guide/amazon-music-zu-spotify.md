---
title: "Amazon-Music-Playlists kostenlos zu Spotify übertragen"
description: "Übertrage Playlists von Amazon Music zu Spotify oder umgekehrt, kostenlos und ohne Limits, und halte sie mit einer Open-Source-App für Android synchron. Ohne Trackhop-Konto."
lang: de
i18n: amazon-music-to-spotify
faq: transfer
---

# Amazon-Music-Playlists zu Spotify übertragen

Amazon Music bietet anderen Apps keinen öffentlichen Weg, deine Playlists zu lesen. Die meisten Übertragungsdienste lassen es deshalb aus oder verlangen Geld dafür. Trackhop meldet sich auf Amazons eigener Seite bei Amazon Music an, kopiert deine Playlists zu Spotify oder umgekehrt und kann sie **synchron halten**. Kostenlos und Open Source, auf Android.

## Das brauchst du

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) von GitHub oder [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), auf Android 8.0 oder neuer. Zur Version aus Google Play oder AppGallery brauchst du die kostenlose [Trackhop Bridge](trackhop-aus-google-play).
- Dein Amazon-Music-Konto (Prime oder Unlimited) und ein Spotify-Konto.

## Schritt für Schritt

1. **Amazon Music verbinden** (*Konten → Connector hinzufügen → Amazon Music*) und auf Amazons Seite anmelden.
2. **Spotify verbinden**.
3. *Syncs → Neuer Sync*: als Quelle *Amazon Music* und die Playlist, als Ziel *Spotify* und *Neue Playlist erstellen* (oder umgekehrt). Viele Playlists auf einmal: *Werkzeuge → Viele Playlists übertragen*.
4. Sieh dir die **Vorschau** an, starte den Sync und öffne danach die **Prüfung** (tippe auf der Karte des Syncs
   auf den Status, zum Beispiel *Nicht gefunden: 3*) für alles, was eine Auswahl braucht.

## Gut zu wissen

- Trackhop erreicht Amazon Music über die Schnittstelle seines Webplayers, keine offizielle: Heute funktioniert das, nach Änderungen am Player kann ein Update nötig sein.
- Das geht nur auf dem Handy: [Trackhop Desktop](desktop) und [Docker](docker) melden sich nicht bei Amazon Music an.
- Amazon Music liefert keinen ISRC (den Code der Aufnahme), deshalb zählen vor allem Titel, Künstler und Länge. Ein unsicherer Treffer kann hinzugefügt werden und steht danach unter *Prüfen*.
- Zu Amazon Music gehen auch Lieblingssongs, gespeicherte Alben und gefolgte Künstler: siehe [Spotify zu Amazon Music](spotify-zu-amazon-music).

[Erste Schritte](erste-schritte) · [Fehlerbehebung](fehlerbehebung) · [Alle Anleitungen](./)

{% include related-transfers.html %}
