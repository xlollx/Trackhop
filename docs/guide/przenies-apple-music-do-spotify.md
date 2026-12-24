---
title: Przenieś playlisty z Apple Music do Spotify
description: Przenieś playlisty i bibliotekę z Apple Music do Spotify albo utrzymuj je w synchronizacji dzięki darmowej aplikacji na Androida o otwartym kodzie źródłowym. Nie potrzebujesz Maca ani iPhone'a.
lang: pl
i18n: apple-spotify
faq: transfer
---

# Przenieś playlisty z Apple Music do Spotify

Rezygnujesz z Apple Music, czy korzystasz z obu usług? Trackhop przenosi playlisty z Apple Music do Spotify, a jeśli chcesz,
**utrzymuje je później w synchronizacji**. Działa na telefonie z Androidem: bez Maca, iPhone'a ani płatnej usługi przenoszenia.
(Logowanie do Apple Music odbywa się przez stronę internetową w aplikacji, więc ta opcja działa tylko na telefonie: Trackhop
Desktop i Docker nie mają dostępu do Apple Music.)

## Czego potrzebujesz

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) na Androidzie 8.0 lub nowszym.
- Twoja subskrypcja Apple Music i konto Spotify.
  Darmowe konto Spotify wystarczy w aplikacji na Androida: z GitHuba lub F-Droid od razu, z Google Play
  lub AppGallery po dodaniu darmowej wtyczki [Trackhop Bridge](google-play-version). W innym razie
  potrzebny jest własny klucz Spotify, który Spotify daje tylko kontom Premium.

## Krok po kroku

1. **Połącz Apple Music.** *Konta → Dodaj konektor → Apple Music.* Szybka metoda loguje Cię
   za pomocą Apple ID na stronie Apple; nie musisz niczego więcej konfigurować.
2. **Połącz Spotify**, korzystając z szybkiej metody albo własnego darmowego klucza deweloperskiego.
3. **Jedna playlista:** *Synchronizacje → Nowa synchronizacja*, jako źródło wybierz *Apple Music* i playlistę, a jako cel *Spotify* oraz
   *Utwórz nową playlistę*. **Wiele naraz:** *Narzędzia → Przenieś wiele playlist* przenosi wszystkie wybrane playlisty za jednym razem.
4. **Sprawdź podgląd**, uruchom synchronizację, a następnie przejrzyj **weryfikację** i wybierz dopasowania dla nielicznych utworów, które tego wymagają.

## Warto wiedzieć

- Dopasowywanie wykorzystuje kod ISRC nagrania, jeśli jest dostępny w obu usługach, więc większość utworów trafia
  dokładnie tam, gdzie powinna; pozostałe są dopasowywane na podstawie tytułu, wykonawców i czasu trwania.
- Źródłem może być też Twoja **biblioteka** (utwory dodane do Apple Music, ale niebędące na playliście), a także
  zapisane albumy.
- Zaplanowana synchronizacja sprawi, że nowe utwory dodane w Apple Music będą automatycznie trafiać do Spotify.

## Inne kierunki

Przenoszenie ze Spotify do Apple Music działa tak samo, podobnie jak przenoszenie z udziałem YouTube Music, TIDAL, Deezera,
Amazon Music oraz własnego serwera Navidrome, Jellyfin lub Plex: z dowolnego źródła do dowolnego celu.

[Pierwsze kroki](getting-started) · [Rozwiązywanie problemów](troubleshooting) · [Wszystkie strony przewodnika](./)

{% include related-transfers.html %}
