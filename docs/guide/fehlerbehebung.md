---
title: "Fehlerbehebung: Spotify, Apple Music und Sync-Fehler"
description: "So behebst du die Fehler, die Trackhop im Protokoll zeigt, nach Dienst sortiert: Spotify, Apple Music, Amazon Music, YouTube Music und eigene Server."
lang: de
i18n: troubleshooting
---

# Fehlerbehebung

Jeder Fehler, den du in der App siehst, steht auch unter *Einstellungen → Erweitert → Protokoll*. Steht deiner nicht hier, sieh unter [Ein Problem melden](problem-melden) nach.

## Spotify

**„Spotify hat die Anfrage abgelehnt (Forbidden)“ mit deinem eigenen Schlüssel.** Seit Februar 2026 lesen Apps in Spotifys *Development Mode* nur Playlists, die das angemeldete Konto erstellt hat oder an denen es mitarbeitet: nicht die anderer Personen und nicht die von Spotify selbst (Dein Mix der Woche, Release Radar, redaktionelle Mixe). Deine eigenen Playlists und Lieblingssongs funktionieren. Außerdem gelten sie nur für die Konten, die im *User Management* der App auf developer.spotify.com stehen. Für die Playlist einer anderen Person kopiere ihre Titel in eine eigene Playlist bei Spotify und synchronisiere diese, oder nimm den schnellen Weg (*Spotify (web)*): Er liest jede Playlist, die dein Konto öffnen kann.

**„Spotify did not hand out a token“.** Die Websitzung braucht eine neue Anmeldung: *Konten → Spotify (web) → Trennen*, dann neu verbinden.

## Apple Music

**„Die Mediathek braucht ein aktives Apple-Music-Abo“.** Apple lässt nur Abonnenten eine Mediathek lesen und ändern. Ohne Abo kann Apple Music weder Quelle noch Ziel sein.

**Titel werden aus Apple Music nicht entfernt.** Mit einem Entwickler-Token nutzt Trackhop die Schnittstelle von Apple, und die kann keine Titel aus einer Playlist entfernen: Syncs, die Entfernungen spiegeln, fügen bei Apple Music nur hinzu, und der Bericht sagt das. Verbinde Apple Music stattdessen mit der Anmeldung über deine Apple-ID, dann klappt auch das Entfernen.

## Amazon Music

**„The Amazon session has expired“ oder „served the player to a signed-out visitor“.** Die Sitzung bei Amazon ist abgelaufen: *Konten → Amazon Music → Trennen*, dann neu verbinden. Schließt sich die Anmeldeseite nicht von selbst, tippe auf *Fertig*.

**„Amazon Music updated its web player (… is no longer known)“.** Amazon hat seinen Player geändert, der Connector braucht ein Update. Sieh dir [Amazon Music capture](amazon-music-capture) (auf Englisch) an und melde es.

**Eine Amazon-Playlist lässt sich in Trackhop nicht öffentlich oder privat machen.** Das änderst du in Amazon Music. Umbenennen geht: mit der App von GitHub oder F-Droid oder mit Trackhop Bridge ab Version 1.11.0.

## YouTube Music

**Lange Pausen bei einem großen ersten Sync.** Google bremst eine Adresse nach vielen Suchen; die App wartet so lange, wie Google es vorgibt, und macht dann weiter. Ein erster Sync mit tausend Titeln kann ein bis zwei Stunden dauern; spätere suchen nur noch das Neue.

**Offizieller Weg: „Access blocked: Trackhop has not completed the Google verification process“.** Mit deinem eigenen Google-Schlüssel muss deine Gmail-Adresse als **Testnutzer** des Schlüssels eingetragen sein (Google Auth Platform › Audience › Test users), und du musst dich mit genau diesem Konto anmelden. Diesen und alle anderen Fehler von Google (redirect_uri_mismatch, invalid_client, jede Woche abgemeldet …) samt Lösung findest du unter [YouTube Music mit eigenem Google-Schlüssel](youtube-google-key) (auf Englisch).

**Offizieller Weg: „quota exceeded“.** Die YouTube Data API erlaubt pro Schlüssel etwa 100 Suchen am Tag. Nimm für große Playlists den schnellen Weg.

## Eigene Server {#personal-servers}

**Ampache: „Ampache hat das Passwort abgelehnt“.** Trackhop verbindet sich mit Ampache über dessen Subsonic-Schnittstelle, mit *Subsonic / Navidrome*. Ampache prüft solche Anmeldungen gegen ein eigenes **Subsonic-Passwort**, nie gegen das Passwort seiner Webseite. Öffne in Ampache *Einstellungen → Konto*, lege ein *Subsonic-Passwort* fest (oder kopiere deinen *API-Schlüssel*), speichere, und gib das in Trackhop als Passwort ein. Der Benutzername bleibt gleich.

**Plex: Wo landet eine neue Playlist?** Ein Sync, der „eine neue Playlist erstellt“, legt auf dem Server eine Musik-Playlist an, wie es die Apps von Plex tun. In Plex steht sie unter *Playlists*.

## Eine Web-Anmeldung verbindet sich nicht

Beim schnellen Weg meldest du dich auf der Seite des Dienstes an. Merkt sich die Seite ein altes Konto (oft eines mit Google-Anmeldung) und der Connector bleibt getrennt, wähle am Connector *⋮ → Neu anfangen*: Trackhop meldet sich ab und vergisst, was es von dieser Seite behalten hat. Verbinde danach neu. Dein Konto beim Dienst bleibt unberührt. Klappt es immer noch nicht, [melde es](problem-melden) über *Einstellungen → Erweitert → Protokoll*: Der Bericht zeigt, wie weit die Anmeldung kam.

## Geplante Syncs laufen nicht

Manche Handys (Samsung, Xiaomi, Huawei, Oppo) beenden Apps im Hintergrund. Öffne *Einstellungen → Synchronisierung → Geplante Syncs laufen nicht? → Akku-Einstellungen öffnen* und nimm Trackhop von der Akku-Optimierung aus. Ein geplanter Sync, den das System unterbricht, läuft von selbst weiter („paused by the system … will resume“ im Protokoll ist normal).

**Läuft der Sync im Hintergrund zuverlässig?** Ein geplanter Sync läuft auch bei geschlossener App und nach einem Neustart des Handys wieder. Den genauen Zeitpunkt bestimmt Android: Er kann ein paar Minuten später beginnen, im Energiesparmodus auch noch später. Die Seite *Syncs* zeigt, wann jeder Sync zuletzt lief und wann er das nächste Mal läuft. Wenn du feste Zeiten brauchst, Tag und Nacht, lass die Syncs auf einem Computer laufen, der eingeschaltet bleibt, mit [Docker](docker) oder [Trackhop Desktop](desktop).

## Ein Sync will viele Titel entfernen

Ist *Entfernungen spiegeln* eingeschaltet, werden die Entfernungen eines Syncs angehalten, der mehr als 10 Titel und mehr als ein Viertel des Ziels entfernen würde; neue Songs kommen trotzdem dazu. Sein Status lautet *Entfernungen warten*. Bei einem Sync, der *Beidseitig* läuft, genügen zwei, wenn sie ein Viertel der gemeinsamen Songs ausmachen. Tippe auf den Status, um die **Vorschau** zu öffnen. Hat die Quelle diese Titel wirklich verloren, hake *Diese … Titel aus dem Ziel entfernen* an (bei Lieblingssongs *Bei diesen … Songs „Gefällt mir“ entfernen*) und starte von dort; wenn nicht, hat der Dienst eine unvollständige Liste geliefert, und es sollte nichts entfernt werden. Nur ein Sync in eine Richtung, in dem *Die Quelle erneuert sich selbst* eingeschaltet ist, entfernt so viel, ohne zu fragen. Auch Doppelte im Ziel (derselbe Song zweimal, in zwei Versionen) tauchen hier auf. Zählt der Dienst selbst mehr Titel, als er geliefert hat, kann der Sync anhalten, ohne etwas zu ändern, und sagt es.

Ein Sync mit **Jeden Song behalten (Archiv)** entfernt nie etwas, also wartet dort auch nie etwas: Sein Ziel wächst nur.

## Ein eingefügter Link wird nicht erkannt

Nimm den Teilen-Link der Playlist (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, auch die kurzen Spotify-Links). Links zu Alben und Künstlern sind keine Playlists.

## Pause und Stopp wirken nicht sofort

Sie greifen zwischen zwei Schritten. Solange ein langer Schritt läuft (eine große Playlist lesen, einen Webplayer starten), zeigt die Karte an, dass nach dem laufenden Schritt Schluss ist.

[Erste Schritte](erste-schritte) · [Playlists synchron halten](playlists-synchron-halten) · [Alle Anleitungen](./)
