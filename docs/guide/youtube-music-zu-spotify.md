---
title: YouTube-Music-Playlists kostenlos zu Spotify übertragen
description: Übertrage Playlists und Lieblingssongs kostenlos und ohne Titellimit von YouTube Music zu Spotify und halte sie synchron. Was du brauchst und was nicht mitkommt.
lang: de
i18n: ytm-spotify
faq: transfer
questions:
  - q: "Kann ich eine YouTube-Music-Playlist kostenlos zu Spotify übertragen?"
    a: "Mit Trackhop ja: Es gibt keine Bezahlversion und keine Obergrenze für Songs oder Playlists. Du brauchst dein Google-Konto und ein Spotify-Konto."
  - q: "Brauche ich Spotify Premium?"
    a: "In der Android-App nicht: Von GitHub oder F-Droid funktioniert sie ohne Weiteres mit einem kostenlosen Konto, von Google Play oder AppGallery zusammen mit der kostenlosen App Trackhop Bridge. Desktop und Docker brauchen einen eigenen Spotify-Entwicklerschlüssel, den Spotify nur Premium-Konten gibt."
  - q: "Werden meine „Mag ich“-Songs von YouTube Music zu Lieblingssongs bei Spotify?"
    a: "Ja, wenn Lieblingssongs sowohl Quelle als auch Ziel ist: Die Songs, die du bei YouTube Music mit „Mag ich“ markiert hast, kommen zu deinen Lieblingssongs bei Spotify. In der Android-App wählt „Viele Playlists übertragen“ dieses Ziel von selbst, außer du hast dafür schon einen Sync zu Spotify: Der behält sein Ziel. Videos, die du auf YouTube mit „Mag ich“ markiert hast und die nicht in dieser Liste stehen, werden nicht kopiert."
  - q: "Warum sind manche Songs nicht bei Spotify angekommen?"
    a: "Meist, weil Spotify sie nicht hat: Ein Konzertmitschnitt, ein Cover, ein Remix oder ein Fan-Upload existiert oft nur auf YouTube. Trackhop listet sie nach dem Lauf auf, mit Vorschlägen, wenn es welche hat. Hat Spotify nur eine andere Version eines Songs, kann Trackhop diese hinzufügen. Treffer, bei denen Trackhop nicht sicher ist, stehen unter „Prüfen“."
---

# YouTube-Music-Playlists zu Spotify übertragen

Trackhop kopiert deine **Playlists und Lieblingssongs** von YouTube Music zu Spotify, ohne Titellimit. Danach kannst du
aufhören oder den Sync nach Zeitplan weiterlaufen lassen: Solange du beide Dienste nutzt, kommen neue Songs von YouTube
Music auch bei Spotify an. Trackhop ist kostenlos und Open Source, und du brauchst kein Trackhop-Konto.

## Das brauchst du

- Trackhop in der Version, die zu dir passt (siehe Tabelle).
- Das Google-Konto, mit dem du YouTube Music hörst.
- Ein Spotify-Konto.

| Version | YouTube Music | Spotify |
|---|---|---|
| Android, von [GitHub](https://github.com/xlollx/Trackhop/releases/latest) oder [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Anmeldung bei Google: kein Schlüssel | Anmeldung auf der Seite von Spotify: kein Schlüssel, auch mit kostenlosem Konto |
| Android, von Google Play oder AppGallery | Mit der kostenlosen [Trackhop Bridge](google-play-version): Anmeldung bei Google, kein Schlüssel. Ohne sie: dein eigener kostenloser [Google-Schlüssel](youtube-google-key) | Mit der kostenlosen [Trackhop Bridge](google-play-version): Anmeldung auf der Seite von Spotify, kein Schlüssel. Ohne sie: dein eigener Spotify-Schlüssel, von einem Premium-Konto |
| [Desktop](desktop) (Windows, macOS, Linux) und [Docker](docker) | Dein eigener kostenloser [Google-Schlüssel](youtube-google-key) oder die [Cookies deines Browsers](docker#youtube-music-unofficial) (experimentell) | Dein eigener Spotify-Schlüssel, von einem Premium-Konto |

Die Anmeldungen ohne Schlüssel und die Cookies laufen über die Webplayer der Dienste, nicht über deren offizielle
Schnittstellen: Ändert Google oder Spotify etwas, können sie ausfallen. Die beiden Schlüssel nutzen die offiziellen.

Mit einem Google-Schlüssel liest Trackhop deine **Playlists und Lieblingssongs**. Die anderen Wege lesen auch deine
**gespeicherten Alben und die Künstler, denen du folgst**.

## Alles auf einmal zu Spotify umziehen

1. **YouTube Music verbinden**: *Konten → Connector hinzufügen → YouTube Music*. Gehören deine Playlists zu einem Kanal
   oder einem Brand-Konto, wähle dieses aus.
2. **Spotify verbinden**, auf dieselbe Weise.
3. Öffne *Werkzeuge → Viele Playlists übertragen*, mit YouTube Music auf der einen und Spotify auf der anderen Seite.
   Hake die gewünschten Playlists an und oben in der Liste *Lieblingssongs*, *Gespeicherte Alben* und *Gefolgte
   Künstler*.
4. Starte. Die Playlists werden nacheinander kopiert, jede in eine neue Spotify-Playlist mit demselben Namen.
   Lieblingssongs, Alben und Künstler kommen an ihren Platz in deiner Spotify-Bibliothek. Gibt es für etwas
   schon einen Sync zu Spotify, läuft dieser noch einmal, mit seinen Einstellungen und seinem Ziel: Gehen deine
   Lieblingssongs schon in eine gewöhnliche Playlist, bleibt es dabei.
5. Öffne die **Prüfung** (tippe auf der Karte des Syncs auf den Status, zum Beispiel *Nicht gefunden: 3*, in
   Desktop und Docker auf den Link *Review*). Dort stehen, mit Vorschlägen, die Songs, die Spotify nicht hat
   oder bei denen Trackhop nicht sicher war. Deine Wahl wird gemerkt.

*Viele Playlists übertragen* gibt es in der Android-App. In Desktop und Docker, deren Oberfläche englisch ist,
öffnest du YouTube Music unter *Playlists*, hakst die Playlists an, wählst bei *Copy the ticked playlists to*
Spotify, hakst *Keep them in sync (daily)* an, wenn es weiterlaufen soll, und klickst auf *Copy*: Die Kopie
startet sofort, ohne Vorschau. Lieblingssongs, Alben und Künstler brauchen dort je einen eigenen Sync: Wähle in
*New sync* auf beiden Seiten denselben Eintrag (*Liked songs*, *Saved albums* oder *Followed artists*), denn das
Formular schlägt eine neue Playlist vor. Auch für eine einzelne Playlist legst du einen Sync an: *Neuer Sync*
(in Desktop und Docker *New sync*), YouTube Music als Quelle, Spotify als Ziel und eine neue Playlist. Die
**Vorschau** zeigt, was hinzugefügt wird, bevor etwas geschrieben wird.

Hat dir jemand den Link zu einer YouTube-Playlist geschickt, musst du sie nicht erst speichern: siehe
[YouTube to Spotify](youtube-to-spotify) (auf Englisch).

## Was nicht mitkommt

- **Videos, hinter denen kein Song steht.** YouTube Music spielt Konzertmitschnitte, Cover, Remixe und Fan-Uploads, die
  es bei Spotify nie gab. Sie landen unter *Prüfen* oder in der Liste der nicht gefundenen Songs.
- **Videos mit „Mag ich“.** Trackhop liest die Songs, die dir gefallen. Ein Video, das kein Song ist oder das YouTube
  Music nicht unter deinen Songs mit „Mag ich“ zeigt, bleibt auf YouTube.
- **Songs, die du selbst hochgeladen hast.** Den Bereich *Uploads* deiner Bibliothek liest Trackhop nicht. Für Dateien
  vom Computer oder Handy hat Spotify einen eigenen Weg, die lokalen Dateien.
- **Podcasts.** Ohne eigenen Spotify-Schlüssel bleiben die Sendungen, denen du folgst, zurück.
- **Datum und Wiedergabezahlen.** Bei Spotify tragen die Songs das Datum der Kopie, und was du bei YouTube Music gehört
  hast, zählt für die Empfehlungen von Spotify nicht.
- **Private oder gelöschte Videos.** Mit einem Google-Schlüssel werden sie übersprungen: YouTube nennt ihren Namen nicht
  mehr.

Bei YouTube Music wird nichts gelöscht: Eine Übertragung liest dort nur.

## So ordnet Trackhop die Songs zu

YouTube Music liefert keinen Code der Aufnahme (ISRC), deshalb zählen vor allem Titel, Künstler und Länge. Ist der
Eintrag ein Video, wird sein Titel so gelesen, wie Menschen ihn schreiben: Aus `Daft Punk - Get Lucky (Official Video)`
wird *Get Lucky* von *Daft Punk*. Mit einem eigenen Spotify-Schlüssel sucht Trackhop den Code zusätzlich im öffentlichen
Katalog von Deezer und findet den Song damit bei Spotify: ohne Konto, und in den Einstellungen abschaltbar.

Hat Spotify nur eine andere Version eines Songs, etwa die Studioaufnahme statt der Live-Version, kann Trackhop sie
hinzufügen. Sie steht dann unter *Prüfen*, wie jeder Treffer, bei dem Trackhop nicht sicher war: Sieh nach dem Lauf dort
nach und ändere, was nicht passt. Nicht jede andere Version steht dort, ein Remaster zum Beispiel nicht immer: Wenn dir
die Version wichtig ist, sieh auch in der Playlist nach.

## YouTube Music und Spotify synchron halten

Jede Übertragung bleibt in deiner Liste der Syncs. Du kannst sie wiederholen oder ihr einen Zeitplan geben: jede Stunde,
alle 6 Stunden, täglich oder wöchentlich.

- **Nur hinzufügen** ist die Voreinstellung: Was du bei YouTube Music hinzufügst, kommt auch bei Spotify dazu.
- **Entfernungen spiegeln** nimmt bei Spotify auch heraus, was nicht mehr in der YouTube-Music-Playlist steht,
  auch Songs, die du bei Spotify von Hand hinzugefügt hast. Würde ein Sync sehr viel auf einmal entfernen, wartet
  er auf deine Bestätigung, außer *Die Quelle erneuert sich selbst* ist eingeschaltet, die Option für Playlists, die
  sich von selbst ändern.
- **Beidseitig** hält zwei Playlists gleich, egal auf welcher Seite du etwas änderst
  ([so funktioniert es](two-way-sync), auf Englisch).

Wenn du dich für einen Dienst entschieden hast, lösche den Sync. Die Playlists bleiben auf beiden Seiten, wie sie sind.

[Spotify zu YouTube Music](spotify-zu-youtube-music) · [Ausgegraute Songs ersetzen](spotify-songs-ausgegraut) · [Playlists zwischen allen Diensten übertragen](playlists-uebertragen) · [Erste Schritte](erste-schritte) · [Alle Anleitungen](./)
