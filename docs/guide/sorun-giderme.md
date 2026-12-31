---
title: "Sorun giderme: Spotify, Apple Music ve senkronizasyon"
description: "Trackhop'un günlüğünde gösterdiği hataların çözümü, servis servis: Spotify, Apple Music, Amazon Music, YouTube Music ve kişisel sunucular."
lang: tr
i18n: troubleshooting
---

# Sorun giderme

Uygulamada gördüğünüz her hata *Ayarlar → Gelişmiş → Günlük* içinde de yer alır. Gördüğünüz hata burada yoksa [Sorun bildirme](sorun-bildirme) sayfasına bakın.

## Spotify

**Kendi anahtarınızla "Spotify isteği reddetti (Forbidden)".** Şubat 2026'dan beri Spotify'ın *Development Mode*'undaki uygulamalar yalnızca bağlı hesabın oluşturduğu veya ortak çalıştığı listeleri okuyabiliyor: başkalarının listelerini veya Spotify'ın kendi listelerini (Haftalık Keşif, Release Radar, editör listeleri) okuyamıyor. Kendi listeleriniz ve beğendiğiniz şarkılar çalışır. Ayrıca yalnızca uygulamanın developer.spotify.com'daki *User Management* listesinde bulunan hesaplara hizmet verirler. Başkasının listesi için şarkılarını Spotify'da kendi listenize kopyalayıp onu eşitleyin ya da hızlı yolu (*Spotify (web)*) kullanın: hesabınızın açabildiği her listeyi okur.

**"Spotify did not hand out a token".** Web oturumu yeniden giriş istiyor: *Hesaplar → Spotify (web) → Bağlantıyı kes*, ardından yeniden bağlayın.

## Apple Music

**"Kitaplık için etkin bir Apple Music aboneliği gerekir".** Apple bir kitaplığı okumaya ve değiştirmeye yalnızca aboneler için izin verir. Abonelik olmadan Apple Music ne kaynak ne de hedef olabilir.

**Şarkılar Apple Music'ten kaldırılmıyor.** Geliştirici anahtarıyla Trackhop, Apple'ın API'sini kullanır ve bu API bir listeden şarkı kaldıramaz: kaldırmaları yansıtan senkronizasyonlar Apple Music'e yalnızca ekleme yapar, rapor da bunu söyler. Apple Music'i Apple kimliğinizle giriş yaparak bağlayın, kaldırmalar çalışır.

## Amazon Music

**"The Amazon session has expired" veya "served the player to a signed-out visitor".** Amazon oturumu sona ermiş: *Hesaplar → Amazon Music → Bağlantıyı kes*, ardından yeniden bağlayın. Giriş ekranı kendiliğinden kapanmazsa *Bitti*'ye dokunun.

**"Amazon Music updated its web player (… is no longer known)".** Amazon oynatıcısını değiştirmiş, bağlayıcının güncellenmesi gerekiyor. [Amazon Music capture](amazon-music-capture) (İngilizce) sayfasına bakın ve bize bildirin.

**Bir Amazon listesi Trackhop'tan herkese açık veya gizli yapılamaz.** Bunu Amazon Music'te değiştirin. Yeniden adlandırma çalışır: GitHub veya F-Droid uygulamasıyla ya da Trackhop Bridge 1.11.0 veya daha yenisiyle.

## YouTube Music

**Büyük bir ilk senkronizasyonda uzun beklemeler.** Çok sayıda aramadan sonra Google, aramaların geldiği adresi yavaşlatır; uygulama söylenen süre kadar bekler ve devam eder. Bin şarkılık ilk senkronizasyon bir iki saat sürebilir; sonrakiler yalnızca yenileri arar.

**Resmi yol: "Access blocked: Trackhop has not completed the Google verification process".** Kendi Google anahtarınızda Gmail adresiniz anahtarın **test kullanıcıları** arasında olmalı (Google Auth Platform › Audience › Test users) ve tam o hesapla giriş yapmalısınız. Bu hata ve Google'ın diğer tüm hataları (redirect_uri_mismatch, invalid_client, her hafta oturumun kapanması…) çözümleriyle birlikte: [Kendi Google anahtarınızla YouTube Music](youtube-google-key) (İngilizce).

**Resmi yol: "quota exceeded".** YouTube Data API anahtar başına günde yaklaşık 100 aramaya izin verir. Büyük listeler için hızlı yolu kullanın.

## Kişisel sunucular {#personal-servers}

**Ampache: "Ampache şifreyi reddetti".** Trackhop, Ampache'ye onun Subsonic API'siyle, *Subsonic / Navidrome* olarak bağlanır. Ampache bu girişleri ayrı bir **Subsonic şifresiyle** denetler, web sayfasında kullandığınız şifreyle değil. Ampache'de *Tercihler → Hesap*'ı açın, bir *Subsonic şifresi* belirleyin (veya *API anahtarınızı* kopyalayın), kaydedin ve Trackhop'ta şifre olarak onu girin. Kullanıcı adı aynı kalır.

**Plex: yeni liste nereye gidiyor?** "Yeni liste oluşturan" bir senkronizasyon, Plex'in kendi uygulamaları gibi sunucuda bir müzik listesi oluşturur; Plex'te *Playlists* altında görünür.

## Web girişi bağlanmıyor

Hızlı yollar girişi servisin kendi sayfasında yapar. Sayfa eski bir hesabı hatırlıyorsa (çoğu zaman Google ile girilmiş bir hesap) ve bağlayıcı bağlanmadan kalıyorsa, bağlayıcıda *⋮ → Baştan başla*'yı kullanın: oturumu kapatır ve Trackhop'un o siteden sakladıklarını unutur. Sonra yeniden bağlayın. Servisteki hesabınıza dokunulmaz. Yine de bağlanmıyorsa *Ayarlar → Gelişmiş → Günlük* üzerinden [bildirin](sorun-bildirme): rapor, girişin nereye kadar ilerlediğini söyler.

## Zamanlanmış senkronizasyonlar çalışmıyor

Bazı telefonlar (Samsung, Xiaomi, Huawei, Oppo) arka plandaki uygulamaları durdurur. *Ayarlar → Senkronizasyon → Zamanlanmış senkronizasyonlar çalışmıyor mu? → Pil ayarlarını aç* yolunu izleyin ve Trackhop'u pil optimizasyonunun dışında bırakın. Sistemin yarıda kestiği zamanlanmış bir senkronizasyon kendiliğinden devam eder (günlükteki "paused by the system … will resume" normaldir).

**Arka planda senkronizasyon düzenli çalışır mı?** Zamanlanmış bir senkronizasyon uygulama kapalıyken de çalışır ve telefon yeniden başlatıldıktan sonra devam eder. Tam zamanı Android belirler: birkaç dakika geç, pil tasarrufunda daha da geç başlayabilir. *Senkronizasyonlar* sayfası her birinin en son ne zaman çalıştığını ve bir sonraki çalışmasını gösterir. Gece gündüz belirli saatler istiyorsanız, senkronizasyonları sürekli açık bir bilgisayarda, [Docker](docker) veya [Trackhop Desktop](desktop) ile çalıştırın.

## Bir senkronizasyon çok sayıda şarkı kaldırmak istiyor

*Kaldırmaları yansıt* açıkken 10'dan fazla şarkıyı ve hedefin dörtte birinden fazlasını kaldıracak bir senkronizasyonun kaldırmaları bekletilir, yeni şarkılar yine de eklenir: durumu *Kaldırmalar bekliyor* olur. *Çift yönlü* bir senkronizasyonda, ortak şarkıların dörtte biri ediyorsa iki şarkı yeter. Duruma dokunup **önizlemeyi** açın: kaynak bu şarkıları gerçekten kaybettiyse *Bu … parçayı hedeften kaldır* (beğenilen şarkılarda *Bu … şarkının beğenisini kaldır*) kutusunu işaretleyip oradan çalıştırın; değilse servis eksik bir liste vermiştir ve hiçbir şey kaldırılmamalıdır. Yalnızca *Kaynak kendini yeniliyor* açık olan tek yönlü bir senkronizasyon bu kadar çok şarkıyı sormadan kaldırır. Hedefteki yinelenenler (aynı şarkının iki sürümü) de burada görünür. Servisin kendisi verdiğinden daha fazla şarkı sayıyorsa, senkronizasyon hiçbir şeyi değiştirmeden durabilir ve bunu söyler.

**Her şarkıyı sakla (arşiv)** olarak ayarlanmış bir senkronizasyon hiçbir zaman bir şey kaldırmaz, bu yüzden bekleyen kaldırma da olmaz: hedefi yalnızca büyür.

## Yapıştırılan bağlantı tanınmıyor

Listenin paylaşım bağlantısını kullanın (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, kısa Spotify bağlantıları da olur). Albüm ve sanatçı bağlantıları çalma listesi değildir.

## Duraklat ve durdur hemen etki etmiyor

İkisi de adımlar arasında devreye girer. Uzun bir adım sürerken (büyük bir listeyi okumak, bir web oynatıcısını başlatmak) kart, bunun geçerli adımdan sonra olacağını söyler.

[Başlarken](baslarken) · [Listeleri senkronize tutma](calma-listesi-senkronizasyonu) · [Tüm rehber sayfaları](./)
