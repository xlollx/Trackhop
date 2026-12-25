---
title: "Memindahkan playlist Spotify ke TIDAL, gratis"
description: "Pindahkan playlist, lagu yang disukai, album, dan artis Spotify ke TIDAL, gratis tanpa batas lagu, dan jaga tetap sinkron. Android, komputer, atau Docker."
lang: id
i18n: spotify-tidal
faq: transfer
questions:
  - q: "Bisakah saya memindahkan koleksi Spotify ke TIDAL tanpa paket berbayar?"
    a: "Dengan Trackhop, bisa: tidak ada paket berbayar dan tidak ada batas jumlah lagu. Yang Anda butuhkan adalah akun di kedua layanan dan kunci developer TIDAL gratis, yang pembuatannya dibantu oleh aplikasi."
  - q: "Apakah lagu yang disukai di Spotify menjadi lagu yang disukai di TIDAL?"
    a: "Ya, jika Liked songs menjadi sumber sekaligus tujuan: lagu masuk ke My Collection › Tracks, bukan ke playlist biasa. Album tersimpan dan artis yang diikuti juga punya tempatnya sendiri di koleksi. Di aplikasi Android, Transfer many playlists memilih tujuan ini sendiri, kecuali jika Anda sudah punya sinkronisasi untuknya ke TIDAL: sinkronisasi itu tetap memakai tujuannya."
  - q: "Apakah bisa dengan akun Spotify gratis?"
    a: "Di aplikasi Android bisa: versi GitHub atau F-Droid langsung, versi Google Play atau AppGallery dengan tambahan aplikasi gratis Trackhop Bridge. Desktop dan Docker memerlukan kunci developer Spotify Anda sendiri, yang hanya diberikan Spotify kepada akun Premium."
---

# Memindahkan playlist dan lagu yang disukai dari Spotify ke TIDAL

Trackhop menyalin **playlist, lagu yang disukai, album tersimpan, dan artis yang diikuti** dari Spotify ke TIDAL, tanpa batas jumlah lagu. Anda bisa berhenti di situ, atau membiarkannya berjalan sesuai jadwal: selama Anda memakai kedua layanan, lagu yang Anda tambahkan di Spotify terus sampai di TIDAL. Gratis, bersifat sumber terbuka, dan tanpa akun Trackhop.

## Yang Anda butuhkan

- Trackhop dalam versi yang cocok untuk Anda (lihat tabel).
- Akun TIDAL dan **kunci developer TIDAL gratis**. Aplikasi membuka halaman yang tepat dan menampilkan setiap langkahnya; Anda hanya menyalin kembali satu kode.
- Akun Spotify.

| Versi | Spotify | TIDAL |
|---|---|---|
| Android, dari [GitHub](https://github.com/xlollx/Trackhop/releases/latest) atau [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Login di halaman Spotify: tanpa kunci, akun gratis juga bisa | Kunci gratis Anda sendiri |
| Android, dari Google Play atau AppGallery | Dengan [Trackhop Bridge](versi-google-play) gratis: login di halaman Spotify, tanpa kunci. Tanpa Bridge: kunci Spotify Anda sendiri, dari akun Premium | Kunci gratis Anda sendiri |
| [Desktop](desktop) (Windows, macOS, Linux) dan [Docker](docker) | Kunci Spotify Anda sendiri, dari akun Premium | Kunci gratis Anda sendiri |

Dengan kunci sendiri, Spotify hanya menampilkan kepada Trackhop playlist yang Anda buat atau kerjakan bersama. Untuk playlist lain, salin dulu lagunya ke playlist Anda sendiri.

Login tanpa kunci berjalan lewat pemutar web Spotify, bukan antarmuka resminya: bisa berhenti berfungsi ketika Spotify mengubah pemutarnya. TIDAL dihubungi lewat antarmuka resminya di semua versi.

## Memindahkan semuanya sekaligus

1. **Hubungkan Spotify**: *Accounts → Add connector → Spotify*.
2. **Hubungkan TIDAL** dan ikuti langkah pembuatan kunci. Centang semua izin (scopes) yang disebutkan aplikasi: di kunci baru TIDAL mematikannya, dan tanpanya TIDAL menolak akses ke playlist atau koleksi.
3. Buka *Tools → Transfer many playlists*, dengan Spotify di satu sisi dan TIDAL di sisi lain. Centang playlist yang Anda inginkan, serta *Liked songs*, *Saved albums*, dan *Followed artists* di bagian atas daftar.
4. Mulai. Playlist disalin satu per satu, masing-masing ke playlist TIDAL baru dengan nama yang sama. Lagu yang disukai, album, dan artis masuk ke tempatnya masing-masing di koleksi TIDAL Anda. Yang sudah Anda sinkronkan ke TIDAL memakai kembali sinkronisasi itu, dengan setelan dan tujuannya sendiri: jika lagu yang disukai sudah masuk ke playlist biasa di sana, lagu itu tetap masuk ke sana.
5. Buka **review** (ketuk status di kartu sinkronisasi, misalnya *Not found: 3*, atau tautan *Review* di Desktop dan Docker). Lagu yang tidak ada di TIDAL, atau yang membuat Trackhop ragu, ada di sana beserta saran. Pilihan Anda diingat.

*Transfer many playlists* ada di aplikasi Android. Di Desktop dan Docker, buka Spotify di *Playlists*, centang playlist-nya, pilih TIDAL di *Copy the ticked playlists to*, centang *Keep them in sync (daily)* jika ingin terus berlanjut, lalu tekan *Copy*: penyalinan langsung dimulai, tanpa pratinjau. Di sana, lagu yang disukai, album, dan artis masing-masing perlu satu sinkronisasi: di *New sync*, pilih entri yang sama di kedua sisi (*Liked songs*, *Saved albums*, atau *Followed artists*), karena formulirnya menawarkan playlist baru. Untuk satu playlist pun, buat sinkronisasi: *New sync*, Spotify sebagai sumber, TIDAL sebagai tujuan, dan playlist baru. **Pratinjau** menunjukkan apa yang akan ditambahkan sebelum ada yang ditulis.

## Menjaga Spotify dan TIDAL tetap sama

Setiap pemindahan tetap ada di daftar sinkronisasi, sehingga bisa dijalankan lagi atau diberi jadwal: setiap jam, setiap 6 jam, setiap hari, atau setiap minggu.

- Bawaannya **hanya lagu baru**: yang Anda tambahkan di Spotify ditambahkan di TIDAL.
- **Mirror removals** juga menghapus dari TIDAL apa yang sudah tidak ada di Spotify. Jika yang akan dihapus sangat banyak sekaligus, penghapusan menunggu konfirmasi Anda, kecuali *The source renews itself* aktif, pilihan untuk daylist atau Blend.
- **Two-way** menjaga dua playlist tetap sama, di sisi mana pun Anda mengubahnya ([cara kerjanya](two-way-sync), dalam bahasa Inggris).

Setelah memutuskan memakai satu layanan, hapus sinkronisasinya. Playlist di kedua sisi tetap seperti adanya.

## Cara lagu dicocokkan

Setiap rekaman punya kode, yaitu **ISRC**, dan TIDAL bisa dicari dengan kode itu. Dengan kunci Anda sendiri, Spotify memberikan kodenya dan rekaman yang sama ditemukan, jika TIDAL memilikinya. Login tanpa kunci tidak memberikan kode, jadi Trackhop mencarinya di katalog publik Deezer: tanpa akun, dan bisa dimatikan di setelan. Jika tidak ada kode, judul, artis, dan durasi yang menentukan. Kecocokan yang meragukan bisa ditambahkan, dan setelah itu tercantum di review.

## Jika Anda hanya perlu salinan kecil satu kali

TIDAL punya halaman sendiri untuk ini, `tidal.com/transfer-music`, yang dijalankan bersama TuneMyMusic. Saat kami periksa, pada Desember 2026, layanan itu gratis sampai 500 lagu. Untuk beberapa playlist pendek, itu lebih praktis daripada membuat kunci. Trackhop cocok untuk koleksi yang lebih besar, atau ketika kedua layanan harus tetap sama.

[TIDAL ke Spotify](pindah-tidal-ke-spotify) · [Lagu yang disukai](pindah-lagu-yang-disukai) · [Memulai](memulai) · [Pemecahan masalah](pemecahan-masalah) · [Semua halaman panduan](./)

{% include related-transfers.html %}
