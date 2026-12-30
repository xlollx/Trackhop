---
title: "Rozwiązywanie problemów: Spotify, Apple Music i inne"
description: "Jak naprawić błędy, które Trackhop pokazuje w dzienniku, serwis po serwisie: Spotify, Apple Music, Amazon Music, YouTube Music i własne serwery."
lang: pl
i18n: troubleshooting
---

# Rozwiązywanie problemów

Każdy błąd widoczny w aplikacji jest też w *Ustawienia → Zaawansowane → Dziennik*. Jeśli nie ma tu Twojego, zobacz [Zgłaszanie problemu](zglaszanie-problemu).

## Spotify

**„Spotify odrzucił żądanie (Forbidden)” z własnym kluczem.** Od lutego 2026 aplikacje w *Development Mode* Spotify czytają tylko playlisty, które połączone konto utworzyło lub współtworzy: nie te innych osób ani te tworzone przez samo Spotify (Odkryj w tym tygodniu, Radar premier, składanki redakcji). Twoje playlisty i polubione utwory działają. Obsługują też tylko konta wpisane w *User Management* aplikacji na developer.spotify.com. Jeśli chcesz użyć cudzej playlisty, skopiuj jej utwory do własnej playlisty w Spotify i synchronizuj ją albo wybierz szybką ścieżkę (*Spotify (web)*), która czyta każdą playlistę, jaką może otworzyć Twoje konto.

**„Spotify did not hand out a token”.** Sesja internetowa wymaga ponownego logowania: *Konta → Spotify (web) → Rozłącz*, a potem połącz jeszcze raz.

## Apple Music

**„Biblioteka wymaga aktywnej subskrypcji Apple Music”.** Apple pozwala czytać i zmieniać bibliotekę tylko subskrybentom. Bez subskrypcji Apple Music nie może być ani źródłem, ani celem.

**Utwory nie znikają z Apple Music.** Z tokenem dewelopera Trackhop korzysta z API Apple, które nie potrafi usuwać utworów z playlisty: synchronizacje odzwierciedlające usunięcia do Apple Music tylko dodają, a raport o tym mówi. Połącz Apple Music przez logowanie Apple ID, a usuwanie zadziała.

## Amazon Music

**„The Amazon session has expired” lub „served the player to a signed-out visitor”.** Sesja Amazon wygasła: *Konta → Amazon Music → Rozłącz*, a potem połącz ponownie. Jeśli ekran logowania nie zamknie się sam, dotknij *Gotowe*.

**„Amazon Music updated its web player (… is no longer known)”.** Amazon zmienił swój odtwarzacz i konektor wymaga aktualizacji. Zobacz [Amazon Music capture](amazon-music-capture) (po angielsku) i zgłoś to.

**Playlisty Amazon nie da się ustawić jako publicznej lub prywatnej w Trackhop.** Zmień to w Amazon Music. Zmiana nazwy działa: w aplikacji z GitHuba lub F-Droid albo z Trackhop Bridge 1.11.0 lub nowszym.

## YouTube Music

**Długie przerwy podczas dużej pierwszej synchronizacji.** Po wielu wyszukiwaniach Google spowalnia adres, z którego przychodzą; aplikacja czeka tyle, ile jej każą, i wraca do pracy. Pierwsza synchronizacja tysiąca utworów może trwać godzinę lub dwie; następne szukają tylko nowości.

**Oficjalna droga: „Access blocked: Trackhop has not completed the Google verification process”.** Przy własnym kluczu Google Twój adres Gmail musi być wśród **użytkowników testowych** klucza (Google Auth Platform › Audience › Test users) i musisz zalogować się właśnie na to konto. Ten i wszystkie inne błędy Google (redirect_uri_mismatch, invalid_client, wylogowanie co tydzień…) wraz z rozwiązaniem: [YouTube Music z własnym kluczem Google](youtube-google-key) (po angielsku).

**Oficjalna droga: „quota exceeded”.** YouTube Data API pozwala na około 100 wyszukiwań dziennie na klucz. Do dużych playlist użyj szybkiej ścieżki.

## Własne serwery {#personal-servers}

**Ampache: „Ampache odrzucił hasło”.** Trackhop łączy się z Ampache przez jego API Subsonic, jako *Subsonic / Navidrome*. Ampache sprawdza takie logowania osobnym **hasłem Subsonic**, nigdy hasłem do swojej strony. W Ampache otwórz *Preferencje → Konto*, ustaw *hasło Subsonic* (albo skopiuj swój *klucz API*), zapisz i wpisz je w Trackhop jako hasło. Nazwa użytkownika pozostaje ta sama.

**Plex: gdzie trafia nowa playlista?** Synchronizacja, która „tworzy nową playlistę”, zakłada na serwerze playlistę muzyczną, tak jak aplikacje Plex; w Plex znajdziesz ją w *Playlists*.

## Logowanie przez stronę się nie łączy

Szybkie ścieżki logują się na stronie samego serwisu. Jeśli strona pamięta stare konto (często z logowaniem Google), a konektor pozostaje niepołączony, wybierz przy konektorze *⋮ → Zacznij od nowa*: wyloguje się i zapomni to, co Trackhop trzymał z tej strony. Potem połącz ponownie. Twoje konto w serwisie pozostaje nietknięte. Jeśli nadal się nie łączy, [zgłoś to](zglaszanie-problemu) z *Ustawienia → Zaawansowane → Dziennik*: raport mówi, jak daleko doszło logowanie.

## Zaplanowane synchronizacje się nie uruchamiają

Niektóre telefony (Samsung, Xiaomi, Huawei, Oppo) zatrzymują aplikacje w tle. Otwórz *Ustawienia → Synchronizacja → Zaplanowane synchronizacje nie działają? → Otwórz ustawienia baterii* i wyłącz Trackhop z optymalizacji baterii. Zaplanowana synchronizacja przerwana przez system sama się wznawia („paused by the system … will resume” w dzienniku jest normalne).

**Czy synchronizacja w tle jest stabilna?** Zaplanowana synchronizacja działa przy zamkniętej aplikacji i wraca po ponownym uruchomieniu telefonu. O dokładnym momencie decyduje Android: może ruszyć kilka minut później, a przy oszczędzaniu baterii jeszcze później. Strona *Synchronizacje* pokazuje, kiedy każda ostatnio działała i kiedy ruszy następnym razem. Jeśli potrzebujesz stałych godzin, w dzień i w nocy, uruchamiaj je na komputerze, który jest stale włączony, przez [Docker](docker) albo [Trackhop Desktop](desktop).

## Synchronizacja chce usunąć wiele utworów

Gdy włączone jest *Odzwierciedlaj usunięcia*, usunięcia w synchronizacji, która skasowałaby ponad 10 utworów i ponad jedną czwartą celu, zostają wstrzymane, a nowe utwory i tak są dodawane: jej stan brzmi *Usunięcia czekają*. W synchronizacji z opcją *Dwukierunkowa* wystarczą dwa, jeśli to jedna czwarta wspólnych utworów. Dotknij stanu, aby otworzyć **podgląd**: jeśli źródło naprawdę straciło te utwory, zaznacz *Usuń te … utworów z celu* (przy polubionych utworach *Cofnij polubienie tych utworów (…)*) i uruchom ją stamtąd; jeśli nie, serwis podał niepełną listę i nic nie powinno zostać usunięte. Tylko jednokierunkowa synchronizacja z włączonym *Źródło odnawia się samo* usuwa aż tyle bez pytania. Tutaj pojawiają się też duplikaty w celu (ten sam utwór dwa razy, w dwóch wersjach). Jeśli to sam serwis liczy więcej utworów, niż podał, synchronizacja może się zatrzymać bez żadnych zmian i o tym informuje.

Synchronizacja ustawiona na **Zachowaj każdy utwór (archiwum)** nigdy niczego nie usuwa, więc żadne usunięcia nie czekają: jej cel tylko rośnie.

## Wklejony link nie jest rozpoznawany

Użyj linku udostępniania playlisty (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, także krótkich linków Spotify). Linki do albumów i wykonawców to nie playlisty.

## Pauza i zatrzymanie nie działają od razu

Działają między krokami. Podczas jednego długiego kroku (czytanie dużej playlisty, uruchamianie odtwarzacza) karta informuje, że nastąpi to po bieżącym kroku.

[Pierwsze kroki](pierwsze-kroki) · [Synchronizacja playlist](synchronizacja-playlist) · [Wszystkie strony przewodnika](./)
