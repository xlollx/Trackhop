---
title: "Trackhop'u kullanmaya başlayın: kurulum ve ilk senkronizasyon"
description: "Trackhop, çalma listelerini müzik servisleri arasında senkronize eder. Android APK'sını (GitHub, F-Droid), masaüstü veya Docker sürümünü kurun ve ilk senkronizasyonunuzu ayarlayın."
lang: tr
i18n: start
---

# Başlarken

**Songport artık Trackhop**: aynı uygulama, yeni adıyla (aynı alanda "SongPort" adında ilgisiz bir servis de bulunuyor); normal şekilde güncellenir, tüm veriler korunur ve eski bağlantılar çalışmaya devam eder.

## Kurulum

| Nereden | Notlar |
|---|---|
| [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Kaynak koddan F-Droid tarafından derlenir ve GitHub APK'sıyla aynı anahtarla imzalanır (yeniden üretilebilir derleme); bu nedenle ikisi birbirini güncelleyebilir. GitHub'ın birkaç sürüm gerisinde kalabilir. |
| [Obtainium](https://github.com/ImranR98/Obtainium) | `https://github.com/xlollx/Trackhop` adresini ekleyin: her yeni GitHub sürümü telefonunuza kendiliğinden gelir. |
| [GitHub Releases](https://github.com/xlollx/Trackhop/releases/latest) | Her sürümün imzalı APK'sı. |
| [Huawei AppGallery](https://appgallery.huawei.com/app/C119677919) | Mağaza sürümü: yalnızca resmi API'ler. Ücretsiz [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) eklentisi hızlı yolları ekler ([Hangi Trackhop?](versions)). |

Android 8.0 veya daha yeni.

## Bir servis bağlayın

*Hesaplar → Bağlayıcı ekle.* Birçok servise iki yoldan ulaşılabilir:

- **Hızlı yol** (Spotify, Apple Music, YouTube Music, Amazon Music, Deezer, SoundCloud ve daha fazlası): servisin kendi
  sayfasında, uygulamanın içinde açılan sayfada oturum açarsınız; tıpkı tarayıcıda olduğu gibi. Hiçbir şey oluşturmanız gerekmez. Resmi bir arayüz olmadığından
  site değiştiğinde çalışmayı bırakabilir (uygulama ilk oturum açmadan önce sizi uyarır).
  YouTube Music'te çalma listeleriniz bir marka hesabındaysa (ayrı bir kanalı olan hesap), oturum açtıktan sonra Hesaplar sayfasında
  bağlayıcının menüsündeki *YouTube Music kanalı* bölümünden o hesabı seçin.
  Deezer **Family** planında uygulama, oturum açar açmaz hangi profili kullanacağınızı sorar; daha sonra aynı menüdeki
  *Deezer profili* bölümünden değiştirebilirsiniz.
- **Resmi yol** (Spotify, YouTube Music, TIDAL, Apple Music): kendi adınıza ücretsiz bir geliştirici
  anahtarı oluşturursunuz (Spotify bunu yalnızca Premium hesaplara verir; Apple Music için Apple'ın ücretli geliştirici programı gerekir); uygulama birkaç dakika içinde sizi adım adım yönlendirir (YouTube için
  her tıklama ve her Google hatası da [bu kılavuzda](youtube-google-key) açıklanır. Uzun yöntemle bir Google anahtarı oluşturduysanız *Google Auth Platform › Audience › Test users* bölümüne kendi Gmail adresinizi ekleyin; aksi halde Google "Access blocked: has not completed the Google verification process" yanıtını verir. Google'ın Personal mode'unda test kullanıcısı gerekmez).
  Trackhop'un kendine ait bir Deezer uygulaması yoktur ve Deezer artık yeni uygulama kabul etmiyor: resmi yolu yalnızca
  zaten kendi uygulama kimliği olanlara sunulur (uygulamadaki *Deezer neden yok?* bölümü bunu açıklar).

Kişisel sunucular (Navidrome/Subsonic, Jellyfin, Emby, Plex) için yalnızca sunucu adresi ve giriş bilgileriniz gerekir.
**Jellyfin**'de **Quick Connect** ile de oturum açabilirsiniz: sunucu adresini girin, ardından kodu zaten oturum açtığınız
bir cihazdan onaylayın (parola gerekmez, böylece tek oturum açma ile de çalışır).
Subsonic sunucusu olarak bağlanan **Ampache**'de parola, hesap parolanız değildir:
[Sorun giderme](sorun-giderme#personal-servers) bölümüne bakın.
Dosyalar için başka bir şey gerekmez.

Bağlandıktan sonra hesaptaki *⋮ → Bağlantıyı test et* seçeneği; oturumu, çalma listelerini ve aramayı tek seferde denetler.

**Baştan başla**: web oturumu önceki bir hesabı hatırlayabilir (örneğin Google ile oturum açılmış bir hesabı)
ve sizi doğrudan o hesaba geri götürebilir. Bağlayıcıdaki *⋮ → Baştan başla*, bağlayıcı bağlı değil olarak görünse bile
oturumu kapatır ve Trackhop'un o siteye ait sakladığı her şeyi unutur; ardından yeniden bağlanın. Servisteki
hesabınıza dokunulmaz.

**Last.fm**: Aralık 2026'dan beri bir Last.fm API anahtarı yalnızca onu oluşturan hesapta **Last.fm Pro** olduğu sürece çalışır. GitHub ve F-Droid sürümleri, Desktop ve Docker, herkese açık bir profili anahtar olmadan yalnızca kullanıcı adıyla okuyabilir. Google Play, AppGallery ve Microsoft Store sürümleri bir Pro hesabının API anahtarını (ve shared secret değerini) ister. Bu anahtarla parolanızı da eklerseniz *Favori parçalar* hedef olarak da kullanılabilir (parola bir oturum almak için yalnızca bir kez kullanılır ve saklanmaz). Anahtarınız yoksa GitHub ve F-Droid sürümlerinde, Desktop ve Docker'da last.fm web sitesinde oturum açarak aynısını yapabilirsiniz (resmi olmayan yol; Desktop ve Docker'da tarayıcınızın çerezlerini yapıştırırsınız).

**Aynı servisin birden fazla hesabı**: aynı servisi yeniden ekleyin (*Hesaplar → Bağlayıcı ekle*); örneğin
iki Spotify hesabı veya iki Jellyfin sunucusu ve her birine bir ad verin. Aynı yayın servisinin iki
hesabı arasındaki senkronizasyon, arama yapmadan parçaları oldukları gibi kopyalar; kendi iki sunucunuz
arasında ise parçalar her zamanki gibi eşleştirilir. Masaüstü ve Docker'da bu işlem
*Servisler* sayfasından (*Başka hesap ekle*) yapılır.

## İlk senkronizasyon

*Senkronizasyonlar → Yeni senkronizasyon*: kaynağı (bir çalma listesi, beğenilen şarkılarınız, bir kitaplık bölümü veya bir bağlantı),
hedefi (mevcut bir çalma listesi veya "Yeni çalma listesi oluştur"; kaynağın adını kullanması için adı boş bırakın)
ve bir zamanlama seçin: birkaç saatte bir, her gün, **seçtiğiniz günde her hafta** ("Her hafta cumartesi, saat 09:00")
veya seçtiğiniz günlerde. Bilinmesi yararlı seçenekler:

- **Kaldırmaları yansıt**: kaynaktan kaldırılan parçalar hedeften de kaldırılır. Hedefin büyük bir bölümünü
  kaldıracak bir çalıştırma durur ve önizlemede sizin onaylamanızı bekler.
- **Her şarkıyı sakla (arşiv)**: hedeften hiçbir parça kaldırılmaz; yalnızca yeni parçalar
  sona eklenir. Kendiliğinden değişen çalma listeleri için tasarlanmıştır (Discover Weekly, Release Radar,
  bir daylist, bir liste): hedef, bu listelerde şimdiye kadar yer almış tüm şarkıları saklar. Kaynak bunlardan biriyse
  düzenleyici hemen altında şunu sorar: *En son sürümü kopyala (değiştir)* (kaldırmaları yansıtır, büyük değişimler
  beklenir) veya *Her şarkıyı sakla (arşiv)*. Arşiv, kaldırma ve sıralama seçeneklerini gizler.
- **Kaynak sırasını koru**: eklemeden sonra hedef, kaynağın sırasına göre düzenlenir (Spotify, YouTube
  Music, TIDAL, Deezer, Jellyfin, Navidrome/Subsonic).
- **Yalnızca Wi‑Fi**, **Etkin** ve eşleştirme kuralları.

Kaydettiğinizde **Önizleme** açılır: üstte parçaların nereden nereye gideceği ve hesaplama sırasındaki adımlar;
ardından sayılar (eklenecek, kaldırılacak, zaten hedefte, bulunamadı) ve listelerin kendileri.
*Şimdi çalıştır* altta kalır. Bulunamayan parçalar **İncele** bölümüne gider; burada hedefte
kendiniz arama yapabilir veya bir öneri seçebilirsiniz. Uygulama seçiminizi hatırlar.

**Bir şarkının sürümleri karışır mı?** Trackhop aynı sürümü arar. Hedefte şarkınız yalnızca canlı, remix, akustik veya karaoke olarak varsa onu kendiliğinden eklemez: size öneri olarak gösterir, siz seçersiniz. Küçük bir şüphesi olduğunda (tanımadığı bir baskı ya da orada yalnızca stüdyo sürümü bulunan canlı şarkınız) şarkıyı ekler ve *İncelenecek* olarak işaretler: *Doğru görünüyor* onu tutar, *Değiştir* değiştirir. Remaster aynı şarkı sayılır. Tek sınır: servis bir parçanın başka bir sürüm olduğunu belirtmiyorsa Trackhop bunu bilemez.

**Canlı sürümler**: alt başlığında bir konser belirtilen şarkı, "live" kelimesi olmasa bile canlı sayılır:
iTunes Festival, BBC Session, Live Lounge, MTV, On Tour ve diğer dillerde en vivo, ao
vivo, dal vivo, en directo, en concert veya Konzert. Kaynağın stüdyo albümü yerine canlı bir albümden (Live at…, Unplugged,
iTunes Festival…) gelen bir parçanın eşleştirilmesi o eşleşmenin puanını düşürür; böylece stüdyo kaydı kazanır.
"Live Forever" gibi başlıklar, Greatest Hits gibi derlemeler ve iki tarafta da aynı olan albüm bundan
etkilenmez. **Yalnızca stüdyo sürümleri** açıkken canlı kayıt asla kullanılmaz. Kaynak canlı olmadığı hâlde
daha önce canlı bir parçayla yapılmış bir eşleşme artık incelemede görünür: *Değiştir* onu değiştirir, *Doğru görünüyor* tutar ve
bir daha sorulmaz. Hiçbir şey kendiliğinden kaldırılmaz.

## Tek bir servisle

Trackhop tek bir servisle de kullanışlıdır. Bir servis bağlıyken boş *Senkronizasyonlar* sekmesi (ve
ilk oturum açmadan sonraki mesaj) hazır fikirler sunar; her biri sayfasını doldurulmuş olarak açar, siz de kontrol edip
kaydedersiniz:

- **Haftalık listeni her hafta kaydet**: Spotify'da Discover Weekly (hızlı yol), YouTube Music'te Discover Mix
  (hızlı yol), Apple Music'te New Music Mix (kitaplığınıza ekledikten sonra); aynı hesaptaki size ait
  bir çalma listesinde arşiv olarak saklanır.
- **Tüm çalma listelerini yedekle**, zamanlanmış olarak (Yedekleme sayfası).
- **Beğenilen şarkılar paylaşılabilir bir çalma listesi olarak**, aynı serviste ve sürekli güncel.
- **Ülkenin veya bölgenin listesi kitaplığında**: Apple Music'in ülkenize göre Top 100 listesi (veya Deezer'ın
  dünya listesi), servisinizde bir çalma listesi olarak her gün en yeni sürümüyle güncellenir.
- **Kopyaları temizle** (Araçlar) ve [**Hopback**](hopback-yil-ozeti) (Keşfet).

Aynı hesabın iki çalma listesi arasındaki senkronizasyon, kaynağın kendi parçalarını arama yapmadan ekler.
Yalnızca bir servisiniz ve birkaç senkronizasyonunuz varken Senkronizasyonlar sekmesinde küçük bir *Fikirler* kartı kalır;
× ile kapatabilirsiniz.

Spotify, resmi bağlantının (kendi geliştirici anahtarınızın) Spotify'ın kendi oluşturduğu çalma listelerini
(Discover Weekly, Release Radar, daylist) okumasına izin vermez: bu listeler boş veya eksik görünür.
Bu bir hata değil, Spotify'ın kuralıdır; hızlı yol bunları okuyabilir. [Sorun giderme](sorun-giderme#spotify) bölümüne bakın.

[Tüm kılavuz sayfaları](./)

## Görünüm

Ayarlar › Görünüm bölümünde tema (sistemi izle, açık veya koyu) ve **Stil** bulunur: varsayılan olarak Plak, ya da Classic,
Saten alüminyum ve Ceviz. **Duvar kâğıdından vurgular** (Android 12 ve üzeri, varsayılan olarak kapalı) düğmelere, seçimlere ve bağlantılara
duvar kâğıdınızın renklerini (Material You) verir; gerisi stilde kalır. Uygulama sistem yazı tipi boyutunu izler;
%130'un üzerinde alt çubuk yalnızca seçili sekmenin adını gösterir. **Kart stili**, senkronizasyon kartlarının görünümüyle ilgili ayarları bir araya getirir:
renkler, durum, geçmiş çalıştırmalar, **Kart boyutu** (Büyük, Orta, Küçük) ve **Minimal görünüm** (ızgarada küçük kutucuklar);
böylece ekrana daha fazla senkronizasyon sığar. Tablet veya yan tutulan telefonda sekmeler yan çubuğa geçer ve kartlar sütunlara dizilir.

## Sıra ve renkler

Tümünü senkronize et ve widget'lar listedeki sırayı izler. Bir kartı basılı tutup istediğiniz yere sürükleyin veya
*⋮ → Konuma taşı…* seçeneğini kullanıp numarayı yazın. *⋮ → Stil*, karta hazır renklerden birini veya istediğiniz herhangi bir rengi
(son daire) verir; renge bir ad verdiğinizde bu, bir renk adı oluşturur. *⋮ → Favorilere ekle*
senkronizasyona yıldız verir; düzenleyicideki **Etiketler** ise senkronizasyonları istediğiniz gibi gruplar. Listenin üstündeki arama ilk senkronizasyondan itibaren,
filtreler ise beş senkronizasyondan itibaren kullanılabilir: yalnızca istediğiniz kartları gösterirler. Daha fazlası
[Favoriler, renk adları ve etiketler](organise-syncs) sayfasında. Masaüstü ve Docker'da: her karttaki okları veya senkronizasyon sayfasındaki
konum alanını kullanın.
