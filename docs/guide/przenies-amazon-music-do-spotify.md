---
title: "Przenoszenie playlist z Amazon Music do Spotify za darmo"
description: "Przenieś playlisty z Amazon Music do Spotify albo odwrotnie, za darmo i bez limitów, i synchronizuj je aplikacją open source na Androida. Bez konta Trackhop."
lang: pl
i18n: amazon-music-to-spotify
faq: transfer
---

# Przenoszenie playlist z Amazon Music do Spotify

Amazon Music nie daje innym aplikacjom publicznego sposobu na odczytanie Twoich playlist, więc większość serwisów do przenoszenia pomija go albo każe za to płacić. Trackhop loguje się do Amazon Music na stronie samego Amazon i kopiuje Twoje playlisty do Spotify albo w drugą stronę, a potem może **utrzymywać je w synchronizacji**. Za darmo, z otwartym kodem, na Androidzie.

## Czego potrzebujesz

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) z GitHuba lub [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), na Androidzie 8.0 lub nowszym. Do wersji z Google Play lub AppGallery potrzebna jest też darmowa aplikacja [Trackhop Bridge](trackhop-z-google-play).
- Konto Amazon Music (Prime lub Unlimited) i konto Spotify.

## Krok po kroku

1. **Połącz Amazon Music** (*Konta → Dodaj konektor → Amazon Music*) i zaloguj się na stronie Amazon.
2. **Połącz Spotify**.
3. *Synchronizacje → Nowa synchronizacja*: źródło *Amazon Music* i playlista, cel *Spotify* i *Utwórz nową playlistę* (albo odwrotnie). Wiele playlist naraz: *Narzędzia → Przenieś wiele playlist*.
4. Obejrzyj **podgląd**, uruchom i otwórz **weryfikację** (dotknij stanu na karcie synchronizacji, na przykład *Nieznalezione: 3*), aby zobaczyć, co wymaga wyboru.

## Warto wiedzieć

- Trackhop łączy się z Amazon Music przez interfejs jego odtwarzacza internetowego, który nie jest oficjalny: dziś działa, a po zmianach w odtwarzaczu może wymagać aktualizacji.
- Działa tylko na telefonie: [Trackhop Desktop](desktop) i [Docker](docker) nie logują się do Amazon Music.
- Amazon Music nie podaje ISRC (kodu nagrania), więc liczą się głównie tytuł, wykonawca i długość. Niepewne dopasowanie może zostać dodane i widać je potem na ekranie weryfikacji.
- Do Amazon Music trafiają też polubione utwory, zapisane albumy i obserwowani wykonawcy: zobacz [Spotify do Amazon Music](przenies-spotify-do-amazon-music).

[Pierwsze kroki](pierwsze-kroki) · [Rozwiązywanie problemów](rozwiazywanie-problemow) · [Wszystkie strony przewodnika](./)

{% include related-transfers.html %}
