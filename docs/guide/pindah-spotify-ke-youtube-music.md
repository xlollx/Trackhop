---
title: Sinkronkan playlist Spotify ke YouTube Music
description: Salin playlist Spotify ke YouTube Music dan jaga agar tetap sinkron secara otomatis, gratis dan open source, di ponsel Android Anda. Tanpa akun, tanpa server.
lang: id
i18n: spotify-ytm
faq: transfer
---

# Sinkronkan playlist Spotify ke YouTube Music

Trackhop menyalin playlist Spotify (atau lagu yang Anda sukai) ke YouTube Music, lalu **menjaganya tetap
sinkron**: tambahkan lagu di Spotify dan lagu itu akan muncul di YouTube Music pada proses berikutnya, baik dijalankan secara manual maupun
sesuai jadwal. Aplikasi ini gratis, open source, dan berjalan di ponsel Android Anda: tanpa akun, tanpa langganan, tanpa
situs web yang dapat melihat playlist Anda.

## Yang Anda butuhkan

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) di ponsel Android (8.0 atau lebih baru),
  dari F-Droid, Obtainium, atau GitHub. Tidak punya ponsel? [Trackhop Desktop](desktop) juga bisa digunakan di Windows, macOS,
  dan Linux.
- Akun Spotify dan YouTube Music Anda.
  Akun Spotify gratis sudah cukup di aplikasi Android: versi GitHub atau F-Droid langsung bisa, versi
  Google Play atau AppGallery dengan tambahan [Trackhop Bridge](google-play-version) yang gratis. Selain
  itu, Anda memerlukan kunci Spotify sendiri, yang hanya diberikan Spotify kepada akun Premium.

## Langkah demi langkah

1. **Hubungkan Spotify.** *Accounts → Add connector → Spotify.* Cara cepat akan mengarahkan Anda untuk masuk melalui
   halaman Spotify, tanpa perlu membuat apa pun; cara resmi menggunakan kunci developer gratis atas nama Anda sendiri,
   dan aplikasi akan memandu Anda.
2. **Hubungkan YouTube Music** dengan cara yang sama. Cara cepat tidak memiliki batas harian; cara resmi
   (API YouTube, dengan [kunci Google gratis Anda sendiri](youtube-google-key)) memungkinkan sekitar 200 lagu ditambahkan
   per hari. Jika playlist Anda lebih besar, prosesnya akan berlanjut secara otomatis keesokan harinya.
3. **Buat sinkronisasi.** *Syncs → New sync*: sumber *Spotify*, playlist (atau *Liked songs*);
   target *YouTube Music*, *create a new playlist*. Kosongkan nama agar nama playlist Spotify tetap digunakan.
4. **Buka pratinjau.** Pratinjau ini menampilkan apa yang akan ditambahkan sebelum ada perubahan apa pun.
5. **Jalankan sinkronisasi**, lalu pilih jadwal (setiap jam, setiap 6 jam, harian, atau mingguan) agar keduanya tetap
   sinkron.

## Tips

- **Mirror removals** juga menghapus dari YouTube Music lagu yang Anda hapus di Spotify. Jika suatu proses akan
  menghapus sebagian besar playlist, proses itu akan berhenti dan meminta konfirmasi terlebih dahulu.
- **Keep the source order** mengurutkan playlist YouTube Music mengikuti urutan di Spotify setelah lagu ditambahkan.
- Playlist YouTube Music **juga muncul di aplikasi YouTube**. Itu wajar: playlistnya sama, jadi jika Anda menghapusnya
  di sana, playlist itu juga hilang dari YouTube Music. Playlist yang dibuat Trackhop hanya bisa Anda lihat sendiri.
- Jika Trackhop tidak dapat menemukan lagu dengan pasti, lagu tersebut akan masuk ke **review**: pilih salah satu saran atau
  tempelkan tautan, dan pilihan tersebut akan diingat untuk proses berikutnya.
- Video musik, versi live, dan remaster: fitur pencocokan membandingkan judul, artis, dan durasi, serta
  mengutamakan audio resmi.
- Dengan kunci developer Spotify, Spotify hanya mengizinkan aplikasi membaca playlist yang **Anda** buat atau
  yang Anda kelola bersama orang lain. Untuk playlist buatan orang lain, gunakan cara cepat, atau salin dulu lagu-lagunya ke
  salah satu playlist milik Anda.

## Sebaliknya

Langkah yang sama juga berlaku dari YouTube Music ke Spotify, atau dua arah sekaligus: sinkronisasi **two-way** menjaga
kedua playlist tetap sama, di sisi mana pun Anda melakukan perubahan.

[Memulai](getting-started) · [Pemecahan masalah](troubleshooting) · [Semua halaman panduan](./)

{% include related-transfers.html %}
