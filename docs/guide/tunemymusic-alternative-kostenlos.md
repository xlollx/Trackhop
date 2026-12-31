---
title: Eine kostenlose Open-Source-Alternative zu TuneMyMusic
description: "Kostenlos und Open Source, ohne Titel-Limit: Trackhop überträgt Playlists zwischen Spotify, Apple Music und YouTube Music und hält sie automatisch synchron."
lang: de
i18n: tunemymusic
---

# Eine kostenlose Open-Source-Alternative zu TuneMyMusic

[TuneMyMusic](https://www.tunemymusic.com) ist ein Onlinedienst, um Playlists von einem
Musikdienst zu einem anderen zu übertragen. Trackhop übernimmt diese Übertragung ebenfalls und geht danach noch weiter: Es **hält die
Playlists nach Zeitplan synchron** – kostenlos, ohne Konto und ohne Titel-Limit. Trackhop läuft auf deinem
eigenen Smartphone oder Computer, sodass deine Musik-Konten bei dir bleiben.

## Im direkten Vergleich

| | Trackhop | TuneMyMusic |
|---|---|---|
| Preis | Kostenlos, alles inklusive | Kostenlos testbar, mit einem Limit für kostenlos übertragbare Titel; unbegrenzte Übertragungen mit Premium |
| Playlists synchron halten | Bei jedem Sync nach Zeitplan (stündlich bis wöchentlich), hinzugefügte und auf Wunsch auch entfernte Titel | Auto-Sync mit Premium |
| Konto | Keins | Deine Musikdienste, über die Website des Dienstes |
| Wo es läuft | Auf deinem Android-Smartphone, deinem Computer ([Windows, macOS, Linux](desktop)) oder deinem eigenen Server ([Docker](docker)) | Im Browser |
| Wer deine Zugangsdaten für Musikdienste verwahrt | Nur dein Gerät, verschlüsselt | Du gibst dem Dienst Zugriff auf jedes Musikkonto |
| Eigener Musikserver | Navidrome und andere Subsonic-Server, Jellyfin, Plex | Nicht unter den aufgeführten Diensten |
| Quellcode | Offen (AGPL-3.0) | Auf den Seiten des Dienstes nicht erwähnt |

{% include rival-facts.html of="tunemymusic" %}

## Wann TuneMyMusic die bessere Wahl ist

- Eine **schnelle Übertragung direkt im Browser**, ganz ohne Installation.
- Ein Dienst, mit dem sich Trackhop nicht verbinden kann, etwa KKBOX oder Pandora.

## Wann Trackhop besser passt

- Du **bist zu einem anderen Dienst gewechselt, nutzt den alten aber weiter**, oder verwendest zwei Dienste
  parallel und möchtest auf beiden dieselben Playlists, die sich automatisch aktualisieren.
- Du hast **große Playlists** oder möchtest eine ganze Bibliothek übertragen – ohne Limit und ohne Abo.
- Du möchtest deine **Zugangsdaten für Musikdienste nicht einem Onlinedienst anvertrauen**.
- Du möchtest **Navidrome, Jellyfin oder Plex** nutzen: deine eigene Musik in denselben Playlists wie bei
  deinem Streamingdienst.

## Umstieg auf Trackhop

1. Installiere [Trackhop](erste-schritte) auf Android oder [Trackhop Desktop](desktop) auf einem Computer.
2. Verbinde die beiden Dienste unter **Konten**.
3. **Syncs → Neuer Sync**: Wähle die Quell-Playlist und das Ziel aus und lege dann fest, wie oft der Sync
   laufen soll. Für viele Playlists auf einmal: **Werkzeuge → Viele Playlists übertragen**. Das gibt es
   in der Android-App; in Desktop und Docker öffnest du den Dienst unter **Playlists**, hakst die
   Playlists an, wählst das Ziel und klickst auf **Kopieren**.
4. In der **Überprüfung** siehst du die wenigen Titel, die es im Zieldienst nicht gibt: Trackhop schlägt
   Alternativen vor. Dort stehen auch die unsicheren Treffer, die Trackhop hinzugefügt hat: Sieh sie dir an.

Schritt-für-Schritt-Anleitungen: [Von Spotify zu YouTube Music](spotify-zu-youtube-music) ·
[Von Apple Music zu Spotify](apple-music-zu-spotify) · [Von Spotify zu TIDAL](spotify-zu-tidal) ·
[Von Spotify zu Navidrome, Jellyfin oder Plex](spotify-playlists-navidrome-jellyfin-plex).

## Häufige Fragen

**Ist Trackhop wirklich kostenlos?** Ja: Freie Software unter der AGPL-3.0, ohne kostenpflichtigen Tarif und
ohne Titel-Limit. Keine Version zeigt Werbung.

**Funktioniert es auf dem iPhone?** {% include iphone-app.html no="Es gibt keine iPhone-App." %} Auf einem Computer bietet [Trackhop Desktop](desktop)
dieselben Funktionen wie die Smartphone-App; auf einem Heimserver führt
[Docker](docker) deine Syncs rund um die Uhr aus, und die Weboberfläche kannst du auf deinem iPhone zum
Home-Bildschirm hinzufügen.
In Desktop und Docker brauchst du für Spotify einen eigenen Schlüssel, den Spotify nur Premium-Konten gibt.
Apple Music und Amazon Music gibt es dort als Vorschau, [über einen Browser](desktop#sign-in-with-the-browser); unter Linux und in Docker funktioniert Amazon Music erst, wenn du einen Hinweis akzeptierst.

{% include iphone-alpha.html %}

**Werden auch Lieblingssongs und Alben übertragen?** Neben Playlists können auch Lieblingssongs, gespeicherte
Alben und Künstler, denen du folgst, als Quelle für einen Sync dienen.

[Alle Anleitungen](./) · [Eine Alternative zu Soundiiz](soundiiz-alternative-kostenlos)
