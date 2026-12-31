---
title: "Spotify-Songs ausgegraut oder verschwunden: was hilft"
description: Warum Songs bei Spotify, YouTube Music und TIDAL grau werden oder aus Playlists verschwinden, was du selbst tun kannst und wie Trackhop sie kostenlos ersetzt.
lang: de
i18n: greyed-out
faq: page
questions:
  - q: "Kann ein ausgegrauter Song wieder spielbar werden?"
    a: "Nur durch den Inhaber der Rechte oder durch den Dienst. Du kannst aber dieselbe Aufnahme unter einem anderen Eintrag suchen: als Single, auf einer Deluxe-Ausgabe, einer Compilation oder einer Neuauflage. Gibt es sie, setzt du sie an die Stelle der alten."
  - q: "Warum ist ein Song in meiner Playlist grau, aber im Album abspielbar?"
    a: "Die Playlist verweist auf eine ältere Kopie. Wird ein Album neu veröffentlicht, bekommen seine Songs oft neue Einträge, und die alten spielen nicht mehr. Füge den Song aus dem Album hinzu und nimm den grauen heraus."
  - q: "Ersetzt Trackhop Songs, ohne mich zu fragen?"
    a: "Nein. Trackhop schlägt vor, du entscheidest, und es ändert sich nichts, bevor du die Änderungen anwendest. Die wöchentliche Prüfung sagt dir nur, was sie gefunden hat."
  - q: "Kann ich herausfinden, welche Songs aus einer Playlist verschwunden sind?"
    a: "Ja, wenn Trackhop die Playlist gesichert hat, als die Songs noch da waren, oder wenn einer seiner Syncs sie entfernt hat: Dann stehen sie auf der Seite Verschwundene Songs. Sonst nicht, die Dienste verraten es nicht."
  - q: "Ist das kostenlos?"
    a: "Ja. Trackhop ist kostenlos und Open Source, ohne Bezahlversion und ohne Trackhop-Konto."
---

# Ausgegraute oder verschwundene Songs in deinen Playlists

Du scrollst durch eine alte Playlist, und ein paar Songs sind grau: Du tippst sie an, und nichts passiert. Andere sind gar
nicht mehr da, und du merkst es nur, weil die Playlist kürzer geworden ist. Hier steht, warum das passiert, was du von Hand
tun kannst und was **Trackhop**, eine kostenlose Open-Source-App, dabei kann und was nicht.

## Warum sind manche Songs grau?

- **Zurückgezogen**: Das Label oder der Künstler hat den Song vom Dienst genommen.
- **In deinem Land nicht verfügbar**: Die Rechte für deine Region sind ausgelaufen, oder es gab sie nie. Auch eine Reise
  oder ein anderes Land im Konto kann diese Wirkung haben.
- **Neu veröffentlicht**: Das Album ist in einer neuen Ausgabe erschienen. Deine Playlist verweist noch auf die alte Kopie,
  während derselbe Song in der neuen spielt.
- **Durch eine Einstellung oder dein Abo gesperrt**: zum Beispiel durch Spotifys Filter für explizite Inhalte, oder weil
  dein Abo den Song nicht enthält.
- **Bei YouTube Music ein Video, das es nicht mehr gibt**: Wer es hochgeladen hat, hat es gelöscht, auf privat gestellt
  oder in deinem Land gesperrt.

## Warum verschwinden Songs ganz aus der Playlist?

- **Die App blendet sie aus.** Spotify hat in den Einstellungen zur Wiedergabe den Schalter *Nicht abspielbare Songs
  anzeigen*. Ist er aus, siehst du die grauen Songs nicht, und sie wirken wie gelöscht. Schalte ihn ein, bevor du dir
  Sorgen machst.
- **Jemand hat sie entfernt**: in einer gemeinsamen Playlist oder in einer fremden, der du folgst.
- **Die Playlist ändert sich von Haus aus**: eine daylist, der Mix der Woche, Charts.
- **Ein Sync oder eine andere App hat sie entfernt**, weil dort eingestellt war, dass auch Entfernungen übernommen werden.

## Was du von Hand tun kannst

1. **Sieh in die Einstellungen**: auf den Filter für explizite Inhalte und bei Spotify auf *Nicht abspielbare Songs
   anzeigen*.
2. **Suche den Song** im selben Dienst. Sieh im Album, bei der Single und auf Compilations nach und achte auf dieselbe
   Länge: Ist er kürzer oder länger, ist es oft eine andere Version.
3. **Füge die Version hinzu, die spielt**, schiebe sie neben die graue und entferne dann die graue.
4. **Spielt keine Kopie**, hilft es nicht, dieselbe noch einmal hinzuzufügen. Entferne sie oder lass sie stehen: Manchmal
   kommt ein Song zurück, wenn die Rechte verlängert werden.

Für drei Songs reicht das. Bei einer Bibliothek aus vielen Jahren dauert vor allem das Finden, und da hilft ein Werkzeug.

## So findet und ersetzt Trackhop ausgegraute Songs

1. **Installiere Trackhop** auf Android ([Download](/de/)) oder [Trackhop Desktop](desktop) auf einem Computer.
2. **Verbinde deinen Dienst**: *Konten → Connector hinzufügen*.
3. Öffne **Werkzeuge**, wähle deinen Dienst unter *Dienst für die Werkzeuge* und tippe bei seinen Werkzeugen auf
   **Nicht abspielbare Titel**.
4. Wähle eine deiner Playlists oder **Alle meine Playlists** und tippe auf **Prüfen**.
5. Zu jedem grauen Eintrag sucht Trackhop im selben Dienst und schlägt einen **Ersatz** vor, mit der Übereinstimmung in
   Prozent. Ein sicherer Treffer ist schon ausgewählt; ein zweifelhafter wartet auf dich.
6. Entscheide Eintrag für Eintrag: den Vorschlag annehmen, ihn öffnen, um eine **andere Version** zu suchen oder einen
   Link einzufügen, oder **Nicht jetzt** (er bleibt, und die nächste Prüfung fragt wieder), **Behalten, nicht mehr
   fragen** oder **Entfernen**.
7. Tippe auf **Änderungen anwenden** (davor steht die Anzahl) und bestätige. Zuerst wird der Ersatz hinzugefügt, dann
   werden die toten Einträge entfernt.

Trackhop fragt den Dienst, welche Einträge nicht mehr spielen; aus den Titeln wird nichts geraten. Die spielbare Kopie wird
so gesucht wie bei einem Sync: mit dem Code der Aufnahme (ISRC), wo der Dienst ihn liefert, dann mit Titel, Künstlern und
Länge. Live-, Karaoke- und beschleunigte Versionen rutschen nach unten, wenn das Original keine war.

In Desktop und Docker heißt das Werkzeug genauso, der Knopf ist *Scannen* statt *Prüfen*. Zur Wahl stehen *Durch …
ersetzen*, *Entfernen*, *Nicht jetzt* und *Behalten, nicht mehr fragen*. Ein sicherer Ersatz ist schon ausgewählt; gibt es
keinen, ist es *Nicht jetzt*. *Auf … anwenden* zeigt zuerst, welche Songs ersetzt und welche entfernt werden, und es
ändert sich nichts, bis du bestätigst.

## Was Trackhop bei welchem Dienst sieht

| Dienst | Was es findet | Gut zu wissen |
|---|---|---|
| Spotify | Songs, die du nicht abspielen kannst, auch unter den Lieblingssongs | Mit einem eigenen Spotify-Schlüssel zeigt es auch den Grund (Land, Abo, Filter für explizite Inhalte) und die Ausgabe, die Spotify stattdessen schon spielt. Die Anmeldung ohne Schlüssel sagt nur, dass der Song nicht spielt |
| YouTube Music | Ausgegraute Einträge | In der Android-App: von GitHub oder F-Droid, oder aus den Stores mit der kostenlosen [Trackhop Bridge](google-play-version) |
| YouTube Music mit eigenem Google-Schlüssel | Private und gelöschte Videos, nicht unter den Lieblingssongs | YouTube nennt ihren Namen nicht mehr, deshalb gibt es meist nichts zu suchen: Du kannst sie entfernen |
| TIDAL | Songs, die nicht mehr verfügbar sind, auch unter den Lieblingssongs | Der Ersatz nimmt den Platz des alten Eintrags ein |
| Apple Music | Songs in den Playlists deiner Mediathek | Nur Android. Mit der Anmeldung per Apple-ID wird der graue Song ersetzt; mit einem Developer-Token kommt der spielbare dazu, und der graue bleibt |
| Deezer | Songs, die nicht mehr verfügbar sind | Nur mit einer Deezer-Entwickler-App, die du schon hast. Die gewöhnliche Deezer-Anmeldung kann nicht prüfen |

In einer Playlist von Spotify, YouTube Music, TIDAL oder Deezer nimmt der Ersatz den Platz des alten Eintrags ein. Mit
einem Google-Schlüssel und bei Apple Music kommt er ans Ende. Bei den Lieblingssongs ist der Ersatz einfach ein neuer
Lieblingssong.

## Was Trackhop nicht kann

- Es **bringt keinen Song zurück**, den der Dienst nicht mehr hat, und umgeht keine Ländersperren. Gibt es keine
  überzeugende Version, sagt es das, und du entscheidest.
- Es **kann nicht prüfen**, was bei Amazon Music, Qobuz oder auf einem eigenen Server wie Navidrome, Jellyfin und Plex nicht
  mehr spielt: Dort lässt sich das nicht abfragen.
- Es sieht **deine eigenen Playlists** durch, nicht die von anderen, denen du folgst.
- **Letzte Korrektur rückgängig** holt die entfernten Einträge zurück und nimmt den Ersatz heraus. Mit einem
  Google-Schlüssel und bei Apple Music landen die alten Einträge dabei am Ende der Playlist statt an ihrem alten Platz.

## Bescheid bekommen, wenn es wieder passiert

Schalte in den *Einstellungen* **Sag mir, wenn ein Titel verschwindet oder ausgetauscht wird** ein. Einmal pro Woche sieht
Trackhop deine Playlists durch und gibt dir Bescheid, wenn etwas nicht mehr spielt oder der Dienst eine andere Version an
seine Stelle gesetzt hat. Von selbst ändert es nichts: Du entscheidest. In Desktop und Docker ist der Schalter unter
*Werkzeuge › Neues zu deinen Playlists*, und die Nachricht kommt über einen
[Benachrichtigungskanal](notification-channels) (auf Englisch), der *Neues zu deinen Playlists* bekommt: Richte ihn zuerst
ein.

## Verschwundene Songs wiederfinden

Die Seite **Verschwundene Songs**, in der App unter **Entdecken** und in Desktop und Docker bei den Werkzeugen, zeigt die
Songs, die in einer älteren Sicherung einer Playlist standen und in der neuesten fehlen, mit dem Datum, an dem sie zuletzt
da waren. Auch was ein Sync mit *Entfernungen spiegeln* herausgenommen hat, steht dort.

- **Für alles andere braucht es Sicherungen von vor dem Verlust.** Schalte das [automatische Backup](backup-spotify-playlists) (auf
  Englisch) jetzt ein, damit es beim nächsten Mal etwas zu vergleichen gibt. Von jeder Playlist bleiben die letzten fünf
  Fassungen.
- **Ein grauer Song, der noch in der Liste steht, ist nicht verschwunden**: Um den kümmert sich *Nicht abspielbare Titel*.
- **Zurückgeholt werden die Songs nicht von selbst.** Du suchst jeden wieder heraus oder stellst eine ganze Playlist aus
  [ihrer Sicherungsdatei](backup-spotify-playlists#how-do-i-restore-a-deleted-playlist) wieder her.
- **Playlists, die sich von selbst ändern, bleiben außen vor**, ebenso die älteren Kopien einer Playlist, die auf einen
  Schlag mehr als die Hälfte ihrer Songs verloren hat.

Wenn du zwei Dienste synchron hältst, denk daran, dass *Entfernungen spiegeln* auch Verluste überträgt. Mit *Nur
hinzufügen* bleibt ein Song, der bei einem Dienst verschwindet, beim anderen erhalten.

[YouTube Music zu Spotify](youtube-music-zu-spotify) · [Spotify zu TIDAL](spotify-zu-tidal) · [Doppelte Songs in einer Datei finden](/de/duplicates) · [Erste Schritte](erste-schritte) · [Alle Anleitungen](./)
