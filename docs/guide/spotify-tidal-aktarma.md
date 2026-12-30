---
title: "Spotify çalma listelerini TIDAL'a aktarma, ücretsiz"
description: "Spotify çalma listelerini, beğenilen şarkıları, albümleri ve sanatçıları TIDAL'a ücretsiz ve sınırsız aktarın, senkronize tutun. Android, bilgisayar veya Docker."
lang: tr
i18n: spotify-tidal
faq: transfer
questions:
  - q: "Spotify kitaplığımı ücretli bir plan olmadan TIDAL'a taşıyabilir miyim?"
    a: "Trackhop ile evet: ücretli plan ve şarkı sınırı yok. Gerekenler, iki serviste de hesap ve uygulamanın oluşturmanıza yardım ettiği ücretsiz bir TIDAL geliştirici anahtarı."
  - q: "Spotify'da beğendiğim şarkılar TIDAL'da da beğenilen şarkılar olur mu?"
    a: "Evet, hem kaynak hem hedef Beğenilen şarkılar ise: sıradan bir listeye değil, My Collection › Tracks bölümüne giderler. Kayıtlı albümlerin ve takip edilen sanatçıların da koleksiyonda kendi yerleri vardır. Android uygulamasında Birden çok çalma listesi aktar bu hedefleri kendisi seçer; ancak bunlar için TIDAL'a zaten bir senkronizasyonunuz varsa o kendi hedefini korur."
  - q: "Ücretsiz Spotify hesabıyla çalışır mı?"
    a: "Android uygulamasında evet: GitHub veya F-Droid sürümü doğrudan, Google Play veya AppGallery sürümü ücretsiz Trackhop Bridge uygulaması eklenince. Desktop ve Docker için kendi Spotify geliştirici anahtarınız gerekir; Spotify bunu yalnızca Premium hesaplara verir."
---

# Spotify çalma listelerini ve beğenilen şarkıları TIDAL'a aktarma

Trackhop, Spotify'daki **çalma listelerinizi, beğenilen şarkılarınızı, kayıtlı albümlerinizi ve takip ettiğiniz sanatçıları** şarkı sınırı olmadan TIDAL'a kopyalar. Burada bırakabilir ya da zamanlamayla çalıştırabilirsiniz: iki servisi de kullandığınız sürece Spotify'a eklediğiniz şarkılar TIDAL'a da gelir. Ücretsiz ve açık kaynaktır, Trackhop hesabı gerekmez.

## Gerekenler

- Size uyan Trackhop sürümü (tabloya bakın).
- Bir TIDAL hesabı ve **ücretsiz bir TIDAL geliştirici anahtarı**. Uygulama doğru sayfayı açar ve her adımı gösterir; siz tek bir kodu geri kopyalarsınız.
- Bir Spotify hesabı.

| Sürüm | Spotify | TIDAL |
|---|---|---|
| Android, [GitHub](https://github.com/xlollx/Trackhop/releases/latest) veya [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Spotify'ın sayfasında giriş: anahtarsız, ücretsiz hesapla da | Kendi ücretsiz anahtarınız |
| Android, Google Play veya AppGallery | Ücretsiz [Trackhop Bridge](google-play-surumu) ile: Spotify'ın sayfasında giriş, anahtarsız. Onsuz: Premium hesaptan kendi Spotify anahtarınız | Kendi ücretsiz anahtarınız |
| [Desktop](desktop) (Windows, macOS, Linux) ve [Docker](docker) | Premium hesaptan kendi Spotify anahtarınız | Kendi ücretsiz anahtarınız |

Kendi anahtarınızla Spotify, Trackhop'a yalnızca sizin oluşturduğunuz veya ortak çalıştığınız listeleri gösterir. Başka bir liste için şarkılarını önce kendi listenize kopyalayın.

Anahtarsız giriş, Spotify'ın resmi arayüzünden değil web oynatıcısından geçer: Spotify oynatıcıyı değiştirdiğinde çalışmayabilir. TIDAL'a her sürümde resmi arayüzünden bağlanılır.

## Hepsini bir kerede taşıma

1. **Spotify'ı bağlayın**: *Hesaplar → Bağlayıcı ekle → Spotify*.
2. **TIDAL'ı bağlayın** ve anahtar adımlarını izleyin. Uygulamanın saydığı tüm izinleri (scopes) işaretleyin: yeni bir anahtarda TIDAL bunları kapalı bırakır; onlar olmadan listeleri veya koleksiyonu vermez.
3. *Araçlar → Birden çok çalma listesi aktar*'ı açın; bir tarafta Spotify, diğerinde TIDAL. İstediğiniz listeleri ve listenin başındaki *Beğenilen şarkılar*, *Kaydedilen albümler* ve *Takip edilen sanatçılar*'ı işaretleyin.
4. Başlatın. Listeler sırayla, her biri TIDAL'da aynı adlı yeni bir listeye kopyalanır. Beğenilen şarkılar, albümler ve sanatçılar TIDAL koleksiyonunuzdaki kendi yerlerine gider. TIDAL'a zaten senkronize ettikleriniz, kendi ayarları ve hedefiyle aynı senkronizasyonu yeniden kullanır: beğenilen şarkılarınız orada zaten sıradan bir listeye gidiyorsa yine oraya gider.
5. **Gözden geçirme** ekranını açın (senkronizasyon kartındaki duruma dokunun, örneğin *Bulunamadı: 3*; Desktop ve Docker'da *İncele* bağlantısına). TIDAL'da olmayan veya Trackhop'un emin olamadığı şarkılar önerilerle birlikte oradadır. Seçiminiz hatırlanır.

*Birden çok çalma listesi aktar* Android uygulamasındadır. Desktop ve Docker'da *Çalma listeleri* bölümünde Spotify'ı açın, listeleri işaretleyin, *İşaretli listeleri şuraya kopyala* kısmında TIDAL'ı seçin, devam etmesini istiyorsanız *Senkronize tut (her gün)* kutusunu işaretleyin ve *Kopyala*'ya basın: kopyalama önizleme olmadan hemen başlar. Orada beğenilen şarkılar, albümler ve sanatçılar için ayrı birer senkronizasyon gerekir: *Yeni senkronizasyon* formu yeni bir liste önerdiği için iki tarafta da aynı öğeyi seçin (*Beğenilen şarkılar*, *Kaydedilen albümler* veya *Takip edilen sanatçılar*). Tek bir liste için de senkronizasyon oluşturun: *Yeni senkronizasyon*, kaynak Spotify, hedef TIDAL ve yeni bir liste. **Önizleme**, bir şey yazılmadan önce neyin ekleneceğini gösterir.

## Spotify ve TIDAL'ı uyumlu tutma

Her aktarma senkronizasyon listenizde kalır: yeniden çalıştırabilir veya zamanlama verebilirsiniz: saatte bir, 6 saatte bir, her gün veya her hafta.

- Varsayılan olarak **yalnızca yeni şarkılar** eklenir: Spotify'a eklediğiniz TIDAL'a da eklenir.
- **Kaldırmaları yansıt**, Spotify'da artık olmayanı TIDAL'dan da kaldırır. Bir seferde çok sayıda şarkı kaldırılacaksa kaldırmalar onayınızı bekler; daylist veya Blend için olan *Kaynak kendini yeniliyor* seçeneği açıksa beklemez.
- **Çift yönlü**, hangi tarafı değiştirirseniz değiştirin iki listeyi aynı tutar ([nasıl çalışır](two-way-sync), İngilizce).

Tek bir serviste karar kıldığınızda senkronizasyonu silin. Listeler iki tarafta da olduğu gibi kalır.

## Şarkılar nasıl eşleştirilir

Her kaydın bir kodu vardır: **ISRC**. TIDAL'da bu kodla arama yapılabilir. Kendi anahtarınızla Spotify bu kodu verir ve TIDAL'da varsa aynı kayıt bulunur. Anahtarsız giriş kod vermez; bu yüzden Trackhop onu Deezer'ın herkese açık kataloğunda arar: hesap gerekmez, ayarlardan kapatabilirsiniz. Kod olmadığında ad, sanatçı ve süre belirler. Şüpheli bir eşleşme eklenebilir ve sonra gözden geçirme ekranında görünür.

## Yalnızca küçük, tek seferlik bir kopya gerekiyorsa

TIDAL'ın bunun için kendi sayfası var: TuneMyMusic ile yürütülen `tidal.com/transfer-music`. Baktığımızda, Aralık 2026'da, 500 şarkıya kadar ücretsizdi. Birkaç kısa liste için bu, anahtar oluşturmaktan daha az iştir. Trackhop, büyük bir kitaplıkta veya iki servisin uyumlu kalması gerektiğinde anlamlıdır.

[TIDAL'dan Spotify'a](tidal-spotify-aktarma) · [Beğenilen şarkılar](begenilen-sarkilari-aktarma) · [Başlarken](baslarken) · [Sorun giderme](sorun-giderme) · [Tüm rehber sayfaları](./)

{% include related-transfers.html %}
