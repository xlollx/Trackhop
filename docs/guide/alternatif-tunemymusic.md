---
title: Alternatif TuneMyMusic yang gratis dan open source
description: "Gratis dan open source, tanpa batas jumlah lagu: Trackhop memindahkan playlist antara Spotify, Apple Music, dan YouTube Music, serta menjaganya tetap sinkron secara otomatis."
lang: id
i18n: tunemymusic
---

# Alternatif TuneMyMusic yang gratis dan open source

[TuneMyMusic](https://www.tunemymusic.com) adalah layanan web untuk memindahkan playlist dari satu
layanan musik ke layanan lainnya. Trackhop melakukan transfer yang sama, kemudian terus **menjaga
playlist tetap sinkron** sesuai jadwal, gratis, tanpa akun, dan tanpa batas jumlah lagu. Trackhop berjalan
di ponsel atau komputer Anda sendiri, sehingga akses ke akun musik Anda tetap berada di tangan Anda.

## Perbandingan

| | Trackhop | TuneMyMusic |
|---|---|---|
| Harga | Gratis, semua fitur termasuk | Gratis untuk dicoba, dengan batas jumlah lagu gratis; transfer tanpa batas di Premium |
| Menjaga playlist tetap sinkron | Setiap sinkronisasi berjalan sesuai jadwal (setiap jam hingga setiap minggu), dengan penambahan dan, jika Anda mau, penghapusan lagu | Sinkronisasi otomatis di Premium |
| Akun | Tidak ada | Layanan musik Anda, melalui situs webnya |
| Tempat menjalankannya | Di ponsel Android, komputer ([Windows, macOS, Linux](desktop)), atau server Anda sendiri ([Docker](docker)) | Di browser |
| Siapa yang menyimpan login akun musik Anda | Hanya perangkat Anda, dengan enkripsi | Anda memberi layanan akses ke setiap akun musik |
| Server musik pribadi | Navidrome dan server Subsonic lainnya, Jellyfin, Plex | Tidak tercantum dalam daftar layanannya |
| Kode sumber | Terbuka (AGPL-3.0) | Tidak disebutkan di halamannya |

{% include rival-facts.html of="tunemymusic" %}

## Kapan TuneMyMusic menjadi pilihan yang lebih baik

- **Transfer cepat dari browser**, tanpa perlu memasang apa pun.
- Layanan yang tidak didukung Trackhop, seperti KKBOX atau Pandora.

## Kapan Trackhop lebih cocok

- Anda **beralih ke layanan baru tetapi masih memakai yang lama**, atau menggunakan keduanya sekaligus, dan
  ingin playlist yang sama di keduanya, diperbarui secara otomatis.
- Anda memiliki **playlist berukuran besar** atau seluruh koleksi musik yang ingin dipindahkan, tanpa batas
  dan tanpa langganan.
- Anda lebih memilih **tidak memberikan akses ke akun musik Anda kepada layanan online**.
- Anda ingin menggunakan **Navidrome, Jellyfin, atau Plex**: musik milik Anda sendiri, dalam playlist yang
  sama dengan layanan streaming Anda.

## Beralih ke Trackhop

1. Pasang [Trackhop](getting-started) di Android, atau [Trackhop Desktop](desktop) di komputer.
2. Hubungkan kedua layanan di **Accounts**.
3. **Syncs → New sync**: pilih playlist sumber dan tujuannya, lalu tentukan seberapa sering sinkronisasi
   dijalankan. Untuk memindahkan banyak playlist sekaligus: **Tools → Transfer many playlists**.
   Fitur ini ada di aplikasi Android; di Desktop dan Docker, buka layanannya di **Playlists**, centang
   playlist-nya, pilih tujuannya, lalu tekan **Copy**.
4. Periksa **review** untuk beberapa lagu yang tidak tersedia di layanan tujuan: Trackhop menyarankan
   pengganti. Hasil meragukan yang sudah ditambahkan juga tercantum di sana untuk Anda periksa.

Panduan langkah demi langkah: [Spotify ke YouTube Music](spotify-to-youtube-music) ·
[Apple Music ke Spotify](apple-music-to-spotify) · [Spotify ke TIDAL](spotify-to-tidal) ·
[Spotify ke Navidrome, Jellyfin, atau Plex](spotify-to-navidrome-jellyfin).

## Pertanyaan

**Apakah Trackhop benar-benar gratis?** Ya: perangkat lunak bebas berlisensi AGPL-3.0, tanpa paket berbayar
dan tanpa batas jumlah lagu. Tidak ada versi Trackhop yang menampilkan iklan.

**Apakah Trackhop bisa digunakan di iPhone?** {% include iphone-app.html no="Tidak ada aplikasi Trackhop untuk iPhone." %} Di komputer,
[Trackhop Desktop](desktop) melakukan hal yang sama seperti aplikasi ponsel; di server rumah, [Docker](docker) menjalankan sinkronisasi Anda sepanjang waktu, dan halamannya
dapat ditambahkan ke layar utama iPhone.
Di Desktop dan Docker, Spotify memerlukan kunci Anda sendiri, yang hanya diberikan kepada akun Premium.
Di sana Apple Music dan Amazon Music masih pratinjau, [melalui browser](desktop#sign-in-with-the-browser); di Linux dan Docker, Amazon Music hanya berfungsi setelah Anda menyetujui sebuah pemberitahuan.

{% include iphone-alpha.html %}

**Apakah lagu yang disukai dan album juga ikut dipindahkan?** Selain playlist, lagu yang disukai, album yang
disimpan, dan artis yang diikuti juga bisa dijadikan sumber sinkronisasi.

[Semua halaman panduan](./) · [Alternatif Soundiiz](soundiiz-alternative)
