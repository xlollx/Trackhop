---
title: Перенесення плейлистів Deezer у Spotify
description: Безкоштовно переносіть плейлисти та вподобані треки з Deezer у Spotify й підтримуйте їх синхронізованими. Застосунок із відкритим кодом для Android, Windows, macOS, Linux і Docker.
lang: uk
i18n: deezer-spotify
faq: transfer
---

# Перенесення плейлистів Deezer у Spotify

Trackhop копіює ваші плейлисти Deezer та вподобані треки в Spotify і може **підтримувати їх синхронізованими**.
Застосунок безкоштовний і має відкритий код, обліковий запис Trackhop не потрібен, а кількість треків необмежена.

## Що вам знадобиться

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) для Android 8.0 і новіших версій (також на
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), або [Trackhop Desktop](desktop) /
  [сервер Docker](docker).
- Ваш обліковий запис Deezer і обліковий запис Spotify.
  Безкоштовного облікового запису Spotify достатньо в застосунку для Android: з GitHub або F-Droid —
  одразу, з Google Play або AppGallery — з безкоштовним [Trackhop Bridge](google-play-version). Інакше
  потрібен власний ключ Spotify, який Spotify дає лише обліковим записам Premium.

## Покрокова інструкція

1. **Connect Deezer** (*Accounts → Add connector → Deezer*) та увійдіть на сторінці Deezer. У Trackhop немає власного застосунку Deezer, тому офіційний вхід через Deezer недоступний новим користувачам (пояснення — у розділі *Why is there no Deezer?* у застосунку); цей спосіб доступний у версіях із GitHub і F-Droid, а також у Desktop і Docker.
2. **Connect Spotify**.
3. *Syncs → New sync*: джерело — *Deezer* і плейлист, ціль — *Spotify* і *Create a new playlist*. Для вподобаних пісень виберіть *Liked songs* з обох боків. Збережені альбоми й виконавці переносяться лише через офіційний API Deezer (див. нижче), а не з цим входом.
4. Відкрийте **Preview** і запустіть синхронізацію. Щоб побачити, чого немає у Spotify, торкніться статусу на картці синхронізації, наприклад *Not found: 3*; у Desktop і Docker на картці є посилання *Review*.

**Багато плейлистів одразу**: у застосунку для Android — *Tools → Transfer many playlists*. У Desktop і Docker відкрийте Deezer у *Playlists*, позначте плейлисти, у *Copy the ticked playlists to* виберіть Spotify, позначте *Keep them in sync (daily)*, якщо копіювання має тривати далі, і натисніть *Copy*: воно почнеться одразу, без попереднього перегляду.

## Корисно знати

- У Deezer Family виберіть профіль, плейлисти якого хочете перенести (застосунок запитає про це після
  входу; пізніше це можна зробити в *Accounts → ⋮ → Deezer profile*).
- Через офіційний API Deezer (лише для тих, у кого вже є ID застосунку: у Trackhop свого немає, а Deezer більше не
  видає нові) плейлисти не містять коду ISRC, тому треки зіставляються за назвою,
  виконавцем, альбомом і тривалістю; швидкий вхід зчитує й ISRC. Сумнівний збіг може бути
  доданий: потім він з’явиться в **review**, загляньте туди.
- Публічний плейлист Deezer можна синхронізувати лише за посиланням, без входу в обліковий запис Deezer.
- Так само можна переносити музику до YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin і
  Plex.

[Початок роботи](getting-started) · [Вирішення проблем](troubleshooting) · [Усі сторінки посібника](./)

{% include related-transfers.html %}
