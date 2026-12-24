---
title: "Spotify çalma listesini alfabetik sıralama"
description: "Bir çalma listesini şarkı adına veya sanatçıya göre A'dan Z'ye, en eskiden ya da en yeniden başlayarak sıralayın veya karıştırın. Spotify, YouTube Music, Apple Music ve diğerlerinde uygulamayla ya da tarayıcınızda bir çalma listesi dosyasından. Ücretsiz ve açık kaynaklı."
lang: tr
i18n: sort-alpha
---

# Spotify çalma listesini alfabetik sıralama

Bir çalma listesi, şarkıların eklendiği sırayı korur. Listeyi ada göre A'dan Z'ye, sanatçıya göre
A'dan Z'ye, en eskiden ya da en yeniden başlayarak veya rastgele bir sırada görmek için Trackhop iki
yol sunar: uygulamada, çalma listesinin bulunduğu serviste ya da tarayıcınızda bir çalma listesi
dosyasından. İki durumda da özgün çalma listesi olduğu gibi kalır.

## Spotify, YouTube Music veya Apple Music'te bir çalma listesini nasıl sıralarım?

1. Trackhop'ta **servisi bağlayın** (*Hesaplar → Bağlayıcı ekle*): Spotify, YouTube Music, Apple
   Music, TIDAL, Deezer ve diğerleri.
2. *Araçlar → Yeni çalma listesi oluştur…* öğesini açın ve çalma listesini seçin.
3. Nasıl oluşturulacağını seçin: **sıralı** (sanatçıya, ada, albüme, yıla, eklenme tarihine veya
   süreye göre, istenirse ters sırada) ya da **karışık**.
4. Trackhop bu sırayla **yeni bir çalma listesi** oluşturur. Eskisine dokunulmaz; yalnızca sıralı
   olanı istiyorsanız eskisini sonradan silin.

Aynı ekran ayrıca
[çalma listelerini birleştirmeyi, bölmeyi ve yinelenenleri kaldırmayı](merge-playlists-remove-duplicates)
da sağlar (İngilizce).

## Hesap yok mu? Tarayıcınızda bir çalma listesi dosyasını sıralayın

[Çalma listesini yeniden sırala](/tr/reorder) bir dosya üzerinde çalışır; servis ve oturum açma
gerekmez:

1. **Çalma listesini dosya olarak edinin.** Trackhop, servisteki herhangi bir çalma listesini dışa
   aktarır ([Bir çalma listesini CSV veya M3U olarak dışa aktarma](calma-listesi-csv-aktarma)); Exportify CSV'si, M3U
   veya XSPF dosyası, iTunes ya da Apple Music kitaplığı ve rekordbox dışa aktarımı da açılır.
2. **Dosyayı sayfaya bırakın.**
3. **Bir sıra seçin**: ada veya sanatçıya göre, A'dan Z'ye veya Z'den A'ya, en eskiden ya da en
   yeniden başlayarak veya karışık. Sayfa şarkıları yeni sırayla listeler; böylece bir şey
   kaydetmeden önce sonucu görürsünüz.
4. Çalma listesini istediğiniz biçimde **indirin**: CSV, M3U, XSPF, JSPF, WPL, ZPL veya düz bir liste.

Dosya sayfada okunur. Hiçbir şey yüklenmez.

## Burada "A'dan Z'ye" ne demek

- Büyük harfler ve vurgu işaretleri sayılmaz: "Émilie", E'lerin yanında yer alır.
- Sayılar sayı olarak sıralanır: "Track 2", "Track 10"dan önce gelir.
- İsimler yazıldığı gibi sıralanır; bu yüzden "The Beatles" T harfinin altında yer alır.
- Eşit olan iki şarkı diğer alana göre sıralanır: aynı sanatçı ise ada göre, aynı ad ise sanatçıya
  göre. İkisinde de eşit olanlar önceki sıralarını korur.
- Sıralanacak bir şeyi olmayan şarkı, örneğin sanatçısı olmayan, A'dan Z'ye sıralamada da Z'den A'ya
  sıralamada da en sona gider.

## Şarkıların eklenme tarihine göre sıralama

En eskiden ya da en yeniden başlayarak sıralama, dosya her şarkının ne zaman eklendiğini söylüyorsa
çalışır: Exportify CSV'si söyler, iTunes veya Apple Music kitaplığı, rekordbox dışa aktarımı ve bazı
JSON dosyaları da öyle. Düz bir M3U ya da başka bir araçtan gelen CSV genellikle söylemez: sayfa
bunu belirtir ve bu iki sırayı devre dışı bırakır. Tarihi olmayan şarkılar en sona gider.

## Karıştırma

**Karıştır** rastgele bir sıra verir, **Yeniden karıştır** başka bir sıra. Olası her sıra diğerleri
kadar olasıdır ve yeni dosya, çalma listesinin bu sırayla saklanacak hâlidir.

## Sıralı dosyayı bir servise geri koyma

Bir çalma listesi dosyası bir senkronizasyonun **kaynağı** olabilir: *Araçlar → Dosya çalma
listeleri → Dosya içe aktar*, ardından *Bir hizmete gönder*, onu Trackhop'un yazabildiği herhangi bir
serviste çalma listesine dönüştürür. Adım adım anlatım için
[Bir çalma listesini CSV veya M3U olarak dışa aktarma](calma-listesi-csv-aktarma#and-back-in).
