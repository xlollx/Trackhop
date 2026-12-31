---
title: Darmowa alternatywa dla TuneMyMusic z otwartym kodem źródłowym
description: "Darmowa aplikacja o otwartym kodzie źródłowym, bez limitu utworów: Trackhop przenosi playlisty między Spotify, Apple Music i YouTube Music oraz automatycznie je synchronizuje."
lang: pl
i18n: tunemymusic
---

# Darmowa alternatywa dla TuneMyMusic z otwartym kodem źródłowym

[TuneMyMusic](https://www.tunemymusic.com) to usługa internetowa do przenoszenia playlist
między serwisami muzycznymi. Trackhop robi to samo, ale na tym nie poprzestaje: **regularnie
synchronizuje playlisty** według harmonogramu — za darmo, bez konta i bez limitu utworów. Działa na
Twoim telefonie lub komputerze, więc Twoje konta muzyczne pozostają pod Twoją kontrolą.

## Porównanie

| | Trackhop | TuneMyMusic |
|---|---|---|
| Cena | Bezpłatnie, ze wszystkimi funkcjami | Bezpłatna wersja próbna z limitem utworów; przenoszenie bez limitów w planie Premium |
| Synchronizowanie playlist | Według harmonogramu (od co godzinę do co tydzień): każda synchronizacja uwzględnia dodane utwory, a jeśli chcesz, także usunięte | Automatyczna synchronizacja w planie Premium |
| Konto | Brak | Twoje konta w serwisach muzycznych, połączone przez stronę internetową usługi |
| Gdzie działa | Na telefonie z Androidem, komputerze ([Windows, macOS, Linux](desktop)) lub własnym serwerze ([Docker](docker)) | W przeglądarce |
| Kto przechowuje Twoje dane logowania do serwisów muzycznych | Tylko Twoje urządzenie, w formie zaszyfrowanej | Dajesz usłudze dostęp do każdego konta muzycznego |
| Własny serwer muzyczny | Navidrome i inne serwery Subsonic, Jellyfin, Plex | Nie ma ich na liście obsługiwanych usług |
| Kod źródłowy | Otwarty (AGPL-3.0) | Brak informacji na stronach usługi |

{% include rival-facts.html of="tunemymusic" %}

## Kiedy TuneMyMusic będzie lepszym wyborem

- **Szybkie przeniesienie w przeglądarce**, bez instalowania czegokolwiek.
- Gdy korzystasz z serwisu, którego Trackhop nie obsługuje, np. KKBOX lub Pandora.

## Kiedy Trackhop będzie lepszy

- **Zmieniłeś serwis, ale zachowałeś stary** albo korzystasz z dwóch naraz i chcesz mieć na obu te same
  playlisty, aktualizowane automatycznie.
- Masz **duże playlisty** lub całą bibliotekę do przeniesienia — bez limitu i subskrypcji.
- Wolisz **nie powierzać swoich kont muzycznych usłudze internetowej**.
- Chcesz używać **Navidrome, Jellyfin lub Plex**: własnej muzyki na tych samych playlistach co w serwisie
  streamingowym.

## Przejście na Trackhop

1. Zainstaluj [Trackhop](getting-started) na Androidzie lub [Trackhop Desktop](desktop) na komputerze.
2. Połącz oba serwisy w sekcji **Konta**.
3. **Synchronizacje → Nowa synchronizacja**: wybierz playlistę źródłową i docelową, a następnie określ,
   jak często ma być uruchamiana. Wiele playlist naraz: **Narzędzia → Przenieś wiele playlist**. Ta
   opcja jest w aplikacji na Androida; w Desktop i Dockerze otwórz serwis w **Playlisty**, zaznacz
   playlisty, wybierz serwis docelowy i kliknij **Kopiuj**.
4. Na ekranie **Weryfikacja** sprawdź kilka utworów, których nie ma w serwisie docelowym: Trackhop
   proponuje zamienniki. Są tam też niepewne dopasowania, które dodał: sprawdź je.

Przewodniki krok po kroku: [Z Spotify do YouTube Music](spotify-to-youtube-music) ·
[Z Apple Music do Spotify](apple-music-to-spotify) · [Z Spotify do TIDAL](spotify-to-tidal) ·
[Z Spotify do Navidrome, Jellyfin lub Plex](spotify-to-navidrome-jellyfin).

## Pytania

**Czy Trackhop jest naprawdę darmowy?** Tak: to wolne oprogramowanie na licencji AGPL-3.0, bez płatnych
planów i limitu utworów. Żadna wersja aplikacji nie wyświetla reklam.

**Czy działa na iPhonie?** {% include iphone-app.html no="Nie ma aplikacji na iPhone’a." %} Na komputerze [Trackhop Desktop](desktop) robi to
samo co aplikacja na telefon; na domowym serwerze
[Docker](docker) wykonuje synchronizacje przez całą dobę, a stronę aplikacji można dodać do ekranu głównego iPhone’a.
W Desktop i Dockerze Spotify wymaga własnego klucza, który daje tylko kontom Premium.
Apple Music i Amazon Music są tam w wersji próbnej, [przez przeglądarkę](desktop#sign-in-with-the-browser); na Linuksie i w Dockerze Amazon Music działa dopiero po zaakceptowaniu ostrzeżenia.

{% include iphone-alpha.html %}

**Czy przenosi też polubione utwory i albumy?** Polubione utwory, zapisane albumy i obserwowani artyści mogą
być źródłem synchronizacji, podobnie jak playlisty.

[Wszystkie strony przewodnika](./) · [Alternatywa dla Soundiiz](soundiiz-alternative)
