---
title: Spotify-Playlists mit YouTube Music synchronisieren
description: Kopiere eine Spotify-Playlist zu YouTube Music und halte sie automatisch synchron – kostenlos und Open Source, direkt auf deinem Android-Smartphone. Kein Konto, kein Server.
lang: de
i18n: spotify-ytm
faq: transfer
---

# Spotify-Playlists mit YouTube Music synchronisieren

Trackhop kopiert eine Spotify-Playlist (oder deine Lieblingssongs) zu YouTube Music und **hält sie
anschließend synchron**: Füge auf Spotify einen Song hinzu, und er erscheint beim nächsten Sync auf
YouTube Music – manuell gestartet oder nach Zeitplan. Trackhop ist kostenlos, Open Source und läuft
auf deinem Android-Smartphone: kein Konto, kein Abo und keine Website, die deine Playlists einsehen
kann.

## Das brauchst du

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) auf einem Android-Smartphone (8.0
  oder neuer), installiert über F-Droid, Obtainium oder GitHub. Kein Smartphone?
  [Trackhop Desktop](desktop) erledigt das auch unter Windows, macOS und Linux.
- Deine Konten bei Spotify und YouTube Music.
  Ein kostenloses Spotify-Konto reicht in der Android-App: von GitHub oder F-Droid ohne Weiteres, von
  Google Play oder AppGallery zusammen mit der kostenlosen [Trackhop Bridge](google-play-version). Sonst
  brauchst du einen eigenen Spotify-Schlüssel, den Spotify nur Premium-Konten gibt.

## Schritt für Schritt

1. **Spotify verbinden.** *Konten → Connector hinzufügen → Spotify.* Der schnelle Weg meldet dich
   auf Spotifys eigener Seite an, ohne dass du etwas einrichten musst. Der offizielle Weg verwendet
   einen kostenlosen Entwickler-Key auf deinen eigenen Namen, und die App führt dich durch die
   Einrichtung.
2. **YouTube Music verbinden** funktioniert genauso. Der schnelle Weg hat kein tägliches Limit. Der
   offizielle Weg (YouTube-API mit [deinem eigenen kostenlosen Google-Key](youtube-google-key))
   erlaubt ungefähr 200 neu hinzugefügte Titel pro Tag. Bei größeren Playlists geht es am nächsten
   Tag automatisch weiter.
3. **Sync erstellen.** *Syncs → Neuer Sync*: Quelle *Spotify*, dann die Playlist (oder
   *Lieblingssongs*); Ziel *YouTube Music*, *Neue Playlist erstellen*. Lasse das Namensfeld leer, um
   den Namen von Spotify zu übernehmen.
4. **Vorschau öffnen.** Sie zeigt dir, was hinzugefügt wird, bevor sich etwas ändert.
5. **Sync ausführen** und danach einen Zeitplan wählen (stündlich, alle 6 Stunden, täglich oder
   wöchentlich), damit beide Playlists auf dem gleichen Stand bleiben.

## Tipps

- Mit **Entfernungen spiegeln** werden Titel, die du aus der Spotify-Playlist entfernst, auch aus
  der YouTube-Music-Playlist entfernt. Wenn ein Sync einen großen Teil der Playlist entfernen würde,
  stoppt Trackhop und fragt zuerst nach.
- Mit **Reihenfolge der Quelle beibehalten** erhält die YouTube-Music-Playlist nach dem Hinzufügen
  dieselbe Reihenfolge wie bei Spotify.
- Playlists aus YouTube Music **erscheinen auch in der YouTube-App**. Das ist normal: Es ist dieselbe Playlist.
  Wenn du sie dort löschst, verschwindet sie auch aus YouTube Music. Von Trackhop erstellte Playlists siehst nur du.
- Titel, die Trackhop nicht eindeutig zuordnen kann, landen in der **Überprüfung**: Wähle einen der
  Vorschläge oder füge einen Link ein – Trackhop merkt sich deine Auswahl für das nächste Mal.
- Bei Musikvideos, Live-Versionen und Remastern vergleicht der Abgleich Songtitel, Künstler und
  Dauer und bevorzugt die offizielle Audioversion.
- Wenn du den Spotify-Entwickler-Key verwendest, darf die App nur Playlists lesen, die **du**
  erstellt hast oder an denen du mitwirkst. Für eine Playlist von jemand anderem verwende den
  schnellen Weg oder kopiere deren Titel zuerst in eine deiner Playlists.

## Andersherum

Dieselben Schritte funktionieren auch [von YouTube Music zu Spotify](youtube-music-zu-spotify) oder in beide Richtungen
gleichzeitig: Mit **Beidseitig** bleiben beide Playlists synchron, egal welche Seite du bearbeitest.

[Erste Schritte](erste-schritte) · [Fehlerbehebung](troubleshooting) · [Alle Anleitungen](./)

{% include related-transfers.html %}
