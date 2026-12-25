---
title: Spotify çalma listelerini Apple Music'e aktarma
description: Spotify çalma listelerinizi ve beğenilen şarkılarınızı açık kaynaklı bir Android uygulamasıyla ücretsiz olarak Apple Music'e taşıyın ve senkronize tutun. Hesap gerekmez, sınır yoktur, Mac gerekmez.
lang: tr
i18n: spotify-apple
faq: transfer
---

# Spotify çalma listelerini Apple Music'e aktarma

Apple Music'e mi geçiyorsunuz, yoksa ikisini birden mi kullanıyorsunuz? Trackhop, Spotify çalma listelerinizi ve beğenilen şarkılarınızı Apple Music'e kopyalar ve dilerseniz daha sonra **bunları senkronize tutar**. Android telefonda çalışır: ücretsiz ve açık kaynaklıdır; Trackhop hesabı gerekmez, parça sayısında sınır yoktur.

## Gerekenler

- Android 8.0 veya daha yeni bir sürümde [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) (ayrıca
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)).
- Apple Music aboneliği ve Spotify hesabı.
  Android uygulamasında ücretsiz Spotify hesabı yeterlidir: GitHub veya F-Droid sürümünde doğrudan, Google
  Play veya AppGallery sürümünde ücretsiz [Trackhop Bridge](google-play-version) eklenince. Aksi hâlde
  kendi Spotify anahtarınız gerekir; Spotify bunu yalnızca Premium hesaplara verir. Kendi anahtarınızla
  uygulama yalnızca sizin oluşturduğunuz veya katkıda bulunduğunuz çalma listelerini okuyabilir.

## Adım adım

1. **Spotify'ı bağlayın** (*Hesaplar → Bağlayıcı ekle → Spotify*).
2. **Apple Music'i bağlayın**: Uygulamanın içinde, Apple'ın kendi sayfasında Apple Kimliğinizle oturum açın.
3. **Tek çalma listesi:** *Senkronizasyonlar → Yeni senkronizasyon*; kaynakta *Spotify*'ı ve çalma listesini (veya *Beğenilen şarkılar*),
   hedefte *Apple Music*'i ve *Yeni çalma listesi oluştur* seçeneğini belirleyin. **Aynı anda birden fazlası:** *Araçlar → Birden çok
   çalma listesi aktar*.
4. **Önizlemeyi kontrol edin**, senkronizasyonu çalıştırın ve seçim yapılması gereken birkaç parça için **gözden geçirme** ekranına bakın.

## Faydalı bilgiler

- Parçalar, Apple Music'te mevcut olduğunda önce kaydın ISRC koduyla, ardından parça adı, sanatçı ve süreyle eşleştirilir. Belirsiz bir
  eşleşme de eklenebilir: daha sonra, bulunamayan parçalar gibi, önerilerle birlikte gözden geçirme ekranında görünür.
- Apple Kimliği ile oturum açıldığında, Apple Music'e yapılan senkronizasyon, Spotify çalma listesinden çıkarılan şarkıları da kaldırır.
  Geliştirici belirteciyle bu yapılamaz: Apple'ın API'si uygulamaların çalma listesine parça eklemesine izin verir, ancak listeden parça
  kaldırmasına izin vermez. Bu nedenle senkronizasyon yeni şarkıları ekler ve bir şarkı Spotify listesinden çıkarıldığında bunu raporunda belirtir.
- Bilgisayarda [Trackhop Desktop](desktop) ve [Docker](docker), Apple Music'e [bir tarayıcı üzerinden](desktop#sign-in-with-the-browser) oturum açar (önizleme).

[Başlarken](getting-started) · [Apple Music'ten Spotify'a](apple-music-to-spotify) · [Tüm rehber sayfaları](./)

{% include related-transfers.html %}
