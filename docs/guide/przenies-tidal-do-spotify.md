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

## Krok po kroku

1. **Połącz TIDAL** (*Konta → Dodaj konektor → TIDAL*): aplikacja pokazuje każdy krok.
2. **Połącz Spotify**.
3. *Synchronizacje → Nowa synchronizacja*: jako źródło wybierz *TIDAL* i playlistę (lub *Polubione utwory*, czyli Twoje ulubione utwory), a jako cel *Spotify* i opcję
   *Utwórz nową playlistę*. Aby przenieść wiele playlist naraz: *Narzędzia → Przenieś wiele playlist*.
   Ta opcja jest w aplikacji na Androida; w Desktop i Dockerze otwórz serwis w *Playlists*, zaznacz
   playlisty, wybierz serwis docelowy i kliknij *Copy*.
4. **Podgląd**, uruchom synchronizację i sprawdź ekran **Do sprawdzenia**, gdzie znajdziesz utwory wymagające wyboru.

## Warto wiedzieć

- Z własnym kluczem Spotify utwory są wyszukiwane po ISRC, kodzie nagrania, który podaje TIDAL: jeśli Spotify ma to nagranie, znajdzie się właśnie ono. Logowanie bez klucza nie umie szukać po tym kodzie, więc decydują tytuł, wykonawca i długość.
- W drugą stronę: [Spotify do TIDAL](spotify-to-tidal) (po angielsku).

[Pierwsze kroki](pierwsze-kroki) · [Rozwiązywanie problemów](rozwiazywanie-problemow) · [Wszystkie strony przewodnika](./)

{% include related-transfers.html %}
