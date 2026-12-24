---
title: "Eksport playlisty ze Spotify lub YouTube Music do CSV albo M3U"
description: "Zapisz playlisty ze Spotify, YouTube Music, Apple Music, TIDAL lub Deezer jako CSV, M3U, XSPF albo JSON i rób kopie wszystkich według harmonogramu. Za darmo."
lang: pl
i18n: export-playlist-csv
---

# Eksport playlisty do CSV lub M3U

Trackhop zapisuje playlistę z dowolnego połączonego serwisu w pliku, który zostaje u Ciebie: **CSV** do arkusza, **M3U** lub **XSPF** do odtwarzacza, **JSON** do skryptów. Robi też kopię **wszystkich** playlist naraz, ręcznie lub według harmonogramu, więc usunięte konto ich nie zabierze.

## Eksport jednej playlisty

1. Połącz serwis (*Konta → Dodaj konektor*): Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Amazon Music, Navidrome, Jellyfin, Plex…
2. *Narzędzia → Eksportuj playlistę*: wybierz playlistę i format, a plik zapisz, gdzie chcesz (pamięć telefonu, Drive, Nextcloud…).

Obserwowane podcasty też się eksportują, jako **OPML**, format aplikacji AntennaPod, Pocket Casts i Podcast Addict. Plik OPML importuje się jak playlistę, a synchronizacja do obserwowanych podcastów w Spotify lub Deezer dodaje je tam.

## Kopia wszystkiego

*Narzędzia → Kopia zapasowa i przywracanie → Zrób teraz kopię wszystkich playlist* zapisuje każdą playlistę i polubione utwory z każdego połączonego serwisu jako pliki z datą i zachowuje ostatnie wersje każdej z nich. Wybierz folder i harmonogram, a będzie się to działo samo, z plikami kopiowanymi do folderu poza aplikacją.

Ta sama strona zapisuje całą konfigurację Trackhop (synchronizacje, ustawienia, wybrane przez Ciebie dopasowania) w jednym pliku `.trackhop`, do przywrócenia na nowym telefonie lub w [Trackhop Desktop](desktop).

## I z powrotem {#and-back-in}

Plik CSV, M3U, XSPF, JSPF, WPL/ZPL, XML z iTunes, XML z rekordbox, JSON lub zwykła lista tekstowa może być też **źródłem** synchronizacji: *Narzędzia → Playlisty z plików → Importuj plik*, a potem zsynchronizuj go z dowolnym serwisem. Tak przeniesiesz playlistę z serwisu, do którego Trackhop nie sięga, albo przywrócisz ją z kopii.

- Osobiste eksporty są rozpoznawane po zawartości, bez względu na nazwę pliku: CSV z **Shazam**, CSV z **Exportify** (zostają tytuł, wykonawcy, album, długość i ISRC) i **JSPF**, format ListenBrainz.
- Plik może mieć dowolny rozmiar: duża biblioteka jest czytana po kawałku, a potem pokazuje swoje playlisty do zaznaczenia. Ucięty plik jest odrzucany, nigdy czytany w połowie.
- Po imporcie *Wyślij do serwisu* zamienia listę w źródło nowej synchronizacji.
- Pliki M3U, PLS i tekstowe często mają tylko jedną nazwę na utwór. „Wykonawca - Tytuł” jest czytane tak, jak jest zapisane; jeśli Twój plik wygląda inaczej, wybierz to w *Nazwy utworów w plikach* (menu ⋮) albo napisz własny wzorzec: składnia z przykładami jest w [przewodniku po angielsku](export-playlist-csv#and-back-in).

[Pierwsze kroki](pierwsze-kroki) · [Rozwiązywanie problemów](rozwiazywanie-problemow) · [Wszystkie strony przewodnika](./)
