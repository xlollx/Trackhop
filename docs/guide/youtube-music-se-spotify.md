---
title: YouTube Music की प्लेलिस्ट Spotify में ट्रांसफर करें
description: YouTube Music की प्लेलिस्ट और पसंदीदा गाने Spotify में मुफ़्त कॉपी करें और उन्हें सिंक में रखें। ओपन सोर्स, Android, Windows, macOS, Linux और Docker पर, बिना किसी अकाउंट के।
lang: hi
i18n: ytm-spotify
faq: transfer
---

# YouTube Music की प्लेलिस्ट Spotify में ट्रांसफर करें

Trackhop आपकी YouTube Music प्लेलिस्ट और पसंदीदा गाने Spotify में ट्रांसफर करता है और बाद में उन्हें मैन्युअली या तय समय पर **सिंक में भी रख सकता है**। यह मुफ़्त और ओपन सोर्स है, और इसके लिए Trackhop अकाउंट नहीं चाहिए: सब कुछ आपके फ़ोन या कंप्यूटर पर चलता है।

## ज़रूरी चीज़ें

- Android 8.0 या उससे नए वर्शन के लिए [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) ([F-Droid](https://f-droid.org/packages/com.xlollx.songport/) पर भी उपलब्ध), Windows, macOS और Linux के लिए [Trackhop Desktop](desktop), या [Docker सर्वर](docker)।
- YouTube Music के लिए आपका Google अकाउंट और Spotify अकाउंट।
  Android ऐप में मुफ़्त Spotify खाता काफ़ी है: GitHub या F-Droid वाला ऐप सीधे, Google Play या AppGallery
  वाला मुफ़्त [Trackhop Bridge](google-play-version) जोड़ने पर। बाकी मामलों में आपकी अपनी Spotify कुंजी
  चाहिए, जो Spotify सिर्फ़ Premium खातों को देता है।

## चरण-दर-चरण

1. **Connect YouTube Music** (*Accounts → Add connector → YouTube Music*): Google के पेज पर साइन इन करें।
2. **Connect Spotify**.
3. **एक प्लेलिस्ट:** *Syncs → New sync* चुनें, source में *YouTube Music* और प्लेलिस्ट (या *Liked songs*) चुनें, target में *Spotify* और *create a new playlist* चुनें। **एक साथ कई प्लेलिस्ट:** *Tools → Transfer many playlists* चुनें।
   यह विकल्प Android ऐप में है; Desktop और Docker पर *Playlists* में सेवा खोलें, प्लेलिस्ट पर टिक करें, *Copy the ticked playlists to* में Spotify चुनें, आगे भी सिंक चलता रहे इसके लिए *Keep them in sync (daily)* पर टिक करें, और *Copy* दबाएँ: कॉपी बिना प्रीव्यू के तुरंत शुरू हो जाती है।
   पसंदीदा गाने, एल्बम और कलाकार: हर एक के लिए अलग *New sync* बनाएँ। अपनी Google कुंजी के साथ Trackhop सिर्फ़ प्लेलिस्ट और पसंदीदा गाने पढ़ता है।
   *Transfer many playlists* में, जिस प्लेलिस्ट का इन दोनों सेवाओं के बीच सिंक पहले से है, उसका वही सिंक फिर चलता है; *New sync* एक और सिंक बनाता है।
4. **Preview** करें, सिंक चलाएँ और Spotify में उपलब्ध न होने वाले गानों के लिए **review** देखें।

## कुछ ज़रूरी बातें

- YouTube Music में गाने और वीडियो दोनों होते हैं: Spotify पर गाना खोजने के लिए वीडियो के शीर्षक को "artist - title" के रूप में पढ़ा जाता है। अगर Spotify पर किसी गाने का सिर्फ़ कोई दूसरा वर्शन है, तो Trackhop उसे जोड़ सकता है।
  संदिग्ध मिलान सिंक के बाद **review** में दिखते हैं। हर दूसरा वर्शन वहाँ नहीं दिखता, जैसे रीमास्टर:
  अगर वर्शन आपके लिए मायने रखता है, तो प्लेलिस्ट भी देख लें।
- तय समय पर चलने वाली सिंक YouTube Music प्लेलिस्ट के बढ़ने के साथ Spotify को अपडेट रखती है; **mirror removals** के साथ गाने हटाने की जानकारी भी सिंक होती है।
- इसके उलट: [Spotify से YouTube Music](spotify-to-youtube-music)।

[शुरुआत करें](getting-started) · [समस्या निवारण](troubleshooting) · [गाइड के सभी पेज](./)

{% include related-transfers.html %}
