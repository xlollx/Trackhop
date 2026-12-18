---
title: Безплатна синхронізація плейлистів між Spotify, YouTube Music, Apple Music та іншими сервісами
description: Синхронізуйте плейлисти безплатно між Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Navidrome, Jellyfin і Plex. Без підписки, обмежень на кількість треків і облікового запису. Відкритий код, підтримка Android, Windows, macOS, Linux і Docker.
lang: uk
i18n: transfer
faq: transfer
---

# Безплатна синхронізація плейлистів без прихованих умов

Більшість сервісів для синхронізації плейлистів безплатні лише частково: дозволяють синхронізувати
лише один плейлист за раз, обмежують кількість треків, а автоматична синхронізація доступна лише
за підпискою. Trackhop **безплатний і містить усі функції**: усі синхронізації, плейлисти й треки,
робота за розкладом — без обмежень у часі. Він має відкритий код і працює безпосередньо на вашому
телефоні або комп’ютері, тож тут немає ані рахунків за сервер, ані додаткових платних функцій.

## Що означає «безплатно» в Trackhop

- **Жодних платних тарифів.** Немає що розблоковувати: синхронізації за розкладом, mirror removals,
  вподобані пісні, великі плейлисти й усі сервіси доступні в одному безплатному застосунку.
- **Жодних обмежень на кількість треків або плейлистів.** Переносіть всю бібліотеку одразу або
  синхронізуйте десятки плейлистів.
- **Без облікового запису.** Реєструватися в Trackhop не потрібно; ви лише підключаєте музичні
  сервіси, якими користуєтеся.
- **Ваші дані для входу залишаються у вас.** Вони зберігаються в зашифрованому вигляді на вашому
  пристрої, а не на сервері Trackhop (якого не існує).
- **Без реклами** в жодній збірці: [GitHub](https://github.com/xlollx/Trackhop/releases/latest),
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), магазини застосунків,
  [Trackhop Desktop](desktop) і [Docker-сервер](docker).
- **Відкритий код** (AGPL-3.0): будь-хто може переглянути код, зібрати застосунок і перевірити,
  що він робить.

## Що можна синхронізувати

- **Сервіси**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, а також ваш власний
  сервер Navidrome/Subsonic, Jellyfin або Plex.
- **Що саме**: плейлисти, вподобані пісні та улюблені треки, збережені альбоми.
- **Як часто**: вручну, щогодини, кожні 6 годин, щодня або щотижня. Нові пісні додаються до
  цільового плейлиста; із **mirror removals** видалені пісні також зникають із нього. Перед першим
  запуском ви побачите попередній перегляд, а масові видалення потребуватимуть вашого підтвердження.

Докладніше про те, як працює синхронізація: [Підтримка плейлистів в актуальному стані](sync-playlists).

## Де працює Trackhop

| | Для чого підходить |
|---|---|
| [Застосунок для Android](getting-started) | Синхронізація з телефона за розкладом |
| [Trackhop Desktop](desktop) (Windows, macOS, Linux) | Комп’ютер, яким ви користуєтеся щодня; синхронізація працює, доки він увімкнений |
| [Docker-сервер](docker) | NAS, домашній сервер або Raspberry Pi: цілодобова синхронізація |

## Початок роботи за три кроки

1. Установіть Trackhop ([Android](getting-started), [версію для комп’ютера](desktop) або [Docker](docker)).
2. Підключіть два сервіси в *Accounts → Add connector*.
3. Виберіть вихідний плейлист і ціль, задайте розклад і перед першим запуском перегляньте зміни в попередньому перегляді.

## Популярні поєднання

- [Зі Spotify на YouTube Music](spotify-to-youtube-music) · [З YouTube Music на Spotify](youtube-music-to-spotify)
- [Зі Spotify на Apple Music](spotify-to-apple-music) · [З Apple Music на Spotify](apple-music-to-spotify)
- [Зі Spotify на TIDAL](spotify-to-tidal) · [З TIDAL на Spotify](tidal-to-spotify)
- [Зі Spotify на Deezer](spotify-to-deezer) · [З Deezer на Spotify](deezer-to-spotify)
- [Зі Spotify на Amazon Music](spotify-to-amazon-music) · [З Amazon Music на Spotify](amazon-music-to-spotify)
- [Зі Spotify на Navidrome, Jellyfin або Plex](spotify-to-navidrome-jellyfin)

Переходите з платного сервісу? Дивіться порівняння Trackhop зі [Soundiiz](soundiiz-alternative),
[TuneMyMusic](tunemymusic-alternative) і [FreeYourMusic](freeyourmusic-alternative).

[Початок роботи](getting-started) · [Усі сторінки посібника](./)
