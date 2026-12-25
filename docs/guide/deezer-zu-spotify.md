---
title: Deezer-Playlists zu Spotify übertragen
description: Übertrage Deezer-Playlists und Lieblingssongs kostenlos zu Spotify und halte sie synchron. Open Source, auf Android, Windows, macOS, Linux und Docker.
lang: de
i18n: deezer-spotify
faq: transfer
---

# Deezer-Playlists zu Spotify übertragen

Trackhop kopiert deine Deezer-Playlists und Lieblingssongs zu Spotify und kann sie **synchron halten**.
Kostenlos und Open Source, ohne Trackhop-Konto und ohne Begrenzung der Anzahl an Songs.

## Das brauchst du

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) auf Android 8.0 oder neuer (auch über
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), oder [Trackhop Desktop](desktop) /
  den [Docker-Server](docker).
- Dein Deezer-Konto und ein Spotify-Konto.
  Ein kostenloses Spotify-Konto reicht in der Android-App: von GitHub oder F-Droid ohne Weiteres, von
  Google Play oder AppGallery zusammen mit der kostenlosen [Trackhop Bridge](google-play-version). Sonst
  brauchst du einen eigenen Spotify-Schlüssel, den Spotify nur Premium-Konten gibt.

## Schritt für Schritt

1. **Deezer verbinden** (*Konten → Connector hinzufügen → Deezer*) und melde dich auf der Deezer-Seite an. Trackhop hat keine eigene Deezer-App, daher wird neuen Nutzern die offizielle Deezer-Anmeldung nicht angeboten (die Erklärung *Warum gibt es kein Deezer?* in der App enthält Details); dieser Connector ist in den GitHub-, F-Droid-, Desktop- und Docker-Versionen enthalten.
2. **Spotify verbinden**.
3. *Syncs → Neuer Sync*: als Quelle *Deezer* und eine Playlist, als Ziel *Spotify* und *Neue Playlist
   erstellen*. Für deine Lieblingssongs wähle auf beiden Seiten *Lieblingssongs*. Gespeicherte Alben und
   gefolgte Künstler gehen nur über die offizielle API von Deezer (siehe unten), nicht mit dieser Anmeldung.
4. Öffne die **Vorschau** und starte den Sync. Was Spotify nicht hat, siehst du, wenn du auf der Karte des Syncs
   auf den Status tippst, zum Beispiel *Nicht gefunden: 3*; in Desktop und Docker, deren Oberfläche englisch
   ist, hat die Karte dafür den Link *Review*.

**Viele Playlists auf einmal**: in der Android-App *Werkzeuge → Viele Playlists übertragen*. In Desktop und Docker öffnest du Deezer unter *Playlists*, hakst die Playlists an, wählst bei *Copy the ticked playlists to* Spotify, hakst *Keep them in sync (daily)* an, wenn es weiterlaufen soll, und klickst auf *Copy*: Die Kopie startet sofort, ohne Vorschau.

## Gut zu wissen

- Wähle bei einem Deezer-Family-Abo das Profil aus, dessen Playlists du verwenden möchtest (die App fragt dich nach der
  Anmeldung; später über *Konten → ⋮ → Deezer-Profil*).
- Über die offizielle Deezer-API (nur für alle, die bereits eine App-ID haben: Trackhop besitzt keine eigene und Deezer
  vergibt keine neuen mehr) enthalten Playlists keinen ISRC-Code. Deshalb werden Songs anhand von Titel,
  Künstler, Album und Dauer zugeordnet; die schnelle Anmeldung liest auch den ISRC aus. Auch eine unsichere Zuordnung kann
  hinzugefügt werden: Sie steht danach in der Überprüfung, damit du sie prüfen kannst.
- Eine öffentliche Deezer-Playlist kannst du allein über ihren Link synchronisieren, ohne dich bei Deezer anzumelden.
- Auch eine Übertragung zu YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin und
  Plex funktioniert auf dieselbe Weise.

[Erste Schritte](erste-schritte) · [Fehlerbehebung](troubleshooting) · [Alle Anleitungen](./)

{% include related-transfers.html %}
