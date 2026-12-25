---
title: Перенесення плейлистів YouTube Music до Spotify
description: Безкоштовно копіюйте плейлисти та вподобані пісні з YouTube Music у Spotify й синхронізуйте їх. Застосунок із відкритим кодом для Android, Windows, macOS, Linux і Docker — без облікового запису.
lang: uk
i18n: ytm-spotify
faq: transfer
---

# Перенесення плейлистів YouTube Music до Spotify

Trackhop переносить ваші плейлисти та вподобані пісні з YouTube Music у Spotify, а потім може
**підтримувати їх синхронізованими** — вручну або за розкладом. Застосунок безкоштовний і має
відкритий код, а обліковий запис Trackhop не потрібен: усе працює на вашому телефоні або комп’ютері.

## Що вам знадобиться

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) для Android 8.0 і новіших версій
  (також на [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), або
  [Trackhop Desktop](desktop) для Windows, macOS і Linux, або [сервер Docker](docker).
- Ваш обліковий запис Google для YouTube Music і обліковий запис Spotify.
  Безкоштовного облікового запису Spotify достатньо в застосунку для Android: з GitHub або F-Droid —
  одразу, з Google Play або AppGallery — з безкоштовним [Trackhop Bridge](google-play-version). Інакше
  потрібен власний ключ Spotify, який Spotify дає лише обліковим записам Premium.

## Покрокова інструкція

1. **Connect YouTube Music** (*Accounts → Add connector → YouTube Music*): увійдіть на сторінці Google.
2. **Connect Spotify**.
3. **Один плейлист:** *Syncs → New sync*, джерело — *YouTube Music* і потрібний плейлист (або
   *Liked songs*), призначення — *Spotify* і *create a new playlist*. **Кілька одночасно:**
   *Tools → Transfer many playlists*.
   Це є в застосунку для Android; у Desktop і Docker відкрийте сервіс у розділі *Playlists*, позначте
   плейлисти, у полі *Copy the ticked playlists to* виберіть Spotify, позначте *Keep them in sync (daily)*, якщо копіювання має тривати далі, і натисніть *Copy*: воно почнеться одразу, без попереднього перегляду.
   Для вподобаних пісень, альбомів і виконавців створіть окремі синхронізації. З власним ключем Google Trackhop читає лише плейлисти й вподобані пісні.
   *Transfer many playlists* знову використовує синхронізацію, яку плейлист уже має між цими сервісами; *New sync* створює ще одну.
4. Натисніть **Preview**, запустіть синхронізацію та перегляньте **review**: там будуть треки,
   яких немає в Spotify.

## Корисно знати

- YouTube Music поєднує пісні та відео: назва відео розпізнається як «виконавець - назва», щоб
  знайти пісню в Spotify. Якщо в Spotify є лише інша версія пісні, Trackhop може додати її.
  Сумнівні збіги після синхронізації будуть у **review**. Туди потрапляє не кожна інша версія,
  наприклад ремастер: якщо версія для вас важлива, перевірте й сам плейлист.
- Синхронізація за розкладом оновлює Spotify, коли плейлист YouTube Music поповнюється;
  **mirror removals** також видаляє зі Spotify пісні, які зникли з YouTube Music.
- У зворотному напрямку: [Зі Spotify до YouTube Music](spotify-to-youtube-music).

[Початок роботи](getting-started) · [Вирішення проблем](troubleshooting) · [Усі сторінки посібника](./)

{% include related-transfers.html %}
