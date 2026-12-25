---
title: "Memindahkan playlist Amazon Music ke Spotify, gratis"
description: "Pindahkan playlist Amazon Music ke Spotify, atau sebaliknya, gratis tanpa batas, dan jaga tetap sinkron dengan aplikasi Android sumber terbuka. Tanpa akun Trackhop."
lang: id
i18n: amazon-music-to-spotify
faq: transfer
---

# Memindahkan playlist Amazon Music ke Spotify

Amazon Music tidak menyediakan cara publik bagi aplikasi lain untuk membaca playlist Anda, sehingga kebanyakan layanan pemindahan melewatkannya atau meminta bayaran. Trackhop login ke Amazon Music di halaman Amazon sendiri, menyalin playlist Anda ke Spotify atau sebaliknya, dan bisa **menjaganya tetap sinkron**. Gratis dan bersifat sumber terbuka, di Android.

## Yang Anda butuhkan

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) dari GitHub atau [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), di Android 8.0 atau lebih baru. Untuk versi Google Play atau AppGallery, Anda juga memerlukan aplikasi gratis [Trackhop Bridge](versi-google-play).
- Akun Amazon Music Anda (Prime atau Unlimited) dan akun Spotify.

## Langkah demi langkah

1. **Hubungkan Amazon Music** (*Accounts → Add connector → Amazon Music*) dan login di halaman Amazon.
2. **Hubungkan Spotify**.
3. *Syncs → New sync*: sumber *Amazon Music* dan playlist-nya, tujuan *Spotify* dan *create a new playlist* (atau sebaliknya). Banyak playlist sekaligus: *Tools → Transfer many playlists*.
4. Lihat **pratinjau**, jalankan, lalu buka **review** (ketuk status di kartu sinkronisasi, misalnya *Not found: 3*) untuk melihat apa yang perlu Anda pilih.

## Perlu diketahui

- Trackhop menjangkau Amazon Music lewat antarmuka pemutar webnya, yang tidak resmi: saat ini berfungsi, dan mungkin perlu pembaruan ketika Amazon mengubah pemutarnya.
- Hanya bisa di ponsel: [Trackhop Desktop](desktop) dan [Docker](docker) tidak login ke Amazon Music.
- Amazon Music tidak memberikan ISRC (kode rekaman), jadi yang paling menentukan adalah judul, artis, dan durasi. Kecocokan yang meragukan bisa ditambahkan, dan setelah itu tercantum di review.
- Ke Amazon Music, lagu yang disukai, album tersimpan, dan artis yang diikuti juga bisa dibawa: lihat [Spotify ke Amazon Music](pindah-spotify-ke-amazon-music).

[Memulai](memulai) · [Pemecahan masalah](pemecahan-masalah) · [Semua halaman panduan](./)

{% include related-transfers.html %}
