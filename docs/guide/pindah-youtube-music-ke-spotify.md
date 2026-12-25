---
title: Pindahkan playlist YouTube Music ke Spotify
description: Salin playlist dan lagu yang disukai dari YouTube Music ke Spotify secara gratis, serta jaga keduanya tetap sinkron. Bersumber terbuka, tersedia di Android, Windows, macOS, Linux, dan Docker, tanpa akun Trackhop.
lang: id
i18n: ytm-spotify
faq: transfer
---

# Pindahkan playlist YouTube Music ke Spotify

Trackhop memindahkan playlist dan lagu yang disukai dari YouTube Music ke Spotify, serta dapat **menjaga keduanya tetap sinkron**
setelahnya, baik secara manual maupun sesuai jadwal. Gratis dan bersumber terbuka, tanpa akun Trackhop: semuanya
berjalan di ponsel atau komputer Anda.

## Yang Anda butuhkan

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) di Android 8.0 atau yang lebih baru (juga di
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), atau [Trackhop Desktop](desktop) untuk
  Windows, macOS, dan Linux, atau [server Docker](docker).
- Akun Google Anda untuk YouTube Music dan akun Spotify.
  Akun Spotify gratis sudah cukup di aplikasi Android: versi GitHub atau F-Droid langsung bisa, versi
  Google Play atau AppGallery dengan tambahan [Trackhop Bridge](google-play-version) yang gratis. Selain
  itu, Anda memerlukan kunci Spotify sendiri, yang hanya diberikan Spotify kepada akun Premium.

## Langkah demi langkah

1. **Hubungkan YouTube Music** (*Accounts → Add connector → YouTube Music*): masuk di halaman Google.
2. **Hubungkan Spotify**.
3. **Satu playlist:** *Syncs → New sync*, pilih sumber *YouTube Music* dan playlist (atau *Liked songs*),
   lalu target *Spotify* dan *create a new playlist*. **Banyak sekaligus:** *Tools → Transfer many
   playlists*.
   Fitur ini ada di aplikasi Android; di Desktop dan Docker, buka layanannya di *Playlists*, centang
   playlist-nya, pilih Spotify di *Copy the ticked playlists to*, centang *Keep them in sync (daily)* jika ingin terus berlanjut, lalu tekan *Copy*: penyalinan langsung dimulai, tanpa pratinjau.
   Lagu yang disukai, album, dan artis masing-masing memerlukan sinkronisasi sendiri. Dengan kunci Google Anda sendiri, Trackhop hanya membaca playlist dan lagu yang disukai.
   *Transfer many playlists* memakai lagi sinkronisasi yang sudah dimiliki playlist antara kedua layanan ini; *New sync* membuat satu lagi.
4. **Preview**, jalankan, lalu periksa **review** untuk menemukan lagu yang tidak tersedia di Spotify.

## Perlu diketahui

- YouTube Music memuat lagu dan video sekaligus: judul video dibaca sebagai "artis - judul" untuk mencari
  lagu di Spotify. Jika Spotify hanya punya versi lain dari sebuah lagu, Trackhop bisa menambahkannya.
  Hasil yang meragukan ada di **review** setelah sinkronisasi. Tidak semua versi lain muncul di sana, misalnya remaster:
  jika versinya penting bagi Anda, periksa juga playlist-nya.
- Sinkronisasi terjadwal membuat Spotify selalu diperbarui saat ada lagu baru di playlist YouTube Music; **mirror removals**
  juga menyinkronkan penghapusan lagu.
- Untuk arah sebaliknya: [Spotify ke YouTube Music](spotify-to-youtube-music).

[Memulai](getting-started) · [Pemecahan masalah](troubleshooting) · [Semua halaman panduan](./)

{% include related-transfers.html %}
