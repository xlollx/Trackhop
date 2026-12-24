---
title: "Memindahkan playlist TIDAL ke Spotify, gratis"
description: "Pindahkan playlist, lagu favorit, album tersimpan, dan artis yang diikuti dari TIDAL ke Spotify, gratis tanpa batas lagu, dan jaga tetap sinkron. Sumber terbuka."
lang: id
i18n: tidal-to-spotify
faq: transfer
---

# Memindahkan playlist TIDAL ke Spotify

Trackhop membawa playlist TIDAL, lagu favorit, album tersimpan, dan artis yang Anda ikuti ke Spotify, lalu bisa **menjaganya tetap sinkron**. Gratis dan bersifat sumber terbuka, tanpa akun Trackhop dan tanpa batas jumlah lagu.

## Yang Anda butuhkan

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) di Android 8.0 atau yang lebih baru (juga di
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), atau [Trackhop Desktop](desktop) /
  [server Docker](docker).
- Akun TIDAL Anda dan akun Spotify.
  Akun Spotify gratis sudah cukup di aplikasi Android: versi GitHub atau F-Droid langsung bisa, versi
  Google Play atau AppGallery dengan tambahan [Trackhop Bridge](versi-google-play) yang gratis. Selain
  itu, Anda memerlukan kunci Spotify sendiri, yang hanya diberikan Spotify kepada akun Premium.

## Langkah demi langkah

1. **Hubungkan TIDAL** (*Accounts → Add connector → TIDAL*): aplikasi menampilkan setiap langkahnya.
2. **Connect Spotify**.
3. *Syncs → New sync*: pilih *TIDAL* sebagai sumber beserta playlist (atau *Liked songs*, yaitu lagu favorit Anda), lalu *Spotify* sebagai tujuan dan
   *create a new playlist*. Untuk memindahkan banyak playlist sekaligus: *Tools → Transfer many playlists*.
   Fitur ini ada di aplikasi Android; di Desktop dan Docker, buka layanannya di *Playlists*, centang
   playlist-nya, pilih tujuannya, lalu tekan *Copy*.
4. **Preview**, jalankan sinkronisasi, lalu periksa **review** untuk lagu yang memerlukan pilihan Anda.

## Perlu diketahui

- Dengan kunci Spotify Anda sendiri, lagu dicari dengan ISRC, kode rekaman yang diberikan TIDAL: jika Spotify punya rekaman itu, rekaman itulah yang ditemukan. Login tanpa kunci tidak bisa mencari dengan kode ini, jadi judul, artis, dan durasi yang menentukan.
- Arah sebaliknya: [Spotify ke TIDAL](spotify-to-tidal) (dalam bahasa Inggris).

[Memulai](memulai) · [Pemecahan masalah](pemecahan-masalah) · [Semua halaman panduan](./)

{% include related-transfers.html %}
