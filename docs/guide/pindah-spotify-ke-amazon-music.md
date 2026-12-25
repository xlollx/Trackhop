---
title: "Spotify ke Amazon Music, termasuk lagu yang disukai"
description: "Pindahkan playlist, lagu yang disukai, album, dan artis Spotify ke Amazon Music, gratis tanpa batas, dan jaga tetap sinkron. Aplikasi Android sumber terbuka."
lang: id
i18n: spotify-amazon
faq: transfer
questions:
  - q: "Bisakah lagu yang disukai di Spotify masuk ke lagu yang disukai di Amazon Music?"
    a: "Bisa, sejak Trackhop 2.4.6. Pilih Liked songs di Spotify sebagai sumber dan, di Amazon Music, playlist bergambar hati sebagai tujuan. Lagu ditandai satu per satu, jadi daftar panjang perlu waktu."
  - q: "Apakah album tersimpan dan artis yang diikuti juga pindah?"
    a: "Ya. Masing-masing punya sinkronisasi sendiri: Saved albums ke Saved albums, Followed artists ke Followed artists. Yang tidak ada di Amazon Music dicantumkan setelah selesai."
  - q: "Apakah bisa dengan Trackhop dari Google Play, atau di komputer?"
    a: "Trackhop dari Google Play atau AppGallery sendiri tidak mendukung Amazon Music: perlu aplikasi terpisah Trackhop Bridge, versi 1.11.0 atau lebih baru untuk album dan artis, 1.15.6 atau lebih baru untuk lagu yang disukai. Desktop dan Docker tidak bisa login ke Amazon Music."
---

# Spotify ke Amazon Music: playlist, lagu yang disukai, album, dan artis

Trackhop menyalin playlist Spotify Anda ke Amazon Music dan, sejak versi 2.4.6, menempatkan **lagu yang disukai** di antara lagu yang disukai di Amazon Music, bukan sekadar di sebuah playlist. **Album tersimpan** dan **artis yang diikuti** juga ikut pindah. Gratis dan bersifat sumber terbuka, tanpa batas jumlah lagu, dan bisa menjaga keduanya tetap sinkron.

## Sebelum mulai

Amazon tidak punya antarmuka terbuka untuk aplikasi seperti ini. Trackhop login di halaman Amazon sendiri, lalu memakai **antarmuka pemutar webnya**. Itu tidak resmi: saat ini berfungsi, dan bisa berhenti ketika Amazon mengubah pemutarnya. Aplikasi memberi tahu hal ini sebelum login pertama.

| Versi | Amazon Music |
|---|---|
| Android, dari [GitHub](https://github.com/xlollx/Trackhop/releases/latest) atau [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Sudah tersedia. Lagu yang disukai sejak 2.4.6; F-Droid menerbitkan versi baru lebih lambat, jadi periksa versi yang ada |
| Android, dari Google Play atau AppGallery | Tidak ada di aplikasinya sendiri: hanya dengan [Trackhop Bridge](versi-google-play) terpisah, 1.11.0 atau lebih baru untuk album dan artis, 1.15.6 atau lebih baru untuk lagu yang disukai |
| Desktop dan Docker | Tidak tersedia |

Anda juga memerlukan akun Spotify dan akun Amazon Music (Prime atau Unlimited). Amazon membiarkan sedikit akun di Eropa tetap memakai pemutar lama: dengan akun itu, album tersimpan dan artis yang diikuti tidak berfungsi.

## Salin playlist Anda

1. **Hubungkan Spotify**, lalu **Amazon Music**: *Accounts → Add connector*. Untuk Amazon, pilih toko tempat akun Anda terdaftar dan login di halaman Amazon.
2. *Tools → Transfer many playlists*: Spotify di satu sisi, Amazon Music di sisi lain. Centang playlist-nya, serta *Saved albums* dan *Followed artists* jika mau.
3. Mulai, lalu buka **review** (ketuk status di kartu sinkronisasi, misalnya *Not found: 3*): yang tidak ada di Amazon Music, atau yang membuat Trackhop ragu, ada di sana beserta saran.

## Salin lagu yang Anda sukai

Lagu yang disukai punya sinkronisasi sendiri:

1. *Syncs → New sync*, dengan *Spotify* dan *Liked songs* sebagai sumber.
2. Sebagai tujuan pilih *Amazon Music* dan playlist **bergambar hati** di bagian atas daftar. Namanya memakai bahasa akun Anda.
3. Lihat **pratinjau** lalu jalankan.

Amazon menerima tanda suka satu per satu, kira-kira setengah detik setiap lagu: seribu lagu memakan waktu sekitar delapan menit, di latar belakang. Jika Amazon meminta melambat, Trackhop berhenti di situ dan proses berikutnya melanjutkan sisanya. Jika Anda lebih suka playlist biasa, pilih *Create a new playlist* sebagai tujuan.

## Jaga tetap sinkron

Beri jadwal pada sinkronisasi mana pun (setiap jam, setiap 6 jam, setiap hari, atau setiap minggu), dan yang Anda tambahkan di Spotify sampai ke Amazon Music dengan sendirinya.

- **Mirror removals** juga mengikuti yang Anda hapus di Spotify. Hati-hati dengan lagu yang disukai: tanda suka dicabut dari **setiap** lagu di Amazon Music yang tidak Anda sukai di Spotify. Biarkan nonaktif jika di sana sudah ada lagu yang Anda sukai.
- Lagu dicocokkan berdasarkan judul, artis, dan durasi. Kecocokan yang meragukan bisa ditambahkan, dan setelah itu tercantum di review; pilihan Anda diingat.

## Arah sebaliknya

Semua ini juga berlaku dari Amazon Music ke Spotify: lihat [Amazon Music ke Spotify](pindah-amazon-music-ke-spotify).

[Lagu yang disukai](pindah-lagu-yang-disukai) · [Memulai](memulai) · [Pemecahan masalah](pemecahan-masalah) · [Semua halaman panduan](./)

{% include related-transfers.html %}
