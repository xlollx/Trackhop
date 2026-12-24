---
title: Pindahkan playlist Apple Music ke Spotify
description: Pindahkan playlist dan koleksi Apple Music Anda ke Spotify, atau tetap sinkronkan keduanya, dengan aplikasi Android sumber terbuka gratis. Tidak perlu Mac atau iPhone.
lang: id
i18n: apple-spotify
faq: transfer
---

# Pindahkan playlist Apple Music ke Spotify

Meninggalkan Apple Music, atau menggunakan keduanya? Trackhop memindahkan playlist Apple Music Anda ke Spotify dan, jika Anda
mau, **menjaga keduanya tetap sinkron** setelahnya. Aplikasi ini berjalan di ponsel Android: tidak perlu Mac, iPhone, atau layanan
transfer berbayar. (Login Apple Music dilakukan melalui halaman web di dalam aplikasi, jadi fitur ini hanya tersedia di ponsel: Trackhop
Desktop dan Docker tidak dapat mengakses Apple Music.)

## Yang Anda perlukan

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) di Android 8.0 atau yang lebih baru.
- Langganan Apple Music dan akun Spotify Anda.
  Akun Spotify gratis sudah cukup di aplikasi Android: versi GitHub atau F-Droid langsung bisa, versi
  Google Play atau AppGallery dengan tambahan [Trackhop Bridge](google-play-version) yang gratis. Selain
  itu, Anda memerlukan kunci Spotify sendiri, yang hanya diberikan Spotify kepada akun Premium.

## Langkah demi langkah

1. **Hubungkan Apple Music.** *Accounts → Add connector → Apple Music.* Cara cepat ini akan mengarahkan Anda login
   dengan Apple ID di halaman resmi Apple; tidak ada pengaturan lain yang perlu dilakukan.
2. **Hubungkan Spotify**, melalui cara cepat atau dengan kunci developer gratis milik Anda sendiri.
3. **Satu playlist:** *Syncs → New sync*, pilih sumber *Apple Music* beserta playlist-nya, target *Spotify*, lalu
   *create a new playlist*. **Banyak sekaligus:** *Tools → Transfer many playlists* mengirim seluruh
   pilihan dalam satu proses.
4. **Periksa pratinjau**, jalankan, lalu lihat **review** untuk beberapa lagu yang perlu Anda pilih.

## Perlu diketahui

- Pencocokan menggunakan kode ISRC rekaman jika tersedia di kedua layanan, sehingga sebagian besar lagu dapat dicocokkan dengan tepat;
  sisanya dicocokkan berdasarkan judul, artis, dan durasi.
- **library** Anda (lagu yang ditambahkan ke Apple Music, tetapi tidak masuk ke playlist) juga bisa menjadi sumber, begitu pula
  album yang Anda simpan.
- Biarkan sinkronisasi terjadwal tetap aktif, dan lagu baru yang Anda tambahkan di Apple Music akan otomatis ditambahkan ke Spotify.

## Arah lainnya

Spotify ke Apple Music juga bekerja dengan cara yang sama, begitu pula YouTube Music, TIDAL, Deezer, Amazon Music, serta
server Navidrome, Jellyfin, atau Plex milik Anda: dari sumber mana pun ke target mana pun.

[Memulai](getting-started) · [Pemecahan masalah](troubleshooting) · [Semua halaman panduan](./)

{% include related-transfers.html %}
