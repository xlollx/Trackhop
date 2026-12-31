---
title: Eine kostenlose Open-Source-Alternative zu Soundiiz
description: "Kostenlose Open-Source-Alternative zu Soundiiz ohne Titellimit. Trackhop überträgt Playlists zwischen Spotify, Apple Music und YouTube Music und hält sie synchron."
lang: de
i18n: soundiiz
---

# Eine kostenlose Open-Source-Alternative zu Soundiiz

[Soundiiz](https://soundiiz.com) ist ein Webdienst zum Übertragen von Playlists zwischen
Musikdiensten. Trackhop übernimmt dieselbe Übertragung und ist für das
gemacht, was danach kommt: **Playlists dauerhaft identisch zu halten**, nach Zeitplan, ohne Konto,
ohne Abo und ohne Begrenzung der Titel oder Playlists. Die App läuft auf deinem eigenen Handy oder
Computer, sodass deine Zugänge zu den Musikdiensten niemals an Dritte weitergegeben werden.

## Der direkte Vergleich

| | Trackhop | Soundiiz |
|---|---|---|
| Preis | Kostenlos, mit allen Funktionen | Kostenloser Tarif mit Einschränkungen; mehr in den kostenpflichtigen Tarifen |
| Playlists übertragen | Alle auf einmal oder einzeln, ohne Titellimit | Kostenloser Tarif: jeweils eine Playlist, mit begrenzter Anzahl auswählbarer Titel; Sammelübertragungen sind kostenpflichtig |
| Playlists synchron halten | Bei jedem Sync nach Zeitplan (stündlich bis wöchentlich) werden neue Titel und auf Wunsch auch Entfernungen übernommen | Ein Sync im kostenlosen Tarif; mehr in den kostenpflichtigen Tarifen |
| Konto | Keins | Ein Soundiiz-Konto |
| Wo es läuft | Auf deinem Android-Handy, deinem Computer ([Windows, macOS, Linux](desktop)) oder deinem eigenen Server ([Docker](docker)) | Im Browser oder in den Apps für iPhone und Android |
| Wer deine Zugangsdaten für die Musikdienste hat | Nur dein Gerät, verschlüsselt | Du gibst dem Dienst Zugriff auf jedes Musikkonto |
| Dein eigener Musikserver | Navidrome und andere Subsonic-Server, Jellyfin, Plex | Auch auf der Liste: Navidrome und andere Subsonic-Server, Jellyfin, Emby, Plex |
| Quellcode | Offen (AGPL-3.0) | Auf den Seiten des Dienstes nicht erwähnt |

{% include rival-facts.html of="soundiiz" %}

## Wann Soundiiz die bessere Wahl ist

- Eine **einmalige Übertragung direkt im Browser**, ohne etwas zu installieren.
- Wenn du einen Dienst nutzt, den Trackhop nicht unterstützt, etwa Beatport oder Pandora.

## Wann Trackhop besser passt

- Du nutzt **dauerhaft zwei Dienste** (Spotify zu Hause, YouTube Music im Auto, einen
  Navidrome-Server für deine eigenen Dateien) und möchtest überall dieselben Playlists haben, die
  sich von selbst aktuell halten.
- Du hast **sehr große Playlists** oder viele davon und möchtest sie nicht Stück für Stück übertragen.
- Du möchtest **deine Zugänge zu den Musikdiensten nicht an einen Onlinedienst weitergeben**.
- Du möchtest deine Playlists nach Zeitplan als Dateien **sichern**.

## Zu Trackhop wechseln

1. Installiere [Trackhop](erste-schritte) auf Android oder [Trackhop Desktop](desktop) auf einem Computer.
2. Verbinde die beiden Dienste unter **Konten**.
3. **Syncs → Neuer Sync**: Wähle die Quell-Playlist und das Ziel und lege dann fest, wie oft der Sync ausgeführt
   werden soll. Für eine ganze Bibliothek auf einmal: **Werkzeuge → Viele Playlists übertragen**. Das gibt es in
   der Android-App; in Desktop und Docker öffnest du den Dienst unter **Playlists**, hakst die Playlists an,
   wählst das Ziel und klickst auf **Kopieren**.
4. Prüfe in der **Trefferprüfung** die wenigen Titel, die der Zieldienst nicht hat: Trackhop
   schlägt Alternativen vor. Dort stehen auch die unsicheren Treffer, die Trackhop hinzugefügt hat: Sieh sie dir an.

Schritt-für-Schritt-Anleitungen: [Spotify zu YouTube Music](spotify-zu-youtube-music) ·
[Apple Music zu Spotify](apple-music-zu-spotify) · [Spotify zu TIDAL](spotify-zu-tidal) ·
[Spotify zu Navidrome, Jellyfin oder Plex](spotify-playlists-navidrome-jellyfin-plex).

## Häufige Fragen

**Ist Trackhop wirklich kostenlos?** Ja: Trackhop ist freie Software unter der AGPL-3.0, ohne
kostenpflichtige Tarife und ohne Funktionen hinter einer Bezahlschranke. Keine Version zeigt Werbung.

**Funktioniert Trackhop auf dem iPhone?** {% include iphone-app.html no="Es gibt keine iPhone-App." %} Auf einem Computer erledigt
[Trackhop Desktop](desktop) dasselbe wie die Handy-App. Auf einem Heimserver führt [Docker](docker) deine Syncs rund um die Uhr aus, und du kannst
die Weboberfläche auf den Home-Bildschirm eines iPhones legen.
In Desktop und Docker brauchst du für Spotify einen eigenen Schlüssel, den Spotify nur Premium-Konten gibt.
Apple Music und Amazon Music gibt es dort als Vorschau, [über einen Browser](desktop#sign-in-with-the-browser); unter Linux und in Docker funktioniert Amazon Music erst, wenn du einen Hinweis akzeptierst.

{% include iphone-alpha.html %}

**Kann ich Soundiiz trotzdem weiter nutzen?** Natürlich: Trackhop arbeitet direkt mit den Playlists,
unabhängig davon, wie sie dorthin gekommen sind.

[Alle Seiten im Guide](./) · [Eine Alternative zu TuneMyMusic](tunemymusic-alternative-kostenlos)
