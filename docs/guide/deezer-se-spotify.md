---
title: Deezer प्लेलिस्ट को Spotify पर ट्रांसफ़र करें
description: Deezer प्लेलिस्ट और पसंदीदा गाने मुफ़्त में Spotify पर ले जाएँ और उन्हें सिंक में रखें। ओपन सोर्स, Android, Windows, macOS, Linux और Docker पर उपलब्ध।
lang: hi
i18n: deezer-spotify
faq: transfer
---

# Deezer प्लेलिस्ट को Spotify पर ट्रांसफ़र करें

Trackhop आपकी Deezer प्लेलिस्ट और पसंदीदा गानों को Spotify पर कॉपी करता है और उन्हें **सिंक में भी रख सकता है**।
मुफ़्त और ओपन सोर्स; Trackhop अकाउंट की ज़रूरत नहीं और गानों की संख्या की कोई सीमा नहीं।

## आपको क्या चाहिए

- Android 8.0 या नए वर्शन पर [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) (यह
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) पर भी उपलब्ध है), या [Trackhop Desktop](desktop) /
  [Docker सर्वर](docker)।
- आपका Deezer अकाउंट और Spotify अकाउंट।
  Android ऐप में मुफ़्त Spotify खाता काफ़ी है: GitHub या F-Droid वाला ऐप सीधे, Google Play या AppGallery
  वाला मुफ़्त [Trackhop Bridge](google-play-version) जोड़ने पर। बाकी मामलों में आपकी अपनी Spotify कुंजी
  चाहिए, जो Spotify सिर्फ़ Premium खातों को देता है।

## चरण-दर-चरण

1. **Deezer कनेक्ट करें** (*Accounts → Add connector → Deezer*) और Deezer के पेज पर साइन इन करें। Trackhop का खुद का Deezer ऐप नहीं है, इसलिए नए उपयोगकर्ताओं को आधिकारिक Deezer साइन-इन का विकल्प नहीं मिलता (ऐप में *Why is there no Deezer?* इसकी वजह बताता है); यह साइन-इन GitHub, F-Droid, Desktop और Docker वर्शन में उपलब्ध है।
2. **Spotify कनेक्ट करें**।
3. *Syncs → New sync*: सोर्स में *Deezer* और एक प्लेलिस्ट, टारगेट में *Spotify* और *Create a new playlist*। पसंदीदा गानों के लिए दोनों तरफ़ *Liked songs* चुनें। सेव किए गए ऐल्बम और फ़ॉलो किए गए कलाकार सिर्फ़ Deezer के आधिकारिक API (नीचे देखें) से जाते हैं, इस साइन-इन से नहीं।
4. **Preview** खोलें और सिंक चलाएँ। Spotify पर क्या नहीं है, यह देखने के लिए सिंक के कार्ड पर लिखी स्थिति पर टैप करें, जैसे *Not found: 3*; Desktop और Docker पर कार्ड में *Review* लिंक है।

**एक साथ कई प्लेलिस्ट**: Android ऐप में *Tools → Transfer many playlists*। Desktop और Docker पर *Playlists* में Deezer खोलें, प्लेलिस्ट पर टिक करें, *Copy the ticked playlists to* में Spotify चुनें, आगे भी सिंक चलता रहे इसके लिए *Keep them in sync (daily)* पर टिक करें, और *Copy* दबाएँ: कॉपी बिना प्रीव्यू के तुरंत शुरू हो जाती है।

## ध्यान देने योग्य बातें

- Deezer Family प्लान में, उस प्रोफ़ाइल को चुनें जिसकी प्लेलिस्ट आप चाहते हैं (साइन-इन के बाद ऐप
  यह पूछता है; बाद में *Accounts → ⋮ → Deezer profile* से भी चुन सकते हैं)।
- Deezer के आधिकारिक API से (यह सिर्फ़ उनके लिए है जिनके पास पहले से ऐप ID है: Trackhop का अपना कोई ऐप ID नहीं है और Deezer अब नए ID नहीं
  बनाता), प्लेलिस्ट में ISRC कोड नहीं आता, इसलिए गानों का मिलान शीर्षक,
  कलाकार, एल्बम और अवधि से किया जाता है; क्विक साइन-इन ISRC को भी पढ़ता है। संदिग्ध मिलान भी जोड़ा जा
  सकता है: बाद में वह **review** में दिखता है, वहाँ उसे जाँच लें।
- किसी सार्वजनिक Deezer प्लेलिस्ट को सिर्फ़ उसके लिंक से, Deezer में साइन इन किए बिना भी सिंक किया जा सकता है।
- इसी तरह YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin और
  Plex पर भी ट्रांसफ़र किया जा सकता है।

[शुरुआत करें](getting-started) · [समस्या निवारण](troubleshooting) · [गाइड के सभी पेज](./)

{% include related-transfers.html %}
