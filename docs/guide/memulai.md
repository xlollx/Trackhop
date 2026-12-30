---
title: "Mulai menggunakan Trackhop: instalasi dan sinkronisasi pertama"
description: "Trackhop menyinkronkan playlist antarlayanan musik. Instal APK Android (GitHub, F-Droid), aplikasi desktop, atau Docker, lalu siapkan sinkronisasi pertama."
lang: id
i18n: start
---

# Memulai

**Songport kini menjadi Trackhop**: aplikasi yang sama dengan nama baru (ada layanan tak terkait bernama "SongPort" di bidang yang sama); aplikasi diperbarui seperti biasa, semua data tetap tersimpan, dan tautan lama tetap berfungsi.

## Instalasi

| Sumber | Keterangan |
|---|---|
| [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Dibangun oleh F-Droid dari kode sumber, ditandatangani dengan kunci yang sama seperti APK GitHub (reproducible build), sehingga keduanya dapat saling memperbarui. Versinya bisa tertinggal beberapa versi dari GitHub. |
| [Obtainium](https://github.com/ImranR98/Obtainium) | Tambahkan `https://github.com/xlollx/Trackhop`: setiap rilis GitHub akan otomatis tersedia di ponsel. |
| [GitHub Releases](https://github.com/xlollx/Trackhop/releases/latest) | APK bertanda tangan untuk setiap versi. |
| [Huawei AppGallery](https://appgallery.huawei.com/app/C119677919) | Versi toko aplikasi: hanya memakai API resmi. Plugin [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) gratis menambahkan jalur cepat ([Trackhop yang mana?](versions)). |

Android 8.0 atau yang lebih baru.

## Hubungkan layanan

*Accounts → Add connector.* Banyak layanan dapat dihubungkan melalui dua cara:

- **Quick route** (Spotify, Apple Music, YouTube Music, Amazon Music, Deezer, SoundCloud, dan lainnya): Anda masuk di halaman layanan itu sendiri
  di dalam aplikasi, seperti di browser. Tidak ada yang perlu dibuat. Ini bukan antarmuka resmi, jadi bisa
  berhenti berfungsi saat situsnya berubah (aplikasi akan memperingatkan sebelum masuk pertama kali).
  Di YouTube Music, jika playlist Anda berada di akun brand (kanal tersendiri), pilih akun tersebut melalui
  *YouTube Music channel* di menu konektor pada halaman Accounts setelah masuk.
  Pada paket **Family** Deezer, aplikasi akan menanyakan profil yang ingin digunakan tepat setelah masuk; ubah profil itu
  nanti melalui *Deezer profile* di menu yang sama.
- **Official route** (Spotify, YouTube Music, TIDAL, Apple Music): Anda membuat kunci developer gratis
  atas nama sendiri (Spotify hanya memberikannya kepada akun Premium; untuk Apple Music diperlukan program developer Apple yang berbayar); aplikasi memandu Anda langkah demi langkah dalam beberapa menit (untuk YouTube,
  setiap klik dan setiap error Google juga dijelaskan dalam [panduan ini](youtube-google-key)). Jika Anda membuat kunci Google melalui cara yang lebih panjang, tambahkan Gmail Anda sendiri di *Google Auth Platform › Audience › Test users*, atau Google akan merespons dengan "Access blocked: has not completed the Google verification process"; mode Personal Google tidak memerlukan test user).
  Trackhop tidak memiliki aplikasi Deezer sendiri dan Deezer sudah tidak menerima aplikasi baru: jalur resminya hanya ditawarkan kepada pengguna
  yang sudah memiliki ID aplikasi sendiri (*Why is there no Deezer?* di aplikasi menjelaskan alasannya).

Server pribadi (Navidrome/Subsonic, Jellyfin, Emby, Plex) hanya memerlukan alamat server dan informasi login Anda.
Di **Jellyfin**, Anda juga dapat masuk dengan **Quick Connect**: masukkan alamat server, lalu setujui
kode dari perangkat tempat Anda sudah masuk (tanpa kata sandi, jadi bisa digunakan dengan single sign-on).
Pada **Ampache**, yang dihubungkan sebagai server Subsonic, kata sandinya bukan kata sandi akun Anda: lihat
[Pemecahan masalah](pemecahan-masalah#personal-servers).
Untuk file, tidak ada yang perlu disiapkan.

Setelah terhubung, *⋮ → Test the connection* pada akun akan memeriksa login, playlist, dan pencarian sekaligus.

**Start over**: login web dapat mengingat akun yang digunakan sebelumnya (misalnya akun yang masuk dengan Google)
dan langsung membawa Anda kembali ke akun tersebut. *⋮ → Start over* pada konektor akan mengeluarkan Anda dan menghapus apa yang
disimpan Trackhop tentang situs tersebut, bahkan saat konektor tampak tidak terhubung; setelah itu, hubungkan kembali. Akun
Anda di layanan tersebut tidak akan terpengaruh.

**Last.fm**: sejak Desember 2026, kunci API Last.fm hanya berfungsi selama akun pembuatnya memiliki **Last.fm Pro**. Versi GitHub dan F-Droid, Desktop, dan Docker dapat membaca profil publik tanpa kunci, cukup dengan nama pengguna. Versi Google Play, AppGallery, dan Microsoft Store memerlukan kunci API (dan shared secret) dari akun Pro. Dengan kunci itu, tambahkan juga kata sandi agar *Loved tracks* dapat menjadi tujuan (kata sandi hanya digunakan sekali untuk mendapatkan sesi dan tidak disimpan). Tanpa kunci, versi GitHub dan F-Droid, Desktop, dan Docker bisa melakukan hal yang sama jika Anda masuk di situs web last.fm (cara tidak resmi; di Desktop dan Docker, Anda menempelkan cookie dari browser).

**Lebih dari satu akun untuk layanan yang sama**: tambahkan layanan yang sama lagi (*Accounts → Add connector*), misalnya
dua akun Spotify atau dua server Jellyfin, lalu beri nama masing-masing. Sinkronisasi antara dua
akun pada layanan streaming yang sama menyalin lagu apa adanya, tanpa pencarian; antara dua
server milik Anda, lagu dicocokkan seperti biasa. Di Desktop dan Docker, fitur yang sama tersedia di halaman
*Services* (*Add another account*).

## Sinkronisasi pertama

*Syncs → New sync*: pilih sumber (playlist, lagu yang Anda sukai, bagian pustaka, atau tautan),
tujuan (playlist yang sudah ada atau "create a new playlist"; kosongkan nama untuk menggunakan nama sumber),
dan jadwal: setiap beberapa jam, setiap hari, **setiap minggu pada hari yang Anda pilih** ("Every Saturday at 09:00"), atau
pada hari-hari tertentu. Opsi yang perlu Anda ketahui:

- **Mirror removals**: lagu yang dihapus dari sumber juga akan dihapus dari tujuan. Jika suatu proses
  akan menghapus sebagian besar isi tujuan, proses itu berhenti dan menunggu konfirmasi Anda di pratinjau.
- **Keep every track (archive)**: tidak ada lagu yang pernah dihapus dari tujuan; hanya lagu baru yang
  ditambahkan, di bagian akhir. Cocok untuk playlist yang berubah secara otomatis (Discover Weekly, Release Radar,
  daylist, atau chart): tujuan menyimpan semua lagu yang pernah ada di dalamnya. Jika sumbernya salah satu playlist seperti itu,
  editor langsung menanyakan di bawahnya: *Copy the latest version (replace)* (lagu yang dihapus dari sumber ikut dihapus;
  banyak lagu memang diperkirakan berganti) atau *Keep every track (archive)*. Arsip menyembunyikan opsi penghapusan dan urutan.
- **Keep the source order**: setelah penambahan, urutan lagu di tujuan disamakan dengan sumber (Spotify, YouTube
  Music, TIDAL, Deezer, Jellyfin, Navidrome/Subsonic).
- **Wi-Fi only**, **Enabled**, dan aturan pencocokan.

Menyimpan akan membuka **preview**: di bagian atas terlihat asal dan tujuan lagu, serta langkah-langkah saat aplikasi memprosesnya;
kemudian angka-angkanya (akan ditambahkan, akan dihapus, sudah ada, tidak ditemukan) dan daftar lagunya.
*Run now* tetap berada di bagian bawah. Lagu yang tidak ditemukan masuk ke **review**, tempat Anda dapat mencari sendiri
di tujuan atau memilih saran; aplikasi akan mengingat pilihan Anda.

**Apakah versi lagu bisa tertukar?** Trackhop mencari versi yang sama. Jika di tujuan lagu Anda hanya ada sebagai versi live, remix, akustik, atau karaoke, Trackhop tidak menambahkannya sendiri: lagu itu ditampilkan sebagai saran dan Anda yang memilih. Jika hanya sedikit ragu (edisi yang tidak dikenal, atau lagu live Anda yang di sana hanya ada versi studionya), lagu itu ditambahkan dan ditandai *To review*: *Looks right* mempertahankannya, *Change* menggantinya. Versi remaster dianggap lagu yang sama. Satu batasan: jika layanan tidak menyebutkan bahwa sebuah lagu adalah versi lain, Trackhop tidak bisa mengetahuinya.

**Versi live**: lagu yang mencantumkan nama konser di subtitelnya dianggap sebagai versi live, meskipun tidak mengandung kata
"live": iTunes Festival, BBC Session, Live Lounge, MTV, On Tour, dan dalam bahasa lain en vivo, ao
vivo, dal vivo, en directo, en concert, atau Konzert. Penggunaan lagu dari album live (Live at…, Unplugged,
iTunes Festival…) sebagai pengganti lagu dari album studio sumber akan dianggap kurang cocok, sehingga rekaman studio tetap dipilih.
Judul seperti "Live Forever", koleksi seperti Greatest Hits, dan album yang sama di kedua sisi
tidak terpengaruh. Dengan **Studio versions only**, rekaman live tidak akan pernah digunakan. Jika hasil pencocokan sebelumnya berupa versi
live sedangkan sumbernya bukan, hasil itu sekarang muncul di review: *Change* menggantinya, *Looks right* mempertahankannya dan
tidak akan ditanyakan lagi. Tidak ada lagu yang dihapus secara otomatis.

## Hanya dengan satu layanan

Trackhop juga berguna meskipun Anda hanya memakai satu layanan. Setelah satu layanan terhubung, tab *Syncs* yang kosong (serta
pesan setelah login pertama) menawarkan ide siap pakai; setiap ide membuka halaman yang sudah terisi, siap Anda periksa dan
simpan:

- **Save your weekly playlist every week**: Discover Weekly di Spotify (quick route), Discover Mix
  di YouTube Music (quick route), New Music Mix di Apple Music (setelah ditambahkan ke pustaka Anda), disimpan sebagai
  arsip dalam playlist milik Anda pada akun yang sama.
- **Back up all your playlists**, sesuai jadwal (halaman Backup).
- **Liked songs as a playlist you can share**, di layanan yang sama, dan selalu diperbarui.
- **Your country's chart in your library**: Top 100 Apple Music untuk negara Anda (atau tangga lagu dunia Deezer)
  sebagai playlist di layanan Anda, diperbarui ke versi terbaru setiap hari.
- **Clean up duplicates** (Tools) dan **Hopback** (Discover).

Sinkronisasi antara dua playlist pada akun yang sama akan menambahkan lagu-lagu asli dari sumber, tanpa pencarian. Kartu
*Ideas* kecil tetap tampil di tab Syncs saat Anda hanya memiliki satu layanan dan beberapa sinkronisasi; tutup dengan ×.

Spotify tidak mengizinkan koneksi resmi (kunci developer Anda sendiri) membaca playlist yang dibuat Spotify sendiri
(Discover Weekly, Release Radar, daylist): playlist tersebut tampak kosong atau hilang. Ini aturan Spotify,
bukan kesalahan; jalur cepat dapat membacanya. Lihat [Pemecahan masalah](pemecahan-masalah#spotify).

[Semua halaman panduan](./)

## Tampilan

Settings › Appearance menyediakan tema (mengikuti sistem, terang, atau gelap) dan **Style**: Vinyl secara default, atau Classic,
Satin aluminium, dan Walnut. **Accents from your wallpaper** (Android 12 dan yang lebih baru, nonaktif secara default) memberi tombol, pilihan, dan tautan
warna wallpaper Anda (Material You); sisanya tetap mengikuti gaya. Aplikasi mengikuti ukuran font sistem, dan di atas
130% bilah bawah hanya menampilkan nama tab yang dipilih. **Card style** mengelompokkan pengaturan tampilan kartu sinkronisasi:
warna, status, riwayat sinkronisasi, **Card size** (Large, Medium, Small), dan **Minimal view** (ubin kecil dalam grid), yang
memuat lebih banyak sinkronisasi di layar. Di tablet atau ponsel dalam posisi horizontal, tab berpindah ke bilah samping dan kartu tersusun dalam kolom.

## Urutan dan warna

Sync all dan widget mengikuti urutan daftar. Tahan kartu lalu seret ke posisi yang diinginkan, atau gunakan
*⋮ → Move to position* dan masukkan nomornya. *⋮ → Style* memberi kartu salah satu warna siap pakai atau warna
pilihan Anda sendiri (lingkaran terakhir), dan memberi nama pada warna tersebut akan menjadikannya label. *⋮ → Add to favourites*
menandai sinkronisasi dengan bintang, sedangkan **Tags** di editor mengelompokkan sinkronisasi sesuai keinginan Anda. Pencarian di atas daftar tersedia sejak sinkronisasi pertama,
sedangkan filter tersedia mulai dari lima sinkronisasi: keduanya hanya menampilkan kartu yang Anda inginkan. Selengkapnya di
[Favorit, label, dan tag](organise-syncs). Di Desktop dan Docker: gunakan panah pada setiap kartu, atau kolom posisi di halaman sinkronisasi.
