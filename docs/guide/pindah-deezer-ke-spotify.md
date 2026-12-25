---
title: Pindahkan playlist Deezer ke Spotify
description: Pindahkan playlist dan lagu favorit dari Deezer ke Spotify secara gratis, lalu jaga keduanya tetap sinkron. Open source, di Android, Windows, macOS, Linux, dan Docker.
lang: id
i18n: deezer-spotify
faq: transfer
---

# Pindahkan playlist Deezer ke Spotify

Trackhop menyalin playlist dan lagu favorit Anda dari Deezer ke Spotify, serta dapat **menjaga keduanya tetap sinkron**.
Gratis dan open source, tanpa akun Trackhop, tanpa batas jumlah lagu.

## Yang Anda butuhkan

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) di Android 8.0 atau yang lebih baru (juga di
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), atau [Trackhop Desktop](desktop) /
  [server Docker](docker).
- Akun Deezer Anda dan akun Spotify.
  Akun Spotify gratis sudah cukup di aplikasi Android: versi GitHub atau F-Droid langsung bisa, versi
  Google Play atau AppGallery dengan tambahan [Trackhop Bridge](google-play-version) yang gratis. Selain
  itu, Anda memerlukan kunci Spotify sendiri, yang hanya diberikan Spotify kepada akun Premium.

## Langkah demi langkah

1. **Connect Deezer** (*Accounts → Add connector → Deezer*), lalu masuk melalui halaman Deezer. Trackhop tidak memiliki aplikasi Deezer sendiri, sehingga login resmi Deezer tidak ditawarkan kepada pengguna baru (penjelasannya ada di *Why is there no Deezer?* dalam aplikasi); metode ini tersedia di versi GitHub, F-Droid, Desktop, dan Docker.
2. **Connect Spotify**.
3. *Syncs → New sync*: sumber *Deezer* dan sebuah playlist, tujuan *Spotify* dan *Create a new playlist*. Untuk lagu favorit, pilih *Liked songs* di kedua sisi. Album tersimpan dan artis yang diikuti hanya bisa lewat API resmi Deezer (lihat di bawah), tidak dengan cara masuk ini.
4. Buka **Preview** lalu jalankan sinkronisasinya. Untuk melihat apa yang tidak ada di Spotify, ketuk status di kartu sinkronisasi, misalnya *Not found: 3*; di Desktop dan Docker, kartunya punya tautan *Review*.

**Banyak playlist sekaligus**: di aplikasi Android, *Tools → Transfer many playlists*. Di Desktop dan Docker, buka Deezer di *Playlists*, centang playlist-nya, pilih Spotify di *Copy the ticked playlists to*, centang *Keep them in sync (daily)* jika ingin terus berlanjut, lalu tekan *Copy*: penyalinan langsung dimulai, tanpa pratinjau.

## Perlu diketahui

- Pada paket Deezer Family, pilih profil dengan playlist yang Anda inginkan (aplikasi akan menanyakannya setelah
  Anda masuk; selanjutnya, buka *Accounts → ⋮ → Deezer profile*).
- Melalui API resmi Deezer (hanya bagi yang sudah memiliki ID aplikasi: Trackhop tidak memilikinya dan Deezer tidak lagi
  menerbitkan yang baru), playlist tidak menyertakan kode ISRC, sehingga lagu dicocokkan berdasarkan judul,
  artis, album, dan durasi; login cepat juga membaca ISRC. Hasil yang meragukan bisa ditambahkan:
  setelah itu tercantum di **review** untuk Anda periksa.
- Playlist Deezer publik dapat disinkronkan hanya dengan tautannya, tanpa perlu masuk ke Deezer.
- Cara yang sama juga berlaku untuk YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin, dan
  Plex.

[Memulai](getting-started) · [Pemecahan masalah](troubleshooting) · [Semua halaman panduan](./)

{% include related-transfers.html %}
