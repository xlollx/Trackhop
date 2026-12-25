---
title: "Melaporkan masalah Trackhop"
description: "Cara melaporkan masalah Trackhop beserta log-nya: apa yang perlu ditulis, cara mengekspor log tanpa GitHub, dan apa yang membuat laporan berguna."
lang: id
i18n: reporting-a-problem
---

# Melaporkan masalah

1. Jika bisa, ulangi masalahnya sekali lagi supaya log-nya baru.
2. *Settings → Advanced → Log → Report on GitHub* membuka issue GitHub baru dengan laporan yang sudah terisi. Issue bersifat publik: baca dulu, hapus yang tidak ingin Anda tampilkan, tambahkan satu atau dua kalimat tentang apa yang sedang Anda lakukan, lalu kirim.
3. Tidak punya akun GitHub? *Export log* di halaman yang sama menyimpan laporan dan seluruh log sebagai file teks untuk dilampirkan atau dikirim. Dengan *Settings → Advanced → Show developer tools* aktif, *Share technical details* memberikan laporan sebagai teks. Dari log Trackhop Bridge, jika Anda memakainya, hanya 600 baris terakhir yang disertakan.

Laporan berisi versi aplikasi dan Android, konektor yang terhubung, sinkronisasi dengan layanan sumber dan tujuannya, beberapa proses terakhir dengan jumlahnya, dan baris terakhir log. Trackhop menghapus yang dikenalinya sebagai data pribadi: token dan kata sandi, alamat server Anda sendiri, e-mail, nama akun, dan nama di jalur folder. Tidak semuanya bisa dikenali, dan nama playlist, lagu, serta artis tetap ada di laporan aplikasi: baca sebelum mempublikasikannya. (Laporan dari server Trackhop juga menghapus nama-nama itu, kecuali Anda memintanya disertakan. Namun nama yang hanya satu atau dua huruf bisa tertinggal: baca juga laporan itu.)

Yang membuat laporan berguna:

- apa yang Anda harapkan, dan apa yang terjadi sebagai gantinya;
- sinkronisasi yang bersangkutan dan pukul berapa dijalankan (log diurutkan menurut waktu);
- untuk kecocokan yang salah: lagu sumber, lagu yang dipilih, dan lagu yang benar jika Anda tahu.

Masalah keamanan: lihat [SECURITY.md](https://github.com/xlollx/Trackhop/blob/main/SECURITY.md) (dalam bahasa Inggris), bukan issue publik.

[Memulai](memulai) · [Pemecahan masalah](pemecahan-masalah) · [Semua halaman panduan](./)
