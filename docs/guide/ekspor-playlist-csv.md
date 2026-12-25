---
title: "Mengekspor playlist Spotify atau YouTube Music ke CSV atau M3U"
description: "Simpan playlist Spotify, YouTube Music, Apple Music, TIDAL, atau Deezer sebagai CSV, M3U, XSPF, atau JSON, dan cadangkan semuanya sesuai jadwal. Gratis."
lang: id
i18n: export-playlist-csv
---

# Mengekspor playlist ke CSV atau M3U

Trackhop menyimpan playlist dari layanan mana pun yang terhubung ke dalam file yang tetap menjadi milik Anda: **CSV** untuk lembar kerja, **M3U** atau **XSPF** untuk pemutar musik, **JSON** untuk skrip. Trackhop juga mencadangkan **semua** playlist Anda sekaligus, secara manual atau sesuai jadwal, sehingga akun yang terhapus tidak membawanya pergi.

## Mengekspor satu playlist

1. Hubungkan layanannya (*Accounts → Add connector*): Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Amazon Music, Navidrome, Jellyfin, Plex…
2. *Tools → Export a playlist*: pilih playlist dan formatnya, lalu simpan file di mana pun Anda mau (penyimpanan ponsel, Drive, Nextcloud…).

Podcast yang Anda ikuti juga bisa diekspor sebagai **OPML**, format AntennaPod, Pocket Casts, dan Podcast Addict. File OPML diimpor seperti file playlist, dan sinkronisasi ke podcast yang diikuti di Spotify atau Deezer menambahkannya di sana.

## Mencadangkan semuanya

*Tools → Backup & restore → Back up all playlists now* menyimpan setiap playlist dan lagu yang disukai dari setiap layanan yang terhubung sebagai file bertanggal, dan menyimpan beberapa versi terakhir dari masing-masing. Pilih folder dan jadwal, selebihnya berjalan sendiri, dengan file disalin ke folder di luar aplikasi.

Halaman yang sama menyimpan seluruh pengaturan Trackhop Anda (sinkronisasi, setelan, kecocokan yang Anda pilih) ke dalam satu file `.trackhop`, untuk dipulihkan di ponsel baru atau di [Trackhop Desktop](desktop).

## Dan kembali lagi {#and-back-in}

File CSV, M3U, XSPF, JSPF, WPL/ZPL, XML iTunes, XML rekordbox, JSON, atau daftar teks biasa juga bisa menjadi **sumber** sinkronisasi: *Tools → File playlists → Import file*, lalu sinkronkan dengan layanan mana pun. Begitulah cara memindahkan playlist dari layanan yang tidak dijangkau Trackhop, atau memulihkannya dari cadangan.

- Ekspor pribadi dikenali dari isinya, apa pun nama filenya: CSV **Shazam**, CSV **Exportify** (judul, artis, album, durasi, dan ISRC dipertahankan), dan **JSPF**, format ListenBrainz.
- Ukuran file berapa pun bisa: perpustakaan besar dibaca sedikit demi sedikit, lalu menampilkan playlist di dalamnya untuk Anda centang. File yang terpotong ditolak, tidak pernah dibaca setengah.
- Setelah impor, *Send to a service* menjadikan daftar itu sumber sinkronisasi baru.
- File M3U, PLS, dan teks sering hanya memuat satu nama per lagu. "Artis - Judul" dibaca apa adanya; jika file Anda disusun berbeda, pilih di *Track names in files* (menu ⋮) atau tulis pola Anda sendiri: aturan dan contohnya ada di [panduan berbahasa Inggris](export-playlist-csv#and-back-in).

[Memulai](memulai) · [Pemecahan masalah](pemecahan-masalah) · [Semua halaman panduan](./)
