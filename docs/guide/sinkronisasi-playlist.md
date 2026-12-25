---
title: "Menjaga playlist tetap sinkron otomatis: cara kerjanya"
description: "Cara kerja sinkronisasi terjadwal di Trackhop: sumber dan tujuan, seberapa sering berjalan, apa yang ditambahkan dan dihapus, dan pasangan terpopuler."
lang: id
i18n: sync-playlists
---

# Menjaga playlist tetap tersinkronisasi, otomatis

Menyalin playlist sekali itu mudah; menjaga dua salinan tetap sama itulah bagian yang merepotkan. **Sinkronisasi** di Trackhop mengingat playlist sumber dan tujuan, lalu memperbarui tujuan secara manual atau sesuai jadwal: lagu baru ditambahkan, dan dengan **Mirror removals** lagu yang dihapus juga hilang dari sana.

## Apa yang dilakukan sinkronisasi

- **Sumber dan tujuan**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; juga lagu yang disukai dan album yang disimpan.
- **Jadwal**: setiap jam, setiap 6 jam, setiap hari, setiap minggu pada hari pilihan Anda, atau pada hari tertentu. Di ponsel, di [Trackhop Desktop](desktop) (selama komputer menyala), atau di [server Docker](docker) yang selalu aktif. Sinkronisasi yang dibuat di ponsel bisa [diserahkan ke server Anda](phone-and-server). (Ketiga halaman ini berbahasa Inggris.)
- **Hati-hati sejak awal**: pratinjau menunjukkan apa yang akan berubah sebelum ada yang ditulis; penghapusan besar menunggu konfirmasi Anda, kecuali *The source renews itself* diaktifkan di sinkronisasi itu; jika tidak semuanya bisa dibaca, tidak ada yang dihapus.
- **Saat sumber berubah**: hanya menambahkan lagu baru (bawaan), **menyalin versi terbaru** (beserta penghapusan), atau **menyimpan setiap lagu** (arsip: tidak ada yang pernah dihapus, lagu baru masuk di akhir). Arsip dibuat untuk playlist yang berubah sendiri, seperti Discover Weekly, Release Radar, daylist, atau tangga lagu: untuk sumber seperti itu, kedua pilihan muncul tepat di bawahnya, dan halaman Desktop serta Docker punya tiga pilihan yang sama.
- **Satu layanan sudah cukup**: sumber dan tujuan boleh dua playlist dari akun yang sama (Discover Weekly ke playlist Anda sendiri di Spotify yang sama), dan jika Anda hanya punya satu layanan, aplikasi menyarankan ide siap pakai. Lihat [Hanya dengan satu layanan](memulai#hanya-dengan-satu-layanan).
- **Urutan**: jika mau, tujuan mengikuti urutan sumber, di Spotify, TIDAL, YouTube Music, Deezer, Jellyfin, dan Navidrome (tidak berlaku untuk arsip).
- **Dua arah**: satu tombol menambahkan sinkronisasi kebalikannya, jadi apa yang Anda tambahkan di satu sisi sampai ke sisi lain; dengan **Removals too**, yang Anda hapus di satu sisi juga hilang dari sisi lain. Selengkapnya: [two-way playlist sync](two-way-sync) (dalam bahasa Inggris).
- **Rapi**: beri bintang pada sinkronisasi favorit, beri nama pada warna, tambahkan tag, lalu cari dan saring dengannya ([caranya](organise-syncs), dalam bahasa Inggris). [Notifikasi](notification-channels) (dalam bahasa Inggris) di Telegram, ntfy, Discord, dan lainnya memberi tahu apa yang berubah.

## Pasangan yang paling sering dipakai

- [Spotify ke YouTube Music](pindah-spotify-ke-youtube-music) · [YouTube Music ke Spotify](pindah-youtube-music-ke-spotify)
- [Spotify ke Apple Music](pindah-spotify-ke-apple-music) · [Apple Music ke Spotify](pindah-apple-music-ke-spotify)
- [Spotify dan TIDAL](pindah-spotify-ke-tidal) · [Spotify dan Amazon Music](pindah-spotify-ke-amazon-music)
- [Deezer ke Spotify](pindah-deezer-ke-spotify) · [TIDAL ke Spotify](pindah-tidal-ke-spotify) · [Amazon Music ke Spotify](pindah-amazon-music-ke-spotify)
- [Memindahkan lagu yang Anda sukai](pindah-lagu-yang-disukai)
- Dalam bahasa Inggris: [Spotify dan Qobuz](spotify-qobuz) · [Apple Music dan YouTube Music](apple-music-to-youtube-music) · [Spotify dan Navidrome, Jellyfin, atau Plex Anda](spotify-to-navidrome-jellyfin)

Berapa biayanya (gratis) dan apa yang dibutuhkan: [sinkronisasi playlist gratis](sinkron-playlist-gratis). Ada yang tidak beres? [Pemecahan masalah](pemecahan-masalah).

[Memulai](memulai) · [Semua halaman panduan](./)
