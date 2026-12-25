---
title: "Автоматична синхронізація плейлистів: як це працює"
description: "Як працює синхронізація за розкладом у Trackhop: джерело й ціль, як часто вона запускається, що додає і що видаляє, та найуживаніші пари."
lang: uk
i18n: sync-playlists
---

# Автоматична синхронізація плейлистів

Скопіювати плейлист один раз легко; тримати дві копії однаковими — ось що забирає час. **Синхронізація** в Trackhop пам’ятає вихідний плейлист і ціль та оновлює ціль вручну або за розкладом: нові пісні додаються, а з **Mirror removals** видалені зникають і там.

## Що робить синхронізація

- **Джерело й ціль**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; а також вподобані пісні та збережені альбоми.
- **Розклад**: щогодини, кожні 6 годин, щодня, раз на тиждень у вибраний день або в певні дні. На телефоні, у [Trackhop Desktop](desktop) (поки комп’ютер увімкнено) або на [Docker-сервері](docker), який працює завжди. Синхронізацію, створену на телефоні, можна [передати своєму серверу](phone-and-server). (Ці три сторінки англійською.)
- **Обережна від початку**: попередній перегляд показує, що зміниться, перш ніж щось буде записано; великі видалення чекають на ваше підтвердження, якщо в синхронізації не ввімкнено *The source renews itself*; якщо прочитати все не вдалося, нічого не видаляється.
- **Коли джерело змінюється**: лише додавати нові пісні (типово), **копіювати останню версію** (разом із видаленнями) або **зберігати кожну пісню** (архів: нічого ніколи не видаляється, нове йде в кінець). Архів потрібен для плейлистів, які змінюються самі, як-от Discover Weekly, Release Radar, daylist чи чарт: для таких джерел обидва варіанти видно одразу під ними, а сторінки Desktop і Docker мають ті самі три.
- **Досить одного сервісу**: джерелом і ціллю можуть бути два плейлисти одного акаунта (Discover Weekly у власний плейлист у тому самому Spotify), а якщо сервіс у вас один, застосунок запропонує готові ідеї. Дивіться [Робота з одним сервісом](pochatok-roboty#робота-з-одним-сервісом).
- **Порядок**: за бажанням ціль зберігає порядок джерела — у Spotify, TIDAL, YouTube Music, Deezer, Jellyfin і Navidrome (крім архіву).
- **Двостороння**: один перемикач додає зворотну синхронізацію, тож те, що ви додали з одного боку, потрапляє на інший; з **Removals too** те, що ви видалили з одного боку, зникає і з іншого. Докладніше: [two-way playlist sync](two-way-sync) (англійською).
- **Упорядкована**: позначайте улюблені зіркою, давайте назви кольорам, додавайте теги, а потім шукайте й фільтруйте за ними ([як](organise-syncs), англійською). [Сповіщення](notification-channels) (англійською) в Telegram, ntfy, Discord та інших кажуть, що змінилося.

## Найуживаніші пари

- [Зі Spotify до YouTube Music](perenesennya-spotify-v-youtube-music) · [З YouTube Music до Spotify](perenesennya-youtube-music-v-spotify)
- [Зі Spotify до Apple Music](perenesennya-spotify-v-apple-music) · [З Apple Music до Spotify](perenesennya-apple-music-v-spotify)
- [Spotify і TIDAL](perenesennya-spotify-v-tidal) · [Spotify і Amazon Music](perenesennya-spotify-v-amazon-music)
- [З Deezer до Spotify](perenesennya-deezer-v-spotify) · [З TIDAL до Spotify](perenesennya-tidal-v-spotify) · [З Amazon Music до Spotify](perenesennya-amazon-music-v-spotify)
- [Перенесення вподобаних пісень](perenesennya-vpodobanykh-pisen)
- Англійською: [Spotify і Qobuz](spotify-qobuz) · [Apple Music і YouTube Music](apple-music-to-youtube-music) · [Spotify і ваш Navidrome, Jellyfin або Plex](spotify-to-navidrome-jellyfin)

Скільки це коштує (нічого) і що потрібно: [безплатна синхронізація плейлистів](bezkoshtovna-synkhronizatsiya-pleylystiv). Щось не так? [Усунення несправностей](usunennya-nespravnostey).

[Початок роботи](pochatok-roboty) · [Усі сторінки посібника](./)
