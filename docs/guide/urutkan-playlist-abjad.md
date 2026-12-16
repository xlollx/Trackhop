---
title: "Mengurutkan playlist secara alfabetis, menurut artis, atau tanggal ditambahkan"
description: "Urutkan playlist dari A ke Z menurut judul lagu atau artis, dari yang terlama atau terbaru, atau acak. Dengan aplikasi di Spotify, YouTube Music, Apple Music, dan lainnya, atau dari file playlist di browser. Gratis dan sumber terbuka."
lang: id
i18n: sort-alpha
---

# Mengurutkan playlist secara alfabetis

Playlist menyimpan urutan lagu saat ditambahkan. Untuk mengurutkannya dari A ke Z menurut judul, dari A ke Z menurut artis, dari yang terlama atau terbaru, atau secara acak, Trackhop menyediakan dua cara: di aplikasi, pada layanan tempat playlist berada, atau dari file playlist di browser Anda. Dengan cara mana pun, playlist aslinya tetap seperti semula.

## Bagaimana cara mengurutkan playlist di Spotify, YouTube Music, atau Apple Music?

1. **Hubungkan layanan** di Trackhop (*Accounts → Add connector*): Spotify, YouTube Music, Apple Music, TIDAL, Deezer, dan lainnya.
2. Buka *Tools → New playlist from…* lalu pilih playlist-nya.
3. Pilih cara membuatnya: **diurutkan** (menurut artis, judul, album, tahun, tanggal ditambahkan, atau durasi, atau dibalik) atau **diacak**.
4. Trackhop membuat **playlist baru** dengan urutan itu. Playlist lama tidak disentuh; hapus setelahnya jika Anda hanya ingin yang sudah diurutkan.

Halaman yang sama juga mencakup [menggabungkan, memisahkan, dan menghapus duplikat](merge-playlists-remove-duplicates) (dalam bahasa Inggris).

## Tidak punya akun? Urutkan file playlist di browser Anda

[Ubah urutan playlist](/id/reorder) bekerja pada file, tanpa layanan dan tanpa login:

1. **Dapatkan playlist sebagai file.** Trackhop mengekspor playlist mana pun dari layanan ([Export a playlist to CSV or M3U](export-playlist-csv), dalam bahasa Inggris); CSV Exportify, file M3U atau XSPF, pustaka iTunes atau Apple Music, dan ekspor rekordbox juga bisa dibuka.
2. **Letakkan file** di halaman.
3. **Pilih urutan**: judul atau artis, A ke Z atau Z ke A, terlama atau terbaru lebih dulu, atau acak. Halaman menampilkan daftar lagu dengan urutan baru, jadi Anda melihat hasilnya sebelum menyimpan apa pun.
4. **Unduh** playlist dalam format yang Anda mau: CSV, M3U, XSPF, JSPF, WPL, ZPL, atau daftar teks biasa.

File dibaca di halaman. Tidak ada yang diunggah.

## Arti "A ke Z" di sini

- Huruf kapital dan aksen tidak dihitung: "Émilie" berada bersama huruf E.
- Angka diurutkan sebagai angka: "Track 2" muncul sebelum "Track 10".
- Nama diurutkan sesuai penulisannya, jadi "The Beatles" berada di bawah T.
- Dua lagu yang sama diurutkan menurut kolom lainnya: artis yang sama menurut judul, judul yang sama menurut artis. Lagu yang sama pada keduanya tetap dalam urutan semula.
- Lagu yang tidak punya data untuk diurutkan, misalnya tanpa artis, ditaruh paling akhir, baik pada A ke Z maupun Z ke A.

## Mengurutkan menurut tanggal lagu ditambahkan

Urutan terlama atau terbaru lebih dulu hanya berfungsi jika file mencatat kapan setiap lagu ditambahkan: CSV Exportify mencatatnya, begitu juga pustaka iTunes atau Apple Music, ekspor rekordbox, dan beberapa file JSON. M3U biasa atau CSV dari alat lain biasanya tidak: halaman akan memberi tahu dan menonaktifkan kedua urutan itu. Lagu tanpa tanggal ditaruh paling akhir.

## Acak

**Acak** menghasilkan urutan acak, dan **Acak lagi** menghasilkan urutan lainnya. Setiap kemungkinan urutan punya peluang yang sama, dan file baru adalah playlist dengan urutan itu, yang bisa Anda simpan.

## Mengembalikan file yang sudah diurutkan ke layanan

File playlist bisa menjadi **sumber** sinkronisasi: *Tools → File playlists → Import file*, lalu *Send to a service* menjadikannya playlist di layanan mana pun yang bisa ditulisi Trackhop. Langkah demi langkahnya ada di [Export a playlist to CSV or M3U](export-playlist-csv#and-back-in) (dalam bahasa Inggris).
