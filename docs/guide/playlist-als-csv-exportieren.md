---
title: "Spotify- oder YouTube-Music-Playlist als CSV exportieren"
description: "Speichere Playlists von Spotify, YouTube Music, Apple Music, TIDAL oder Deezer als CSV, M3U, XSPF oder JSON und sichere alle nach Zeitplan. Kostenlos, Open Source."
lang: de
i18n: export-playlist-csv
---

# Eine Playlist als CSV oder M3U exportieren

Trackhop speichert eine Playlist aus jedem verbundenen Dienst als Datei, die dir bleibt: **CSV** für eine Tabelle, **M3U** oder **XSPF** für einen Musikplayer, **JSON** für Skripte. Es sichert auch **alle** deine Playlists auf einmal, von Hand oder nach Zeitplan, damit ein gelöschtes Konto sie dir nicht nimmt.

## Eine Playlist exportieren

1. Verbinde den Dienst (*Konten → Connector hinzufügen*): Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Amazon Music, Navidrome, Jellyfin, Plex …
2. *Werkzeuge → Playlist exportieren*: Wähle Playlist und Format und speichere die Datei, wo du willst (Telefonspeicher, Drive, Nextcloud …).

Auch Podcasts, denen du folgst, lassen sich exportieren, als **OPML**, das Format von AntennaPod, Pocket Casts und Podcast Addict. Eine OPML-Datei importierst du wie eine Playlist, und ein Sync zu den Podcasts, denen du bei Spotify oder Deezer folgst, fügt sie dort hinzu.

## Alles sichern

*Werkzeuge → Sicherung & Wiederherstellung → Jetzt alle Playlists sichern* speichert jede Playlist und die Lieblingssongs jedes verbundenen Dienstes als Dateien mit Datum und behält von jeder die letzten Versionen. Wähle einen Ordner und einen Zeitplan, dann läuft es von selbst, mit Kopien in einem Ordner außerhalb der App.

Dieselbe Seite speichert deine ganze Trackhop-Einrichtung (Syncs, Einstellungen, von dir gewählte Treffer) in einer einzigen `.trackhop`-Datei, zum Wiederherstellen auf einem neuen Handy oder in [Trackhop Desktop](desktop).

## Und wieder zurück {#and-back-in}

Eine Datei als CSV, M3U, XSPF, JSPF, WPL/ZPL, iTunes-XML, rekordbox-XML, JSON oder eine einfache Textliste kann auch die **Quelle** eines Syncs sein: *Werkzeuge → Datei-Playlists → Datei importieren*, dann mit einem beliebigen Dienst synchronisieren. So holst du eine Playlist aus einem Dienst, den Trackhop nicht erreicht, oder stellst eine aus einer Sicherung wieder her.

- Persönliche Exporte werden am Inhalt erkannt, egal wie die Datei heißt: die CSV von **Shazam**, eine CSV von **Exportify** (Titel, Künstler, Album, Länge und ISRC bleiben erhalten) und **JSPF**, das Format von ListenBrainz.
- Die Datei darf beliebig groß sein: Eine große Mediathek wird Stück für Stück gelesen und listet dann ihre Playlists zum Anhaken auf. Eine abgeschnittene Datei wird abgelehnt, nie halb gelesen.
- Nach dem Import macht *An einen Dienst senden* aus der Liste die Quelle eines neuen Syncs.
- M3U-, PLS- und Textdateien enthalten oft nur einen Namen pro Song. „Künstler - Titel“ wird so gelesen, wie es dasteht; ist deine Datei anders aufgebaut, wähle es unter *Titelnamen in Dateien* (Menü ⋮) oder schreib ein eigenes Muster: Die Schreibweise mit Beispielen steht in der [englischen Anleitung](export-playlist-csv#and-back-in).

[Erste Schritte](erste-schritte) · [Fehlerbehebung](fehlerbehebung) · [Alle Anleitungen](./)
