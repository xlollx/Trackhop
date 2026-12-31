---
title: Pindahkan playlist Spotify ke Apple Music
description: Pindahkan playlist dan lagu yang disukai dari Spotify ke Apple Music secara gratis dan jaga keduanya tetap sinkron dengan aplikasi Android sumber terbuka. Tanpa akun, tanpa batas, tanpa perlu Mac.
lang: id
i18n: spotify-apple
faq: transfer
---

# Pindahkan playlist Spotify ke Apple Music

Pindah ke Apple Music, atau menggunakan keduanya? Trackhop menyalin playlist dan lagu yang disukai
dari Spotify ke Apple Music dan, jika Anda mau, **menjaga keduanya tetap sinkron** setelahnya.
Aplikasi ini berjalan di ponsel Android: gratis, sumber terbuka, tanpa akun Trackhop, dan tanpa
batas jumlah lagu.

## Yang Anda butuhkan

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) di Android 8.0 atau lebih baru
  (juga tersedia di [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)).
- Langganan Apple Music dan akun Spotify.
  Akun Spotify gratis sudah cukup di aplikasi Android: versi GitHub atau F-Droid langsung bisa, versi
  Google Play atau AppGallery dengan tambahan [Trackhop Bridge](google-play-version) yang gratis. Selain
  itu, Anda memerlukan kunci Spotify sendiri, yang hanya diberikan Spotify kepada akun Premium. Dengan kunci
  sendiri, aplikasi hanya dapat membaca playlist yang Anda buat atau yang Anda kelola bersama orang lain.

## Langkah demi langkah

1. **Hubungkan Spotify** (*Accounts → Add connector → Spotify*).
2. **Hubungkan Apple Music**: masuk dengan Apple ID Anda di halaman resmi Apple, langsung dari dalam aplikasi.
3. **Satu playlist:** *Syncs → New sync*, pilih sumber *Spotify* dan playlist (atau *Liked songs*),
   lalu tujuan *Apple Music* dan *create a new playlist*. **Banyak sekaligus:** *Tools → Transfer many
   playlists*.
4. **Periksa pratinjau**, jalankan, lalu lihat **review** untuk beberapa lagu yang kecocokannya perlu Anda pilih.

## Perlu diketahui

- Lagu dicocokkan berdasarkan kode ISRC rekaman jika tersedia di Apple Music, lalu berdasarkan judul,
  artis, dan durasi. Hasil yang meragukan juga bisa ditambahkan: setelah itu tercantum di review,
  bersama lagu yang tidak ditemukan dan saran kecocokannya.
- Dengan login Apple ID, sinkronisasi ke Apple Music juga menghapus lagu yang sudah tidak ada di
  playlist Spotify. Dengan token developer, hal ini tidak dapat dilakukan: API Apple mengizinkan
  aplikasi menambahkan lagu ke playlist, tetapi tidak menghapusnya. Jadi, sinkronisasi hanya menambahkan
  lagu baru dan melaporkannya saat ada lagu yang dihapus dari playlist Spotify.
- Di komputer, [Trackhop Desktop](desktop) dan [Docker](docker) masuk ke Apple Music [melalui browser](desktop#sign-in-with-the-browser), sebagai pratinjau.

[Memulai](getting-started) · [Apple Music ke Spotify](apple-music-to-spotify) · [Semua halaman panduan](./)

{% include related-transfers.html %}
