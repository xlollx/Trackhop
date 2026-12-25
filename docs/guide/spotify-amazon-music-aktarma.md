---
title: "Spotify'dan Amazon Music'e, beğenilen şarkılar dahil"
description: "Spotify listelerini, beğenilen şarkıları, albümleri ve sanatçıları Amazon Music'e ücretsiz ve sınırsız aktarın, senkronize tutun. Açık kaynaklı Android uygulaması."
lang: tr
i18n: spotify-amazon
faq: transfer
questions:
  - q: "Spotify'da beğendiğim şarkılar Amazon Music'in beğenilenlerine gidebilir mi?"
    a: "Evet, Trackhop 2.4.6'dan beri. Kaynak olarak Spotify'da Beğenilen şarkılar'ı, hedef olarak Amazon Music'te kalpli listeyi seçin. Şarkılar tek tek beğenilir, bu yüzden uzun bir liste biraz sürer."
  - q: "Kayıtlı albümler ve takip edilen sanatçılar da Amazon Music'e taşınır mı?"
    a: "Evet. Her birinin kendi senkronizasyonu vardır: Kaydedilen albümler'den Kaydedilen albümler'e, Takip edilen sanatçılar'dan Takip edilen sanatçılar'a. Amazon Music'te olmayanlar çalıştırmanın sonunda listelenir."
  - q: "Google Play'deki Trackhop ile veya bilgisayarda çalışır mı?"
    a: "Google Play veya AppGallery'deki Trackhop, Amazon Music'i kendi başına desteklemez: ayrı Trackhop Bridge uygulaması gerekir; albümler ve sanatçılar için 1.11.0, beğenilen şarkılar için 1.15.6 veya daha yenisi. Desktop ve Docker, Amazon Music'e giriş yapamaz."
---

# Spotify'dan Amazon Music'e: çalma listeleri, beğenilen şarkılar, albümler ve sanatçılar

Trackhop, Spotify çalma listelerinizi Amazon Music'e kopyalar ve 2.4.6 sürümünden beri **beğenilen şarkılarınızı** yalnızca bir listeye değil, Amazon Music'in beğenilenleri arasına koyar. **Kayıtlı albümler** ve **takip edilen sanatçılar** da taşınır. Ücretsiz ve açık kaynaktır, şarkı sınırı yoktur ve ikisini senkronize tutabilir.

## Başlamadan önce

Amazon'un böyle uygulamalar için açık bir arayüzü yoktur. Trackhop, Amazon'un kendi sayfasında giriş yapar, ardından **web oynatıcısının arayüzünü** kullanır. Bu resmi değildir: bugün çalışır, Amazon oynatıcıyı değiştirdiğinde durabilir. Uygulama bunu ilk girişten önce söyler.

| Sürüm | Amazon Music |
|---|---|
| Android, [GitHub](https://github.com/xlollx/Trackhop/releases/latest) veya [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Yerleşik. Beğenilen şarkılar 2.4.6'dan beri; F-Droid yeni sürümleri daha geç yayımlar, hangisinin olduğuna bakın |
| Android, Google Play veya AppGallery | Uygulamanın kendisinde yok: yalnızca ayrı [Trackhop Bridge](google-play-surumu) ile; albümler ve sanatçılar için 1.11.0, beğenilen şarkılar için 1.15.6 veya daha yenisi |
| Desktop ve Docker | Kullanılamaz |

Spotify hesabınız ve bir Amazon Music hesabı (Prime veya Unlimited) da gerekir. Amazon, Avrupa'da az sayıda hesabı eski oynatıcıda bıraktı: onlarda kayıtlı albümler ve takip edilen sanatçılar çalışmaz.

## Çalma listelerinizi kopyalayın

1. Önce **Spotify'ı**, sonra **Amazon Music'i bağlayın**: *Hesaplar → Bağlayıcı ekle*. Amazon için hesabınızın ait olduğu mağazayı seçin ve Amazon'un sayfasında giriş yapın.
2. *Araçlar → Birden çok çalma listesi aktar*: bir tarafta Spotify, diğerinde Amazon Music. Listeleri, isterseniz *Kaydedilen albümler* ve *Takip edilen sanatçılar*'ı da işaretleyin.
3. Başlatın, sonra **gözden geçirme** ekranını açın (senkronizasyon kartındaki duruma dokunun, örneğin *Bulunamadı: 3*): Amazon Music'te olmayanlar veya Trackhop'un emin olamadıkları önerilerle birlikte oradadır.

## Beğenilen şarkılarınızı kopyalayın

Beğenilen şarkıların kendi senkronizasyonu vardır:

1. *Senkronizasyonlar → Yeni senkronizasyon*; kaynak *Spotify* ve *Beğenilen şarkılar*.
2. Hedef olarak *Amazon Music*'i ve listenin başındaki **kalpli** listeyi seçin. Adı, hesabınızın dilindedir.
3. **Önizlemeye** bakın ve çalıştırın.

Amazon beğenileri tek tek, her biri yaklaşık yarım saniyede alır: bin şarkı arka planda aşağı yukarı sekiz dakika sürer. Amazon yavaşlamamızı isterse Trackhop orada durur, sonraki çalıştırma kalanını yapar. Normal bir liste isterseniz hedef olarak *Yeni çalma listesi oluştur*'u seçin.

## Senkronize tutun

Bu senkronizasyonlardan herhangi birine zamanlama verin (saatte bir, 6 saatte bir, her gün veya her hafta); Spotify'a eklediğiniz kendiliğinden Amazon Music'e ulaşır.

- **Kaldırmaları yansıt**, Spotify'dan kaldırdıklarınızı da izler. Beğenilen şarkılarda dikkat: Spotify'da beğenmediğiniz **her** şarkının Amazon Music'teki beğenisini kaldırır. Orada zaten beğenileriniz varsa kapalı bırakın.
- Şarkılar ad, sanatçı ve süreyle eşleştirilir. Şüpheli bir eşleşme eklenebilir ve sonra gözden geçirme ekranında görünür; seçiminiz hatırlanır.

## Ters yönde

Bunların hepsi Amazon Music'ten Spotify'a da çalışır: [Amazon Music'ten Spotify'a](amazon-music-spotify-aktarma).

[Beğenilen şarkılar](begenilen-sarkilari-aktarma) · [Başlarken](baslarken) · [Sorun giderme](sorun-giderme) · [Tüm rehber sayfaları](./)

{% include related-transfers.html %}
