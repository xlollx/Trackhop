---
title: JioSaavn प्लेलिस्ट को Spotify, YouTube Music, Apple Music या किसी भी सेवा पर ले जाएँ
description: Trackhop की मदद से किसी सार्वजनिक JioSaavn प्लेलिस्ट, एल्बम या गाने को उसके लिंक से Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL या अपने सर्वर पर ले जाएँ—बिना JioSaavn खाते के। नि:शुल्क और ओपन सोर्स।
lang: hi
i18n: jiosaavn
---

# JioSaavn: स्रोत के तौर पर सार्वजनिक प्लेलिस्ट

JioSaavn के पास Trackhop जैसे ऐप्स के लिए कोई आधिकारिक इंटरफ़ेस नहीं है, लेकिन इसके लिए उसकी ज़रूरत भी नहीं है: किसी **सार्वजनिक प्लेलिस्ट, एल्बम या गाने** का लिंक किसी भी दूसरी सेवा—Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Navidrome, Jellyfin, Plex या प्लेलिस्ट फ़ाइल—पर सिंक करने के स्रोत के रूप में काम करता है, और इसके लिए JioSaavn खाते की ज़रूरत नहीं होती।

यह सुविधा केवल GitHub/F-Droid बिल्ड, Docker और इस साइट से डाउनलोड किए गए Trackhop Desktop में उपलब्ध है। स्टोर बिल्ड में केवल आधिकारिक कनेक्टर होते हैं, इसलिए उनमें यह नहीं मिलता।

## लिंक का इस्तेमाल करें

1. JioSaavn में प्लेलिस्ट, एल्बम या गाना खोलें और **Share → Copy link** चुनें। इस तरह के लिंक पहचाने जाते हैं: `https://www.jiosaavn.com/featured/…/…`, `https://www.jiosaavn.com/s/playlist/…/…/…`, `https://www.jiosaavn.com/album/…/…` और `https://www.jiosaavn.com/song/…/…`।
2. Trackhop में नया सिंक शुरू करें और लिंक को स्रोत के रूप में पेस्ट करें (या JioSaavn ऐप से उसे Trackhop में शेयर करें)। हमेशा की तरह गंतव्य चुनें।
3. सिंक बाकी सिंक की तरह ही चलता है—मैन्युअली या तय समय-सारणी पर: JioSaavn प्लेलिस्ट में गाने बढ़ते हैं, तो आपकी कॉपी भी बढ़ती है।

[सर्वर](docker) और Trackhop Desktop में, नए सिंक के स्रोत के रूप में **JioSaavn (public links, unofficial)** चुनें और अगले चरण में लिंक पेस्ट करें।

## क्या उम्मीद करें

- **केवल पढ़ने के लिए।** JioSaavn कभी गंतव्य नहीं होता: वहाँ कुछ भी नहीं लिखा जाता।
- **मिलान** शीर्षक, कलाकारों, एल्बम और अवधि के आधार पर होता है, क्योंकि JioSaavn ISRC नहीं देता। Spotify, YouTube Music और Apple Music पर ज़्यादातर बॉलीवुड, पंजाबी और तमिल रिलीज़ के शीर्षक एक जैसे होते हैं; कहीं और अलग तरह से लिखा गाना समीक्षा में चला जाता है, जहाँ आप सही गाना चुन सकते हैं।
- **लंबी प्लेलिस्ट** को एक-एक सेकंड के अंतर पर, पेज-दर-पेज पढ़ा जाता है; अधिकतम 10,000 गाने तक।

## समस्या आने पर

- *"This JioSaavn link is private or doesn't exist: only public links work"*: प्लेलिस्ट निजी है, हटा दी गई है, या लिंक गलत टाइप किया गया है।
- *"JioSaavn changed its site; Trackhop needs an update"*: Trackhop साइट के अपने पेजों की तरह ही लिंक पढ़ता है, किसी आधिकारिक इंटरफ़ेस के ज़रिए नहीं, और साइट में कुछ बदलाव हुआ है। नया वर्ज़न आने पर Trackhop अपडेट करें, या [समस्या की रिपोर्ट करें](reporting-a-problem)।

यह भी देखें [शेयर किए गए लिंक](shared-links) और [NetEase Cloud Music और QQ Music](netease-qq-music)।

[गाइड के सभी पेज](./)
