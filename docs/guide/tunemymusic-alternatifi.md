---
title: Ücretsiz ve açık kaynaklı bir TuneMyMusic alternatifi
description: "Parça sınırı olmayan ücretsiz ve açık kaynaklı Trackhop, çalma listelerinizi Spotify, Apple Music ve YouTube Music arasında taşır ve otomatik olarak senkronize tutar."
lang: tr
i18n: tunemymusic
---

# Ücretsiz ve açık kaynaklı bir TuneMyMusic alternatifi

[TuneMyMusic](https://www.tunemymusic.com), çalma listelerini bir müzik servisinden diğerine taşımak için
kullanılan bir web servisidir. Trackhop da aynı aktarımı yapar, ancak bununla kalmaz:
**çalma listelerini belirlediğiniz zamanlamayla senkronize tutar**; üstelik ücretsizdir, hesap gerektirmez ve
parça sınırı yoktur. Kendi telefonunuzda veya bilgisayarınızda çalıştığı için müzik hesaplarınız sizin
kontrolünüzde kalır.

## Yan yana karşılaştırma

| | Trackhop | TuneMyMusic |
|---|---|---|
| Fiyat | Tamamen ücretsiz, tüm özellikler dahil | Denemesi ücretsiz; ücretsiz aktarımda parça sınırı var, Premium'da sınırsız aktarım |
| Çalma listelerini senkronize tutma | Zamanlanmış her senkronizasyonda (saatlikten haftalığa kadar), eklemeler ve dilerseniz kaldırmalar | Premium'da otomatik senkronizasyon |
| Hesap | Gerekmez | Müzik servislerinizin hesapları, kendi sitesi üzerinden |
| Nerede çalışır | Android telefonunuzda, bilgisayarınızda ([Windows, macOS, Linux](desktop)) veya kendi sunucunuzda ([Docker](docker)) | Tarayıcıda |
| Müzik hesaplarınızın giriş bilgilerini kim saklar | Yalnızca cihazınız, şifreli olarak | Servise her müzik hesabınıza erişim izni verirsiniz |
| Kendi müzik sunucunuz | Navidrome ve diğer Subsonic sunucuları, Jellyfin, Plex | Listelediği servisler arasında yok |
| Kaynak kodu | Açık (AGPL-3.0) | Sayfalarında belirtilmiyor |

{% include rival-facts.html of="tunemymusic" %}

## TuneMyMusic'in daha iyi bir seçim olduğu durumlar

- Hiçbir şey yüklemeden **tarayıcıdan hızlı bir aktarım** yapmak istediğinizde.
- KKBOX veya Pandora gibi, Trackhop'un bağlanamadığı bir servis kullandığınızda.

## Trackhop'un daha uygun olduğu durumlar

- **Servis değiştirmenize rağmen eskisini de kullanmaya devam ediyorsanız** ya da iki servisi birden
  kullanıyor ve aynı çalma listelerinin her ikisinde de otomatik olarak güncel kalmasını istiyorsanız.
- **Büyük çalma listelerinizi** veya tüm müzik kitaplığınızı sınır ve abonelik olmadan taşımak istiyorsanız.
- **Müzik hesaplarınızı çevrim içi bir servise emanet etmek istemiyorsanız**.
- **Navidrome, Jellyfin veya Plex** kullanmak ve kendi müziğinizi çevrim içi müzik servisinizdeki çalma
  listeleriyle aynı listelerde tutmak istiyorsanız.

## Trackhop'a geçiş

1. Android telefonunuza [Trackhop](getting-started)'u veya bilgisayarınıza [Trackhop Desktop](desktop)'ı kurun.
2. İki servisi de **Hesaplar** bölümünden bağlayın.
3. **Senkronizasyonlar → Yeni senkronizasyon**: kaynak çalma listesini ve hedefi seçin, ardından
   senkronizasyonun ne sıklıkta çalışacağını belirleyin. Aynı anda birden çok çalma listesi için:
   **Araçlar → Birden çok çalma listesi aktar**. Bu seçenek Android uygulamasındadır; Desktop ve
   Docker'da servisi **Çalma listeleri** bölümünde açın, listeleri işaretleyin, hedefi seçin ve
   **Kopyala** düğmesine basın.
4. Hedefde bulunamayan birkaç parça için **İncele** ekranını kontrol edin: Trackhop alternatifler önerir. Eklediği belirsiz eşleşmeler de orada görünür: onlara da göz atın.

Adım adım rehberler: [Spotify'dan YouTube Music'e](spotify-to-youtube-music) ·
[Apple Music'ten Spotify'a](apple-music-to-spotify) · [Spotify'dan TIDAL'e](spotify-to-tidal) ·
[Spotify'dan Navidrome'a, Jellyfin'e veya Plex'e](spotify-to-navidrome-jellyfin).

## Sık sorulan sorular

**Trackhop gerçekten ücretsiz mi?** Evet: AGPL-3.0 lisansıyla dağıtılan özgür bir yazılımdır; ücretli plan veya
parça sınırı yoktur. Hiçbir sürümünde reklam gösterilmez.

**iPhone'da çalışıyor mu?** {% include iphone-app.html no="iPhone uygulaması yok." %} Bilgisayarda [Trackhop Desktop](desktop), telefon uygulamasının yaptığı her şeyi yapar. Evdeki bir sunucuda [Docker](docker),
senkronizasyonlarınızı günün her saati çalıştırır; sayfasını iPhone'unuzun ana ekranına da ekleyebilirsiniz.
Desktop ve Docker'da Spotify için kendi anahtarınız gerekir; Spotify bunu yalnızca Premium hesaplara verir.
Orada Apple Music ve Amazon Music [bir tarayıcı üzerinden](desktop#sign-in-with-the-browser), önizleme olarak kullanılır; Linux’ta ve Docker’da Amazon Music yalnızca bir uyarıyı kabul ederseniz çalışır.

{% include iphone-alpha.html %}

**Beğenilen şarkıları ve albümleri de taşır mı?** Beğenilen şarkılar, kaydedilen albümler ve takip edilen
sanatçılar da çalma listeleri gibi bir senkronizasyonun kaynağı olabilir.

[Tüm rehber sayfaları](./) · [Soundiiz'e bir alternatif](soundiiz-alternative)
