---
title: "TIDAL की प्लेलिस्ट Spotify में मुफ़्त ट्रांसफ़र करें"
description: "TIDAL से प्लेलिस्ट, पसंदीदा गाने, सेव किए गए ऐल्बम और फ़ॉलो किए गए कलाकार Spotify में ले जाएँ, मुफ़्त और बिना गानों की सीमा के, और उन्हें सिंक में रखें।"
lang: hi
i18n: tidal-to-spotify
faq: transfer
---

# TIDAL की प्लेलिस्ट Spotify में ट्रांसफ़र करें

Trackhop आपकी TIDAL प्लेलिस्ट, पसंदीदा गाने, सेव किए गए ऐल्बम और फ़ॉलो किए गए कलाकार Spotify में ले जाता है, और उसके बाद उन्हें **सिंक में रख सकता है**। यह मुफ़्त और ओपन सोर्स है, Trackhop का कोई अकाउंट नहीं चाहिए और गानों की कोई सीमा नहीं।

## आपको क्या चाहिए

- Android 8.0 या नए वर्शन पर [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) (यह
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) पर भी उपलब्ध है), या [Trackhop Desktop](desktop) /
  [Docker सर्वर](docker)।
- आपका TIDAL अकाउंट और Spotify अकाउंट।
  Android ऐप में मुफ़्त Spotify खाता काफ़ी है: GitHub या F-Droid वाला ऐप सीधे, Google Play या AppGallery
  वाला मुफ़्त [Trackhop Bridge](google-play-version-hi) जोड़ने पर। बाकी मामलों में आपकी अपनी Spotify कुंजी
  चाहिए, जो Spotify सिर्फ़ Premium खातों को देता है।

## चरण-दर-चरण

1. **TIDAL कनेक्ट करें** (*Accounts → Add connector → TIDAL*): ऐप हर चरण दिखाता है।
2. **Spotify कनेक्ट करें**।
3. *Syncs → New sync*: स्रोत में *TIDAL* और कोई प्लेलिस्ट चुनें (या अपने पसंदीदा गानों के लिए *Liked songs*), लक्ष्य में *Spotify* और
   *create a new playlist* चुनें। एक साथ कई प्लेलिस्ट के लिए: *Tools → Transfer many playlists*।
   यह विकल्प Android ऐप में है; Desktop और Docker पर *Playlists* में सेवा खोलें, प्लेलिस्ट पर टिक करें, चुनें कि उन्हें कहाँ कॉपी करना है और
   *Copy* दबाएँ।
4. **Preview** खोलें, सिंक चलाएँ और जिन गानों के लिए कोई विकल्प चुनना ज़रूरी है उन्हें **review** में जाँचें।

## ध्यान देने योग्य बातें

- अपनी Spotify key के साथ गाने ISRC से खोजे जाते हैं, यानी रिकॉर्डिंग का वह कोड जो TIDAL देता है: अगर Spotify पर वही रिकॉर्डिंग है, तो वही मिलती है। बिना key वाला साइन-इन इस कोड से नहीं खोज सकता, इसलिए शीर्षक, कलाकार और अवधि से फ़ैसला होता है।
- उल्टी दिशा में: [Spotify से TIDAL](spotify-to-tidal) (अंग्रेज़ी में)।

[शुरुआत करें](shuruaat-karen) · [समस्या निवारण](samasya-nivaran) · [गाइड के सभी पेज](./)

{% include related-transfers.html %}
