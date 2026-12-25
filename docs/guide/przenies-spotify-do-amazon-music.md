---
title: "Ze Spotify do Amazon Music, także polubione utwory"
description: "Przenieś playlisty, polubione utwory, zapisane albumy i wykonawców ze Spotify do Amazon Music, za darmo i bez limitu, i synchronizuj je. Aplikacja na Androida."
lang: pl
i18n: spotify-amazon
faq: transfer
questions:
  - q: "Czy polubione utwory ze Spotify mogą trafić do polubionych w Amazon Music?"
    a: "Tak, od Trackhop 2.4.6. Jako źródło wybierz Polubione utwory w Spotify, a jako cel w Amazon Music playlistę z sercem. Utwory są lubiane po jednym, więc długa lista trochę trwa."
  - q: "Czy zapisane albumy i obserwowani wykonawcy też się przenoszą?"
    a: "Tak. Każde ma własną synchronizację: Zapisane albumy do Zapisanych albumów, Obserwowani wykonawcy do Obserwowanych wykonawców. To, czego Amazon Music nie ma, jest wymienione po zakończeniu."
  - q: "Czy działa z Trackhop z Google Play albo na komputerze?"
    a: "Trackhop z Google Play lub AppGallery sam nie obsługuje Amazon Music: potrzebuje osobnej aplikacji Trackhop Bridge, w wersji 1.11.0 lub nowszej dla albumów i wykonawców, a 1.15.6 lub nowszej dla polubionych utworów. Desktop i Docker nie mogą zalogować się do Amazon Music."
---

# Ze Spotify do Amazon Music: playlisty, polubione utwory, albumy i wykonawcy

Trackhop kopiuje Twoje playlisty ze Spotify do Amazon Music, a od wersji 2.4.6 umieszcza **polubione utwory** wśród polubionych w Amazon Music, a nie tylko na playliście. Przenosi też **zapisane albumy** i **obserwowanych wykonawców**. Jest za darmo, ma otwarty kod, nie ma limitu utworów i może utrzymywać oba serwisy w zgodzie.

## Zanim zaczniesz

Amazon nie ma otwartego interfejsu dla takich aplikacji. Trackhop loguje się na stronie samego Amazon, a potem korzysta z **interfejsu odtwarzacza internetowego**. Nie jest on oficjalny: dziś działa, a może przestać, gdy Amazon zmieni odtwarzacz. Aplikacja mówi o tym przed pierwszym logowaniem.

| Wersja | Amazon Music |
|---|---|
| Android, z [GitHuba](https://github.com/xlollx/Trackhop/releases/latest) lub [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Wbudowane. Polubione utwory od 2.4.6; F-Droid publikuje nowe wersje później, więc sprawdź, którą ma |
| Android, z Google Play lub AppGallery | Nie w samej aplikacji: tylko z osobnym [Trackhop Bridge](trackhop-z-google-play), 1.11.0 lub nowszym dla albumów i wykonawców, 1.15.6 lub nowszym dla polubionych utworów |
| Desktop i Docker | Niedostępne |

Potrzebujesz też konta Spotify i konta Amazon Music (Prime lub Unlimited). Nieliczne konta w Europie Amazon zostawił na starym odtwarzaczu: z nimi zapisane albumy i obserwowani wykonawcy nie działają.

## Skopiuj playlisty

1. **Połącz Spotify**, potem **Amazon Music**: *Konta → Dodaj konektor*. Dla Amazon wybierz sklep, do którego należy Twoje konto, i zaloguj się na stronie Amazon.
2. *Narzędzia → Przenieś wiele playlist*: Spotify po jednej stronie, Amazon Music po drugiej. Zaznacz playlisty, a jeśli chcesz, także *Zapisane albumy* i *Obserwowani wykonawcy*.
3. Uruchom, a potem otwórz **weryfikację** (dotknij stanu na karcie synchronizacji, na przykład *Nieznalezione: 3*): jest tam, z podpowiedziami, to, czego Amazon Music nie ma lub czego Trackhop nie był pewien.

## Skopiuj polubione utwory

Polubione utwory mają własną synchronizację:

1. *Synchronizacje → Nowa synchronizacja*, ze źródłem *Spotify* i *Polubione utwory*.
2. Jako cel wybierz *Amazon Music* i playlistę **z sercem**, na górze listy. Jej nazwa jest w języku Twojego konta.
3. Obejrzyj **podgląd** i uruchom.

Amazon przyjmuje polubienia po jednym, mniej więcej co pół sekundy: tysiąc utworów to około ośmiu minut, w tle. Jeśli Amazon prosi o zwolnienie, Trackhop tam się zatrzymuje, a następne uruchomienie robi resztę. Jeśli wolisz zwykłą playlistę, jako cel wybierz *Utwórz nową playlistę*.

## Utrzymuj je w synchronizacji

Daj dowolnej z tych synchronizacji harmonogram (co godzinę, co 6 godzin, codziennie lub co tydzień), a to, co dodasz w Spotify, samo trafi do Amazon Music.

- **Odzwierciedlaj usunięcia** uwzględnia także to, co usuniesz w Spotify. Uważaj przy polubionych utworach: cofa polubienie **każdego** utworu w Amazon Music, którego nie masz wśród polubionych w Spotify. Zostaw tę opcję wyłączoną, jeśli masz tam już polubienia.
- Utwory są dopasowywane po tytule, wykonawcy i długości. Niepewne dopasowanie może zostać dodane i jest potem w weryfikacji; Twój wybór zostaje zapamiętany.

## W drugą stronę

Wszystko to działa też z Amazon Music do Spotify: zobacz [Amazon Music do Spotify](przenies-amazon-music-do-spotify).

[Polubione utwory](przenies-polubione-utwory) · [Pierwsze kroki](pierwsze-kroki) · [Rozwiązywanie problemów](rozwiazywanie-problemow) · [Wszystkie strony przewodnika](./)

{% include related-transfers.html %}
