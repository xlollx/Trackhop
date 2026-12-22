---
title: Spotify, YouTube Music, Apple Music और अन्य सेवाओं के बीच मुफ़्त प्लेलिस्ट सिंक
description: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Navidrome, Jellyfin और Plex के बीच मुफ़्त में प्लेलिस्ट सिंक करें। कोई सब्सक्रिप्शन नहीं, ट्रैकों की कोई सीमा नहीं, कोई अकाउंट नहीं। Android, Windows, macOS, Linux और Docker पर उपलब्ध ओपन सोर्स ऐप।
lang: hi
i18n: transfer
faq: transfer
---

# मुफ़्त प्लेलिस्ट सिंक, बिना किसी छिपी शर्त के

ज़्यादातर प्लेलिस्ट सिंक सेवाएँ सिर्फ़ एक हद तक मुफ़्त होती हैं: एक बार में एक प्लेलिस्ट, ट्रैकों की सीमा,
और ऑटोमैटिक सिंक के लिए सब्सक्रिप्शन। Trackhop **सभी सुविधाओं के साथ पूरी तरह मुफ़्त है**: हर
सिंक, हर प्लेलिस्ट, हर ट्रैक, तय शेड्यूल पर, जब तक आप इसका इस्तेमाल करें। यह ओपन सोर्स है और
आपके अपने फ़ोन या कंप्यूटर पर चलता है, इसलिए न सर्वर का बिल भरना पड़ता है और न आपको कुछ और खरीदने के लिए उकसाया जाता है।

## यहाँ "मुफ़्त" का क्या मतलब है

- **कोई पेड प्लान नहीं।** अनलॉक करने के लिए कुछ नहीं है: शेड्यूल्ड सिंक, mirror removals, पसंद किए गए गाने,
  बड़ी प्लेलिस्ट और हर सेवा—सब कुछ उसी मुफ़्त ऐप में मिलता है।
- **ट्रैक या प्लेलिस्ट की कोई सीमा नहीं।** पूरी लाइब्रेरी एक साथ ट्रांसफ़र करें या दर्जनों प्लेलिस्ट सिंक करें।
- **कोई अकाउंट नहीं।** आपको Trackhop पर साइन अप नहीं करना पड़ता; बस अपनी इस्तेमाल की जाने वाली म्यूज़िक सेवाएँ कनेक्ट करें।
- **आपके लॉगिन आपके पास ही रहते हैं।** वे आपके डिवाइस पर एन्क्रिप्ट होकर सेव रहते हैं, किसी Trackhop
  सर्वर पर नहीं (ऐसा कोई सर्वर है ही नहीं)।
- **किसी भी बिल्ड में कोई विज्ञापन नहीं**: [GitHub](https://github.com/xlollx/Trackhop/releases/latest),
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), ऐप स्टोर, [Trackhop Desktop](desktop)
  और [Docker server](docker)।
- **ओपन सोर्स** (AGPL-3.0): कोई भी कोड पढ़ सकता है, इसे बिल्ड कर सकता है और देख सकता है कि यह क्या करता है।

## आप क्या-क्या सिंक कर सकते हैं

- **सेवाएँ**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, और आपका अपना
  Navidrome/Subsonic, Jellyfin या Plex सर्वर।
- **क्या**: प्लेलिस्ट, पसंद किए गए गाने और फ़ेवरिट, सेव किए गए ऐल्बम।
- **कितनी बार**: अपने हाथ से, हर घंटे, हर 6 घंटे में, रोज़ या हफ़्ते में एक बार। नए गाने टारगेट में जुड़ जाते हैं;
  **mirror removals** के साथ डिलीट किए गए गाने भी हट जाते हैं। पहली बार चलाने से पहले प्रीव्यू दिखता है, और
  बड़े पैमाने पर गाने हटाने से पहले आपकी पुष्टि ली जाती है।

सिंक कैसे काम करता है, इसके बारे में और जानें: [प्लेलिस्ट सिंक में रखें](sync-playlists)।

## यह कहाँ चलता है

| | किसके लिए अच्छा है |
|---|---|
| [Android ऐप](getting-started) | फ़ोन से तय शेड्यूल पर सिंक करने के लिए |
| [Trackhop Desktop](desktop) (Windows, macOS, Linux) | रोज़ इस्तेमाल होने वाला कंप्यूटर; चालू रहने पर सिंक करता रहता है |
| [Docker server](docker) | NAS, होम सर्वर या Raspberry Pi: चौबीसों घंटे सिंक करता है |

## तीन चरणों में शुरुआत करें

1. Trackhop इंस्टॉल करें ([Android](getting-started), [डेस्कटॉप](desktop) या [Docker](docker))।
2. *Accounts → Add connector* में जाकर दो सेवाएँ कनेक्ट करें।
3. सोर्स प्लेलिस्ट और टारगेट चुनें, शेड्यूल तय करें और पहली बार चलाने से पहले प्रीव्यू देख लें।

## लोकप्रिय सेवाओं के जोड़े

- [Spotify से YouTube Music](spotify-to-youtube-music) · [YouTube Music से Spotify](youtube-music-to-spotify)
- [Spotify से Apple Music](spotify-to-apple-music) · [Apple Music से Spotify](apple-music-to-spotify)
- [Spotify से TIDAL](spotify-to-tidal) · [TIDAL से Spotify](tidal-to-spotify)
- [Spotify से Deezer](spotify-to-deezer) · [Deezer से Spotify](deezer-to-spotify)
- [Spotify से Amazon Music](spotify-to-amazon-music) · [Amazon Music से Spotify](amazon-music-to-spotify)
- [Spotify से Navidrome, Jellyfin या Plex](spotify-to-navidrome-jellyfin)

किसी पेड टूल से आ रहे हैं? Trackhop और [Soundiiz](soundiiz-alternative),
[TuneMyMusic](tunemymusic-alternative) तथा [FreeYourMusic](freeyourmusic-alternative) की तुलना देखें।

[शुरुआत करें](getting-started) · [गाइड के सभी पेज](./)
