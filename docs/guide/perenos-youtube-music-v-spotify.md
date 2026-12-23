---
title: Перенос плейлистов YouTube Music в Spotify
description: Бесплатно переносите плейлисты и любимые треки из YouTube Music в Spotify и синхронизируйте их. Открытый исходный код, Android, Windows, macOS, Linux и Docker, без регистрации.
lang: ru
i18n: ytm-spotify
faq: transfer
---

# Перенос плейлистов YouTube Music в Spotify

Trackhop переносит ваши плейлисты и любимые треки из YouTube Music в Spotify, а затем может
**поддерживать их синхронизацию** вручную или по расписанию. Бесплатно, с открытым исходным кодом
и без учётной записи Trackhop: всё работает на вашем телефоне или компьютере.

## Что понадобится

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) для Android 8.0 или новее (также в
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), [Trackhop Desktop](desktop) для
  Windows, macOS и Linux или [сервер Docker](docker).
- Аккаунт Google для YouTube Music и аккаунт Spotify.
  Бесплатного аккаунта Spotify достаточно в приложении для Android: из GitHub или F-Droid — сразу, из
  Google Play или AppGallery — с бесплатным [Trackhop Bridge](google-play-version). Иначе нужен
  собственный ключ Spotify, который Spotify даёт только аккаунтам Premium.

## Пошаговая инструкция

1. **Подключите YouTube Music** (*Аккаунты → Добавить коннектор → YouTube Music*): войдите на странице Google.
2. **Подключите Spotify**.
3. **Один плейлист:** *Синхронизации → Новая синхронизация*, выберите источник *YouTube Music* и нужный
   плейлист (или *Любимые треки*), затем назначение *Spotify* и *Создать новый плейлист*. **Несколько сразу:**
   *Инструменты → Перенести несколько плейлистов*.
   Это есть в приложении для Android; в Desktop и Docker откройте сервис в разделе *Playlists*, отметьте
   плейлисты и нажмите *Copy*.
4. Посмотрите **предварительный просмотр**, запустите перенос и проверьте на экране **проверки совпадений**, каких треков нет в Spotify.

## Полезно знать

- В YouTube Music вместе встречаются песни и видео: для поиска песни в Spotify название видео распознаётся
  как «исполнитель - название», а сомнительные совпадения не добавляются, а отправляются на проверку.
- Синхронизация по расписанию обновляет Spotify по мере пополнения плейлиста YouTube Music, а при
  **зеркальном удалении** удалённые из YouTube Music треки будут также удаляться из Spotify.
- В обратную сторону: [из Spotify в YouTube Music](spotify-to-youtube-music).

[Начало работы](getting-started) · [Решение проблем](troubleshooting) · [Все страницы руководства](./)

{% include related-transfers.html %}
