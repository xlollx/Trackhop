---
title: Spotify-Playlists kostenlos zu TIDAL übertragen
description: Übertrage Playlists, Lieblingssongs, Alben und gefolgte Künstler kostenlos und ohne Titellimit von Spotify zu TIDAL und halte alles synchron. Open Source.
lang: de
i18n: spotify-tidal
faq: transfer
questions:
  - q: "Kann ich meine Spotify-Playlists kostenlos zu TIDAL übertragen?"
    a: "Mit Trackhop ja: Es gibt keine Bezahlversion und keine Obergrenze für die Zahl der Songs. Du brauchst ein Konto bei beiden Diensten und einen kostenlosen TIDAL-Entwicklerschlüssel, bei dem dir die App hilft."
  - q: "Landen meine Spotify-Lieblingssongs auch bei TIDAL unter den Favoriten?"
    a: "Ja, wenn Lieblingssongs sowohl Quelle als auch Ziel ist: Sie kommen zu den Titeln in deiner TIDAL-Sammlung, nicht in eine gewöhnliche Playlist. Auch gespeicherte Alben und gefolgte Künstler haben ihren Platz in der Sammlung. In der Android-App wählt „Viele Playlists übertragen“ diese Ziele von selbst, außer du hast dafür schon einen Sync zu TIDAL: Der behält sein Ziel."
  - q: "Geht das mit einem kostenlosen Spotify-Konto?"
    a: "In der Android-App ja: von GitHub oder F-Droid ohne Weiteres, von Google Play oder AppGallery zusammen mit der kostenlosen App Trackhop Bridge. Desktop und Docker brauchen einen eigenen Spotify-Entwicklerschlüssel, den Spotify nur Premium-Konten gibt."
---

# Spotify-Playlists und Lieblingssongs zu TIDAL übertragen

Trackhop kopiert deine **Playlists, Lieblingssongs, gespeicherten Alben und gefolgten Künstler** von Spotify zu
TIDAL, ohne Titellimit. Danach kannst du aufhören oder den Sync nach Zeitplan weiterlaufen lassen: Solange du beide
Dienste nutzt, kommen neue Songs von Spotify auch bei TIDAL an. Trackhop ist kostenlos und Open Source, und du
brauchst kein Trackhop-Konto.

## Das brauchst du

- Trackhop in der Version, die zu dir passt (siehe Tabelle).
- Ein TIDAL-Konto und einen **kostenlosen TIDAL-Entwicklerschlüssel**. Die App öffnet die richtige Seite und zeigt
  dir jeden Schritt; du überträgst nur einen Code.
- Ein Spotify-Konto.

| Version | Spotify | TIDAL |
|---|---|---|
| Android, von [GitHub](https://github.com/xlollx/Trackhop/releases/latest) oder [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Anmeldung auf der Seite von Spotify: kein Schlüssel, auch mit kostenlosem Konto | Dein eigener kostenloser Schlüssel |
| Android, von Google Play oder AppGallery | Mit der kostenlosen [Trackhop Bridge](google-play-version): Anmeldung auf der Seite von Spotify, kein Schlüssel. Ohne sie: dein eigener Spotify-Schlüssel, von einem Premium-Konto | Dein eigener kostenloser Schlüssel |
| [Desktop](desktop) (Windows, macOS, Linux) und [Docker](docker) | Dein eigener Spotify-Schlüssel, von einem Premium-Konto | Dein eigener kostenloser Schlüssel |

Mit einem eigenen Schlüssel zeigt Spotify Trackhop nur die Playlists, die du erstellt hast oder an denen du mitarbeitest.
Bei allen anderen kopierst du die Songs vorher in eine eigene Playlist.

Die Anmeldung ohne Schlüssel läuft über den Webplayer von Spotify, nicht über die offizielle Schnittstelle: Ändert
Spotify den Player, kann sie ausfallen. TIDAL wird in jeder Version über die offizielle Schnittstelle angesprochen.

## Alles auf einmal zu TIDAL umziehen

1. **Spotify verbinden**: *Konten → Connector hinzufügen → Spotify*.
2. **TIDAL verbinden** und den Schritten für den Schlüssel folgen. Hake alle Berechtigungen (*Scopes*) an, die die
   App auflistet: Bei einem neuen Schlüssel sind sie ausgeschaltet, und ohne sie verweigert TIDAL den Zugriff auf
   Playlists oder Sammlung.
3. Öffne *Werkzeuge → Viele Playlists übertragen*, mit Spotify auf der einen und TIDAL auf der anderen Seite. Hake
   die gewünschten Playlists an und oben in der Liste *Lieblingssongs*, *Gespeicherte Alben* und *Gefolgte Künstler*.
4. Starte. Die Playlists werden nacheinander kopiert, jede in eine neue TIDAL-Playlist mit demselben Namen.
   Lieblingssongs, Alben und Künstler kommen an ihren Platz in deiner TIDAL-Sammlung. Gibt es für etwas schon
   einen Sync zu TIDAL, läuft dieser noch einmal, mit seinen Einstellungen und seinem Ziel: Gehen deine
   Lieblingssongs schon in eine gewöhnliche Playlist, bleibt es dabei.
5. Öffne die **Prüfung** (tippe auf der Karte des Syncs auf den Status, zum Beispiel *Nicht gefunden: 3*, in
   Desktop und Docker auf den Link *Review*). Dort stehen, mit Vorschlägen, die Songs, die TIDAL nicht hat oder
   bei denen Trackhop nicht sicher war. Deine Wahl wird gemerkt.

*Viele Playlists übertragen* gibt es in der Android-App. In Desktop und Docker, deren Oberfläche englisch ist,
öffnest du Spotify unter *Playlists*, hakst die Playlists an, wählst bei *Copy the ticked playlists to* TIDAL,
hakst *Keep them in sync (daily)* an, wenn es weiterlaufen soll, und klickst auf *Copy*: Die Kopie startet
sofort, ohne Vorschau. Lieblingssongs, Alben und Künstler brauchen dort je einen eigenen Sync: Wähle in *New
sync* auf beiden Seiten denselben Eintrag (*Liked songs*, *Saved albums* oder *Followed artists*), denn das
Formular schlägt eine neue Playlist vor. Auch für eine einzelne Playlist legst du einen Sync an: *Neuer Sync*
(in Desktop und Docker *New sync*), Spotify als Quelle, TIDAL als Ziel und eine neue Playlist. Die **Vorschau**
zeigt, was hinzugefügt wird, bevor etwas geschrieben wird.

## Spotify und TIDAL synchron halten

Jede Übertragung bleibt in deiner Liste der Syncs. Du kannst sie wiederholen oder ihr einen Zeitplan geben: jede
Stunde, alle 6 Stunden, täglich oder wöchentlich.

- **Nur hinzufügen** ist die Voreinstellung: Was du bei Spotify hinzufügst, kommt auch bei TIDAL dazu.
- **Entfernungen spiegeln** nimmt bei TIDAL auch heraus, was du bei Spotify entfernst. Würde ein Sync sehr viel auf
  einmal entfernen, wartet er auf deine Bestätigung, außer *Die Quelle erneuert sich selbst* ist eingeschaltet,
  die Option für eine daylist oder einen Blend.
- **Beidseitig** hält zwei Playlists gleich, egal auf welcher Seite du etwas änderst
  ([so funktioniert es](two-way-sync), auf Englisch).

Wenn du dich für einen Dienst entschieden hast, lösche den Sync. Die Playlists bleiben auf beiden Seiten, wie sie sind.

## So findet Trackhop die Songs bei TIDAL

Jede Aufnahme hat einen Code, den **ISRC**, und TIDAL lässt sich danach durchsuchen. Mit einem eigenen
Spotify-Schlüssel liefert Spotify diesen Code, und dieselbe Aufnahme wird gefunden, falls TIDAL sie hat. Die Anmeldung
ohne Schlüssel liefert ihn nicht; dann schlägt Trackhop ihn im öffentlichen Katalog von Deezer nach, ohne Konto, und
du kannst das in den Einstellungen abschalten. Fehlt der Code, entscheiden Titel, Künstler und Länge, und zweifelhafte
Songs landen unter *Prüfen*.

## Wenn dir eine kleine, einmalige Kopie reicht

TIDAL hat dafür eine eigene Seite, `tidal.com/transfer-music`, die mit TuneMyMusic arbeitet. Für ein paar kurze
Playlists ist das weniger Aufwand, als einen Schlüssel anzulegen; welche Grenzen gerade gelten, steht dort. Trackhop
lohnt sich bei einer größeren Bibliothek oder wenn beide Dienste synchron bleiben sollen.

[Playlists zwischen allen Diensten übertragen](playlists-uebertragen) · [Spotify zu YouTube Music](spotify-zu-youtube-music) · [Spotify zu Apple Music](spotify-zu-apple-music) · [Spotify zu Amazon Music](spotify-zu-amazon-music) · [Erste Schritte](erste-schritte) · [TIDAL zu Spotify](tidal-zu-spotify) · [Alle Anleitungen](./)
