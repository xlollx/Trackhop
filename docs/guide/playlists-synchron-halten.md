---
title: "Playlists automatisch synchron halten: So geht es"
description: "So arbeitet ein geplanter Sync in Trackhop: Quelle und Ziel, wie oft er läuft, was er hinzufügt und entfernt, und die beliebtesten Verbindungen."
lang: de
i18n: sync-playlists
---

# Playlists automatisch synchron halten

Eine Playlist einmal zu kopieren ist leicht; zwei Kopien gleich zu halten ist der mühsame Teil. Ein **Sync** in Trackhop merkt sich eine Quell-Playlist und ein Ziel und bringt das Ziel von Hand oder nach Zeitplan auf den neuesten Stand: Neue Songs kommen dazu, und mit **Entfernungen spiegeln** verschwinden gelöschte auch dort.

## Was ein Sync macht

- **Quelle und Ziel**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; auch Lieblingssongs und gespeicherte Alben.
- **Zeitplan**: jede Stunde, alle 6 Stunden, täglich, wöchentlich am Tag deiner Wahl oder an bestimmten Tagen. Auf dem Handy, mit [Trackhop Desktop](desktop) (solange der Computer läuft) oder auf einem [Docker-Server](docker), der immer an ist. Einen auf dem Handy angelegten Sync kannst du [deinem Server übergeben](phone-and-server). (Diese drei Seiten sind auf Englisch.)
- **Von Haus aus vorsichtig**: Die Vorschau zeigt, was sich ändern würde, bevor etwas geschrieben wird; große Entfernungen warten auf deine Bestätigung, außer im Sync ist *Die Quelle erneuert sich selbst* eingeschaltet; konnte ein Lauf nicht alles lesen, entfernt er nichts.
- **Wenn sich die Quelle ändert**: nur neue Songs hinzufügen (die Voreinstellung), **die neueste Version kopieren** (mit Entfernungen) oder **jeden Song behalten** (ein Archiv: nichts wird je entfernt, neue Songs kommen ans Ende). Das Archiv ist für Playlists gedacht, die sich von selbst ändern, wie Dein Mix der Woche, Release Radar, eine Daylist oder Charts: Bei solchen Quellen stehen die beiden Möglichkeiten direkt darunter, und Desktop und Docker bieten dieselben drei.
- **Ein Dienst genügt**: Quelle und Ziel können zwei Playlists desselben Kontos sein (Dein Mix der Woche in eine eigene Playlist, beides bei Spotify). Hast du nur einen Dienst, schlägt dir die App fertige Ideen vor. Siehe [Mit nur einem Dienst](erste-schritte#mit-nur-einem-dienst).
- **Reihenfolge**: Auf Wunsch behält das Ziel die Reihenfolge der Quelle, bei Spotify, TIDAL, YouTube Music, Deezer, Jellyfin und Navidrome (nicht beim Archiv).
- **Beidseitig**: Ein Schalter ergänzt den umgekehrten Sync, sodass Neues von jeder Seite auf der anderen ankommt; mit **Auch Entfernungen** verschwindet auch, was du auf einer Seite entfernst. Mehr dazu: [Two-way playlist sync](two-way-sync) (auf Englisch).
- **Gut sortiert**: Markiere Lieblings-Syncs mit einem Stern, gib Farben einen Namen, vergib Tags und suche und filtere danach ([so geht's](organise-syncs), auf Englisch). [Benachrichtigungen](notification-channels) (auf Englisch) über Telegram, ntfy, Discord und andere sagen dir, was ein Lauf geändert hat.

## Beliebte Verbindungen

- [Spotify zu YouTube Music](spotify-zu-youtube-music) · [YouTube Music zu Spotify](youtube-music-zu-spotify)
- [Spotify zu Apple Music](spotify-zu-apple-music) · [Apple Music zu Spotify](apple-music-zu-spotify)
- [Spotify zu TIDAL](spotify-zu-tidal) · [Spotify zu Amazon Music](spotify-zu-amazon-music)
- [Deezer zu Spotify](deezer-zu-spotify) · [TIDAL zu Spotify](tidal-zu-spotify) · [Amazon Music zu Spotify](amazon-music-zu-spotify)
- [Deine Lieblingssongs übertragen](lieblingssongs-uebertragen)
- [Spotify zu deinem Navidrome, Jellyfin oder Plex](spotify-playlists-navidrome-jellyfin-plex)
- Auf Englisch: [Spotify und Qobuz](spotify-qobuz) · [Apple Music und YouTube Music](apple-music-to-youtube-music)

Was es kostet (nichts) und was du brauchst: [Playlists kostenlos übertragen](playlists-uebertragen). Etwas klappt nicht? [Fehlerbehebung](fehlerbehebung).

[Erste Schritte](erste-schritte) · [Alle Anleitungen](./)
