---
title: Przenoszenie playlist z YouTube Music do Spotify
description: Kopiuj playlisty i polubione utwory z YouTube Music do Spotify za darmo i synchronizuj je na bieżąco. Otwartoźródłowa aplikacja na Androida, Windows, macOS, Linux i Docker, bez konta.
lang: pl
i18n: ytm-spotify
faq: transfer
---

# Przenoszenie playlist z YouTube Music do Spotify

Trackhop przenosi playlisty i polubione utwory z YouTube Music do Spotify, a później może
**synchronizować je na bieżąco** — ręcznie lub według harmonogramu. Jest darmowy, ma otwarty kod
źródłowy i nie wymaga konta Trackhop: wszystko działa na Twoim telefonie lub komputerze.

## Czego potrzebujesz

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) na Androida 8.0 lub nowszego
  (dostępny też w [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)),
  [Trackhop Desktop](desktop) na Windows, macOS i Linux albo [serwer Docker](docker).
- Konto Google do korzystania z YouTube Music i konto Spotify (darmowe lub Premium).

## Krok po kroku

1. **Połącz YouTube Music** (*Konta → Dodaj konektor → YouTube Music*): zaloguj się na stronie Google.
2. **Połącz Spotify**.
3. **Jedna playlista:** *Synchronizacje → Nowa synchronizacja*, jako źródło wybierz *YouTube Music*
   i playlistę (lub *Polubione utwory*), a jako cel *Spotify* i *Utwórz nową playlistę*.
   **Wiele naraz:** *Narzędzia → Przenieś wiele playlist*.
4. Wyświetl **podgląd**, uruchom synchronizację i sprawdź na ekranie **Do sprawdzenia** utwory,
   których nie ma w Spotify.

## Warto wiedzieć

- YouTube Music miesza utwory i filmy: tytuł filmu jest odczytywany jako „wykonawca - tytuł”, aby
  znaleźć utwór w Spotify, a wątpliwe dopasowania trafiają do sekcji **Do sprawdzenia**, zamiast
  zostać dodane do playlisty.
- Zaplanowana synchronizacja aktualizuje Spotify w miarę dodawania utworów do playlisty w YouTube
  Music; opcja **Odzwierciedlaj usunięcia** uwzględnia też usuwanie utworów.
- W drugą stronę: [Spotify do YouTube Music](spotify-to-youtube-music).

[Pierwsze kroki](getting-started) · [Rozwiązywanie problemów](troubleshooting) · [Wszystkie strony przewodnika](./)

{% include related-transfers.html %}
