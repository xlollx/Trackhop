---
title: Darmowa alternatywa dla Soundiiz z otwartym kodem źródłowym
description: "Darmowa alternatywa dla Soundiiz z otwartym kodem źródłowym i bez limitu utworów. Trackhop przenosi playlisty między Spotify, Apple Music i YouTube Music oraz na bieżąco je synchronizuje."
lang: pl
i18n: soundiiz
---

# Darmowa alternatywa dla Soundiiz z otwartym kodem źródłowym

[Soundiiz](https://soundiiz.com) to usługa internetowa do przenoszenia playlist między
serwisami muzycznymi. Trackhop umożliwia takie samo przenoszenie,
ale przede wszystkim zajmuje się tym, co dzieje się później: **dbaniem o to, aby playlisty pozostawały
identyczne z upływem czasu**, zgodnie z harmonogramem, bez konta, subskrypcji i limitów liczby utworów
czy playlist. Działa na Twoim telefonie lub komputerze, więc Twoje konta muzyczne nigdy nie są
udostępniane stronom trzecim.

## Porównanie

| | Trackhop | Soundiiz |
|---|---|---|
| Cena | Bezpłatnie, wszystkie funkcje dostępne | Darmowy plan z ograniczeniami; więcej możliwości w planach płatnych |
| Przenoszenie playlist | Wszystkie naraz lub pojedynczo, bez limitu utworów | Plan darmowy: jedna playlista naraz, z limitem utworów, które można wybrać; przenoszenie zbiorcze jest płatne |
| Utrzymywanie synchronizacji playlist | Przy każdej synchronizacji, zgodnie z harmonogramem (od co godzinę do co tygodnia): dodawanie utworów i, jeśli chcesz, również ich usuwanie | Jedna synchronizacja w planie darmowym; więcej w planach płatnych |
| Konto | Brak | Konto Soundiiz |
| Gdzie działa | Na telefonie z Androidem, komputerze ([Windows, macOS, Linux](desktop)) lub własnym serwerze ([Docker](docker)) | W przeglądarce albo w aplikacjach na iPhone’a i Androida |
| Kto przechowuje dane logowania do serwisów muzycznych | Tylko Twoje urządzenie, w formie zaszyfrowanej | Dajesz usłudze dostęp do każdego konta muzycznego |
| Własny serwer muzyczny | Navidrome i inne serwery Subsonic, Jellyfin, Plex | Też na liście: Navidrome i inne serwery Subsonic, Jellyfin, Emby, Plex |
| Kod źródłowy | Otwarty (AGPL-3.0) | Brak informacji na stronach usługi |

{% include rival-facts.html of="soundiiz" %}

## Kiedy Soundiiz jest lepszym wyborem

- Gdy chcesz **jednorazowo przenieść playlisty w przeglądarce**, bez instalowania czegokolwiek.
- Gdy korzystasz z serwisu, z którym Trackhop się nie łączy, np. Beatport lub Pandora.

## Kiedy Trackhop jest lepszym wyborem

- Korzystasz **na stałe z dwóch serwisów** (Spotify w domu, YouTube Music w samochodzie, serwera Navidrome
  z własnymi plikami) i chcesz mieć wszędzie te same, automatycznie aktualizowane playlisty.
- Masz **duże playlisty** lub jest ich wiele i nie chcesz przenosić ich partiami.
- Wolisz **nie udostępniać swoich kont muzycznych usłudze internetowej**.
- Chcesz **tworzyć kopie zapasowe** playlist w plikach, zgodnie z harmonogramem.

## Przejście na Trackhopa

1. Zainstaluj aplikację [Trackhop](getting-started) na Androidzie lub [Trackhop Desktop](desktop) na komputerze.
2. Połącz oba serwisy w sekcji **Konta**.
3. **Synchronizacje → Nowa synchronizacja**: wybierz playlistę źródłową i docelową, a następnie określ, jak często ma działać synchronizacja. Jeśli
   chcesz przenieść całą bibliotekę naraz: **Narzędzia → Przenieś wiele playlist**. Ta opcja jest w aplikacji na Androida; w Desktop i Dockerze otwórz
   serwis w **Playlisty**, zaznacz playlisty, wybierz serwis docelowy i kliknij **Kopiuj**. Dla polubionych utworów, albumów i wykonawców utwórz osobne
   synchronizacje, jeśli oba serwisy na to pozwalają (Apple Music nie przyjmuje wykonawców).
4. Sprawdź **listę do weryfikacji** z kilkoma utworami, których nie ma w serwisie docelowym: Trackhop
   zaproponuje zamienniki. Są tam też niepewne dopasowania, które dodał: sprawdź je.

Przewodniki krok po kroku: [Z Spotify do YouTube Music](spotify-to-youtube-music) ·
[Z Apple Music do Spotify](apple-music-to-spotify) · [Z Spotify do TIDAL](spotify-to-tidal) ·
[Z Spotify do Navidrome, Jellyfin lub Plex](spotify-to-navidrome-jellyfin).

## Pytania

**Czy Trackhop jest naprawdę darmowy?** Tak: to wolne oprogramowanie na licencji AGPL-3.0, bez płatnych
planów i funkcji dostępnych dopiero po zapłaceniu. Żadna wersja aplikacji nie wyświetla reklam.

**Czy działa na iPhonie?** {% include iphone-app.html no="Nie ma aplikacji na iPhone’a." %} Na komputerze [Trackhop Desktop](desktop) działa
tak jak aplikacja na telefon; na serwerze domowym [Docker](docker)
umożliwia synchronizację przez całą dobę, a jego stronę można umieścić na ekranie głównym iPhone’a.
W Desktop i Dockerze Spotify wymaga własnego klucza, który daje tylko kontom Premium.
Apple Music i Amazon Music są tam w wersji próbnej, [przez przeglądarkę](desktop#sign-in-with-the-browser); na Linuksie i w Dockerze Amazon Music działa dopiero po zaakceptowaniu ostrzeżenia.

{% include iphone-alpha.html %}

**Czy mogę nadal korzystać z Soundiiz?** Oczywiście: Trackhop działa bezpośrednio na playlistach,
niezależnie od tego, za pomocą czego zostały przeniesione.

[Wszystkie strony przewodnika](./) · [Alternatywa dla TuneMyMusic](tunemymusic-alternative)
