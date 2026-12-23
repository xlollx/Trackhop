---
title: "Sortowanie playlisty alfabetycznie, według wykonawcy lub daty dodania"
description: "Ułóż playlistę od A do Z według tytułu lub wykonawcy, od najstarszych lub od najnowszych utworów, albo ją wymieszaj. W aplikacji na Spotify, YouTube Music, Apple Music i innych albo z pliku playlisty w przeglądarce. Za darmo, z otwartym kodem źródłowym."
lang: pl
i18n: sort-alpha
---

# Sortowanie playlisty alfabetycznie

Playlista zachowuje kolejność, w jakiej dodawano do niej utwory. Żeby ułożyć ją od A do Z według
tytułu, od A do Z według wykonawcy, od najstarszych lub od najnowszych utworów albo w kolejności
losowej, Trackhop oferuje dwie drogi: w aplikacji, w serwisie, w którym jest playlista, albo z pliku
playlisty w przeglądarce. W obu przypadkach oryginalna playlista zostaje bez zmian.

## Jak posortować playlistę w Spotify, YouTube Music lub Apple Music?

1. **Połącz serwis** w Trackhop (*Konta → Dodaj konektor*): Spotify, YouTube Music, Apple Music,
   TIDAL, Deezer i pozostałe.
2. Otwórz *Narzędzia → Nowa playlista z…* i wybierz playlistę.
3. Wybierz, jak ją utworzyć: **posortowana** (według wykonawcy, tytułu, albumu, roku, daty dodania lub
   długości, także odwrotnie) albo **przetasowana**.
4. Trackhop tworzy **nową playlistę** w tej kolejności. Stara nie jest ruszana; usuń ją potem, jeśli
   chcesz mieć tylko posortowaną.

Ten sam ekran pozwala też
[łączyć, dzielić i usuwać duplikaty](merge-playlists-remove-duplicates) (po angielsku).

## Bez konta? Posortuj plik playlisty w przeglądarce

[Zmiana kolejności playlisty](/pl/reorder) działa na pliku, bez serwisu i bez logowania:

1. **Weź playlistę jako plik.** Trackhop eksportuje każdą playlistę z serwisu
   ([Export a playlist to CSV or M3U](export-playlist-csv), po angielsku); otworzą się też plik CSV z
   Exportify, plik M3U lub XSPF, biblioteka iTunes albo Apple Music i eksport z rekordbox.
2. **Upuść plik** na stronie.
3. **Wybierz kolejność**: według tytułu lub wykonawcy, od A do Z lub od Z do A, od najstarszych lub od
   najnowszych albo losowo. Strona pokazuje utwory w nowej kolejności, więc widzisz wynik, zanim
   cokolwiek zapiszesz.
4. **Pobierz** playlistę w wybranym formacie: CSV, M3U, XSPF, JSPF, WPL, ZPL lub zwykłą listę.

Plik jest czytany na stronie. Nic nie jest wysyłane.

## Co tu znaczy „od A do Z”

- Wielkość liter i akcenty się nie liczą: „Émilie” stoi przy E.
- Liczby sortuje się jak liczby: „Track 2” jest przed „Track 10”.
- Nazwy sortuje się tak, jak są zapisane, więc „The Beatles” jest pod literą T.
- Dwa utwory o równej pozycji układa się według drugiego pola: ten sam wykonawca, według tytułu; ten
  sam tytuł, według wykonawcy. Utwory, które są równe pod obydwoma względami, zachowują dotychczasową
  kolejność.
- Utwór, według którego nie ma czego sortować, na przykład bez wykonawcy, trafia na koniec, zarówno
  od A do Z, jak i od Z do A.

## Sortowanie według daty dodania utworów

Od najstarszych lub od najnowszych działa wtedy, gdy plik mówi, kiedy dodano każdy utwór: mówi to plik
CSV z Exportify, a także biblioteka iTunes lub Apple Music, eksport z rekordbox i niektóre pliki
JSON. Zwykły plik M3U albo CSV z innego narzędzia zwykle tego nie robi: strona wtedy o tym informuje i
wyłącza te dwie kolejności. Utwory bez daty trafiają na koniec.

## Tasowanie

**Tasuj** daje losową kolejność, a **Tasuj ponownie** kolejną. Każda możliwa kolejność jest tak samo
prawdopodobna, a nowy plik to playlista w tej kolejności, do zachowania.

## Odesłanie posortowanego pliku do serwisu

Plik playlisty może być **źródłem** synchronizacji: *Narzędzia → Playlisty z plików → Importuj plik*,
a potem *Wyślij do serwisu* robi z niego playlistę w dowolnym serwisie, do którego Trackhop może
zapisywać. Krok po kroku w [Export a playlist to CSV or M3U](export-playlist-csv#and-back-in)
(po angielsku).
