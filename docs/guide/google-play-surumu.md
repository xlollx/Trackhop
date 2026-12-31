---
bridge: false
title: "Google Play sürümünde Spotify ve diğerleri, üç adımda"
description: "Google Play'deki Trackhop Spotify, YouTube Music veya Amazon Music'e giriş yapamıyor mu? Ücretsiz Trackhop Bridge'i ekleyin ya da GitHub sürümüne geçin."
lang: tr
i18n: google-play-version
---

# Google Play sürümünde Spotify ve diğerleri, üç adımda

Google Play'deki Trackhop yalnızca servislerin resmi arayüzlerini kullanır. Bazıları sıradan bir kullanıcının sahip olmadığı şeyler ister: Spotify kendi geliştirici uygulamanızı, YouTube Music bir Google Cloud anahtarı ister; Amazon Music'in ise açık bir arayüzü yoktur. Ücretsiz **Trackhop Bridge** uygulaması hepsi için hızlı girişi ekler: servisin kendi sayfasında, tarayıcıdaki gibi giriş yaparsınız, hepsi bu.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Trackhop Bridge'i indir</a></p>

## Başlamadan önce

Hızlı giriş, servislerin resmi API'lerini değil, kendi web oynatıcılarının kullandığı arayüzleri kullanır. Bu, o servislerin kullanım koşullarına aykırıdır, bir servis bir şeyi değiştirdiğinde çalışmayabilir ve en kötü durumda servis, giriş yaptığınız hesabı kısıtlayabilir. Şifreniz yalnızca servisin sayfasında yazılır ve asla saklanmaz. Ayrıntılar: [Connector plugins](/plugin-interface) (İngilizce).

## 1. İndirin

Bu sayfayı telefonunuzda açın ve **Trackhop Bridge'i indir**'e dokunun. Açılan sayfada adı `.apk` ile biten dosyaya dokunun (*Assets* altında). Tarayıcınız dosyanın zararlı olabileceğini söyleyebilir: Google Play dışından gelen her uygulamada bu uyarı çıkar. Bridge açık kaynaktır, kodu [GitHub'da](https://github.com/xlollx/Trackhop-Bridge).

## 2. Kuruluma bir kez izin verin

İndirilen dosyayı açın. Android, tarayıcınızın uygulama yükleyip yükleyemeyeceğini sorar: **Ayarlar**'a dokunun, bu kaynaktan yüklemeye izin verin, geri dönün ve **Yükle**'ye dokunun. Bunu yalnızca bir kez yaparsınız; sonra anahtarı yeniden kapatabilirsiniz.

## 3. Açın ve giriş yapın

**Trackhop Bridge**'i açın ve servise dokunun, örneğin **Spotify**. Uyarıyı okuyun, Spotify'ın kendi sayfasında giriş yapın, hepsi bu: Trackhop'ta *Hesaplar › Bağlayıcı ekle* artık Spotify'ı hızlı girişle gösterir. Bridge, kendisinin yeni bir sürümü çıktığında size haber verir.

## Ya da: her şeyi içinde olan tek uygulama

[GitHub'daki Trackhop APK'sı](https://github.com/xlollx/Trackhop/releases/latest) (ve [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) sürümü) bu girişleri zaten içerir, yani Bridge gerekmez; GitHub sürümü güncellemelerini de tek dokunuşla yükler. Google Play sürümünü kaldırmadan önce bir yedek kaydedin (*Ayarlar › Yedekleme ve geri yükleme*) ve dosyayı uygulamanın dışında tutun: kaldırınca uygulamanın verileri silinir. Sonra kaldırın, bu sürümü yükleyin ve yedeği geri yükleyin, adım adım [Switching between builds](versions#switching-between-builds) (İngilizce) bölümünde.

[Başlarken](baslarken) · [Sorun giderme](sorun-giderme) · [Tüm rehber sayfaları](./)
