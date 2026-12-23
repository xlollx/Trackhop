---
title: Deezer çalma listelerini Spotify'a aktarma
description: Deezer çalma listelerinizi ve favori parçalarınızı ücretsiz olarak Spotify'a taşıyın ve senkronize tutun. Açık kaynaklı; Android, Windows, macOS, Linux ve Docker'da.
lang: tr
i18n: deezer-spotify
faq: transfer
---

# Deezer çalma listelerini Spotify'a aktarma

Trackhop, Deezer çalma listelerinizi ve favori parçalarınızı Spotify'a kopyalar ve **senkronize tutabilir**.
Ücretsiz ve açık kaynaklıdır; Trackhop hesabı gerekmez, parça sayısında sınır yoktur.

## Gerekenler

- Android 8.0 veya daha yeni bir sürümde [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) (ayrıca
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) üzerinden) ya da [Trackhop Desktop](desktop) /
  [Docker sunucusu](docker).
- Deezer hesabınız ve bir Spotify hesabı.
  Android uygulamasında ücretsiz Spotify hesabı yeterlidir: GitHub veya F-Droid sürümünde doğrudan, Google
  Play veya AppGallery sürümünde ücretsiz [Trackhop Bridge](google-play-version) eklenince. Aksi hâlde
  kendi Spotify anahtarınız gerekir; Spotify bunu yalnızca Premium hesaplara verir.

## Adım adım

1. **Deezer'ı bağlayın** (*Hesaplar → Bağlayıcı ekle → Deezer*) ve Deezer'ın sayfasında oturum açın. Trackhop'un kendi Deezer uygulaması olmadığından resmî Deezer oturum açma seçeneği yeni kullanıcılara sunulmaz (uygulamadaki *Deezer neden yok?* bölümü bunu açıklar); bu bağlayıcı GitHub, F-Droid, Desktop ve Docker sürümlerinde bulunur.
2. **Spotify'ı bağlayın**.
3. *Senkronizasyonlar → Yeni senkronizasyon*: kaynak olarak *Deezer* ve bir çalma listesi (veya favori parçalarınız için *Beğenilen şarkılar*), hedef olarak *Spotify* ve
   *Yeni çalma listesi oluştur* seçeneğini belirleyin. Aynı anda birden çok çalma listesi için: *Araçlar → Birden çok çalma listesi aktar*.
   Bu seçenek Android uygulamasındadır; Desktop ve Docker'da servisi *Playlists* bölümünde açın, listeleri
   işaretleyin, hedefi seçin ve *Copy* düğmesine basın.
4. **Önizleme**'yi açın, senkronizasyonu çalıştırın ve seçim yapmanız gereken parçaları **İncele** ekranında gözden geçirin.

## Bilmenizde fayda var

- Deezer Family planında, çalma listelerini istediğiniz profili seçin (uygulama oturum açtıktan sonra sorar;
  daha sonra *Hesaplar → ⋮ → Deezer profili* yolundan değiştirebilirsiniz).
- Deezer'ın resmî API'si üzerinden aktarımda (yalnızca zaten bir uygulama kimliği olanlar için: Trackhop'un kendi uygulama kimliği yoktur ve Deezer artık
  yenilerini oluşturmaz) çalma listelerinde ISRC kodu bulunmaz. Bu nedenle parçalar ad, sanatçı,
  albüm ve süreye göre eşleştirilir; hızlı oturum açma yöntemi ISRC kodunu da okur. Şüpheli eşleşmeler inceleme ekranında
  listelenir: senkronizasyondan sonra bunlara göz atın.
- Herkese açık bir Deezer çalma listesi, Deezer'da oturum açmadan yalnızca bağlantısı kullanılarak senkronize edilebilir.
- Aynı işlem YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin ve
  Plex'e aktarım için de geçerlidir.

[Başlarken](getting-started) · [Sorun giderme](troubleshooting) · [Tüm rehber sayfaları](./)

{% include related-transfers.html %}
