---
title: Przenieś playlisty ze Spotify do Apple Music
description: Przenieś playlisty i polubione utwory ze Spotify do Apple Music za darmo i synchronizuj je dzięki aplikacji na Androida o otwartym kodzie źródłowym. Bez konta, limitów i komputera Mac.
lang: pl
i18n: spotify-apple
faq: transfer
---

# Przenieś playlisty ze Spotify do Apple Music

Przenosisz się do Apple Music czy korzystasz z obu serwisów? Trackhop kopiuje playlisty i polubione
utwory ze Spotify do Apple Music, a jeśli chcesz, **synchronizuje je na bieżąco**. Aplikacja działa
na telefonie z Androidem: jest darmowa, ma otwarty kod źródłowy, nie wymaga konta Trackhop i nie
narzuca limitu liczby utworów.

## Czego potrzebujesz

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) na Androidzie 8.0 lub nowszym
  (także w [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)).
- Subskrypcję Apple Music i konto Spotify.
  Darmowe konto Spotify wystarczy w aplikacji na Androida: z GitHuba lub F-Droid od razu, z Google Play
  lub AppGallery po dodaniu darmowej wtyczki [Trackhop Bridge](google-play-version). W innym razie
  potrzebny jest własny klucz Spotify, który Spotify daje tylko kontom Premium. Z własnym kluczem
  aplikacja odczytuje tylko playlisty utworzone przez Ciebie lub współtworzone z Twoim udziałem.

## Krok po kroku

1. **Połącz Spotify** (*Konta → Dodaj konektor → Spotify*).
2. **Połącz Apple Music**: zaloguj się przy użyciu Apple ID na stronie Apple, bezpośrednio w aplikacji.
3. **Jedna playlista:** *Synchronizacje → Nowa synchronizacja*, jako źródło wybierz *Spotify* i
   playlistę (lub *Polubione utwory*), a jako cel *Apple Music* i opcję *Utwórz nową playlistę*.
   **Wiele naraz:** *Narzędzia → Przenieś wiele playlist*.
4. **Sprawdź podgląd**, uruchom synchronizację, a następnie przejrzyj ekran **Weryfikacja**, aby
   wybrać właściwe dopasowania dla utworów, które tego wymagają.

## Warto wiedzieć

- Utwory są dopasowywane na podstawie kodu ISRC nagrania, jeśli jest on dostępny w Apple Music,
  a następnie tytułu, wykonawcy i czasu trwania. Niepewne dopasowanie też może zostać dodane:
  pojawia się potem na ekranie Weryfikacja, tak jak utwory, których nie udało się znaleźć, wraz z sugestiami.
- Jeśli zalogujesz się przy użyciu Apple ID, synchronizacja do Apple Music usunie też utwory, które
  zniknęły z playlisty Spotify. Nie jest to możliwe przy użyciu tokena deweloperskiego: API Apple
  pozwala aplikacjom dodawać utwory do playlisty, ale nie usuwać ich z niej. Synchronizacja dodaje
  więc nowe utwory, a informację o każdym usuniętym utworze zamieszcza w raporcie.
- Na komputerze [Trackhop Desktop](desktop) i [Docker](docker) logują się do Apple Music [przez przeglądarkę](desktop#sign-in-with-the-browser), w wersji próbnej.

[Pierwsze kroki](getting-started) · [Z Apple Music do Spotify](apple-music-to-spotify) · [Wszystkie strony przewodnika](./)

{% include related-transfers.html %}
