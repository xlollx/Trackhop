---
title: "प्लेलिस्ट को अपने आप सिंक में रखें: यह कैसे काम करता है"
description: "Trackhop में शेड्यूल किया गया सिंक कैसे काम करता है: सोर्स और टारगेट, कितनी बार चलता है, क्या जोड़ता और हटाता है, और सबसे लोकप्रिय जोड़ियाँ।"
lang: hi
i18n: sync-playlists
---

# प्लेलिस्ट को अपने आप सिंक में रखें

प्लेलिस्ट को एक बार कॉपी करना आसान है; दो कॉपी को एक जैसा बनाए रखना ही झंझट है। Trackhop का **सिंक** सोर्स प्लेलिस्ट और टारगेट को याद रखता है और टारगेट को आपके कहने पर या शेड्यूल पर अपडेट करता है: नए गाने जुड़ते हैं, और **Mirror removals** के साथ हटाए गए गाने वहाँ से भी हट जाते हैं।

## सिंक क्या करता है

- **सोर्स और टारगेट**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; पसंद किए गए गाने और सेव किए गए ऐल्बम भी।
- **शेड्यूल**: हर घंटे, हर 6 घंटे में, रोज़, हर हफ़्ते आपके चुने हुए दिन, या तय दिनों पर। फ़ोन पर, [Trackhop Desktop](desktop) पर (जब तक कंप्यूटर चालू है) या हमेशा चालू रहने वाले [Docker सर्वर](docker) पर। फ़ोन पर बनाया गया सिंक [अपने सर्वर को सौंपा जा सकता है](phone-and-server)। (ये तीनों पेज अंग्रेज़ी में हैं।)
- **शुरू से सावधान**: प्रीव्यू दिखाता है कि क्या बदलेगा, इससे पहले कि कुछ लिखा जाए; बहुत सारे गाने हटाने से पहले आपकी पुष्टि ली जाती है, जब तक आपने यह न बताया हो कि सोर्स खुद बदलता है (*changes by itself*); अगर सब कुछ पढ़ा न जा सका, तो कुछ नहीं हटता।
- **जब सोर्स बदले**: सिर्फ़ नए गाने जोड़ें (डिफ़ॉल्ट), **नया वर्शन कॉपी करें** (हटाए गए गानों के साथ) या **हर गाना रखें** (आर्काइव: कभी कुछ नहीं हटता, नए गाने अंत में जुड़ते हैं)। आर्काइव उन प्लेलिस्ट के लिए है जो खुद बदलती रहती हैं, जैसे Discover Weekly, Release Radar, daylist या कोई चार्ट: ऐसे सोर्स के ठीक नीचे दोनों विकल्प दिखते हैं, और Desktop व Docker के पेज पर भी यही तीन विकल्प हैं।
- **एक ही सेवा काफ़ी है**: सोर्स और टारगेट एक ही अकाउंट की दो प्लेलिस्ट हो सकती हैं (Discover Weekly को उसी Spotify की अपनी प्लेलिस्ट में), और अगर आपके पास एक ही सेवा है, तो ऐप तैयार आइडिया सुझाता है। देखें: [सिर्फ़ एक सेवा के साथ](shuruaat-karen#सिर्फ़-एक-सेवा-के-साथ)।
- **क्रम**: चाहें तो Spotify, TIDAL, YouTube Music, Deezer, Jellyfin और Navidrome पर टारगेट सोर्स का क्रम बनाए रखता है (आर्काइव में नहीं)।
- **दोतरफ़ा**: एक स्विच उल्टी दिशा का सिंक जोड़ देता है, यानी आप एक तरफ़ जो जोड़ते हैं वह दूसरी तरफ़ भी पहुँचता है; **Removals too** के साथ एक तरफ़ से हटाया गया गाना दूसरी तरफ़ से भी हट जाता है। विस्तार से: [two-way playlist sync](two-way-sync) (अंग्रेज़ी में)।
- **व्यवस्थित**: पसंदीदा सिंक पर स्टार लगाएँ, रंगों को नाम दें, टैग जोड़ें और इन्हीं से खोजें व फ़िल्टर करें ([कैसे](organise-syncs), अंग्रेज़ी में)। Telegram, ntfy, Discord वगैरह पर [नोटिफ़िकेशन](notification-channels) (अंग्रेज़ी में) बताते हैं कि क्या बदला।

## सबसे ज़्यादा इस्तेमाल होने वाली जोड़ियाँ

- [Spotify से YouTube Music](spotify-se-youtube-music) · [YouTube Music से Spotify](youtube-music-se-spotify)
- [Spotify से Apple Music](spotify-se-apple-music) · [Apple Music से Spotify](apple-music-se-spotify)
- [Deezer से Spotify](deezer-se-spotify) · [TIDAL से Spotify](tidal-se-spotify) · [Amazon Music से Spotify](amazon-music-se-spotify)
- [अपने पसंद किए गए गाने ट्रांसफ़र करें](pasandida-gaane-transfer)
- अंग्रेज़ी में: [Spotify और TIDAL](spotify-to-tidal) · [Spotify और Amazon Music](spotify-to-amazon-music) · [Spotify और Qobuz](spotify-qobuz) · [Apple Music और YouTube Music](apple-music-to-youtube-music) · [Spotify और आपका Navidrome, Jellyfin या Plex](spotify-to-navidrome-jellyfin)

कितना खर्च है (कुछ नहीं) और क्या चाहिए: [मुफ़्त प्लेलिस्ट सिंक](muft-playlist-sync)। कुछ गड़बड़ है? [समस्या निवारण](samasya-nivaran)।

[शुरुआत करें](shuruaat-karen) · [गाइड के सभी पेज](./)
