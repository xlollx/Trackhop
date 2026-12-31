---
title: Spotify प्लेलिस्ट को Apple Music में ट्रांसफ़र करें
description: एक ओपन-सोर्स Android ऐप से Spotify प्लेलिस्ट और पसंद किए गए गाने मुफ़्त में Apple Music में ले जाएँ और उन्हें सिंक रखें। कोई खाता नहीं, कोई सीमा नहीं, Mac की ज़रूरत नहीं।
lang: hi
i18n: spotify-apple
faq: transfer
---

# Spotify प्लेलिस्ट को Apple Music में ट्रांसफ़र करें

Apple Music पर जा रहे हैं, या दोनों इस्तेमाल कर रहे हैं? Trackhop आपकी Spotify प्लेलिस्ट और पसंद किए गए गाने Apple
Music में कॉपी करता है और चाहें तो बाद में **उन्हें सिंक भी रखता है**। यह Android फ़ोन पर चलता है: मुफ़्त, ओपन
सोर्स, कोई Trackhop खाता नहीं और गानों की संख्या की कोई सीमा नहीं।

## आपको क्या चाहिए

- Android 8.0 या नए वर्शन के लिए [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) (यह
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) पर भी उपलब्ध है)।
- एक Apple Music सब्सक्रिप्शन और एक Spotify खाता।
  Android ऐप में मुफ़्त Spotify खाता काफ़ी है: GitHub या F-Droid वाला ऐप सीधे, Google Play या AppGallery
  वाला मुफ़्त [Trackhop Bridge](google-play-version) जोड़ने पर। बाकी मामलों में आपकी अपनी Spotify कुंजी
  चाहिए, जो Spotify सिर्फ़ Premium खातों को देता है। अपनी कुंजी के साथ ऐप
  सिर्फ़ वही प्लेलिस्ट पढ़ सकता है जो आपने बनाई हैं या जिनमें आप सहयोग करते हैं।

## चरण-दर-चरण

1. **Connect Spotify** (*Accounts → Add connector → Spotify*)।
2. **Connect Apple Music**: ऐप के भीतर Apple के अपने पेज पर अपने Apple ID से साइन-इन करें।
3. **एक प्लेलिस्ट:** *Syncs → New sync*, स्रोत *Spotify* और प्लेलिस्ट (या *Liked songs*),
   लक्ष्य *Apple Music* और *create a new playlist*। **एक साथ कई:** *Tools → Transfer many
   playlists*।
4. **Check the preview** देखें, सिंक चलाएँ और जिन कुछ गानों के लिए कोई विकल्प चुनना ज़रूरी हो, उन्हें **review** में देखें।

## ध्यान देने योग्य बातें

- जहाँ Apple Music में रिकॉर्डिंग का ISRC कोड उपलब्ध है, वहाँ गानों का मिलान पहले उसी कोड से किया जाता है, फिर शीर्षक, कलाकार
  और अवधि के आधार पर। संदिग्ध मिलान भी जोड़ा जा सकता है: बाद में वह **review** में दिखता है, जहाँ न मिले गाने भी सुझावों के साथ रहते हैं।
- Apple ID से साइन-इन करने पर, Apple Music की ओर सिंक करने से वे गाने भी हटा दिए जाते हैं जो Spotify
  प्लेलिस्ट से हट चुके हैं। डेवलपर टोकन के साथ ऐसा नहीं हो सकता: Apple का API ऐप्स को प्लेलिस्ट में गाने जोड़ने देता है, लेकिन उनसे हटाने की
  अनुमति नहीं देता। इसलिए सिंक नए गाने जोड़ता है और जब कोई गाना प्लेलिस्ट से हटता है, तो अपनी रिपोर्ट में इसकी जानकारी देता है।
- कंप्यूटर पर [Trackhop Desktop](desktop) और [Docker](docker) [ब्राउज़र के ज़रिए](desktop#sign-in-with-the-browser) Apple Music में साइन-इन करते हैं (प्रीव्यू)।

[शुरुआत करें](getting-started) · [Apple Music से Spotify](apple-music-to-spotify) · [गाइड के सभी पेज](./)

{% include related-transfers.html %}
