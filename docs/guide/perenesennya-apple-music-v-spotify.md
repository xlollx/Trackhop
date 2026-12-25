---
title: Перенесення плейлистів Apple Music у Spotify
description: Перенесіть свої плейлисти та бібліотеку Apple Music у Spotify або синхронізуйте їх за допомогою безкоштовного застосунку з відкритим кодом для Android. Mac і iPhone не потрібні.
lang: uk
i18n: apple-spotify
faq: transfer
---

# Перенесення плейлистів Apple Music у Spotify

Вирішили відмовитися від Apple Music чи користуватися обома сервісами? Trackhop переносить ваші плейлисти Apple Music у Spotify і за бажанням
**синхронізує їх надалі**. Він працює на телефоні з Android: не потрібні ні Mac, ні iPhone, ні платний сервіс перенесення. На комп’ютері Trackhop Desktop і Docker входять до Apple Music [через браузер](desktop#sign-in-with-the-browser), у попередній версії.

## Що вам знадобиться

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) для Android 8.0 або новішої версії.
- Підписка Apple Music і обліковий запис Spotify.
  Безкоштовного облікового запису Spotify достатньо в застосунку для Android: з GitHub або F-Droid —
  одразу, з Google Play або AppGallery — з безкоштовним [Trackhop Bridge](google-play-version). Інакше
  потрібен власний ключ Spotify, який Spotify дає лише обліковим записам Premium.

## Крок за кроком

1. **Підключіть Apple Music.** *Accounts → Add connector → Apple Music.* Швидкий спосіб — увійти зі своїм Apple ID
   на сторінці Apple; більше нічого налаштовувати не потрібно.
2. **Підключіть Spotify** швидким способом або за допомогою власного безкоштовного ключа розробника.
3. **Один плейлист:** виберіть *Syncs → New sync*, як джерело — *Apple Music* і потрібний плейлист, як ціль — *Spotify* і
   *create a new playlist*. **Кілька одразу:** *Tools → Transfer many playlists* перенесе всі вибрані плейлисти за один раз.
4. **Перевірте попередній перегляд**, запустіть процес і в **review** виберіть потрібні варіанти для кількох треків, де це потрібно.

## Варто знати

- Для зіставлення використовується ISRC-код запису, якщо він є в обох сервісах, тож більшість треків мають точні відповідники;
  решта зіставляється за назвою, виконавцями та тривалістю.
- Ваша **library** (пісні, додані до Apple Music, які не входять до плейлистів) теж може бути джерелом, як і збережені альбоми.
- Якщо синхронізація працює за розкладом, нові пісні, які ви додаєте в Apple Music, автоматично потраплятимуть до Spotify.

## Інші напрямки

Перенесення зі Spotify до Apple Music працює так само, як і з YouTube Music, TIDAL, Deezer, Amazon Music чи вашим власним сервером
Navidrome, Jellyfin або Plex: будь-яке джерело — будь-яка ціль.

[Початок роботи](getting-started) · [Вирішення проблем](troubleshooting) · [Усі сторінки посібника](./)

{% include related-transfers.html %}
