---
title: YouTube Music çalma listelerini Spotify'a aktarma
description: YouTube Music çalma listelerinizi ve beğenilen şarkılarınızı ücretsiz olarak Spotify'a kopyalayın ve senkronize tutun. Açık kaynaklıdır; Android, Windows, macOS, Linux ve Docker'da çalışır, hesap gerekmez.
lang: tr
i18n: ytm-spotify
faq: transfer
---

# YouTube Music çalma listelerini Spotify'a aktarma

Trackhop, YouTube Music çalma listelerinizi ve beğenilen şarkılarınızı Spotify'a taşır ve ardından elle veya
zamanlanmış çalıştırmalarla **senkronize halde tutabilir**. Ücretsiz ve açık kaynaklıdır, Trackhop hesabı
gerekmez: her şey telefonunuzda veya bilgisayarınızda çalışır.

## Gerekenler

- Android 8.0 veya daha yeni bir sürümde [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) (ayrıca
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), Windows, macOS ve Linux için [Trackhop Desktop](desktop) ya da [Docker sunucusu](docker).
- YouTube Music için Google hesabınız ve bir Spotify hesabı.
  Android uygulamasında ücretsiz Spotify hesabı yeterlidir: GitHub veya F-Droid sürümünde doğrudan, Google
  Play veya AppGallery sürümünde ücretsiz [Trackhop Bridge](google-play-version) eklenince. Aksi hâlde
  kendi Spotify anahtarınız gerekir; Spotify bunu yalnızca Premium hesaplara verir.

## Adım adım

1. **YouTube Music'i bağlayın** (*Hesaplar → Bağlayıcı ekle → YouTube Music*): Google'ın sayfasında oturum açın.
2. **Spotify'ı bağlayın**.
3. **Tek çalma listesi:** *Senkronizasyonlar → Yeni senkronizasyon*; kaynak olarak *YouTube Music*'i ve çalma listesini (veya *Beğenilen şarkılar*'ı), hedef olarak *Spotify*'ı ve *Yeni çalma listesi oluştur*
   seçeneğini belirleyin. **Aynı anda birden fazlası:** *Araçlar → Birden çok çalma listesi aktar*. Bu seçenek Android uygulamasındadır; Desktop ve Docker'da servisi *Çalma listeleri* bölümünde açın, listeleri
   işaretleyin, *İşaretli listeleri şuraya kopyala* alanında Spotify'ı seçin, devam etmesini istiyorsanız *Senkronize tut (her gün)* kutusunu işaretleyin ve *Kopyala* düğmesine basın: kopyalama önizleme olmadan hemen
   başlar. Beğenilen şarkılar, albümler ve sanatçılar için ayrı ayrı senkronizasyon oluşturun. Kendi Google anahtarınızla Trackhop yalnızca çalma listelerini ve beğenilen şarkıları okur. *Birden çok çalma listesi
   aktar*, çalma listesinin bu iki servis arasında zaten olan senkronizasyonunu yeniden kullanır; *Yeni senkronizasyon* bir tane daha oluşturur.
4. **Önizleme**'yi açın, senkronizasyonu çalıştırın ve Spotify'da bulunmayan parçalar için **İncele** ekranını kontrol edin.

## Faydalı bilgiler

- YouTube Music'te şarkılar ve videolar bir arada bulunur: videonun başlığı, şarkıyı Spotify'da bulmak için
  "sanatçı - parça adı" biçiminde okunur. Spotify'da bir şarkının yalnızca başka bir sürümü varsa Trackhop onu ekleyebilir.
  Belirsiz eşleşmeler senkronizasyondan sonra **İncele** ekranında görünür. Her farklı sürüm orada görünmez,
  örneğin remaster: sürüm sizin için önemliyse çalma listesine de bakın.
- YouTube Music çalma listesi büyüdükçe zamanlanmış bir senkronizasyon Spotify'ı güncel tutar; **Kaldırmaları yansıt**
  seçeneği silinen parçaları da kaldırır.
- Ters yönde aktarma: [Spotify'dan YouTube Music'e](spotify-to-youtube-music).

[Başlarken](getting-started) · [Sorun giderme](troubleshooting) · [Tüm rehber sayfaları](./)

{% include related-transfers.html %}
