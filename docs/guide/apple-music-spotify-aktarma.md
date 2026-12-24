---
title: Apple Music çalma listelerini Spotify'a aktarma
description: Apple Music çalma listelerinizi ve arşivinizi ücretsiz, açık kaynaklı bir Android uygulamasıyla Spotify'a taşıyın veya senkronize tutun. Mac veya iPhone gerekmez.
lang: tr
i18n: apple-spotify
faq: transfer
---

# Apple Music çalma listelerini Spotify'a aktarma

Apple Music'ten ayrılıyor veya iki servisi birden mi kullanıyorsunuz? Trackhop, Apple Music çalma listelerinizi Spotify'a taşır ve dilerseniz sonrasında **senkronize kalmasını sağlar**. Android telefonda çalışır: Mac, iPhone veya ücretli bir aktarım hizmeti gerekmez. (Apple Music'e uygulama içindeki bir web sayfası üzerinden giriş yapıldığından bu özellik yalnızca telefonda kullanılabilir: Trackhop Desktop ve Docker, Apple Music'e erişemez.)

## Gerekenler

- Android 8.0 veya daha yeni bir sürümde [Trackhop](https://github.com/xlollx/Trackhop/releases/latest).
- Apple Music aboneliğiniz ve bir Spotify hesabı.
  Android uygulamasında ücretsiz Spotify hesabı yeterlidir: GitHub veya F-Droid sürümünde doğrudan, Google
  Play veya AppGallery sürümünde ücretsiz [Trackhop Bridge](google-play-version) eklenince. Aksi hâlde
  kendi Spotify anahtarınız gerekir; Spotify bunu yalnızca Premium hesaplara verir.

## Adım adım

1. **Apple Music'i bağlayın.** *Hesaplar → Bağlayıcı ekle → Apple Music.* Hızlı yöntem, Apple'ın kendi sayfasında Apple kimliğinizle giriş yapmanızı sağlar; başka bir kurulum gerekmez.
2. **Spotify'ı bağlayın**; hızlı yöntemle veya ücretsiz olarak edineceğiniz kendi geliştirici anahtarınızla.
3. **Tek çalma listesi:** *Senkronizasyonlar → Yeni senkronizasyon* yolunu izleyin, kaynak olarak *Apple Music* ve çalma listesini, hedef olarak *Spotify* ve *Yeni çalma listesi oluştur* seçeneğini belirleyin. **Aynı anda birden çok liste:** *Araçlar → Birden çok çalma listesi aktar* ile tüm seçimi tek seferde gönderebilirsiniz.
4. **Ön izlemeyi kontrol edin**, senkronizasyonu çalıştırın ve eşleşmesi belirsiz olan parçaları **inceleme** ekranında gözden geçirin.

## Bilmenizde fayda var

- Eşleştirme, her iki serviste de mevcut olduğunda kaydın ISRC kodunu kullanır; böylece çoğu parça tam olarak eşleşir. Geri kalanlar parça adı, sanatçılar ve süreye göre eşleştirilir.
- **Arşiviniz** (Apple Music'e eklenen ancak bir çalma listesinde bulunmayan şarkılar) da kaydedilen albümleriniz gibi kaynak olarak kullanılabilir.
- Senkronizasyonu zamanlanmış olarak bırakırsanız, Apple Music'e eklediğiniz yeni şarkılar kendiliğinden Spotify'a aktarılır.

## Diğer aktarım yönleri

Spotify'dan Apple Music'e aktarım da aynı şekilde çalışır; YouTube Music, TIDAL, Deezer, Amazon Music ve kendi Navidrome, Jellyfin veya Plex sunucunuz için de durum aynıdır: her kaynaktan her hedefe aktarım yapabilirsiniz.

[Başlarken](getting-started) · [Sorun giderme](troubleshooting) · [Tüm rehber sayfaları](./)

{% include related-transfers.html %}
