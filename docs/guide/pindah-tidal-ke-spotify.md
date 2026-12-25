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
- Kunci developer TIDAL gratis: aplikasi membuka halaman yang tepat dan menampilkan setiap langkahnya.

## Langkah demi langkah

1. **Hubungkan TIDAL** (*Accounts → Add connector → TIDAL*): aplikasi menampilkan setiap langkahnya.
2. **Hubungkan Spotify**.
3. *Syncs → New sync*: sumber *TIDAL* dan sebuah playlist, tujuan *Spotify* dan *Create a new playlist*. Untuk lagu favorit, pilih *Liked songs* di kedua sisi; album tersimpan dan artis yang diikuti masing-masing punya sinkronisasi sendiri.
4. Buka **Preview**, jalankan, lalu ketuk **Review** untuk melihat apa yang tidak ada di Spotify.

**Banyak playlist sekaligus**: di aplikasi Android, *Tools → Transfer many playlists*. Di Desktop dan Docker, buka TIDAL di *Playlists*, centang playlist-nya, pilih Spotify di *Copy the ticked playlists to*, lalu tekan *Copy*: penyalinan langsung dimulai, tanpa pratinjau. Centang juga *Keep them in sync (daily)* jika ingin terus berlanjut.

## Perlu diketahui

- Dengan kunci Spotify Anda sendiri, lagu dicari dengan ISRC, kode rekaman yang diberikan TIDAL: jika Spotify punya rekaman itu, rekaman itulah yang ditemukan. Login tanpa kunci tidak bisa mencari dengan kode ini, jadi judul, artis, dan durasi yang menentukan.
- Arah sebaliknya: [Spotify ke TIDAL](spotify-to-tidal) (dalam bahasa Inggris).

[Memulai](memulai) · [Pemecahan masalah](pemecahan-masalah) · [Semua halaman panduan](./)

{% include related-transfers.html %}
