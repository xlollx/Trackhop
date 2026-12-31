---
title: Alternatif Soundiiz gratis dan sumber terbuka
description: "Alternatif Soundiiz gratis dan sumber terbuka tanpa batas jumlah lagu. Trackhop memindahkan playlist antara Spotify, Apple Music, dan YouTube Music serta menjaganya tetap sinkron."
lang: id
i18n: soundiiz
---

# Alternatif Soundiiz gratis dan sumber terbuka

[Soundiiz](https://soundiiz.com) adalah layanan web untuk memindahkan playlist antar
layanan musik. Trackhop juga memindahkan playlist, tetapi dibuat
untuk kebutuhan setelahnya: **menjaga playlist tetap sama dari waktu ke waktu**, sesuai jadwal,
tanpa akun, tanpa langganan, dan tanpa batas jumlah lagu maupun playlist. Aplikasinya berjalan di
ponsel atau komputer Anda sendiri, sehingga akun musik Anda tidak pernah diserahkan kepada pihak
ketiga.

## Perbandingan langsung

| | Trackhop | Soundiiz |
|---|---|---|
| Harga | Gratis, semua fitur tersedia | Paket gratis dengan batasan; lebih banyak di paket berbayar |
| Memindahkan playlist | Semua sekaligus atau satu per satu, tanpa batas jumlah lagu | Paket gratis: satu playlist dalam satu waktu, dengan batas jumlah lagu yang dapat dipilih; transfer beberapa playlist sekaligus hanya tersedia di paket berbayar |
| Menjaga playlist tetap sinkron | Setiap sinkronisasi berjalan sesuai jadwal (per jam hingga mingguan), menangani penambahan dan, jika Anda mau, penghapusan | Satu sinkronisasi di paket gratis; lebih banyak di paket berbayar |
| Akun | Tidak perlu akun | Akun Soundiiz |
| Tempat menjalankannya | Di ponsel Android, komputer ([Windows, macOS, Linux](desktop)), atau server Anda sendiri ([Docker](docker)) | Di browser, atau di aplikasinya untuk iPhone dan Android |
| Siapa yang menyimpan login akun musik Anda | Hanya perangkat Anda, dalam keadaan terenkripsi | Anda memberi layanan akses ke setiap akun musik |
| Server musik Anda sendiri | Navidrome dan server Subsonic lainnya, Jellyfin, Plex | Juga ada dalam daftarnya: Navidrome dan server Subsonic lainnya, Jellyfin, Emby, Plex |
| Kode sumber | Terbuka (AGPL-3.0) | Tidak disebutkan di halamannya |

{% include rival-facts.html of="soundiiz" %}

## Kapan Soundiiz menjadi pilihan yang lebih baik

- **Pemindahan satu kali dari browser**, tanpa perlu memasang apa pun.
- Layanan yang tidak dapat dihubungkan ke Trackhop, seperti Beatport atau Pandora.

## Kapan Trackhop lebih cocok

- Anda memakai **dua layanan secara bersamaan dalam jangka panjang** (Spotify di rumah, YouTube
  Music di mobil, server Navidrome untuk file Anda sendiri) dan ingin playlist yang sama tersedia
  di semuanya, selalu diperbarui secara otomatis.
- Anda punya **playlist berisi banyak lagu** atau banyak playlist, dan tidak ingin memindahkannya
  sedikit demi sedikit.
- Anda lebih memilih untuk **tidak menyerahkan akun musik Anda ke layanan online**.
- Anda ingin **mencadangkan** playlist sebagai file, sesuai jadwal.

## Beralih ke Trackhop

1. Pasang [Trackhop](getting-started) di Android, atau [Trackhop Desktop](desktop) di komputer.
2. Hubungkan kedua layanan di **Accounts**.
3. **Syncs → New sync**: pilih playlist sumber dan tujuan, lalu tentukan seberapa sering
   sinkronisasi dijalankan. Untuk seluruh koleksi sekaligus: **Tools → Transfer many playlists**.
   Fitur ini ada di aplikasi Android; di Desktop dan Docker, buka layanannya di **Playlists**, centang
   playlist-nya, pilih tujuannya, lalu tekan **Copy**.
   Lagu yang disukai, album, dan artis masing-masing memerlukan sinkronisasi sendiri, jika kedua layanan mendukungnya (Apple Music tidak menerima artis).
4. Periksa **review** untuk melihat beberapa lagu yang tidak tersedia di layanan tujuan: Trackhop
   menyarankan pengganti. Hasil meragukan yang sudah ditambahkan juga tercantum di sana untuk Anda periksa.

Panduan langkah demi langkah: [Spotify ke YouTube Music](spotify-to-youtube-music) ·
[Apple Music ke Spotify](apple-music-to-spotify) · [Spotify ke TIDAL](spotify-to-tidal) ·
[Spotify ke Navidrome, Jellyfin, atau Plex](spotify-to-navidrome-jellyfin).

## Pertanyaan

**Apakah Trackhop benar-benar gratis?** Ya: perangkat lunak gratis berlisensi AGPL-3.0, tanpa paket
berbayar dan tanpa fitur yang dikunci di balik pembayaran. Semua versi Trackhop bebas iklan.

**Apakah bisa digunakan di iPhone?** {% include iphone-app.html no="Tidak ada aplikasi untuk iPhone." %} Di komputer,
[Trackhop Desktop](desktop) memiliki fungsi yang sama seperti aplikasi ponsel; di server rumah, [Docker](docker) menjalankan sinkronisasi Anda sepanjang
waktu dan halamannya dapat ditambahkan ke layar utama iPhone.
Di Desktop dan Docker, Spotify memerlukan kunci Anda sendiri, yang hanya diberikan kepada akun Premium.
Di sana Apple Music dan Amazon Music masih pratinjau, [melalui browser](desktop#sign-in-with-the-browser); di Linux dan Docker, Amazon Music hanya berfungsi setelah Anda menyetujui sebuah pemberitahuan.

{% include iphone-alpha.html %}

**Bisakah saya tetap menggunakan Soundiiz juga?** Tentu saja: Trackhop bekerja pada playlist itu
sendiri, apa pun yang memindahkannya ke sana.

[Semua halaman panduan](./) · [Alternatif TuneMyMusic](tunemymusic-alternative)
