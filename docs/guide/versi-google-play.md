---
bridge: false
title: "Spotify dan lainnya di versi Google Play, 3 langkah"
description: "Trackhop dari Google Play tidak bisa login ke Spotify, YouTube Music, atau Amazon Music? Tambahkan Trackhop Bridge gratis, atau pakai versi GitHub."
lang: id
i18n: google-play-version
---

# Spotify dan lainnya di versi Google Play, dalam tiga langkah

Trackhop dari Google Play hanya memakai antarmuka resmi layanan. Sebagian meminta hal yang tidak dimiliki orang biasa: Spotify meminta aplikasi developer milik Anda sendiri, YouTube Music meminta kunci Google Cloud, dan Amazon Music sama sekali tidak punya antarmuka terbuka. Aplikasi gratis **Trackhop Bridge** menambahkan login cepat untuk semuanya: Anda login di halaman layanan itu sendiri, seperti di browser, dan selesai.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Unduh Trackhop Bridge</a></p>

## Sebelum mulai

Login cepat memakai antarmuka web yang sama dengan pemutar web layanan, bukan API resminya. Ini bertentangan dengan ketentuan penggunaan layanan tersebut, bisa berhenti berfungsi ketika layanan mengubah sesuatu, dan dalam kasus terburuk layanan bisa membatasi akun yang Anda pakai untuk login. Kata sandi hanya diketik di halaman layanan dan tidak pernah disimpan. Selengkapnya: [Connector plugins](/plugin-interface) (dalam bahasa Inggris).

## 1. Unduh

Buka halaman ini di ponsel dan ketuk **Unduh Trackhop Bridge**. Di halaman yang terbuka, ketuk file yang namanya berakhiran `.apk` (di bawah *Assets*). Browser mungkin mengatakan file itu bisa berbahaya: peringatan ini muncul untuk setiap aplikasi dari luar Google Play. Bridge bersifat sumber terbuka: kodenya ada di [GitHub](https://github.com/xlollx/Trackhop-Bridge).

## 2. Izinkan pemasangan, sekali saja

Buka file yang diunduh. Android bertanya apakah browser boleh memasang aplikasi: ketuk **Setelan**, izinkan pemasangan dari sumber ini, kembali, lalu ketuk **Instal**. Ini hanya perlu sekali; setelah itu tombolnya bisa dimatikan lagi.

## 3. Buka dan login

Buka **Trackhop Bridge** dan ketuk layanannya, misalnya **Spotify**. Baca pemberitahuannya, login di halaman Spotify, dan selesai: kembali di Trackhop, *Accounts › Add connector* sekarang menampilkan Spotify dengan login cepat. Bridge memberi tahu Anda ketika versi barunya keluar.

## Atau: satu aplikasi dengan semuanya di dalam

[APK Trackhop dari GitHub](https://github.com/xlollx/Trackhop/releases/latest) (dan versi [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)) sudah berisi login ini, jadi Bridge tidak diperlukan, dan versi GitHub memasang pembaruannya dengan sekali ketuk. Sebelum mencopot versi Google Play, simpan cadangan (*Settings › Backup & restore*) dan taruh filenya di luar aplikasi: mencopot aplikasi menghapus datanya. Setelah itu copot, pasang versi ini, dan pulihkan cadangannya, langkah demi langkah di [Switching between builds](versions#switching-between-builds) (dalam bahasa Inggris).

[Memulai](memulai) · [Pemecahan masalah](pemecahan-masalah) · [Semua halaman panduan](./)
