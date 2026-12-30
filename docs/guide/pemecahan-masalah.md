---
title: "Pemecahan masalah: Spotify, Apple Music, dan lainnya"
description: "Cara mengatasi error yang ditampilkan Trackhop di log, layanan demi layanan: Spotify, Apple Music, Amazon Music, YouTube Music, dan server pribadi."
lang: id
i18n: troubleshooting
---

# Pemecahan masalah

Setiap error yang muncul di aplikasi juga tercatat di *Settings → Advanced → Log*. Jika masalah Anda tidak ada di sini, lihat [Melaporkan masalah](melaporkan-masalah).

## Spotify

**"Spotify refused the request (Forbidden)" dengan kunci Anda sendiri.** Sejak Februari 2026, aplikasi dalam *Development Mode* Spotify hanya bisa membaca playlist yang dibuat oleh akun yang terhubung atau yang dikerjakan bersama akun itu: bukan milik orang lain, dan bukan buatan Spotify sendiri (Discover Weekly, Release Radar, playlist editorial). Playlist dan lagu yang Anda sukai tetap berfungsi. Aplikasi seperti ini juga hanya melayani akun yang terdaftar di *User Management* pada developer.spotify.com. Untuk playlist orang lain, salin lagunya ke playlist Anda sendiri di Spotify lalu sinkronkan playlist itu, atau gunakan jalur cepat (*Spotify (web)*), yang bisa membaca playlist apa pun yang dapat dibuka akun Anda.

**"Spotify did not hand out a token".** Sesi web perlu login ulang: *Accounts → Spotify (web) → Disconnect*, lalu hubungkan lagi.

## Apple Music

**"The library needs an active Apple Music subscription".** Apple hanya mengizinkan pelanggan membaca dan mengubah perpustakaan. Tanpa langganan, Apple Music tidak bisa menjadi sumber maupun tujuan.

**Lagu tidak terhapus dari Apple Music.** Dengan token developer, Trackhop memakai API Apple, yang tidak bisa menghapus lagu dari playlist: sinkronisasi dengan mirror removals ke Apple Music hanya menambahkan, dan laporannya menyebutkan hal itu. Hubungkan Apple Music dengan login Apple ID, maka penghapusan akan berfungsi.

## Amazon Music

**"The Amazon session has expired" atau "served the player to a signed-out visitor".** Sesi Amazon sudah berakhir: *Accounts → Amazon Music → Disconnect*, lalu hubungkan lagi. Jika layar login tidak menutup sendiri, ketuk *Done*.

**"Amazon Music updated its web player (… is no longer known)".** Amazon mengubah pemutarnya, sehingga konektor perlu diperbarui. Lihat [Amazon Music capture](amazon-music-capture) (dalam bahasa Inggris) dan laporkan kepada kami.

**Playlist Amazon tidak bisa dijadikan publik atau pribadi dari Trackhop.** Ubah di Amazon Music. Mengganti nama bisa dilakukan: dengan aplikasi dari GitHub atau F-Droid, atau dengan Trackhop Bridge 1.11.0 atau yang lebih baru.

## YouTube Music

**Jeda panjang saat sinkronisasi pertama yang besar.** Setelah banyak pencarian, Google memperlambat alamat asalnya; aplikasi menunggu selama yang diminta lalu melanjutkan. Sinkronisasi pertama seribu lagu bisa memakan waktu satu atau dua jam; berikutnya hanya mencari yang baru.

**Jalur resmi: "Access blocked: Trackhop has not completed the Google verification process".** Dengan kunci Google Anda sendiri, alamat Gmail Anda harus terdaftar sebagai **pengguna uji** pada kunci itu (Google Auth Platform › Audience › Test users), dan Anda harus login dengan akun yang sama. Error ini dan semua error Google lainnya (redirect_uri_mismatch, invalid_client, keluar setiap minggu…), beserta solusinya: [YouTube Music dengan kunci Google Anda sendiri](youtube-google-key) (dalam bahasa Inggris).

**Jalur resmi: "quota exceeded".** YouTube Data API mengizinkan sekitar 100 pencarian per hari untuk setiap kunci. Untuk playlist besar, gunakan jalur cepat.

## Server pribadi {#personal-servers}

**Ampache: "Ampache refused the password".** Trackhop terhubung ke Ampache lewat API Subsonic-nya, dengan *Subsonic / Navidrome*. Ampache memeriksa login ini dengan **kata sandi Subsonic** yang terpisah, bukan kata sandi yang Anda pakai di halaman webnya. Di Ampache buka *Preferences → Account*, tetapkan *Subsonic Password* (atau salin *API key* Anda), simpan, lalu masukkan itu di Trackhop sebagai kata sandi. Nama pengguna tetap sama.

**Plex: ke mana playlist baru disimpan?** Sinkronisasi yang "membuat playlist baru" membuat playlist musik di server, seperti aplikasi Plex sendiri; playlist itu muncul di *Playlists* di Plex.

## Login web tidak terhubung

Jalur cepat login di halaman layanan itu sendiri. Jika halaman mengingat akun lama (sering kali akun yang login dengan Google) dan konektor tetap tidak terhubung, gunakan *⋮ → Start over* pada konektor: Trackhop akan keluar dan melupakan apa yang disimpannya dari situs itu. Setelah itu hubungkan lagi. Akun Anda di layanan tersebut tidak diubah. Jika tetap tidak terhubung, [laporkan](melaporkan-masalah) dari *Settings → Advanced → Log*: laporannya menunjukkan sampai di mana proses login berjalan.

## Sinkronisasi terjadwal tidak berjalan

Beberapa ponsel (Samsung, Xiaomi, Huawei, Oppo) menghentikan aplikasi di latar belakang. Buka *Settings → Syncing → Scheduled syncs not running? → Open battery settings* dan kecualikan Trackhop dari pengoptimalan baterai. Sinkronisasi terjadwal yang dihentikan sistem akan dilanjutkan sendiri ("paused by the system … will resume" di log itu normal).

**Apakah sinkronisasi di latar belakang stabil?** Sinkronisasi terjadwal berjalan walaupun aplikasi ditutup, dan aktif lagi setelah ponsel dinyalakan ulang. Android yang menentukan waktu persisnya: sinkronisasi bisa mulai terlambat beberapa menit, dan lebih lama lagi saat penghemat baterai aktif. Halaman *Syncs* menunjukkan kapan setiap sinkronisasi terakhir berjalan dan kapan berikutnya. Jika Anda ingin jam yang tetap, siang dan malam, jalankan di komputer yang selalu menyala, dengan [Docker](docker) atau [Trackhop Desktop](desktop).

## Sinkronisasi ingin menghapus banyak lagu

Dengan *Mirror removals* aktif, penghapusan yang melebihi 10 lagu dan lebih dari seperempat isi tujuan akan ditahan, sementara lagu baru tetap ditambahkan: status sinkronisasinya menjadi *Removals on hold*. Dalam sinkronisasi *Two-way*, dua lagu sudah cukup jika itu seperempat dari lagu yang sama di kedua sisi. Ketuk status itu untuk membuka **pratinjau**: jika sumbernya memang kehilangan lagu-lagu itu, centang *Remove these … tracks from the target* (untuk lagu yang disukai, *Unlike these … songs*) dan jalankan dari sana; jika tidak, layanan memberikan daftar yang tidak lengkap dan tidak ada yang perlu dihapus. Hanya sinkronisasi satu arah dengan *The source renews itself* aktif yang menghapus sebanyak itu tanpa bertanya. Duplikat di tujuan (lagu yang sama dua kali, dalam dua versi) juga muncul di sini. Jika layanan itu sendiri menghitung lebih banyak lagu daripada yang diberikannya, sinkronisasi bisa berhenti tanpa mengubah apa pun, dan memberitahukannya.

Sinkronisasi dengan **Keep every track (archive)** tidak pernah menghapus apa pun, jadi tidak ada penghapusan yang ditahan: tujuannya hanya bertambah.

## Tautan yang ditempel tidak dikenali

Gunakan tautan berbagi playlist (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, tautan pendek Spotify juga bisa). Tautan album dan artis bukan playlist.

## Jeda dan berhenti tidak langsung bekerja

Keduanya bekerja di antara dua langkah. Selama satu langkah panjang berjalan (membaca playlist besar, menyalakan pemutar web), kartu memberi tahu bahwa itu terjadi setelah langkah saat ini.

[Memulai](memulai) · [Menjaga playlist tetap tersinkronisasi](sinkronisasi-playlist) · [Semua halaman panduan](./)
