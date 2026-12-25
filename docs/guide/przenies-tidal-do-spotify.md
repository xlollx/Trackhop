---
title: "Przenoszenie playlist z TIDAL do Spotify za darmo"
description: "Przenieś playlisty, polubione utwory, zapisane albumy i obserwowanych wykonawców z TIDAL do Spotify, za darmo i bez limitu utworów, i synchronizuj je dalej."
lang: pl
i18n: tidal-to-spotify
faq: transfer
---

# Przenoszenie playlist z TIDAL do Spotify

Trackhop przenosi do Spotify Twoje playlisty z TIDAL, polubione utwory, zapisane albumy i obserwowanych wykonawców, a potem może **utrzymywać je w synchronizacji**. Jest darmowy i ma otwarty kod, bez konta Trackhop i bez limitu utworów.

## Czego potrzebujesz

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) na Androida 8.0 lub nowszego (także z
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)) albo [Trackhop Desktop](desktop) /
  [serwer Docker](docker).
- Konto TIDAL i konto Spotify.
  Darmowe konto Spotify wystarczy w aplikacji na Androida: z GitHuba lub F-Droid od razu, z Google Play
  lub AppGallery po dodaniu darmowej wtyczki [Trackhop Bridge](trackhop-z-google-play). W innym razie
  potrzebny jest własny klucz Spotify, który Spotify daje tylko kontom Premium.
- Darmowy klucz dewelopera TIDAL: aplikacja otwiera właściwą stronę i pokazuje każdy krok.

## Krok po kroku

1. **Połącz TIDAL** (*Konta → Dodaj konektor → TIDAL*): aplikacja pokazuje każdy krok.
2. **Połącz Spotify**.
3. *Synchronizacje → Nowa synchronizacja*: źródło *TIDAL* i playlista, cel *Spotify* i *Utwórz nową playlistę*. Dla ulubionych utworów wybierz *Polubione utwory* po obu stronach; zapisane albumy i obserwowani wykonawcy mają osobne synchronizacje.
4. Otwórz **Podgląd** i uruchom synchronizację. Aby zobaczyć, czego Spotify nie ma, dotknij stanu na karcie synchronizacji, na przykład *Nieznalezione: 3*; w Desktop i Docker, które są po angielsku, karta ma link *Review*.

**Wiele playlist naraz**: w aplikacji na Androida *Narzędzia → Przenieś wiele playlist*. W Desktop i Docker otwórz TIDAL w *Playlists*, zaznacz playlisty, w *Copy the ticked playlists to* wybierz Spotify, zaznacz *Keep them in sync (daily)*, jeśli ma trwać dalej, i naciśnij *Copy*: kopiowanie zaczyna się od razu, bez podglądu.

## Warto wiedzieć

- Z własnym kluczem Spotify utwory są wyszukiwane po ISRC, kodzie nagrania, który podaje TIDAL: jeśli Spotify ma to nagranie, znajdzie się właśnie ono. Logowanie bez klucza nie umie szukać po tym kodzie, więc decydują tytuł, wykonawca i długość.
- W drugą stronę: [Spotify do TIDAL](przenies-spotify-do-tidal).

[Pierwsze kroki](pierwsze-kroki) · [Rozwiązywanie problemów](rozwiazywanie-problemow) · [Wszystkie strony przewodnika](./)

{% include related-transfers.html %}
