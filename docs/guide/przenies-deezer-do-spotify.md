---
title: Przenoszenie playlist z Deezera do Spotify
description: Przenoś playlisty i ulubione utwory z Deezera do Spotify za darmo i synchronizuj je na bieżąco. Otwarte oprogramowanie na Androida, Windows, macOS, Linuksa i Dockera.
lang: pl
i18n: deezer-spotify
faq: transfer
---

# Przenoszenie playlist z Deezera do Spotify

Trackhop kopiuje Twoje playlisty i ulubione utwory z Deezera do Spotify, a także może **synchronizować je na bieżąco**.
Aplikacja jest darmowa i otwartoźródłowa, nie wymaga konta Trackhop ani nie narzuca limitu liczby utworów.

## Czego potrzebujesz

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) na Androida 8.0 lub nowszego (także z
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)) albo [Trackhop Desktop](desktop) /
  [serwer Docker](docker).
- Konto Deezer i konto Spotify.
  Darmowe konto Spotify wystarczy w aplikacji na Androida: z GitHuba lub F-Droid od razu, z Google Play
  lub AppGallery po dodaniu darmowej wtyczki [Trackhop Bridge](google-play-version). W innym razie
  potrzebny jest własny klucz Spotify, który Spotify daje tylko kontom Premium.

## Krok po kroku

1. **Połącz Deezer** (*Konta → Dodaj konektor → Deezer*) i zaloguj się na stronie Deezera. Trackhop nie ma własnej aplikacji Deezer, dlatego nowi użytkownicy nie mogą skorzystać z oficjalnego logowania Deezer (wyjaśnia to sekcja *Dlaczego nie ma Deezera?* w aplikacji); to logowanie jest dostępne w wersjach z GitHuba, F-Droid, na komputery i Docker.
2. **Połącz Spotify**.
3. *Synchronizacje → Nowa synchronizacja*: źródło *Deezer* i playlista, cel *Spotify* i *Utwórz nową playlistę*. Dla ulubionych utworów wybierz *Polubione utwory* po obu stronach. Zapisane albumy i obserwowani wykonawcy przechodzą tylko przez oficjalne API Deezera (patrz niżej), nie przy tym logowaniu.
4. Otwórz **Podgląd** i uruchom synchronizację. Aby zobaczyć, czego Spotify nie ma, dotknij stanu na karcie synchronizacji, na przykład *Nieznalezione: 3*; w Desktop i Docker, które są po angielsku, karta ma link *Review*.

**Wiele playlist naraz**: w aplikacji na Androida *Narzędzia → Przenieś wiele playlist*. W Desktop i Docker otwórz Deezer w *Playlists*, zaznacz playlisty, w *Copy the ticked playlists to* wybierz Spotify, zaznacz *Keep them in sync (daily)*, jeśli ma trwać dalej, i naciśnij *Copy*: kopiowanie zaczyna się od razu, bez podglądu.

## Warto wiedzieć

- W abonamencie Deezer Family wybierz profil, którego playlisty chcesz przenieść (aplikacja zapyta o to po
  zalogowaniu; później: *Konta → ⋮ → Profil Deezer*).
- Oficjalne API Deezera (tylko dla osób, które mają już identyfikator aplikacji: Trackhop nie ma własnego, a Deezer nie wydaje już nowych)
  nie udostępnia kodów ISRC w playlistach, więc utwory są dopasowywane na podstawie tytułu,
  wykonawcy, albumu i czasu trwania; szybkie logowanie odczytuje również ISRC. Niepewne dopasowanie może
  zostać dodane: pojawia się potem na liście do sprawdzenia.
- Publiczną playlistę Deezer można synchronizować na podstawie samego linku, bez logowania do Deezera.
- W ten sam sposób możesz przenosić muzykę do YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin i
  Plex.

[Pierwsze kroki](getting-started) · [Rozwiązywanie problemów](troubleshooting) · [Wszystkie strony przewodnika](./)

{% include related-transfers.html %}
