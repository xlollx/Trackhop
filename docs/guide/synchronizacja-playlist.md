---
title: "Automatyczna synchronizacja playlist: jak to działa"
description: "Jak działa zaplanowana synchronizacja w Trackhop: źródło i cel, jak często się uruchamia, co dodaje, a co usuwa, i najczęściej używane pary."
lang: pl
i18n: sync-playlists
---

# Automatyczna synchronizacja playlist

Skopiować playlistę raz jest łatwo; utrzymać dwie takie same kopie to ta żmudna część. **Synchronizacja** w Trackhop pamięta playlistę źródłową i docelową i aktualizuje cel ręcznie albo według harmonogramu: nowe utwory są dodawane, a z opcją **Odzwierciedlaj usunięcia** znikają też usunięte.

## Co robi synchronizacja

- **Źródło i cel**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; także polubione utwory i zapisane albumy.
- **Harmonogram**: co godzinę, co 6 godzin, codziennie, co tydzień w wybrany dzień albo w określone dni. Na telefonie, w [Trackhop Desktop](desktop) (gdy komputer jest włączony) lub na [serwerze Docker](docker), który działa cały czas. Synchronizację utworzoną na telefonie możesz [przekazać swojemu serwerowi](phone-and-server). (Te trzy strony są po angielsku.)
- **Domyślnie ostrożna**: podgląd pokazuje, co by się zmieniło, zanim cokolwiek zostanie zapisane; duże usunięcia czekają na Twoje potwierdzenie, chyba że w synchronizacji włączone jest *Źródło odnawia się samo*; jeśli nie udało się odczytać wszystkiego, nic nie jest usuwane.
- **Gdy źródło się zmienia**: tylko dodawaj nowe utwory (ustawienie domyślne), **kopiuj najnowszą wersję** (razem z usunięciami) albo **zachowaj każdy utwór** (archiwum: nic nigdy nie znika, a nowości trafiają na koniec). Archiwum jest dla playlist, które zmieniają się same, jak Odkryj w tym tygodniu, Radar premier, daylist czy lista przebojów: przy takich źródłach oba wybory są tuż pod spodem, a strony Desktop i Docker mają te same trzy.
- **Wystarczy jeden serwis**: źródłem i celem mogą być dwie playlisty tego samego konta (Odkryj w tym tygodniu do własnej playlisty w tym samym Spotify), a gdy masz tylko jeden serwis, aplikacja podsuwa gotowe pomysły. Zobacz [Z jednym serwisem](pierwsze-kroki#z-jednym-serwisem).
- **Kolejność**: na życzenie cel zachowuje kolejność źródła, w Spotify, TIDAL, YouTube Music, Deezer, Jellyfin i Navidrome (nie w archiwum).
- **Dwukierunkowa**: jeden przełącznik dodaje synchronizację odwrotną, więc to, co dodasz po jednej stronie, trafia na drugą; z opcją **Także usunięcia** to, co usuniesz z jednej strony, znika też z drugiej. Więcej: [two-way playlist sync](two-way-sync) (po angielsku).
- **Uporządkowana**: oznacz ulubione gwiazdką, nazwij kolory, dodaj tagi, a potem szukaj i filtruj według nich ([jak](organise-syncs), po angielsku). [Powiadomienia](notification-channels) (po angielsku) na Telegramie, ntfy, Discordzie i innych mówią, co się zmieniło.

## Najczęściej używane pary

- [Ze Spotify do YouTube Music](przenies-spotify-do-youtube-music) · [Z YouTube Music do Spotify](przenies-youtube-music-do-spotify)
- [Ze Spotify do Apple Music](przenies-spotify-do-apple-music) · [Z Apple Music do Spotify](przenies-apple-music-do-spotify)
- [Spotify i TIDAL](przenies-spotify-do-tidal) · [Spotify i Amazon Music](przenies-spotify-do-amazon-music)
- [Z Deezera do Spotify](przenies-deezer-do-spotify) · [Z TIDAL do Spotify](przenies-tidal-do-spotify) · [Z Amazon Music do Spotify](przenies-amazon-music-do-spotify)
- [Przenoszenie polubionych utworów](przenies-polubione-utwory)
- Po angielsku: [Spotify i Qobuz](spotify-qobuz) · [Apple Music i YouTube Music](apple-music-to-youtube-music) · [Spotify i Twój Navidrome, Jellyfin lub Plex](spotify-to-navidrome-jellyfin)

Ile to kosztuje (nic) i czego potrzebujesz: [przenoszenie playlist za darmo](przenoszenie-playlist). Coś nie działa? [Rozwiązywanie problemów](rozwiazywanie-problemow).

[Pierwsze kroki](pierwsze-kroki) · [Wszystkie strony przewodnika](./)
