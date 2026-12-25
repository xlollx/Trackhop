---
title: "Перенесення плейлистів із TIDAL до Spotify безплатно"
description: "Перенесіть плейлисти, вподобані пісні, збережені альбоми й виконавців із TIDAL до Spotify безплатно, без обмеження кількості, і тримайте їх синхронізованими."
lang: uk
i18n: tidal-to-spotify
faq: transfer
---

# Перенесення плейлистів із TIDAL до Spotify

Trackhop переносить до Spotify ваші плейлисти TIDAL, вподобані пісні, збережені альбоми та виконавців, за якими ви стежите, а потім може **тримати все синхронізованим**. Це безплатно, з відкритим кодом, без акаунта Trackhop і без обмеження кількості пісень.

## Що вам знадобиться

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) для Android 8.0 і новіших версій (також на
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), або [Trackhop Desktop](desktop) /
  [сервер Docker](docker).
- Ваш обліковий запис TIDAL і обліковий запис Spotify.
  Безкоштовного облікового запису Spotify достатньо в застосунку для Android: з GitHub або F-Droid —
  одразу, з Google Play або AppGallery — з безкоштовним [Trackhop Bridge](versiya-z-google-play). Інакше
  потрібен власний ключ Spotify, який Spotify дає лише обліковим записам Premium.
- Безплатний ключ розробника TIDAL: застосунок відкриває потрібну сторінку й показує кожен крок.

## Покрокова інструкція

1. **Підключіть TIDAL** (*Accounts → Add connector → TIDAL*): застосунок показує кожен крок.
2. **Підключіть Spotify**.
3. *Syncs → New sync*: джерело — *TIDAL* і плейлист, ціль — *Spotify* і *Create a new playlist*. Для вподобаних пісень виберіть *Liked songs* з обох боків; збережені альбоми й виконавці мають власні синхронізації.
4. Відкрийте **Preview** і запустіть синхронізацію. Щоб побачити, чого немає у Spotify, торкніться статусу на картці синхронізації, наприклад *Not found: 3*; у Desktop і Docker на картці є посилання *Review*.

**Багато плейлистів одразу**: у застосунку для Android — *Tools → Transfer many playlists*. У Desktop і Docker відкрийте TIDAL у *Playlists*, позначте плейлисти, у *Copy the ticked playlists to* виберіть Spotify, позначте *Keep them in sync (daily)*, якщо копіювання має тривати далі, і натисніть *Copy*: воно почнеться одразу, без попереднього перегляду.

## Корисно знати

- Якщо у вас є власний ключ Spotify, пісні шукаються за ISRC, кодом запису, який дає TIDAL: якщо Spotify має цей запис, знайдеться саме він. Вхід без ключа не вміє шукати за цим кодом, тож вирішують назва, виконавець і тривалість.
- У зворотний бік: [зі Spotify до TIDAL](perenesennya-spotify-v-tidal).

[Початок роботи](pochatok-roboty) · [Усунення несправностей](usunennya-nespravnostey) · [Усі сторінки посібника](./)

{% include related-transfers.html %}
