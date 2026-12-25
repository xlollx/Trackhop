---
title: "TIDAL-Playlists kostenlos zu Spotify übertragen"
description: "Übertrage Playlists, Lieblingssongs, gespeicherte Alben und gefolgte Künstler kostenlos von TIDAL zu Spotify, ohne Titellimit, und halte sie synchron. Open Source."
lang: de
i18n: tidal-to-spotify
faq: transfer
---

# TIDAL-Playlists zu Spotify übertragen

Trackhop bringt deine TIDAL-Playlists, Lieblingssongs, gespeicherten Alben und gefolgten Künstler zu Spotify und kann sie danach **synchron halten**. Kostenlos und Open Source, ohne Trackhop-Konto und ohne Titellimit.

## Das brauchst du

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) auf Android 8.0 oder neuer (auch über
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), oder [Trackhop Desktop](desktop) /
  den [Docker-Server](docker).
- Dein TIDAL-Konto und ein Spotify-Konto.
  Ein kostenloses Spotify-Konto reicht in der Android-App: von GitHub oder F-Droid ohne Weiteres, von
  Google Play oder AppGallery zusammen mit der kostenlosen [Trackhop Bridge](trackhop-aus-google-play). Sonst
  brauchst du einen eigenen Spotify-Schlüssel, den Spotify nur Premium-Konten gibt.
- Ein kostenloser TIDAL-Entwicklerschlüssel: Die App öffnet die richtige Seite und zeigt jeden Schritt.

## Schritt für Schritt

1. **TIDAL verbinden** (*Konten → Connector hinzufügen → TIDAL*): Die App zeigt jeden Schritt.
2. **Spotify verbinden**.
3. *Syncs → Neuer Sync*: als Quelle *TIDAL* und eine Playlist, als Ziel *Spotify* und *Neue Playlist erstellen*. Für deine Lieblingssongs wähle auf beiden Seiten *Lieblingssongs*; gespeicherte Alben und gefolgte Künstler haben je einen eigenen Sync.
4. Öffne die **Vorschau** und starte den Sync. Was Spotify nicht hat, siehst du, wenn du auf der Karte des Syncs
   auf den Status tippst, zum Beispiel *Nicht gefunden: 3*; in Desktop und Docker, deren Oberfläche englisch
   ist, hat die Karte dafür den Link *Review*.

**Viele Playlists auf einmal**: in der Android-App *Werkzeuge → Viele Playlists übertragen*. In Desktop und Docker öffnest du TIDAL unter *Playlists*, hakst die Playlists an, wählst bei *Copy the ticked playlists to* Spotify, hakst *Keep them in sync (daily)* an, wenn es weiterlaufen soll, und klickst auf *Copy*: Die Kopie startet sofort, ohne Vorschau.

## Gut zu wissen

- Mit einem eigenen Spotify-Schlüssel werden Songs über den ISRC gesucht, den Code der Aufnahme, den TIDAL liefert: Hat Spotify genau diese Aufnahme, wird sie gefunden. Die Anmeldung ohne Schlüssel kann nicht nach diesem Code suchen, dann entscheiden Titel, Künstler und Länge.
- In die andere Richtung: [Spotify zu TIDAL](spotify-zu-tidal).

[Erste Schritte](erste-schritte) · [Fehlerbehebung](fehlerbehebung) · [Alle Anleitungen](./)

{% include related-transfers.html %}
