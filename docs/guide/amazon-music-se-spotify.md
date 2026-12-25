---
title: "Amazon Music की प्लेलिस्ट Spotify में मुफ़्त ट्रांसफ़र करें"
description: "Amazon Music की प्लेलिस्ट Spotify में या उल्टी दिशा में मुफ़्त और बिना सीमा के ले जाएँ, और एक ओपन सोर्स Android ऐप से उन्हें सिंक में रखें।"
lang: hi
i18n: amazon-music-to-spotify
faq: transfer
---

# Amazon Music की प्लेलिस्ट Spotify में ट्रांसफ़र करें

Amazon Music दूसरे ऐप को आपकी प्लेलिस्ट पढ़ने का कोई सार्वजनिक तरीका नहीं देता, इसलिए ज़्यादातर ट्रांसफ़र सेवाएँ उसे छोड़ देती हैं या उसके पैसे लेती हैं। Trackhop, Amazon के अपने पेज पर Amazon Music में साइन इन करता है, आपकी प्लेलिस्ट Spotify में या उल्टी दिशा में कॉपी करता है, और उन्हें **सिंक में रख सकता है**। मुफ़्त और ओपन सोर्स, Android पर।

## आपको क्या चाहिए

- Android 8.0 या उससे नए वर्शन पर [GitHub](https://github.com/xlollx/Trackhop/releases/latest) या [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) वाला Trackhop। Google Play या AppGallery वाले वर्शन के साथ मुफ़्त ऐप [Trackhop Bridge](google-play-version-hi) भी चाहिए।
- आपका Amazon Music अकाउंट (Prime या Unlimited) और एक Spotify अकाउंट।

## चरण-दर-चरण

1. **Amazon Music कनेक्ट करें** (*Accounts → Add connector → Amazon Music*) और Amazon के पेज पर साइन इन करें।
2. **Spotify कनेक्ट करें**।
3. *Syncs → New sync*: सोर्स में *Amazon Music* और प्लेलिस्ट, टारगेट में *Spotify* और *create a new playlist* चुनें (या उल्टा)। एक साथ कई प्लेलिस्ट के लिए: *Tools → Transfer many playlists*।
4. **प्रीव्यू** देखें, चलाएँ, फिर **review** खोलें (सिंक के कार्ड पर लिखी स्थिति पर टैप करें, जैसे *Not found: 3*) और वे गाने देखें जिनके लिए आपको चुनना है।

## ध्यान देने योग्य बातें

- Trackhop, Amazon Music तक उसके वेब प्लेयर के इंटरफ़ेस से पहुँचता है, जो आधिकारिक नहीं है: आज यह चलता है, और Amazon के प्लेयर बदलने पर अपडेट की ज़रूरत पड़ सकती है।
- यह सिर्फ़ फ़ोन पर चलता है: [Trackhop Desktop](desktop) और [Docker](docker) Amazon Music में साइन इन नहीं करते।
- Amazon Music ISRC (रिकॉर्डिंग का कोड) नहीं देता, इसलिए मिलान मुख्य रूप से शीर्षक, कलाकार और अवधि से होता है। संदिग्ध मिलान भी जोड़ा जा सकता है, और बाद में वह review में दिखता है।
- Amazon Music में पसंद किए गए गाने, सेव किए गए ऐल्बम और फ़ॉलो किए गए कलाकार भी जाते हैं: देखें [Spotify से Amazon Music](spotify-se-amazon-music)।

[शुरुआत करें](shuruaat-karen) · [समस्या निवारण](samasya-nivaran) · [गाइड के सभी पेज](./)

{% include related-transfers.html %}
