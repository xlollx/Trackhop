---
title: Перенесення плейлистів Spotify в Apple Music
description: Переносіть плейлисти та вподобані пісні зі Spotify в Apple Music безкоштовно й синхронізуйте їх за допомогою застосунку для Android з відкритим кодом. Без облікового запису та обмежень — Mac не потрібен.
lang: uk
i18n: spotify-apple
faq: transfer
---

# Перенесення плейлистів Spotify в Apple Music

Переходите на Apple Music чи користуєтеся обома сервісами? Trackhop копіює ваші плейлисти та
вподобані пісні зі Spotify в Apple Music, а за бажанням **синхронізує їх і надалі**. Застосунок
працює на телефоні з Android: він безкоштовний, має відкритий код, не потребує облікового запису
Trackhop і не обмежує кількість треків.

## Що знадобиться

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) для Android 8.0 або новішої версії
  (також доступний на [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)).
- Підписка Apple Music і обліковий запис Spotify.
  Безкоштовного облікового запису Spotify достатньо в застосунку для Android: з GitHub або F-Droid —
  одразу, з Google Play або AppGallery — з безкоштовним [Trackhop Bridge](google-play-version). Інакше
  потрібен власний ключ Spotify, який Spotify дає лише обліковим записам Premium. Із власним ключем
  застосунок читає лише плейлисти, які створили ви або над якими працюєте спільно з іншими.

## Покрокова інструкція

1. **Підключіть Spotify** (*Accounts → Add connector → Spotify*).
2. **Підключіть Apple Music**: увійдіть за допомогою Apple ID на офіційній сторінці Apple всередині
   застосунку.
3. **Один плейлист:** виберіть *Syncs → New sync*, як джерело — *Spotify* і плейлист (або
   *Liked songs*), як призначення — *Apple Music* і *create a new playlist*. **Кілька одразу:**
   *Tools → Transfer many playlists*.
4. **Перевірте попередній перегляд**, запустіть синхронізацію та перегляньте **review**, щоб зробити
   вибір для треків, які цього потребують.

## Варто знати

- Треки зіставляються за ISRC-кодом запису, якщо цей код є в Apple Music, а потім — за назвою,
  виконавцем і тривалістю. Сумнівний збіг теж може бути доданий: потім він з’явиться в review, як
  і треки, яких не знайдено, із запропонованими варіантами.
- Якщо ви ввійшли через Apple ID, синхронізація з Apple Music також видаляє пісні, яких більше немає
  в плейлисті Spotify. З токеном розробника це неможливо: API Apple дозволяє застосункам додавати
  пісні до плейлиста, але не видаляти їх. Тому синхронізація додає нові пісні та повідомляє у звіті
  про ті, які зникли з плейлиста Spotify.
- На комп’ютері [Trackhop Desktop](desktop) і [Docker](docker) входять до Apple Music [через браузер](desktop#sign-in-with-the-browser), у попередній версії.

[Початок роботи](getting-started) · [З Apple Music у Spotify](apple-music-to-spotify) · [Усі сторінки посібника](./)

{% include related-transfers.html %}
