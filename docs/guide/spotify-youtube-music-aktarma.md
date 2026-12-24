---
title: Spotify çalma listelerini YouTube Music'e senkronize edin
description: Bir Spotify çalma listesini YouTube Music'e kopyalayın ve Android telefonunuzda ücretsiz, açık kaynaklı bir uygulamayla otomatik olarak senkronize tutun. Hesap gerekmez, sunucu gerekmez.
lang: tr
i18n: spotify-ytm
faq: transfer
---

# Spotify çalma listelerini YouTube Music'e senkronize edin

Trackhop, bir Spotify çalma listesini (veya beğendiğiniz şarkıları) YouTube Music'e kopyalar ve ardından
**senkronize halde tutar**: Spotify'a bir şarkı eklediğinizde, elle veya zamanlanmış olarak yapılan bir
sonraki çalıştırmada YouTube Music'te de görünür. Ücretsizdir, açık kaynaklıdır ve Android telefonunuzda
çalışır: hesap yok, abonelik yok, çalma listelerinizi gören bir web sitesi yok.

## Gerekenler

- Android 8.0 veya daha yeni bir sürüm yüklü bir telefonda [Trackhop](https://github.com/xlollx/Trackhop/releases/latest);
  F-Droid, Obtainium veya GitHub'dan edinebilirsiniz. Telefonunuz yok mu? [Trackhop Desktop](desktop) ile aynı işlemi
  Windows, macOS ve Linux'ta da yapabilirsiniz.
- Spotify ve YouTube Music hesaplarınız.
  Android uygulamasında ücretsiz Spotify hesabı yeterlidir: GitHub veya F-Droid sürümünde doğrudan, Google
  Play veya AppGallery sürümünde ücretsiz [Trackhop Bridge](google-play-version) eklenince. Aksi hâlde
  kendi Spotify anahtarınız gerekir; Spotify bunu yalnızca Premium hesaplara verir.

## Adım adım

1. **Spotify'ı bağlayın.** *Hesaplar → Bağlayıcı ekle → Spotify.* Hızlı yöntemde Spotify'ın kendi sayfasında
   oturum açarsınız, bir şey oluşturmanız gerekmez; resmî yöntemde kendi adınıza ücretsiz bir geliştirici anahtarı
   kullanılır ve uygulama size adım adım yol gösterir.
2. **YouTube Music'i de aynı şekilde bağlayın.** Hızlı yöntemin günlük sınırı yoktur; resmî yöntem
   (YouTube API'si ve [kendi ücretsiz Google anahtarınız](youtube-google-key)) günde yaklaşık 200 parça eklenmesine
   izin verir. Daha büyük bir çalma listesi ertesi gün kendiliğinden devam eder.
3. **Senkronizasyonu oluşturun.** *Senkronizasyonlar → Yeni senkronizasyon*: kaynak *Spotify*, çalma listesi
   (veya *Beğenilen şarkılar*); hedef *YouTube Music*, *Yeni çalma listesi oluştur*. Spotify'daki adı korumak için
   ad alanını boş bırakın.
4. **Önizlemeyi açın.** Herhangi bir değişiklik yapılmadan önce nelerin ekleneceğini gösterir.
5. **Çalıştırın**, ardından iki listeyi eşitlenmiş halde tutmak için bir zamanlama seçin (saat başı, 6 saatte bir,
   günlük veya haftalık).

## İpuçları

- **Kaldırmaları yansıt**, Spotify'dan kaldırdığınız parçaları YouTube Music'ten de kaldırır. Bir çalıştırma çalma
  listesinin büyük bir bölümünü kaldıracaksa işlem durdurulur ve önce onayınız istenir.
- **Kaynak sırasını koru**, eklemelerden sonra YouTube Music çalma listesini Spotify'daki sıraya göre düzenler.
- YouTube Music çalma listeleri **YouTube uygulamasında da görünür**. Bu normaldir: İkisi aynı çalma listesidir, orada
  silerseniz YouTube Music'ten de silinir. Trackhop'un oluşturduğu listeleri yalnızca siz görürsünüz.
- Trackhop'un kesin olarak eşleştiremediği parçalar **inceleme** ekranına gönderilir: Önerilerden birini seçin veya
  bir bağlantı yapıştırın; seçiminiz sonraki sefer için hatırlanır.
- Müzik videoları, canlı kayıtlar ve remastered sürümler: Eşleştirici başlığı, sanatçıları ve süreyi karşılaştırır
  ve resmî ses kaydını tercih eder.
- Spotify'ın geliştirici anahtarıyla Spotify, bir uygulamanın yalnızca **sizin** oluşturduğunuz veya katkıda
  bulunduğunuz çalma listelerini okumasına izin verir. Başkasının oluşturduğu bir çalma listesi için hızlı yöntemi
  kullanın veya parçalarını önce kendi çalma listenize kopyalayın.

## Diğer yönde

Aynı adımlar YouTube Music'ten Spotify'a aktarma için de, hatta her iki yön için aynı anda da kullanılabilir:
**Çift yönlü** senkronizasyon, hangi tarafta düzenleme yaparsanız yapın iki çalma listesini aynı tutar.

[Başlarken](getting-started) · [Sorun giderme](troubleshooting) · [Tüm rehber sayfaları](./)

{% include related-transfers.html %}
