---
bridge: false
title: "Spotify und mehr in der Google-Play-Version: 3 Schritte"
description: "Trackhop aus Google Play meldet sich nicht bei Spotify, YouTube Music oder Amazon Music an? Ergänze die kostenlose Trackhop Bridge oder nimm GitHub."
lang: de
i18n: google-play-version
---

# Spotify und mehr in der Version aus Google Play, in drei Schritten

Trackhop aus Google Play nutzt nur die offiziellen Schnittstellen der Dienste. Einige davon verlangen Dinge, die man normalerweise nicht hat: Spotify will eine eigene Entwickler-App, YouTube Music einen Schlüssel von Google Cloud, und Amazon Music hat gar keine offene Schnittstelle. Die kostenlose App **Trackhop Bridge** ergänzt für alle die schnelle Anmeldung: Du meldest dich auf der Seite des Dienstes an, wie im Browser, mehr nicht.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Trackhop Bridge herunterladen</a></p>

## Bevor du anfängst

Die schnelle Anmeldung nutzt dieselben Web-Schnittstellen wie die Webplayer der Dienste, nicht deren offizielle. Das verstößt gegen die Nutzungsbedingungen dieser Dienste, es kann ausfallen, wenn ein Dienst etwas ändert, und im schlimmsten Fall könnte ein Dienst das Konto einschränken, mit dem du dich anmeldest. Dein Passwort gibst du nur auf der Seite des Dienstes ein, es wird nie gespeichert. Mehr dazu: [Connector plugins](/plugin-interface) (auf Englisch).

## 1. Herunterladen

Öffne diese Seite auf dem Handy und tippe auf **Trackhop Bridge herunterladen**. Tippe auf der nächsten Seite auf die Datei, deren Name auf `.apk` endet (unter *Assets*). Dein Browser warnt vielleicht, die Datei könne schädlich sein: Diese Warnung kommt bei jeder App, die nicht aus Google Play stammt. Die Bridge ist Open Source: Der Code steht auf [GitHub](https://github.com/xlollx/Trackhop-Bridge).

## 2. Die Installation einmal erlauben

Öffne die heruntergeladene Datei. Android fragt, ob dein Browser Apps installieren darf: Tippe auf **Einstellungen**, erlaube die Installation aus dieser Quelle, geh zurück und tippe auf **Installieren**. Das ist nur einmal nötig; danach kannst du den Schalter wieder ausschalten.

## 3. Öffnen und anmelden

Öffne **Trackhop Bridge** und tippe auf den Dienst, zum Beispiel **Spotify**. Lies den Hinweis, melde dich auf der Seite von Spotify an, fertig: In Trackhop zeigt *Konten › Connector hinzufügen* jetzt Spotify mit der schnellen Anmeldung. Die Bridge sagt dir Bescheid, wenn es eine neue Version von ihr gibt.

## Oder: eine App, in der alles steckt

Die [Trackhop-APK von GitHub](https://github.com/xlollx/Trackhop/releases/latest) (und die Version von [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)) enthält diese Anmeldungen schon, du brauchst also keine Bridge, und die GitHub-Version installiert ihre Updates mit einem Tippen. Bevor du die Version aus Google Play deinstallierst, speichere eine Sicherung (*Einstellungen › Sicherung & Wiederherstellung*) und bewahre die Datei außerhalb der App auf: Beim Deinstallieren gehen die Daten der App verloren. Danach deinstallieren, diese Version installieren und die Sicherung wiederherstellen, Schritt für Schritt unter [Switching between builds](versions#switching-between-builds) (auf Englisch).

[Erste Schritte](erste-schritte) · [Fehlerbehebung](fehlerbehebung) · [Alle Anleitungen](./)
