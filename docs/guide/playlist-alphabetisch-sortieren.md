---
title: "Playlist alphabetisch sortieren, nach Künstler oder nach Datum des Hinzufügens"
description: "Sortiere eine Playlist von A bis Z nach Songtitel oder Künstler, älteste oder neueste zuerst, oder mische sie. Mit der App bei Spotify, YouTube Music, Apple Music und mehr oder aus einer Playlist-Datei im Browser. Kostenlos und Open Source."
lang: de
i18n: sort-alpha
---

# Playlist alphabetisch sortieren

Eine Playlist behält die Reihenfolge, in der ihre Songs hinzugefügt wurden. Um sie von A bis Z nach
Titel, von A bis Z nach Künstler, mit den ältesten oder den neuesten zuerst oder in zufälliger
Reihenfolge zu haben, bietet Trackhop zwei Wege: in der App, bei dem Dienst, auf dem die Playlist
liegt, oder aus einer Playlist-Datei im Browser. In beiden Fällen bleibt die ursprüngliche Playlist
unverändert.

## Wie sortiere ich eine Playlist bei Spotify, YouTube Music oder Apple Music?

1. **Verbinde den Dienst** in Trackhop (*Konten → Connector hinzufügen*): Spotify, YouTube Music,
   Apple Music, TIDAL, Deezer und die anderen.
2. Öffne *Werkzeuge → Neue Playlist aus…* und wähle die Playlist aus.
3. Wähle, wie sie entstehen soll: **sortiert** (nach Künstler, Titel, Album, Jahr, Hinzufügedatum oder
   Dauer, auch umgekehrt) oder **gemischt**.
4. Trackhop erstellt eine **neue Playlist** in dieser Reihenfolge. Die alte bleibt unberührt; lösche
   sie danach, wenn du nur die sortierte willst.

Auf demselben Bildschirm kannst du auch
[Playlists zusammenführen, teilen und Duplikate entfernen](merge-playlists-remove-duplicates)
(auf Englisch).

## Kein Konto? Sortiere eine Playlist-Datei im Browser

[Playlist neu ordnen](/de/reorder) arbeitet mit einer Datei, ohne Dienst und ohne Anmeldung:

1. **Hole dir die Playlist als Datei.** Trackhop exportiert jede Playlist des Dienstes
   ([Export a playlist to CSV or M3U](export-playlist-csv), auf Englisch); ein Exportify-CSV, eine
   M3U- oder XSPF-Datei, eine iTunes- oder Apple-Music-Mediathek und ein rekordbox-Export lassen sich
   ebenfalls öffnen.
2. **Ziehe die Datei** auf die Seite.
3. **Wähle eine Reihenfolge**: nach Titel oder Künstler, von A bis Z oder von Z bis A, älteste oder
   neueste zuerst, oder gemischt. Die Seite listet die Songs in der neuen Reihenfolge auf, sodass du
   das Ergebnis siehst, bevor du etwas speicherst.
4. **Lade** die Playlist im gewünschten Format **herunter**: CSV, M3U, XSPF, JSPF, WPL, ZPL oder als
   einfache Liste.

Die Datei wird auf der Seite gelesen. Es wird nichts hochgeladen.

## Was „von A bis Z“ hier bedeutet

- Groß- und Kleinschreibung sowie Akzente spielen keine Rolle: „Émilie“ steht bei den E.
- Zahlen werden als Zahlen sortiert: „Track 2“ kommt vor „Track 10“.
- Namen werden so sortiert, wie sie geschrieben sind, „The Beatles“ steht also unter T.
- Zwei Songs mit gleichem Rang werden nach dem anderen Feld geordnet: derselbe Künstler nach Titel,
  derselbe Titel nach Künstler. Songs, die in beiden gleich sind, behalten ihre bisherige
  Reihenfolge.
- Ein Song, nach dem sich nichts sortieren lässt, zum Beispiel ohne Künstler, kommt ans Ende, bei A
  bis Z wie bei Z bis A.

## Nach dem Datum sortieren, an dem Songs hinzugefügt wurden

Älteste oder neueste zuerst funktioniert, wenn die Datei angibt, wann jeder Song hinzugefügt wurde:
Ein Exportify-CSV tut das, ebenso eine iTunes- oder Apple-Music-Mediathek, ein rekordbox-Export und
einige JSON-Dateien. Eine einfache M3U oder ein CSV aus einem anderen Werkzeug meist nicht: Die Seite
weist dann darauf hin und schaltet diese beiden Reihenfolgen ab. Songs ohne Datum kommen ans Ende.

## Mischen

**Mischen** ergibt eine zufällige Reihenfolge, und **Noch einmal mischen** eine andere. Jede mögliche
Reihenfolge ist gleich wahrscheinlich, und die neue Datei ist die Playlist in dieser Reihenfolge, zum
Behalten.

## Die sortierte Datei wieder auf einen Dienst bringen

Eine Playlist-Datei kann die **Quelle** eines Syncs sein: *Werkzeuge → Datei-Playlists → Datei
importieren*, dann macht *An einen Dienst senden* daraus eine Playlist bei jedem Dienst, auf den
Trackhop schreiben kann. Schritt für Schritt in
[Export a playlist to CSV or M3U](export-playlist-csv#and-back-in) (auf Englisch).
