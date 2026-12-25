---
title: "Listeleri otomatik senkronize tutma: nasıl çalışır"
description: "Trackhop'ta zamanlanmış senkronizasyon nasıl çalışır: kaynak ve hedef, ne sıklıkla çalıştığı, neyi ekleyip neyi kaldırdığı ve en çok kullanılan çiftler."
lang: tr
i18n: sync-playlists
---

# Çalma listelerini otomatik olarak senkronize tutun

Bir listeyi bir kez kopyalamak kolaydır; iki kopyayı aynı tutmak işin can sıkıcı kısmıdır. Trackhop'ta bir **senkronizasyon**, kaynak listeyi ve hedefi hatırlar, hedefi elle veya zamanlamayla günceller: yeni şarkılar eklenir, **Kaldırmaları yansıt** açıksa silinenler de oradan gider.

## Bir senkronizasyon ne yapar

- **Kaynak ve hedef**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; beğenilen şarkılar ve kayıtlı albümler de olur.
- **Zamanlama**: saatte bir, 6 saatte bir, her gün, her hafta seçtiğiniz günde veya belirli günlerde. Telefonda, [Trackhop Desktop](desktop)'ta (bilgisayar açıkken) veya hep açık duran bir [Docker sunucusunda](docker). Telefonda oluşturulan bir senkronizasyonu [sunucunuza devredebilirsiniz](phone-and-server). (Bu üç sayfa İngilizcedir.)
- **Baştan temkinli**: önizleme, bir şey yazılmadan önce neyin değişeceğini gösterir; büyük kaldırmalar onayınızı bekler, senkronizasyonda *Kaynak kendini yeniliyor* açıksa beklemez; her şeyi okuyamayan bir çalıştırma hiçbir şeyi kaldırmaz.
- **Kaynak değiştiğinde**: yalnızca yeni şarkıları ekle (varsayılan), **en son sürümü kopyala** (kaldırmalarla birlikte) veya **her şarkıyı sakla** (arşiv: hiçbir şey kaldırılmaz, yeniler sona eklenir). Arşiv, Haftalık Keşif, Release Radar, daylist veya bir liste başı gibi kendiliğinden değişen listeler içindir: böyle kaynaklarda iki seçenek hemen altında görünür; Desktop ve Docker sayfalarında da aynı üç seçenek vardır.
- **Tek servis yeter**: kaynak ve hedef aynı hesabın iki listesi olabilir (Haftalık Keşif'i aynı Spotify'daki kendi listenize almak gibi); tek servisiniz varsa uygulama hazır fikirler önerir. Bakınız: [Tek bir servisle](baslarken#tek-bir-servisle).
- **Sıra**: isterseniz hedef, Spotify, TIDAL, YouTube Music, Deezer, Jellyfin ve Navidrome'da kaynağın sırasını korur (arşivde değil).
- **Çift yönlü**: tek bir anahtar ters yöndeki senkronizasyonu da ekler, böylece bir tarafa eklediğiniz diğerine de ulaşır; **Kaldırmalar da** açıksa bir taraftan kaldırdığınız diğerinden de gider. Ayrıntılar: [two-way playlist sync](two-way-sync) (İngilizce).
- **Düzenli**: sevdiklerinizi yıldızlayın, renklere ad verin, etiket ekleyin ve bunlarla arayıp filtreleyin ([nasıl](organise-syncs), İngilizce). Telegram, ntfy, Discord ve başka kanallardaki [bildirimler](notification-channels) (İngilizce) neyin değiştiğini söyler.

## En çok kullanılan çiftler

- [Spotify'dan YouTube Music'e](spotify-youtube-music-aktarma) · [YouTube Music'ten Spotify'a](youtube-music-spotify-aktarma)
- [Spotify'dan Apple Music'e](spotify-apple-music-aktarma) · [Apple Music'ten Spotify'a](apple-music-spotify-aktarma)
- [Spotify ve TIDAL](spotify-tidal-aktarma) · [Spotify ve Amazon Music](spotify-amazon-music-aktarma)
- [Deezer'dan Spotify'a](deezer-spotify-aktarma) · [TIDAL'dan Spotify'a](tidal-spotify-aktarma) · [Amazon Music'ten Spotify'a](amazon-music-spotify-aktarma)
- [Beğendiğiniz şarkıları aktarma](begenilen-sarkilari-aktarma)
- İngilizce: [Spotify ve Qobuz](spotify-qobuz) · [Apple Music ve YouTube Music](apple-music-to-youtube-music) · [Spotify ve kendi Navidrome, Jellyfin veya Plex sunucunuz](spotify-to-navidrome-jellyfin)

Ne kadar tutar (hiç) ve ne gerekir: [listeleri ücretsiz aktarma](calma-listesi-aktarma). Bir şey ters mi gitti? [Sorun giderme](sorun-giderme).

[Başlarken](baslarken) · [Tüm rehber sayfaları](./)
