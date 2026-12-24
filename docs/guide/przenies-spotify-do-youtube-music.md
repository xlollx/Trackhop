---
title: Synchronizuj playlisty Spotify z YouTube Music
description: Skopiuj playlistę Spotify do YouTube Music i automatycznie ją synchronizuj — bezpłatnie, na zasadach open source, na telefonie z Androidem. Bez konta i serwera.
lang: pl
i18n: spotify-ytm
faq: transfer
---

# Synchronizuj playlisty Spotify z YouTube Music

Trackhop kopiuje playlistę Spotify (lub polubione utwory) do YouTube Music, a potem **synchronizuje ją na
bieżąco**: dodaj utwór na Spotify, a przy następnym uruchomieniu — ręcznym lub zaplanowanym — pojawi się
w YouTube Music. Aplikacja jest bezpłatna, ma otwarty kod źródłowy i działa na telefonie z Androidem:
bez konta, subskrypcji i strony internetowej, która widzi Twoje playlisty.

## Czego potrzebujesz

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) na telefonie z Androidem (8.0 lub nowszym),
  z F-Droid, Obtainium lub GitHuba. Nie masz telefonu? [Trackhop Desktop](desktop) zrobi to samo
  w systemach Windows, macOS i Linux.
- Konta Spotify i YouTube Music.
  Darmowe konto Spotify wystarczy w aplikacji na Androida: z GitHuba lub F-Droid od razu, z Google Play
  lub AppGallery po dodaniu darmowej wtyczki [Trackhop Bridge](google-play-version). W innym razie
  potrzebny jest własny klucz Spotify, który Spotify daje tylko kontom Premium.

## Krok po kroku

1. **Połącz Spotify.** *Konta → Dodaj konektor → Spotify.* Szybka metoda loguje Cię na stronie Spotify —
   nie musisz niczego tworzyć. Oficjalna korzysta z bezpłatnego klucza deweloperskiego przypisanego do Ciebie,
   a aplikacja przeprowadzi Cię przez cały proces.
2. **Połącz YouTube Music** w ten sam sposób. Szybka metoda nie ma dziennego limitu. Oficjalna (API YouTube
   z [Twoim własnym bezpłatnym kluczem Google](youtube-google-key)) pozwala dodać około 200 utworów dziennie,
   a przy większej playliście proces będzie kontynuowany automatycznie następnego dnia.
3. **Utwórz synchronizację.** *Synchronizacje → Nowa synchronizacja*: źródło *Spotify*, playlista
   (lub *Polubione utwory*); cel *YouTube Music*, *Utwórz nową playlistę*. Pozostaw pustą nazwę,
   aby zachować nazwę ze Spotify.
4. **Otwórz podgląd.** Zobaczysz, co zostanie dodane, zanim cokolwiek się zmieni.
5. **Uruchom ją**, a następnie wybierz harmonogram (co godzinę, co 6 godzin, codziennie lub co tydzień),
   aby obie playlisty pozostały zsynchronizowane.

## Wskazówki

- **Odzwierciedlaj usunięcia** powoduje też usuwanie z YouTube Music utworów usuniętych ze Spotify.
  Jeśli podczas uruchomienia miałaby zostać usunięta duża część playlisty, aplikacja zatrzyma się
  i najpierw poprosi o potwierdzenie.
- **Zachowaj kolejność źródła** po dodaniu utworów ustawi playlistę YouTube Music w kolejności ze Spotify.
- Playlisty z YouTube Music **widać też w aplikacji YouTube**. To normalne: to ta sama playlista, więc usunięcie jej
  tam usuwa ją także z YouTube Music. Playlisty utworzone przez Trackhop widzisz tylko Ty.
- Utwory, których Trackhop nie udało się jednoznacznie dopasować, trafiają do **weryfikacji**: wybierz
  jedną z sugestii lub wklej link, a wybór zostanie zapamiętany na przyszłość.
- Teledyski, wersje koncertowe i remastery: mechanizm dopasowywania porównuje tytuł, wykonawców
  i czas trwania, preferując oficjalną wersję audio.
- Z kluczem deweloperskim Spotify aplikacja może odczytywać tylko playlisty utworzone przez **Ciebie**
  lub współtworzone z Twoim udziałem. W przypadku playlisty utworzonej przez kogoś innego użyj szybkiej
  metody albo najpierw skopiuj jej utwory do jednej ze swoich playlist.

## W drugą stronę

Te same kroki pozwalają przenieść playlistę z YouTube Music do Spotify albo synchronizować w obie strony
jednocześnie: synchronizacja **Dwukierunkowa** sprawia, że obie playlisty pozostają takie same niezależnie
od tego, którą edytujesz.

[Pierwsze kroki](getting-started) · [Rozwiązywanie problemów](troubleshooting) · [Wszystkie strony przewodnika](./)

{% include related-transfers.html %}
