---
title: Spotify zu Amazon Music übertragen, auch Lieblingssongs
description: Übertrage Playlists, Lieblingssongs, Alben und gefolgte Künstler kostenlos und ohne Titellimit von Spotify zu Amazon Music. Open-Source-App für Android.
lang: de
i18n: spotify-amazon
faq: transfer
questions:
  - q: "Kann ich meine Spotify-Lieblingssongs in die Lieblingssongs von Amazon Music übernehmen?"
    a: "Ja, seit Trackhop 2.4.6. Wähle die Lieblingssongs von Spotify als Quelle und bei Amazon Music die Playlist mit dem Herz als Ziel. Die Songs werden einzeln mit „Gefällt mir“ markiert, eine lange Liste braucht also etwas Zeit."
  - q: "Kommen auch gespeicherte Alben und gefolgte Künstler zu Amazon Music?"
    a: "Ja, jeweils mit einem eigenen Sync: Gespeicherte Alben zu Gespeicherte Alben, Gefolgte Künstler zu Gefolgte Künstler. Was Amazon Music nicht hat, wird nach dem Lauf aufgelistet."
  - q: "Geht das mit Trackhop aus Google Play oder am Computer?"
    a: "Trackhop aus Google Play oder AppGallery kann Amazon Music nicht von sich aus: Es braucht die separate App Trackhop Bridge, für Alben und Künstler ab Version 1.11.0, für die Lieblingssongs ab 1.15.6. In Desktop und Docker gibt es Amazon Music als Vorschau, über einen Browser; unter Linux und in Docker erst, wenn du einen Hinweis akzeptierst."
---

# Von Spotify zu Amazon Music: Playlists, Lieblingssongs, Alben und Künstler

Trackhop überträgt deine Spotify-Playlists zu Amazon Music und setzt seit Version 2.4.6 deine **Lieblingssongs** dort
unter die Lieblingssongs, nicht nur in eine Playlist. Auch **gespeicherte Alben** und **gefolgte Künstler** ziehen mit
um. Die App ist kostenlos und Open Source, hat kein Titellimit und kann beide Dienste synchron halten.

## Bevor du anfängst

Amazon bietet für Apps wie diese keine offene Schnittstelle. Trackhop meldet dich auf der Seite von Amazon an und nutzt
danach die **Schnittstelle des Webplayers**. Das ist kein offizieller Weg: Heute funktioniert er, und er kann ausfallen,
wenn Amazon den Player ändert. Die App sagt dir das vor der ersten Anmeldung.

| Version | Amazon Music |
|---|---|
| Android, von [GitHub](https://github.com/xlollx/Trackhop/releases/latest) oder [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Eingebaut. Lieblingssongs ab 2.4.6; F-Droid veröffentlicht neue Versionen später, sieh also nach, welche es dort gibt |
| Android, von Google Play oder AppGallery | Nicht in der App selbst: nur mit der separaten [Trackhop Bridge](google-play-version), für Alben und Künstler ab 1.11.0, für Lieblingssongs ab 1.15.6 |
| Desktop und Docker | Als Vorschau, [über einen Browser](desktop#sign-in-with-the-browser); unter Linux und in Docker erst, wenn du einen Hinweis akzeptierst |

Außerdem brauchst du dein Spotify-Konto und ein Konto bei Amazon Music (Prime oder Unlimited). Einige wenige Konten in
Europa hat Amazon auf seinem älteren Player gelassen: Mit ihnen funktionieren gespeicherte Alben und gefolgte Künstler
nicht.

## Spotify-Playlists zu Amazon Music kopieren

1. **Spotify verbinden**, dann **Amazon Music**: *Konten → Connector hinzufügen*. Bei Amazon wählst du den Amazon-Shop,
   zu dem dein Konto gehört, und meldest dich auf der Seite von Amazon an.
2. *Werkzeuge → Viele Playlists übertragen*: Spotify auf der einen, Amazon Music auf der anderen Seite. Hake die
   Playlists an und, wenn du willst, *Gespeicherte Alben* und *Gefolgte Künstler*.
3. Starte und öffne danach die **Prüfung** (tippe auf der Karte des Syncs auf den Status, zum Beispiel *Nicht
   gefunden: 3*): Was Amazon Music nicht hat oder wobei Trackhop nicht sicher war, steht dort mit Vorschlägen.

## Spotify-Lieblingssongs zu Amazon Music kopieren

Die Lieblingssongs bekommen einen eigenen Sync:

1. *Syncs → Neuer Sync*, mit *Spotify* und *Lieblingssongs* als Quelle.
2. Als Ziel wählst du *Amazon Music* und die Playlist **mit dem Herz** ganz oben in der Liste. Ihr Name steht in der
   Sprache deines Kontos.
3. Sieh dir die **Vorschau** an und starte.

Amazon nimmt die Lieblingssongs nur einzeln an, etwa eine halbe Sekunde pro Song: Tausend Songs dauern rund acht
Minuten, im Hintergrund. Bittet Amazon um eine Pause, hört Trackhop dort auf, und der nächste Lauf macht mit dem Rest
weiter. Wenn dir eine normale Playlist lieber ist, wähle als Ziel *Neue Playlist erstellen*.

## Spotify und Amazon Music synchron halten

Gib einem dieser Syncs einen Zeitplan (jede Stunde, alle 6 Stunden, täglich oder wöchentlich), und was du bei Spotify
hinzufügst, kommt von selbst bei Amazon Music an.

- **Entfernungen spiegeln** übernimmt auch, was du bei Spotify entfernst. Vorsicht bei den Lieblingssongs: Damit
  verliert bei Amazon Music **jeder** Song sein „Gefällt mir“, der bei Spotify nicht unter den Lieblingssongs ist. Lass
  es ausgeschaltet, wenn du dort schon Lieblingssongs hattest.
- Songs werden nach Titel, Künstler und Länge zugeordnet. Ist Trackhop nicht sicher, fragt es dich unter *Prüfen* und
  merkt sich die Antwort.

## Von Amazon Music zu Spotify

Alles hier geht auch in die andere Richtung, siehe
[Amazon Music zu Spotify](amazon-music-zu-spotify).

[Playlists zwischen allen Diensten übertragen](playlists-uebertragen) · [Spotify zu TIDAL](spotify-zu-tidal) · [Spotify zu YouTube Music](spotify-zu-youtube-music) · [Erste Schritte](erste-schritte) · [Alle Anleitungen](./)
