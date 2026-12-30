---
title: "Pierwsze kroki z Trackhop: instalacja i pierwsza synchronizacja"
description: "Trackhop synchronizuje playlisty między serwisami muzycznymi. Zainstaluj aplikację na Androida (APK z GitHuba lub F-Droid), wersję na komputer lub Dockera, a następnie skonfiguruj pierwszą synchronizację."
lang: pl
i18n: start
---

# Pierwsze kroki

**Songport to teraz Trackhop**: ta sama aplikacja pod nową nazwą (niezależny serwis o nazwie „SongPort” działa w tej samej branży); aktualizuje się normalnie, zachowuje wszystkie dane, a stare linki nadal działają.

## Instalacja

| Gdzie | Uwagi |
|---|---|
| [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Kompilowana ze źródeł przez F-Droid i podpisana tym samym kluczem co pakiet APK z GitHuba (kompilacja powtarzalna), więc każda z tych wersji może aktualizować drugą. Może być kilka wersji za GitHubem. |
| [Obtainium](https://github.com/ImranR98/Obtainium) | Dodaj `https://github.com/xlollx/Trackhop`: każde wydanie z GitHuba samo trafi na telefon. |
| [Wydania na GitHubie](https://github.com/xlollx/Trackhop/releases/latest) | Podpisany pakiet APK każdej wersji. |
| [Huawei AppGallery](https://appgallery.huawei.com/app/C119677919) | Wersja ze sklepu: wyłącznie oficjalne API. Bezpłatna wtyczka [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) dodaje szybkie ścieżki ([Która wersja Trackhop?](versions)). |

Android 8.0 lub nowszy.

## Połącz serwis

*Konta → Dodaj konektor.* Wiele serwisów można połączyć na dwa sposoby:

- **Szybka ścieżka** (Spotify, Apple Music, YouTube Music, Amazon Music, Deezer, SoundCloud i inne): logujesz się na własnej stronie serwisu
  otwartej w aplikacji, tak jak w przeglądarce. Nic nie trzeba tworzyć. To nie jest oficjalny interfejs, więc może
  przestać działać, gdy strona się zmieni (aplikacja ostrzega przed pierwszym logowaniem).
  W YouTube Music, jeśli twoje playlisty są na koncie marki (osobnym kanale), po zalogowaniu wybierz ten kanał w opcji
  *Kanał YouTube Music* w menu konektora na stronie Konta.
  W planie **Family** Deezera aplikacja zaraz po zalogowaniu zapyta, którego profilu użyć; później zmienisz go
  w opcji *Profil Deezer* w tym samym menu.
- **Oficjalna ścieżka** (Spotify, YouTube Music, TIDAL, Apple Music): tworzysz bezpłatny
  klucz deweloperski na swoje nazwisko (Spotify daje go tylko kontom Premium; do Apple Music potrzebny jest płatny program deweloperski Apple); aplikacja przeprowadzi cię przez cały proces w kilka minut, krok po kroku (w przypadku YouTube
  każde kliknięcie i każdy błąd Google opisano też w [tym poradniku](youtube-google-key)). Jeśli utworzysz klucz Google dłuższą metodą, dodaj swój adres Gmail w *Platforma uwierzytelniania Google › Odbiorcy › Użytkownicy testowi*, bo inaczej Google odpowie „Dostęp zablokowany: nie ukończono procesu weryfikacji Google”; tryb osobisty Google nie wymaga użytkownika testowego).
  Trackhop nie ma własnej aplikacji Deezer, a Deezer nie przyjmuje już nowych: oficjalna ścieżka jest dostępna tylko dla osób,
  które mają już własny identyfikator aplikacji (wyjaśnia to *Dlaczego nie ma Deezera?* w aplikacji).

Serwery osobiste (Navidrome/Subsonic, Jellyfin, Emby, Plex) wymagają tylko adresu serwera i danych logowania.
W **Jellyfin** możesz też zalogować się przez **Quick Connect**: wpisz adres serwera, a potem zatwierdź
kod na urządzeniu, na którym już jesteś zalogowany (bez hasła, więc działa to także z logowaniem jednokrotnym).
W **Ampache**, połączonym jako serwer Subsonic, hasło nie jest hasłem do twojego konta: zobacz
[Rozwiązywanie problemów](rozwiazywanie-problemow#personal-servers).
Pliki nie wymagają niczego.

Po połączeniu *⋮ → Testuj połączenie* na koncie sprawdza logowanie, playlisty i wyszukiwanie za jednym razem.

**Zacznij od nowa**: logowanie przez stronę może zapamiętać wcześniejsze konto (na przykład zalogowane przez Google)
i od razu do niego wrócić. *⋮ → Zacznij od nowa* w konektorze wylogowuje i usuwa to, co Trackhop zapisał o tej stronie,
nawet gdy konektor jest pokazany jako niepołączony; następnie połącz go ponownie. Twoje
konto w serwisie pozostaje nietknięte.

**Last.fm**: od grudnia 2026 klucz API Last.fm działa tylko, gdy konto, na którym powstał, ma **Last.fm Pro**. Wersje z GitHuba i F-Droida, Desktop i Docker czytają publiczny profil bez klucza, wystarczy nazwa użytkownika. Wersje z Google Play, AppGallery i Microsoft Store potrzebują klucza API (i shared secret) z konta Pro. Z takim kluczem dodaj też hasło, a *Ulubione utwory* staną się również celem (hasło jest użyte raz do uzyskania sesji i nie jest zachowywane). Bez klucza to samo można zrobić w wersjach z GitHuba i F-Droida, w Desktop i Dockerze, logując się na stronie last.fm (sposób nieoficjalny; w Desktop i Dockerze wklejasz pliki cookie z przeglądarki).

**Więcej niż jedno konto w tym samym serwisie**: dodaj ten sam serwis ponownie (*Konta → Dodaj konektor*),
na przykład dwa konta Spotify lub dwa serwery Jellyfin, i nadaj każdemu nazwę. Synchronizacja między dwiema
kontami tego samego serwisu streamingowego kopiuje utwory tak, jak są, bez wyszukiwania; między dwiema
własnymi serwerami utwory są dopasowywane jak zwykle. Na komputerze i w Dockerze to samo znajdziesz na stronie
*Serwisy* (*Dodaj kolejne konto*).

## Pierwsza synchronizacja

*Synchronizacje → Nowa synchronizacja*: wybierz źródło (playlistę, Polubione utwory, sekcję biblioteki lub link),
cel (istniejącą playlistę lub „Utwórz nową playlistę”; zostaw nazwę pustą, aby użyć nazwy źródła)
oraz harmonogram: co kilka godzin, codziennie, **co tydzień w wybranym przez ciebie dniu** („Co tydzień: sobota, o 09:00”)
albo w wybrane dni. Opcje, które warto znać:

- **Odzwierciedlaj usunięcia**: utwory usunięte ze źródła znikają też z celu. Jeśli uruchomienie
  miałoby usunąć dużą część celu, zatrzyma się i poczeka na twoje potwierdzenie w podglądzie.
- **Zachowaj każdy utwór (archiwum)**: z celu nigdy nic nie jest usuwane; nowe utwory są tylko
  dodawane na końcu. Przydatne dla playlist, które zmieniają się same (Discover Weekly, Release Radar,
  daylista, lista przebojów): cel zachowuje każdy utwór, jaki kiedykolwiek zawierały. Gdy źródłem jest jedna z nich,
  edytor zapyta bezpośrednio pod nią: *Kopiuj najnowszą wersję (zastąp)* (odzwierciedla usunięcia; spodziewaj się dużych zmian)
  czy *Zachowaj każdy utwór (archiwum)*. Archiwum ukrywa opcje usuwania i kolejności.
- **Zachowaj kolejność źródła**: po dodaniu utwory w celu zostaną ułożone w kolejności źródła (Spotify, YouTube
  Music, TIDAL, Deezer, Jellyfin, Navidrome/Subsonic).
- **Tylko przez Wi‑Fi**, **Włączona** i reguły dopasowania.

Zapisanie otwiera ekran **Podgląd**: u góry widać, skąd i dokąd trafiają utwory oraz kroki ich ustalania;
niżej liczby (do dodania, do usunięcia, już w celu, nieznalezione) i same listy.
*Uruchom teraz* pozostaje na dole. Nieznalezione utwory trafiają na ekran **Sprawdź**, gdzie możesz samodzielnie
wyszukać je w serwisie docelowym lub wybrać propozycję; aplikacja zapamięta twój wybór.

**Czy wersje utworu się mieszają?** Trackhop szuka tej samej wersji. Jeśli w celu twój utwór jest tylko na żywo, jako remiks, w wersji akustycznej lub karaoke, aplikacja nie doda go sama: pokaże go jako propozycję, a ty zdecydujesz. Gdy ma niewielką wątpliwość (wydanie, którego nie zna, albo twój utwór na żywo, który jest tam tylko w wersji studyjnej), dodaje go i oznacza *Do sprawdzenia*: *Wygląda dobrze* go zostawia, *Zmień* podmienia. Remaster liczy się jako ten sam utwór. Jedno ograniczenie: jeśli serwis nie podaje, że utwór to inna wersja, Trackhop nie może tego wiedzieć.

**Wersje na żywo**: utwór, którego podtytuł wymienia koncert, jest uznawany za nagranie na żywo, nawet bez słowa
„live”: iTunes Festival, BBC Session, Live Lounge, MTV, On Tour, a w innych językach en vivo, ao
vivo, dal vivo, en directo, en concert lub Konzert. Utwór z albumu koncertowego (Live at…, Unplugged,
iTunes Festival…) użyty zamiast nagrania z albumu studyjnego źródła obniża ocenę dopasowania, więc wygrywa wersja studyjna.
Nie dotyczy to tytułów takich jak „Live Forever”, kolekcji takich jak Greatest Hits ani tego samego albumu po obu stronach.
Z opcją **Tylko wersje studyjne** nagranie na żywo nigdy nie zostanie użyte. Jeśli wcześniej dopasowany utwór jest na żywo,
a źródło nie, pojawi się on w przeglądzie: *Zmień* go podmienia, *Wygląda dobrze* zostawia
i nie pyta o niego ponownie. Nic nie znika samo.

## Z jednym serwisem

Trackhop przydaje się też z jednym serwisem. Po połączeniu jednego pusta zakładka *Synchronizacje* (i
komunikat po pierwszym logowaniu) proponuje gotowe pomysły; każdy otwiera wypełnioną stronę do sprawdzenia
i zapisania:

- **Zapisuj cotygodniową playlistę co tydzień**: Discover Weekly w Spotify (szybka ścieżka), Discover Mix
  w YouTube Music (szybka ścieżka), New Music Mix w Apple Music (po dodaniu do biblioteki) — wszystko jako archiwum
  we własnej playliście na tym samym koncie.
- **Kopia zapasowa wszystkich playlist**, według harmonogramu (strona Kopia zapasowa).
- **Polubione utwory jako playlista do udostępnienia**, w tym samym serwisie, zawsze aktualna.
- **Lista przebojów Twojego kraju lub regionu w Twojej bibliotece**: Top 100 Apple Music dla Twojego kraju (lub
  światowa lista Deezera) jako playlista w Twoim serwisie, codziennie w najnowszej wersji.
- **Usuń duplikaty** (Narzędzia) i **Hopback, kiedy chcesz** (Odkrywaj).

Synchronizacja między dwiema playlistami na tym samym koncie kopiuje własne utwory źródła bez wyszukiwania.
Mała karta *Pomysły* pozostaje w zakładce Synchronizacje, dopóki masz tylko jeden serwis i kilka synchronizacji;
zamknij ją znakiem ×.

Spotify nie pozwala oficjalnemu połączeniu (z własnym kluczem deweloperskim) odczytywać playlist tworzonych przez samo Spotify
(Discover Weekly, Release Radar, daylist): wyglądają na puste albo ich nie ma. To reguła Spotify, nie błąd;
szybka ścieżka je odczyta. Zobacz [Rozwiązywanie problemów](rozwiazywanie-problemow#spotify).

[Wszystkie strony poradnika](./)

## Wygląd

W sekcji Ustawienia › Wygląd znajdziesz motyw (Systemowy, Jasny lub Ciemny) i **Styl**: domyślnie Winyl, a także Classic,
Satynowe aluminium i Orzech. **Akcenty z tapety** (Android 12 i nowszy, domyślnie wyłączone) nadają przyciskom, zaznaczeniom i linkom
kolory Twojej tapety (Material You); reszta zostaje w stylu. Aplikacja stosuje systemowy rozmiar czcionki, a przy skali powyżej
130% dolny pasek pokazuje nazwę tylko wybranej zakładki. **Styl kart** grupuje ustawienia wyglądu kart synchronizacji:
kolory, stan, poprzednie uruchomienia, **Rozmiar kart** (Duże, Średnie, Małe) i **Widok minimalny** (małe kafelki w siatce),
dzięki którym na ekranie mieści się więcej synchronizacji. Na tablecie lub telefonie ustawionym poziomo zakładki przechodzą na pasek boczny, a karty układają się w kolumny.

## Kolejność i kolory

Funkcja Synchronizuj wszystko i widżety uwzględniają kolejność listy. Przytrzymaj kartę i przeciągnij ją na właściwe miejsce albo użyj
*⋮ → Przenieś na pozycję…* i wpisz numer. *⋮ → Styl* nadaje karcie jeden z gotowych kolorów lub dowolny własny
(ostatnie kółko), a nadanie kolorowi nazwy zmienia go w etykietę. *⋮ → Dodaj do ulubionych* oznacza
synchronizację gwiazdką, a **Tagi** w edytorze pozwalają grupować synchronizacje po swojemu. Wyszukiwanie nad listą jest dostępne od pierwszej synchronizacji,
a filtry pojawiają się przy pięciu: pokazują tylko wybrane karty. Więcej w
[Ulubione, etykiety i tagi](organise-syncs). Na komputerze i w Dockerze: strzałki na każdej karcie albo pole pozycji
na stronie synchronizacji.
