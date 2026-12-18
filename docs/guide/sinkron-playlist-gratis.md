---
title: Sinkronisasi playlist gratis antara Spotify, YouTube Music, Apple Music, dan lainnya
description: Sinkronkan playlist secara gratis antara Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Navidrome, Jellyfin, dan Plex. Tanpa langganan, tanpa batas jumlah lagu, tanpa akun. Sumber terbuka, tersedia di Android, Windows, macOS, Linux, dan Docker.
lang: id
i18n: transfer
faq: transfer
---

# Sinkronisasi playlist gratis, tanpa syarat tersembunyi

Sebagian besar layanan sinkronisasi playlist hanya gratis sampai batas tertentu: satu playlist dalam satu waktu,
batas jumlah lagu, dan sinkronisasi otomatis yang mengharuskan langganan. Trackhop **gratis dengan semua fitur**:
setiap sinkronisasi, setiap playlist, setiap lagu, sesuai jadwal, selama Anda menggunakannya. Trackhop bersifat
sumber terbuka dan berjalan di ponsel atau komputer Anda sendiri, sehingga tidak ada biaya server yang perlu dibayar
dan tidak ada tawaran pembelian tambahan.

## Arti "gratis" di sini

- **Tanpa paket berbayar.** Tidak ada fitur yang perlu dibuka: sinkronisasi terjadwal, mirror removals, lagu yang
  disukai, playlist besar, dan semua layanan tersedia dalam aplikasi gratis yang sama.
- **Tanpa batas jumlah lagu atau playlist.** Pindahkan seluruh koleksi sekaligus, atau sinkronkan puluhan playlist.
- **Tanpa akun.** Anda tidak perlu mendaftar ke Trackhop; cukup hubungkan layanan musik yang Anda gunakan.
- **Data login Anda tetap di perangkat Anda.** Data tersebut disimpan terenkripsi, tidak pernah di server Trackhop
  (karena server itu tidak ada).
- **Tanpa iklan** di semua versi: [GitHub](https://github.com/xlollx/Trackhop/releases/latest),
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), toko aplikasi, [Trackhop Desktop](desktop),
  dan [server Docker](docker).
- **Sumber terbuka** (AGPL-3.0): siapa pun dapat membaca kodenya, membangunnya, dan memeriksa cara kerjanya.

## Yang dapat disinkronkan

- **Layanan**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, serta server Navidrome/Subsonic,
  Jellyfin, atau Plex milik Anda sendiri.
- **Konten**: playlist, lagu yang disukai dan favorit, serta album yang disimpan.
- **Frekuensi**: secara manual, setiap jam, setiap 6 jam, harian, atau mingguan. Lagu baru ditambahkan ke tujuan;
  dengan **mirror removals**, lagu yang dihapus dari sumber juga dihapus dari tujuan. Pratinjau akan ditampilkan
  sebelum sinkronisasi pertama dijalankan, dan penghapusan berskala besar menunggu konfirmasi Anda.

Pelajari lebih lanjut cara kerja sinkronisasi: [Menjaga playlist tetap tersinkronisasi](sync-playlists).

## Tempat menjalankannya

| | Cocok untuk |
|---|---|
| [Aplikasi Android](getting-started) | Sinkronisasi dari ponsel Anda, sesuai jadwal |
| [Trackhop Desktop](desktop) (Windows, macOS, Linux) | Komputer yang Anda gunakan setiap hari; sinkronisasi berjalan selama komputer menyala |
| [Server Docker](docker) | NAS, server rumahan, atau Raspberry Pi: sinkronisasi berjalan sepanjang waktu |

## Mulai dalam tiga langkah

1. Instal Trackhop ([Android](getting-started), [desktop](desktop), atau [Docker](docker)).
2. Hubungkan dua layanan melalui *Accounts → Add connector*.
3. Pilih playlist sumber dan tujuan, tentukan jadwal, lalu periksa pratinjau sebelum menjalankan sinkronisasi pertama.

## Pasangan populer

- [Spotify ke YouTube Music](spotify-to-youtube-music) · [YouTube Music ke Spotify](youtube-music-to-spotify)
- [Spotify ke Apple Music](spotify-to-apple-music) · [Apple Music ke Spotify](apple-music-to-spotify)
- [Spotify ke TIDAL](spotify-to-tidal) · [TIDAL ke Spotify](tidal-to-spotify)
- [Spotify ke Deezer](spotify-to-deezer) · [Deezer ke Spotify](deezer-to-spotify)
- [Spotify ke Amazon Music](spotify-to-amazon-music) · [Amazon Music ke Spotify](amazon-music-to-spotify)
- [Spotify ke Navidrome, Jellyfin, atau Plex](spotify-to-navidrome-jellyfin)

Beralih dari layanan berbayar? Lihat perbandingan Trackhop dengan [Soundiiz](soundiiz-alternative),
[TuneMyMusic](tunemymusic-alternative), dan [FreeYourMusic](freeyourmusic-alternative).

[Memulai](getting-started) · [Semua halaman panduan](./)
