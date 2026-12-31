---
title: "Przenoszenie playlist ze Spotify do TIDAL za darmo"
description: "Przenieś playlisty, polubione utwory, albumy i wykonawców ze Spotify do TIDAL, za darmo i bez limitu utworów, i synchronizuj je dalej. Android, komputer, Docker."
lang: pl
i18n: spotify-tidal
faq: transfer
questions:
  - q: "Czy mogę przenieść bibliotekę Spotify do TIDAL bez płatnego planu?"
    a: "Z Trackhop tak: nie ma płatnego planu ani limitu utworów. Potrzebujesz konta w obu serwisach i darmowego klucza dewelopera TIDAL, w którego utworzeniu pomaga aplikacja."
  - q: "Czy polubione utwory ze Spotify staną się polubionymi w TIDAL?"
    a: "Tak, jeśli Polubione utwory są i źródłem, i celem: trafiają do My Collection › Tracks, a nie do zwykłej playlisty. Zapisane albumy i obserwowani wykonawcy też mają swoje miejsca w kolekcji. W aplikacji na Androida Przenieś wiele playlist wybiera te cele samo, chyba że masz już dla nich synchronizację z TIDAL: ta zachowuje swój cel."
  - q: "Czy działa to z darmowym kontem Spotify?"
    a: "W aplikacji na Androida tak: z GitHuba lub F-Droid od razu, z Google Play lub AppGallery po dodaniu darmowej aplikacji Trackhop Bridge. Desktop i Docker wymagają własnego klucza dewelopera Spotify, który Spotify daje tylko kontom Premium."
---

# Przenoszenie playlist i polubionych utworów ze Spotify do TIDAL

Trackhop kopiuje do TIDAL Twoje **playlisty, polubione utwory, zapisane albumy i obserwowanych wykonawców** ze Spotify, bez limitu utworów. Możesz na tym poprzestać albo zostawić synchronizację według harmonogramu: dopóki używasz obu serwisów, utwory dodane w Spotify trafiają też do TIDAL. Jest za darmo, ma otwarty kod i nie wymaga konta Trackhop.

## Czego potrzebujesz

- Trackhop w wersji, która Ci pasuje (zobacz tabelę).
- Konto TIDAL i **darmowy klucz dewelopera TIDAL**. Aplikacja otwiera właściwą stronę i pokazuje każdy krok; Ty kopiujesz z powrotem jeden kod.
- Konto Spotify.

| Wersja | Spotify | TIDAL |
|---|---|---|
| Android, z [GitHuba](https://github.com/xlollx/Trackhop/releases/latest) lub [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Logowanie na stronie Spotify: bez klucza, także z darmowym kontem | Własny darmowy klucz |
| Android, z Google Play lub AppGallery | Z darmowym [Trackhop Bridge](trackhop-z-google-play): logowanie na stronie Spotify, bez klucza. Bez niego: własny klucz Spotify, z konta Premium | Własny darmowy klucz |
| [Desktop](desktop) (Windows, macOS, Linux) i [Docker](docker) | Własny klucz Spotify, z konta Premium | Własny darmowy klucz |

Z własnym kluczem Spotify pokazuje Trackhop tylko playlisty, które tworzysz lub współtworzysz. Utwory z każdej innej skopiuj najpierw do własnej playlisty.

Logowanie bez klucza działa przez odtwarzacz internetowy Spotify, a nie przez oficjalny interfejs: może przestać działać, gdy Spotify zmieni odtwarzacz. Z TIDAL Trackhop łączy się w każdej wersji przez oficjalny interfejs.

## Przenieś wszystko naraz

1. **Połącz Spotify**: *Konta → Dodaj konektor → Spotify*.
2. **Połącz TIDAL** i wykonaj kroki dotyczące klucza. Zaznacz wszystkie zakresy (scopes) wymienione przez aplikację: w nowym kluczu TIDAL są wyłączone, a bez nich TIDAL odmawia dostępu do playlist lub kolekcji.
3. Otwórz *Narzędzia → Przenieś wiele playlist*, ze Spotify po jednej stronie i TIDAL po drugiej. Zaznacz playlisty, a na górze listy *Polubione utwory*, *Zapisane albumy* i *Obserwowani wykonawcy*.
4. Uruchom. Playlisty są kopiowane jedna po drugiej, każda do nowej playlisty TIDAL o tej samej nazwie. Polubione utwory, albumy i wykonawcy trafiają na swoje miejsca w kolekcji TIDAL. To, co już synchronizujesz z TIDAL, użyje tej samej synchronizacji, z jej ustawieniami i celem: jeśli polubione utwory trafiają tam do zwykłej playlisty, nadal będą do niej trafiać.
5. Otwórz **weryfikację** (dotknij stanu na karcie synchronizacji, na przykład *Nieznalezione: 3*, a w Desktop i Docker linku *Sprawdź*). Są tam, z podpowiedziami, utwory, których TIDAL nie ma lub których Trackhop nie był pewien. Twój wybór zostaje zapamiętany.

*Przenieś wiele playlist* jest w aplikacji na Androida. W Desktop i Docker otwórz Spotify w *Playlisty*, zaznacz playlisty, w *Kopiuj zaznaczone playlisty do* wybierz TIDAL, zaznacz *Utrzymuj synchronizację (codziennie)*, jeśli ma trwać dalej, i naciśnij *Kopiuj*: kopiowanie zaczyna się od razu, bez podglądu. Polubione utwory, albumy i wykonawcy wymagają tam osobnych synchronizacji: w *Nowa synchronizacja* wybierz po obu stronach tę samą pozycję (*Polubione utwory*, *Zapisane albumy* lub *Obserwowani wykonawcy*), bo formularz proponuje nową playlistę. Dla jednej playlisty też utwórz synchronizację: *Nowa synchronizacja*, Spotify jako źródło, TIDAL jako cel i nowa playlista. **Podgląd** pokazuje, co zostanie dodane, zanim cokolwiek zostanie zapisane.

## Utrzymuj Spotify i TIDAL w zgodzie

Każde przeniesienie zostaje na liście synchronizacji: możesz je powtórzyć albo dać mu harmonogram: co godzinę, co 6 godzin, codziennie lub co tydzień.

- Domyślnie dodawane są **tylko nowe utwory**: co dodasz w Spotify, trafia do TIDAL.
- **Odzwierciedlaj usunięcia** usuwa z TIDAL także to, czego nie ma już w Spotify. Jeśli miałoby zniknąć bardzo dużo naraz, usunięcia czekają na Twoje potwierdzenie, chyba że włączone jest *Źródło odnawia się samo*, opcja dla daylist lub Blend.
- **Dwukierunkowa** utrzymuje dwie playlisty takie same, niezależnie od tego, po której stronie coś zmienisz ([jak to działa](two-way-sync), po angielsku).

Gdy zdecydujesz się na jeden serwis, usuń synchronizację. Playlisty zostaną po obu stronach takie, jakie są.

## Jak dopasowywane są utwory

Każde nagranie ma kod, **ISRC**, a w TIDAL można po nim szukać. Z własnym kluczem Spotify podaje ten kod i znajdzie się to samo nagranie, jeśli TIDAL je ma. Logowanie bez klucza nie daje kodu, więc Trackhop szuka go w publicznym katalogu Deezera: bez konta, a w ustawieniach możesz to wyłączyć. Gdy kodu nie ma, decydują tytuł, wykonawca i długość. Niepewne dopasowanie może zostać dodane i jest potem w weryfikacji.

## Jeśli potrzebujesz tylko małej, jednorazowej kopii

TIDAL ma do tego własną stronę, `tidal.com/transfer-music`, prowadzoną z TuneMyMusic. Gdy sprawdzaliśmy, w grudniu 2026, była darmowa do 500 utworów. Przy kilku krótkich playlistach to mniej pracy niż tworzenie klucza. Trackhop ma sens przy większej bibliotece albo gdy oba serwisy mają pozostać zgodne.

[TIDAL do Spotify](przenies-tidal-do-spotify) · [Polubione utwory](przenies-polubione-utwory) · [Pierwsze kroki](pierwsze-kroki) · [Rozwiązywanie problemów](rozwiazywanie-problemow) · [Wszystkie strony przewodnika](./)

{% include related-transfers.html %}
