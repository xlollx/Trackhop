---
title: "Aus einer Songliste eine Spotify-Playlist machen"
description: "Füge Zeilen wie Künstler - Titel aus einer Notiz, einem Chat oder einer Webseite ein und erhalte eine Playlist-Datei (CSV, M3U oder XSPF) oder mit der App eine Playlist bei Spotify, YouTube Music, Apple Music und mehr. Kostenlos und Open Source."
lang: de
i18n: text-list
---

# Aus einer Songliste eine Spotify-Playlist machen

Eine Liste von Songs in einer Notiz, einem Chat, einer E-Mail, einem Forenbeitrag oder auf einer
Webseite ist nur Text. Füge sie auf der Seite von Trackhop ein, und daraus wird eine Playlist-Datei,
die du behalten oder importieren kannst; die App macht aus derselben Liste eine Playlist bei dem
Dienst, den du nutzt.

## Wie mache ich aus einer Liste von Songs eine Playlist?

1. Öffne [Text zu Playlist](/de/text-to-playlist) und **füge deine Liste ein**, ein Song pro Zeile.
2. Sieh dir an, **wie jede Zeile gelesen wurde**: Künstler und Titel jeder Zeile, bereit zum
   Bearbeiten.
3. Korrigiere, was nötig ist (unten), gib der Playlist einen Namen und **lade** sie als CSV, M3U oder
   XSPF **herunter** (auch JSPF, WPL, ZPL und als einfache Liste).

Der Text wird auf der Seite gelesen und nicht hochgeladen.

## Welche Zeilen versteht die Seite?

- **Künstler - Titel**, mit Bindestrich, Halbgeviertstrich (–) oder Geviertstrich (—). Wenn deine
  Liste „Titel - Künstler“ lautet, wähle unter dem Feld *Der Titel steht zuerst*, und derselbe Text
  wird andersherum gelesen.
- **Titel by Künstler** (mit dem englischen Wort *by*), auch wenn der Titel selbst ein „by“ enthält:
  „Stand by Me by Ben E. King“ wird als dieser Song gelesen.
- **Zwei Spalten** aus einer Tabellenkalkulation: Künstler, Titel und, falls vorhanden, das Album.
- **Nummerierte Listen und Listen mit Aufzählungszeichen**: Die Nummern (1. 2) #3), die
  Aufzählungszeichen, die Anführungszeichen und die Fettmarkierung um eine Zeile werden weggelassen.
  Überschriften wie „# Road trip“ und Zeilen aus Strichen werden übersprungen.
- **Mehrere Künstler**: Schreibe *feat.* oder setze ein Semikolon dazwischen. Ein Name mit „&“, Komma
  oder Schrägstrich, etwa Simon & Garfunkel, AC/DC oder Earth, Wind & Fire, bleibt so, wie du ihn
  getippt hast.

## Was die Markierungen an einer Zeile bedeuten

- **Sieht gut aus**: Ein Künstler und ein Titel wurden gefunden.
- **Prüfen**: Die Zeile wurde als „Titel by Künstler“ gelesen, was falsch sein kann, wenn der Titel
  ein „by“ enthält. Wirf einen Blick darauf; sobald du die Zeile bearbeitest, verschwindet die
  Markierung.
- **Künstler ergänzen**: Die Zeile hatte einen Titel und sonst nichts. Tippe den Künstler in die Zeile
  oder entferne die Zeile mit dem Kreuz.

*Nur die zu prüfenden Zeilen zeigen* blendet den Rest aus, sodass sich eine lange Liste schnell
durchgehen lässt.

## In der App, bei einem Dienst

Die App erledigt den letzten Schritt für dich. Teile den Text mit Trackhop oder öffne *Konten › File
› Liste einfügen*: Die Zeilen „Künstler - Titel“ werden zu einer **Datei-Playlist**, und *An einen
Dienst senden* macht daraus eine Playlist bei einem Dienst, den du verbunden hast (Spotify, YouTube
Music, Apple Music, TIDAL, Deezer und die anderen), wobei jeder Song so gesucht wird, wie ein Sync
Songs sucht. Mehr zu Dateien und Listen in
[Eine Playlist als CSV oder M3U exportieren](playlist-als-csv-exportieren#and-back-in).

## Du hast schon eine Datei?

Eine CSV- oder M3U-Datei oder eine anderswo exportierte Playlist musst du nicht abtippen:
[Playlist-Datei konvertieren](/convert) wandelt sie in ein anderes Format um, und
[Playlist neu ordnen](/de/reorder) bringt sie in eine andere Reihenfolge
([so geht’s](playlist-alphabetisch-sortieren)).
