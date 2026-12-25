---
title: "Перенесення плейлистів з Amazon Music до Spotify безплатно"
description: "Перенесіть плейлисти з Amazon Music до Spotify або навпаки, безплатно й без обмежень, і синхронізуйте їх застосунком для Android з відкритим кодом."
lang: uk
i18n: amazon-music-to-spotify
faq: transfer
---

# Перенесення плейлистів з Amazon Music до Spotify

Amazon Music не дає іншим застосункам відкритого способу читати ваші плейлисти, тому більшість сервісів перенесення оминають його або беруть за це гроші. Trackhop входить в Amazon Music на сторінці самої Amazon і копіює ваші плейлисти до Spotify або навпаки, а потім може **тримати їх синхронізованими**. Безплатно й з відкритим кодом, на Android.

## Що знадобиться

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) з GitHub або [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) на Android 8.0 або новішому. Для версії з Google Play чи AppGallery потрібен ще безплатний застосунок [Trackhop Bridge](versiya-z-google-play).
- Ваш акаунт Amazon Music (Prime або Unlimited) і акаунт Spotify.

## Покрокова інструкція

1. **Підключіть Amazon Music** (*Accounts → Add connector → Amazon Music*) і ввійдіть на сторінці Amazon.
2. **Підключіть Spotify**.
3. *Syncs → New sync*: джерело — *Amazon Music* і плейлист, ціль — *Spotify* і *create a new playlist* (або навпаки). Багато плейлистів одразу: *Tools → Transfer many playlists*.
4. Перегляньте **попередній перегляд**, запустіть і відкрийте **review** (торкніться статусу на картці синхронізації, наприклад *Not found: 3*), щоб побачити, що потребує вибору.

## Корисно знати

- Trackhop звертається до Amazon Music через інтерфейс його вебпрогравача, а він неофіційний: сьогодні це працює, а після змін у програвачі може знадобитися оновлення.
- Це працює лише на телефоні: [Trackhop Desktop](desktop) і [Docker](docker) в Amazon Music не входять.
- Amazon Music не дає ISRC (код запису), тому найважливіші назва, виконавець і тривалість. Сумнівний збіг може бути доданий, і потім його видно в review.
- До Amazon Music переносяться й вподобані пісні, збережені альбоми та виконавці: дивіться [зі Spotify до Amazon Music](perenesennya-spotify-v-amazon-music).

[Початок роботи](pochatok-roboty) · [Усунення несправностей](usunennya-nespravnostey) · [Усі сторінки посібника](./)

{% include related-transfers.html %}
