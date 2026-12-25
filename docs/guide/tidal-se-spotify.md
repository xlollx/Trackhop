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
- एक मुफ़्त TIDAL डेवलपर key: ऐप सही पेज खोलता है और हर चरण दिखाता है।

## चरण-दर-चरण

1. **TIDAL कनेक्ट करें** (*Accounts → Add connector → TIDAL*): ऐप हर चरण दिखाता है।
2. **Spotify कनेक्ट करें**।
3. *Syncs → New sync*: सोर्स में *TIDAL* और एक प्लेलिस्ट, टारगेट में *Spotify* और *Create a new playlist*। पसंदीदा गानों के लिए दोनों तरफ़ *Liked songs* चुनें; सेव किए गए ऐल्बम और फ़ॉलो किए गए कलाकारों का अपना-अपना सिंक होता है।
4. **Preview** खोलें और सिंक चलाएँ। Spotify पर क्या नहीं है, यह देखने के लिए सिंक के कार्ड पर लिखी स्थिति पर टैप करें, जैसे *Not found: 3*; Desktop और Docker पर कार्ड में *Review* लिंक है।

**एक साथ कई प्लेलिस्ट**: Android ऐप में *Tools → Transfer many playlists*। Desktop और Docker पर *Playlists* में TIDAL खोलें, प्लेलिस्ट पर टिक करें, *Copy the ticked playlists to* में Spotify चुनें, आगे भी सिंक चलता रहे इसके लिए *Keep them in sync (daily)* पर टिक करें, और *Copy* दबाएँ: कॉपी बिना प्रीव्यू के तुरंत शुरू हो जाती है।

## ध्यान देने योग्य बातें

- अपनी Spotify key के साथ गाने ISRC से खोजे जाते हैं, यानी रिकॉर्डिंग का वह कोड जो TIDAL देता है: अगर Spotify पर वही रिकॉर्डिंग है, तो वही मिलती है। बिना key वाला साइन-इन इस कोड से नहीं खोज सकता, इसलिए शीर्षक, कलाकार और अवधि से फ़ैसला होता है।
- उल्टी दिशा में: [Spotify से TIDAL](spotify-se-tidal)।

[शुरुआत करें](shuruaat-karen) · [समस्या निवारण](samasya-nivaran) · [गाइड के सभी पेज](./)

{% include related-transfers.html %}
