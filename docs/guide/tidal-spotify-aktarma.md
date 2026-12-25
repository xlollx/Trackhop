---
title: "TIDAL çalma listelerini Spotify'a aktarma, ücretsiz"
description: "TIDAL'daki çalma listelerini, beğenilen şarkıları, kayıtlı albümleri ve takip edilen sanatçıları Spotify'a ücretsiz ve sınırsız aktarın, senkronize tutun."
lang: tr
i18n: tidal-to-spotify
faq: transfer
---

# TIDAL çalma listelerini Spotify'a aktarma

Trackhop, TIDAL çalma listelerinizi, beğendiğiniz şarkıları, kayıtlı albümleri ve takip ettiğiniz sanatçıları Spotify'a taşır, sonra da **senkronize tutabilir**. Ücretsiz ve açık kaynaktır; Trackhop hesabı gerekmez, şarkı sınırı yoktur.

## Gerekenler

- Android 8.0 veya daha yeni bir sürümde [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) (ayrıca
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) üzerinden) ya da [Trackhop Desktop](desktop) /
  [Docker sunucusu](docker).
- TIDAL hesabınız ve bir Spotify hesabı.
  Android uygulamasında ücretsiz Spotify hesabı yeterlidir: GitHub veya F-Droid sürümünde doğrudan, Google
  Play veya AppGallery sürümünde ücretsiz [Trackhop Bridge](google-play-surumu) eklenince. Aksi hâlde
  kendi Spotify anahtarınız gerekir; Spotify bunu yalnızca Premium hesaplara verir.
- Ücretsiz bir TIDAL geliştirici anahtarı: uygulama doğru sayfayı açar ve her adımı gösterir.

## Adım adım

1. **TIDAL'ı bağlayın** (*Hesaplar → Bağlayıcı ekle → TIDAL*): uygulama her adımı gösterir.
2. **Spotify'ı bağlayın**.
3. *Senkronizasyonlar → Yeni senkronizasyon*: kaynak *TIDAL* ve bir liste, hedef *Spotify* ve *Yeni çalma listesi oluştur*. Beğendiğiniz şarkılar için iki tarafta da *Beğenilen şarkılar*'ı seçin; kayıtlı albümlerin ve takip edilen sanatçıların kendi senkronizasyonları vardır.
4. **Önizleme**'yi açın ve senkronizasyonu çalıştırın. Spotify'da olmayanlar için senkronizasyon kartındaki duruma dokunun, örneğin *Bulunamadı: 3*; İngilizce olan Desktop ve Docker'da kartta *Review* bağlantısı vardır.

**Birçok liste birden**: Android uygulamasında *Araçlar → Birden çok çalma listesi aktar*. Desktop ve Docker'da *Playlists* bölümünde TIDAL'ı açın, listeleri işaretleyin, *Copy the ticked playlists to* kısmında Spotify'ı seçin, devam etmesini istiyorsanız *Keep them in sync (daily)* kutusunu işaretleyin ve *Copy*'ye basın: kopyalama önizleme olmadan hemen başlar.

## Bilmenizde fayda var

- Kendi Spotify anahtarınızla şarkılar, TIDAL'ın verdiği kayıt kodu olan ISRC ile aranır: Spotify'da o kayıt varsa tam olarak o bulunur. Anahtarsız giriş bu kodla arama yapamaz; o zaman ad, sanatçı ve süre belirler.
- Ters yönde: [Spotify'dan TIDAL'a](spotify-tidal-aktarma).

[Başlarken](baslarken) · [Sorun giderme](sorun-giderme) · [Tüm rehber sayfaları](./)

{% include related-transfers.html %}
