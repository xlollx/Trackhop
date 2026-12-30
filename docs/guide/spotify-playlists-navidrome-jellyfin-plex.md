---
title: Spotify-Playlists in Navidrome, Jellyfin oder Plex
description: Baue Spotify-Playlists in Navidrome, Jellyfin oder Plex aus deinen eigenen Dateien nach, halte sie synchron und sieh, welche Songs fehlen. Kostenlos.
lang: de
i18n: spotify-server
faq: transfer
questions:
  - q: "Lädt Trackhop die Songs von Spotify herunter?"
    a: "Nein. Trackhop baut die Playlist auf deinem Server aus den Musikdateien, die dort schon liegen. Songs, die dir fehlen, stehen in einer Liste, und du entscheidest, was damit passiert."
  - q: "Muss ich in Navidrome, Jellyfin oder Plex ein Plugin installieren?"
    a: "Nein. Trackhop meldet sich wie jede andere App am Server an, mit Adresse und Zugangsdaten. Es läuft auf deinem Handy, auf einem Computer oder mit Docker direkt neben dem Server."
  - q: "Was passiert, wenn ich ein fehlendes Album in meine Bibliothek aufnehme?"
    a: "Sobald der Server es eingelesen hat, findet der Sync die Songs und fügt sie der Playlist hinzu. Ein geplanter Lauf kann eine unveränderte Spotify-Playlist überspringen, deshalb dauert es manchmal rund einen Tag: Starte den Sync von Hand, wenn du die Songs sofort haben willst. Bei Subsonic-Servern außer Navidrome nimmst du den Knopf, der nicht gefundene Songs erneut versucht."
---

# Spotify-Playlists in Navidrome, Jellyfin oder Plex

Du entdeckst Musik bei Spotify und hörst deine eigenen Dateien. Trackhop liest eine Spotify-Playlist, sucht jeden Song
**in deiner Bibliothek** und baut dieselbe Playlist auf deinem Server. Songs, die du später bei Spotify hinzufügst,
kommen auch auf dem Server an; entfernte Songs verschwinden dort nur, wenn du das willst.

Das geht mit **Navidrome** und anderen Subsonic-Servern (Gonic, Airsonic, Ampache), mit **Jellyfin**, **Plex** und
Emby (Vorschau). Trackhop ist kostenlos und Open Source und steht auf der
[App-Seite von Navidrome](https://www.navidrome.org/apps/).

**Es lädt keine Musik herunter.** Songs, die du nicht hast, werden aufgelistet und nie durch etwas anderes ersetzt.

## Das brauchst du

- Die Adresse deines Servers und deine Zugangsdaten. Auf dem Server musst du nichts installieren.
- Trackhop in einer dieser Versionen. Deinen Server erreichen alle auf dieselbe Weise; der Unterschied liegt darin,
  wie sie Spotify lesen:

| Version | Gut für | Spotify |
|---|---|---|
| Android, von [GitHub](https://github.com/xlollx/Trackhop/releases/latest) oder [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Einen Start in wenigen Minuten | Anmeldung auf der Seite von Spotify: kein Schlüssel, auch mit kostenlosem Konto |
| [Docker](docker), auf dem Server oder einem NAS | Syncs, die Tag und Nacht laufen | Dein eigener Spotify-Schlüssel, von einem Premium-Konto |
| [Desktop](desktop) (Windows, macOS, Linux) | Einen Computer, den du täglich benutzt | Dein eigener Spotify-Schlüssel, von einem Premium-Konto |
| Android, von Google Play oder AppGallery | Die Installation aus dem Store des Handys | Mit der kostenlosen [Trackhop Bridge](google-play-version): Anmeldung auf der Seite von Spotify, kein Schlüssel. Ohne sie: dein eigener Spotify-Schlüssel, von einem Premium-Konto |

Mit einem eigenen Schlüssel zeigt Spotify Trackhop nur die Playlists, die du erstellt hast oder an denen du mitarbeitest.
Bei allen anderen kopierst du die Songs vorher in eine eigene Playlist.

Die Anmeldung ohne Schlüssel läuft über den Webplayer von Spotify, nicht über die offizielle Schnittstelle: Ändert
Spotify den Player, kann sie ausfallen.

## Spotify-Playlist auf den Server bringen, Schritt für Schritt

1. **Spotify verbinden**: *Konten → Connector hinzufügen → Spotify* (in Desktop und Docker: *Dienste*).
2. **Den Server verbinden**:
   - *Navidrome und andere Subsonic-Server*: Adresse, Benutzername und Passwort. Bei Ampache nimmst du das
     Subsonic-Passwort aus deinen Einstellungen, nicht das des Kontos.
   - *Jellyfin*: Adresse, Benutzername und Passwort, oder **Quick Connect**, ein Code, den du auf einem bereits
     angemeldeten Gerät bestätigst.
   - *Plex*: **Mit Plex anmelden** und den Server auswählen, oder Adresse und Token eintippen.
3. *Syncs → Neuer Sync*: Spotify und die Playlist als Quelle, dein Server als Ziel und *Neue Playlist erstellen*. Ein Sync
   fügt nur Songs hinzu. Sollen bei Spotify entfernte Songs auch aus der Playlist des Servers verschwinden, schalte
   *Entfernungen spiegeln* ein (in Desktop und Docker: *Neueste Version kopieren*). Würden viele auf einmal verschwinden,
   wartet der Sync, bis du es in der Vorschau bestätigst. Anders bei Playlists, die Spotify für dich macht, wie Discover
   Weekly: Dort geht auch *Die Quelle erneuert sich selbst* an, und alte Songs verschwinden ohne Nachfrage.
4. Sieh dir die **Vorschau** an und starte. Die Songs kommen in der Reihenfolge der Playlist dazu.
5. Soll die Playlist auf dem Laufenden bleiben, gib dem Sync einen Zeitplan: jede Stunde, alle 6 Stunden, täglich
   oder wöchentlich.

In der Android-App erledigt *Werkzeuge → Viele Playlists übertragen* das für viele Playlists auf einmal. In Desktop und
Docker öffnest du Spotify unter *Playlists*, hakst sie an, wählst das Ziel und klickst auf *Kopieren*.

## Songs, die in deiner Bibliothek fehlen

Nach einem Lauf stehen Songs, die nicht in deiner Bibliothek sind, in der Liste **Nicht gefunden**. Nimmst du einen auf
und hat der Server ihn eingelesen, setzt der Sync ihn von selbst in die Playlist. Ein geplanter Lauf kann eine
unveränderte Spotify-Playlist überspringen, deshalb dauert das manchmal rund einen Tag: Starte den Sync von Hand, wenn
du nicht warten willst. Subsonic-Server außer Navidrome melden Trackhop nicht, wann sie eingelesen haben; dort nimmst du
den Knopf, der nicht gefundene Songs erneut versucht.

*Werkzeuge → [Fehlt auf meinem Server](missing-on-my-server)* sammelt die fehlenden Songs aus allen Syncs in einer Liste,
nach Alben geordnet. Du kannst sie als Datei speichern oder als eigene Liste, die **Lidarr** liest.

## Auch die Lieblingssongs

*Lieblingssongs* können wie eine Playlist die Quelle eines Syncs sein. Als Ziel wählst du eine neue Playlist oder die
Favoriten des Servers: markierte Songs (Sterne) in Navidrome, Favoriten in Jellyfin, fünf Sterne in Plex. Mit Navidrome
und Jellyfin lassen sich auch gespeicherte Alben und gefolgte Künstler synchronisieren.

## So findet Trackhop einen Song in deiner Bibliothek

- Trackhop vergleicht Titel, Künstler, Album und Länge. Ein Remaster oder ein anders geschriebener Tag wird deshalb
  meist gefunden. Liegen zwei Dateien nah beieinander, wirst du einmal gefragt, welche es sein soll.
- **Dateien mit MusicBrainz-Tags** werden an der Aufnahme selbst erkannt, auch wenn der Titel anders geschrieben ist
  („Oxygene, Pt. 4“ und „Oxygène (Part IV)“). Das geht mit Navidrome, Jellyfin ab 10.9, Emby und Plex. Tags aus
  [MusicBrainz Picard](https://picard.musicbrainz.org/quick-start/) oder beets sind in Ordnung. Um zu wissen, welche
  Aufnahme ein Spotify-Song ist, fragt Trackhop MusicBrainz, ohne Konto. Dafür braucht es den Code des Songs (ISRC):
  Dein eigener Spotify-Schlüssel liefert ihn, bei der Anmeldung ohne Schlüssel schlägt Trackhop ihn im öffentlichen
  Katalog von Deezer nach. Ein Song ohne Code wird wie oben am Titel erkannt.
- *Werkzeuge → MusicBrainz-Tags* listet die Songs auf deinem Server auf, denen solche Tags fehlen. An deinen Dateien
  ändert Trackhop nie etwas.

## Andersherum: vom Server zu Spotify

Eine Playlist, die du auf dem Server erstellt hast, kann zu Spotify oder YouTube Music wandern, zum Teilen oder für
unterwegs. Auch zwei Server können einander folgen, zum Beispiel beim Umzug von Plex zu Jellyfin.

[Playlists zwischen allen Diensten übertragen](playlists-uebertragen) · [Erste Schritte](erste-schritte) · Auf Englisch: [Playlists auf dem eigenen Server](self-hosted-playlist-sync), [Docker](docker), [NAS](playlist-sync-nas) · [Alle Anleitungen](./)
