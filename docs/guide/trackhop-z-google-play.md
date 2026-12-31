---
bridge: false
title: "Spotify i inne w wersji z Google Play, w trzech krokach"
description: "Trackhop z Google Play nie loguje się do Spotify, YouTube Music ani Amazon Music? Dodaj darmową aplikację Trackhop Bridge albo wybierz wersję z GitHuba."
lang: pl
i18n: google-play-version
---

# Spotify i inne w wersji z Google Play, w trzech krokach

Trackhop z Google Play używa tylko oficjalnych interfejsów serwisów. Niektóre z nich wymagają rzeczy, których zwykle się nie ma: Spotify chce własnej aplikacji deweloperskiej, YouTube Music klucza Google Cloud, a Amazon Music nie ma żadnego otwartego interfejsu. Darmowa aplikacja **Trackhop Bridge** dodaje szybkie logowanie do nich wszystkich: logujesz się na stronie serwisu, jak w przeglądarce, i to wszystko.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Pobierz Trackhop Bridge</a></p>

## Zanim zaczniesz

Szybkie logowanie korzysta z tych samych interfejsów internetowych co odtwarzacze serwisów, a nie z ich oficjalnych API. Jest to niezgodne z warunkami korzystania z tych serwisów, może przestać działać, gdy serwis coś zmieni, a w najgorszym razie serwis może ograniczyć konto, na które się logujesz. Hasło wpisujesz tylko na stronie serwisu i nigdy nie jest zapisywane. Więcej: [Connector plugins](/plugin-interface) (po angielsku).

## 1. Pobierz

Otwórz tę stronę na telefonie i dotknij **Pobierz Trackhop Bridge**. Na następnej stronie dotknij pliku, którego nazwa kończy się na `.apk` (w sekcji *Assets*). Przeglądarka może ostrzec, że plik może być szkodliwy: takie ostrzeżenie pojawia się przy każdej aplikacji spoza Google Play. Bridge ma otwarty kod, dostępny na [GitHubie](https://github.com/xlollx/Trackhop-Bridge).

## 2. Zezwól na instalację, tylko raz

Otwórz pobrany plik. Android zapyta, czy przeglądarka może instalować aplikacje: dotknij **Ustawienia**, zezwól na instalację z tego źródła, wróć i dotknij **Zainstaluj**. Robisz to tylko raz; potem możesz znów wyłączyć przełącznik.

## 3. Otwórz i zaloguj się

Otwórz **Trackhop Bridge** i dotknij serwisu, na przykład **Spotify**. Przeczytaj informację, zaloguj się na stronie Spotify i gotowe: w Trackhop *Konta › Dodaj konektor* pokazuje teraz Spotify z szybkim logowaniem. Bridge powiadomi Cię, gdy wyjdzie jego nowa wersja.

## Albo: jedna aplikacja ze wszystkim w środku

[APK Trackhop z GitHuba](https://github.com/xlollx/Trackhop/releases/latest) (i wersja z [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)) ma już te logowania, więc Bridge nie jest potrzebny, a wersja z GitHuba instaluje swoje aktualizacje jednym dotknięciem. Zanim odinstalujesz wersję z Google Play, zapisz kopię zapasową (*Ustawienia › Kopia zapasowa i przywracanie*) i trzymaj plik poza aplikacją: odinstalowanie usuwa jej dane. Potem odinstaluj ją, zainstaluj tę wersję i przywróć kopię, krok po kroku w [Switching between builds](versions#switching-between-builds) (po angielsku).

[Pierwsze kroki](pierwsze-kroki) · [Rozwiązywanie problemów](rozwiazywanie-problemow) · [Wszystkie strony przewodnika](./)
