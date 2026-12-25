---
title: "Ein Problem mit Trackhop melden"
description: "So meldest du ein Problem mit Trackhop samt Protokoll: was hineingehört, wie du das Protokoll ohne GitHub exportierst und was einen Bericht nützlich macht."
lang: de
i18n: reporting-a-problem
---

# Ein Problem melden

1. Lass es möglichst noch einmal passieren, damit das Protokoll frisch ist.
2. *Einstellungen → Erweitert → Protokoll → Auf GitHub melden* öffnet ein neues Issue bei GitHub, in dem der Bericht schon ausgefüllt ist. Issues sind öffentlich: Lies es durch, entferne, was du nicht zeigen willst, schreib in ein, zwei Sätzen dazu, was du gerade gemacht hast, und schick es ab.
3. Kein GitHub-Konto? *Protokoll exportieren* auf derselben Seite speichert den Bericht und das ganze Protokoll als Textdatei zum Anhängen oder Verschicken. Ist *Einstellungen → Erweitert → Entwicklerwerkzeuge anzeigen* eingeschaltet, gibt *Technische Details teilen* den Bericht als Text aus. Vom Protokoll der Trackhop Bridge, falls du sie nutzt, sind nur die letzten 600 Zeilen dabei.

Der Bericht enthält die Version der App und von Android, die verbundenen Connectors, die Syncs mit Quell- und Zieldienst, die letzten Läufe mit Zahlen und die letzten Zeilen des Protokolls. Trackhop entfernt, was es als privat erkennt: Token und Passwörter, die Adressen deiner eigenen Server, E-Mail-Adressen, Kontonamen und die Namen in Ordnerpfaden. Alles erkennt es nicht, und die Namen von Playlists, Songs und Künstlern bleiben im Bericht der App: Lies ihn, bevor du ihn veröffentlichst. (Der Bericht eines Trackhop-Servers lässt auch diese Namen weg, außer du willst sie dabeihaben. Ein Name mit nur ein oder zwei Buchstaben kann trotzdem stehen bleiben: Lies auch diesen Bericht durch.)

Was einen Bericht nützlich macht:

- was du erwartet hast und was stattdessen passiert ist;
- um welchen Sync es geht und wann er lief (das Protokoll ist zeitlich geordnet);
- bei einem falschen Treffer: der Titel der Quelle, der gewählte Titel und, wenn du ihn kennst, der richtige.

Sicherheitsprobleme: siehe [SECURITY.md](https://github.com/xlollx/Trackhop/blob/main/SECURITY.md) (auf Englisch), kein öffentliches Issue.

[Erste Schritte](erste-schritte) · [Fehlerbehebung](fehlerbehebung) · [Alle Anleitungen](./)
