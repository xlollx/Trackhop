---
title: Apple Music प्लेलिस्ट को Spotify में ट्रांसफ़र करें
description: एक मुफ़्त ओपन-सोर्स Android ऐप से अपनी Apple Music प्लेलिस्ट और लाइब्रेरी Spotify में ले जाएँ या उन्हें सिंक रखें। Mac या iPhone की ज़रूरत नहीं।
lang: hi
i18n: apple-spotify
faq: transfer
---

# Apple Music प्लेलिस्ट को Spotify में ट्रांसफ़र करें

Apple Music छोड़ रहे हैं, या दोनों इस्तेमाल कर रहे हैं? Trackhop आपकी Apple Music प्लेलिस्ट को Spotify में
ट्रांसफ़र करता है और चाहें तो बाद में **उन्हें सिंक भी रखता है**। यह Android फ़ोन पर चलता है: न Mac, न iPhone
और न किसी पेड ट्रांसफ़र सेवा की ज़रूरत। (Apple Music में ऐप के भीतर खुलने वाले वेब पेज से साइन-इन किया जाता है,
इसलिए यह सुविधा सिर्फ़ फ़ोन पर है: Trackhop Desktop और Docker से Apple Music तक नहीं पहुँचा जा सकता।)

## आपको क्या चाहिए

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest), Android 8.0 या उससे नए वर्शन पर।
- आपकी Apple Music सब्सक्रिप्शन और एक Spotify खाता।
  Android ऐप में मुफ़्त Spotify खाता काफ़ी है: GitHub या F-Droid वाला ऐप सीधे, Google Play या AppGallery
  वाला मुफ़्त [Trackhop Bridge](google-play-version) जोड़ने पर। बाकी मामलों में आपकी अपनी Spotify कुंजी
  चाहिए, जो Spotify सिर्फ़ Premium खातों को देता है।

## चरण-दर-चरण

1. **Connect Apple Music.** *Accounts → Add connector → Apple Music.* क्विक रूट से आप Apple के अपने पेज पर
   अपने Apple ID से साइन-इन करते हैं; इसके अलावा कुछ सेट अप करने की ज़रूरत नहीं।
2. **Connect Spotify**, क्विक रूट से या अपनी खुद की मुफ़्त डेवलपर कुंजी से।
3. **एक प्लेलिस्ट:** *Syncs → New sync* में स्रोत के तौर पर *Apple Music* और प्लेलिस्ट चुनें, लक्ष्य के तौर पर
   *Spotify* और *create a new playlist* चुनें। **एक साथ कई प्लेलिस्ट:** *Tools → Transfer many playlists* से
   चुनी हुई सभी प्लेलिस्ट एक ही बार में ट्रांसफ़र करें।
4. **Check the preview** में सब कुछ जाँचें, ट्रांसफ़र चलाएँ और जिन कुछ गानों के लिए कोई विकल्प चुनना ज़रूरी हो,
   उन्हें **review** में देखें।

## ध्यान देने योग्य बातें

- जहाँ दोनों सेवाओं में रिकॉर्डिंग का ISRC कोड उपलब्ध है, वहाँ मिलान उसी कोड से किया जाता है, इसलिए ज़्यादातर
  गानों का मिलान बिल्कुल सटीक होता है; बाकी गानों का मिलान शीर्षक, कलाकारों और अवधि के आधार पर होता है।
- आपकी **लाइब्रेरी** (Apple Music में जोड़े गए वे गाने जो किसी प्लेलिस्ट में नहीं हैं) भी स्रोत हो सकती है,
  और आपके सेव किए गए ऐल्बम भी।
- सिंक को शेड्यूल पर चलने दें, तो Apple Music में जोड़े गए नए गाने अपने आप Spotify में भी आ जाएँगे।

## अन्य ट्रांसफ़र

Spotify से Apple Music में ट्रांसफ़र भी इसी तरह होता है, और YouTube Music, TIDAL, Deezer, Amazon Music तथा
आपके अपने Navidrome, Jellyfin या Plex सर्वर के साथ भी: किसी भी स्रोत से किसी भी लक्ष्य तक।

[शुरुआत करें](getting-started) · [समस्या निवारण](troubleshooting) · [गाइड के सभी पेज](./)

{% include related-transfers.html %}
