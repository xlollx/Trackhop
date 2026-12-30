---
title: "Erste Schritte mit Trackhop: Installation und erster Sync"
description: "Trackhop synchronisiert Playlists zwischen Musikdiensten. Installiere die Android-APK (GitHub, F-Droid), die Desktop-Version oder Docker und richte anschließend deinen ersten Sync ein."
lang: de
i18n: start
---

# Erste Schritte

**Songport heißt jetzt Trackhop**: dieselbe App mit einem neuen Namen (ein nicht damit verbundener Dienst namens „SongPort“ ist im selben Bereich tätig); Updates laufen wie gewohnt, alle Daten bleiben erhalten und alte Links funktionieren weiter.

## Installation

| Wo | Hinweise |
|---|---|
| [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Von F-Droid aus dem Quellcode erstellt und mit demselben Schlüssel wie die GitHub-APK signiert (reproduzierbarer Build), sodass sich beide Varianten gegenseitig aktualisieren können. Sie kann mehrere Versionen hinter GitHub liegen. |
| [Obtainium](https://github.com/ImranR98/Obtainium) | Füge `https://github.com/xlollx/Trackhop` hinzu: Jedes GitHub-Release erreicht dein Handy dann ganz von selbst. |
| [GitHub Releases](https://github.com/xlollx/Trackhop/releases/latest) | Die signierte APK jeder Version. |
| [Huawei AppGallery](https://appgallery.huawei.com/app/C119677919) | Die Store-Version: ausschließlich offizielle APIs. Das kostenlose Plugin [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) ergänzt die schnellen Wege ([Welche Trackhop-Version?](versions)). |

Android 8.0 oder neuer.

## Einen Dienst verbinden

*Konten → Connector hinzufügen.* Viele Dienste kannst du auf zwei Arten erreichen:

- **Schneller Weg** (Spotify, Apple Music, YouTube Music, Amazon Music, Deezer, SoundCloud und mehr): Du meldest dich in der App auf der eigenen Seite des Dienstes an, wie in einem Browser. Du musst nichts erstellen. Da dies keine offizielle Schnittstelle ist, kann die Verbindung aufhören zu funktionieren, wenn sich die Website ändert (die App warnt vor der ersten Anmeldung).
  Wenn deine Playlists bei YouTube Music auf einem Markenkonto liegen (einem eigenen Kanal), wähle es nach der Anmeldung im Menü des Connectors auf der Seite „Konten“ unter *YouTube-Music-Kanal* aus.
  Bei einem **Family**-Abo von Deezer fragt die App direkt nach der Anmeldung, welches Profil verwendet werden soll; später kannst du es im selben Menü unter *Deezer-Profil* ändern.
- **Offizieller Weg** (Spotify, YouTube Music, TIDAL, Apple Music): Du erstellst einen kostenlosen Entwicklerschlüssel auf deinen eigenen Namen (Spotify gibt ihn nur Premium-Konten; für Apple Music brauchst du Apples kostenpflichtiges Entwicklerprogramm); die App führt dich in wenigen Minuten Schritt für Schritt durch die Einrichtung (für YouTube findest du jeden Klick und jede Google-Fehlermeldung auch in [dieser Anleitung](youtube-google-key)). Wenn du einen Google-Schlüssel auf dem ausführlichen Weg erstellst, füge deine eigene Gmail-Adresse unter *Google Auth Platform › Audience › Test users* hinzu, andernfalls meldet Google "Access blocked: has not completed the Google verification process"; für Googles persönlichen Modus ist kein Testnutzer nötig.
  Trackhop besitzt keine eigene Deezer-App und Deezer akzeptiert keine neuen mehr: Der offizielle Weg wird daher nur angeboten, wenn du bereits eine eigene App-ID hast (*Warum kein Deezer?* in der App erklärt dies).

Für eigene Server (Navidrome/Subsonic, Jellyfin, Emby, Plex) brauchst du nur die Serveradresse und deine Anmeldedaten.
Bei **Jellyfin** kannst du dich auch mit **Quick Connect** anmelden: Gib die Serveradresse ein und bestätige den Code dann auf einem Gerät, auf dem du bereits angemeldet bist (kein Passwort nötig, funktioniert daher auch mit Single Sign-On).
Wenn **Ampache** als Subsonic-Server verbunden ist, ist das Passwort nicht dein Kontopasswort: siehe [Fehlerbehebung](fehlerbehebung#personal-servers).
Für Dateien brauchst du nichts weiter.

Nach dem Verbinden prüft *⋮ → Verbindung testen* beim Konto die Anmeldung, Playlists und Suche in einem Durchgang.

**Neu anfangen**: Eine Web-Anmeldung kann sich an ein früheres Konto erinnern (zum Beispiel eines, bei dem du dich mit Google angemeldet hast) und dich direkt wieder dorthin bringen. *⋮ → Neu anfangen* beim Connector meldet dich ab und löscht, was Trackhop von dieser Website gespeichert hat, auch wenn der Connector als nicht verbunden angezeigt wird; verbinde ihn danach erneut. Dein Konto beim Dienst bleibt unberührt.

**Last.fm**: Seit Dezember 2026 funktioniert ein Last.fm-API-Schlüssel nur, solange das Konto, das ihn erstellt hat, **Last.fm Pro** hat. Die GitHub- und F-Droid-Versionen, Desktop und Docker lesen ein öffentliches Profil auch ohne Schlüssel, nur mit dem Benutzernamen. Die Versionen aus Google Play, AppGallery und dem Microsoft Store brauchen den API-Schlüssel (und das Shared Secret) eines Pro-Kontos. Mit diesem Schlüssel und deinem Passwort stehen die *Lieblingstitel* auch als Ziel zur Verfügung (das Passwort wird einmal für eine Sitzung verwendet und nicht gespeichert). Ohne Schlüssel geht das in den GitHub- und F-Droid-Versionen, auf Desktop und in Docker auch mit einer Anmeldung auf der Website last.fm (inoffiziell; auf Desktop und in Docker fügst du die Cookies deines Browsers ein).

**Mehr als ein Konto bei einem Dienst**: Füge denselben Dienst einfach erneut hinzu (*Konten → Connector hinzufügen*), zum Beispiel zwei Spotify-Konten oder zwei Jellyfin-Server, und gib jedem einen Namen. Ein Sync zwischen zwei Konten desselben Streamingdienstes übernimmt die Titel unverändert und ohne Suche; zwischen zwei eigenen Servern werden die Titel wie üblich zugeordnet. In der Desktop-Version und in Docker findest du dasselbe auf der Seite *Dienste* (*Weiteres Konto hinzufügen*).

## Der erste Sync

*Syncs → Neuer Sync*: Wähle die Quelle (eine Playlist, deine Lieblingssongs, einen Bereich der Mediathek oder einen Link), das Ziel (eine vorhandene Playlist oder „Neue Playlist erstellen“; lasse den Namen leer, um den Namen der Quell-Playlist zu übernehmen) und einen Zeitplan: alle paar Stunden, täglich, **wöchentlich am gewählten Tag** („Jeden Samstag um 09:00“) oder an gewählten Tagen. Optionen, die du kennen solltest:

- **Entfernungen spiegeln**: Titel, die aus der Quelle entfernt werden, werden auch aus dem Ziel entfernt. Würde ein Lauf einen großen Teil des Ziels entfernen, stoppt er und wartet auf deine Bestätigung in der Vorschau.
- **Jeden Song behalten (Archiv)**: Aus dem Ziel wird niemals etwas entfernt; nur neue Titel werden am Ende hinzugefügt. Gedacht für Playlists, die sich von selbst verändern (Dein Mix der Woche, Release Radar, eine Daylist, Charts): Das Ziel behält jeden Song, der jemals darin war. Wenn die Quelle eine solche Playlist ist, fragt der Editor direkt darunter: *Neueste Version kopieren (ersetzen)* (Entfernungen spiegeln, starke Veränderungen sind zu erwarten) oder *Jeden Song behalten (Archiv)*. Ein Archiv blendet die Optionen für Entfernungen und Reihenfolge aus.
- **Reihenfolge der Quelle beibehalten**: Nach dem Hinzufügen wird das Ziel in die Reihenfolge der Quelle gebracht (Spotify, YouTube Music, TIDAL, Deezer, Jellyfin, Navidrome/Subsonic).
- **Nur über WLAN**, **Aktiviert** und die Zuordnungsregeln.

Das Speichern öffnet die **Vorschau**: Oben siehst du, von wo nach wo die Titel gehen, und die Schritte, mit denen sie die Änderungen ermittelt; danach die Zahlen (hinzuzufügen, zu entfernen, bereits vorhanden, nicht gefunden) und die Listen selbst. *Jetzt ausführen* bleibt unten. Titel, die nicht gefunden wurden, landen unter **Prüfen**, wo du selbst im Ziel suchen oder einen Vorschlag auswählen kannst; die App merkt sich deine Wahl.

**Werden Versionen eines Songs verwechselt?** Trackhop sucht dieselbe Version. Hat das Ziel deinen Song nur live, als Remix, akustisch oder als Karaoke, fügt es ihn nicht von selbst hinzu: Es zeigt ihn dir als Vorschlag, und du entscheidest. Ist es nur etwas unsicher (eine Ausgabe, die es nicht kennt, oder dein Live-Song, den es dort nur als Studioaufnahme gibt), fügt es ihn hinzu und markiert ihn mit *Zu prüfen*: *Passt* behält ihn, *Ändern* ersetzt ihn. Ein Remaster gilt als derselbe Song. Eine Grenze: Sagt ein Dienst nicht, dass ein Titel eine andere Version ist, kann Trackhop es nicht wissen.

**Live-Versionen**: Ein Song, dessen Untertitel ein Konzert nennt, gilt als Liveversion, selbst wenn das Wort „live“ nicht vorkommt: iTunes Festival, BBC Session, Live Lounge, MTV, On Tour sowie in anderen Sprachen en vivo, ao vivo, dal vivo, en directo, en concert oder Konzert. Ein Kandidat von einem Livealbum (Live at…, Unplugged, iTunes Festival…) wird gegenüber dem Studioalbum der Quelle abgewertet, sodass die Studioaufnahme gewinnt. Titel wie „Live Forever“, Sammlungen wie „Greatest Hits“ und dasselbe Album auf beiden Seiten sind davon nicht betroffen. Mit **Nur Studioversionen** wird niemals eine Liveaufnahme verwendet. Eine frühere Zuordnung, bei der der gefundene Titel live ist, der Quelltitel aber nicht, erscheint nun in der Prüfung: *Ändern* ersetzt sie, *Passt* behält sie, und sie wird nicht erneut abgefragt. Nichts wird von selbst entfernt.

## Mit nur einem Dienst

Trackhop ist auch mit nur einem Dienst nützlich. Ist einer verbunden, zeigt der leere Tab *Syncs* fertige Ideen an (ebenso die Meldung nach der ersten Anmeldung). Jede Idee öffnet eine bereits ausgefüllte Seite, die du nur noch prüfen und speichern musst:

- **Speichere deinen wöchentlichen Mix jede Woche**: Dein Mix der Woche auf Spotify (schneller Weg), Discover Mix auf YouTube Music (schneller Weg) oder New Music Mix auf Apple Music (nachdem du ihn deiner Mediathek hinzugefügt hast) wird als Archiv in einer eigenen Playlist auf demselben Konto aufbewahrt.
- **Alle Playlists sichern**, nach Zeitplan (auf der Backup-Seite).
- **Lieblingssongs als Playlist zum Teilen**, auf demselben Dienst und stets aktuell.
- **Die Charts deines Landes oder deiner Region in deiner Bibliothek**: Die Top 100 von Apple Music für dein Land (oder die weltweiten Charts von Deezer) als Playlist auf deinem Dienst, jeden Tag in der neuesten Version.
- **Duplikate aufräumen** (Werkzeuge) und **Hopback** (Entdecken).

Ein Sync zwischen zwei Playlists desselben Kontos übernimmt die Titel der Quelle direkt, ohne Suche. Eine kleine Karte *Ideen* bleibt im Tab „Syncs“ sichtbar, solange du nur einen Dienst und wenige Syncs hast; schließe sie mit ×.

Spotify erlaubt der offiziellen Verbindung (deinem eigenen Entwicklerschlüssel) nicht, die Playlists zu lesen, die Spotify selbst erstellt (Dein Mix der Woche, Release Radar, Daylist): Sie wirken leer oder fehlen. Das ist eine Regel von Spotify, kein Fehler; der schnelle Weg liest sie. Siehe [Fehlerbehebung](fehlerbehebung#spotify).

[Alle Anleitungen](./)

## Darstellung

Unter Einstellungen › Darstellung findest du das Design (System, Hell oder Dunkel) und den **Stil**: standardmäßig Vinyl, sonst Classic, Satiniertes Aluminium oder Nussbaum. **Akzente vom Hintergrundbild** (Android 12 und neuer, standardmäßig aus) gibt Schaltflächen, Auswahl und Links die Farben deines Hintergrundbilds (Material You); der Rest bleibt im Stil. Die App folgt der Schriftgröße des Systems; bei mehr als 130 % zeigt die untere Leiste nur den Namen des ausgewählten Tabs. **Kartenstil** bündelt das Aussehen der Sync-Karten: Farben, Status, frühere Läufe, **Kartengröße** (Groß, Mittel, Klein) und **Minimale Ansicht** (kleine Kacheln im Raster), damit mehr Syncs auf den Bildschirm passen. Auf einem Tablet oder einem quer gehaltenen Handy wandern die Tabs in eine seitliche Leiste und die Karten stehen in Spalten.

## Reihenfolge und Farben

„Alle synchronisieren“ und die Widgets folgen der Reihenfolge der Liste. Halte eine Karte gedrückt und ziehe sie an ihren Platz, oder wähle *⋮ → An Position verschieben…* und gib die Nummer ein. Mit *⋮ → Stil* weist du einer Karte eine der vorgegebenen Farben oder eine eigene Farbe deiner Wahl zu (der letzte Kreis); ein Name für die Farbe macht sie zu einem Label. *⋮ → Zu Favoriten hinzufügen* versieht einen Sync mit einem Stern, und die **Tags** im Editor gruppieren deine Syncs nach deiner Art. Die Suche über der Liste gibt es ab dem ersten Sync, die Filter ab fünf Syncs: Sie zeigen nur die Karten, die du sehen möchtest. Mehr dazu unter [Favoriten, Labels und Tags](organise-syncs). In der Desktop-Version und in Docker: die Pfeile auf den einzelnen Karten oder das Positionsfeld auf der Seite des Syncs.
