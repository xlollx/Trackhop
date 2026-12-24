---
title: "समस्या निवारण: Spotify, Apple Music और सिंक"
description: "Trackhop के लॉग में दिखने वाली गड़बड़ियाँ कैसे ठीक करें, हर सेवा के हिसाब से: Spotify, Apple Music, Amazon Music, YouTube Music और आपके अपने सर्वर।"
lang: hi
i18n: troubleshooting
---

# समस्या निवारण

ऐप में दिखने वाली हर गड़बड़ी *Settings → Advanced → Log* में भी मिलती है। अगर आपकी समस्या यहाँ नहीं है, तो [समस्या की रिपोर्ट करना](reporting-a-problem) (अंग्रेज़ी में) देखें।

## Spotify

**अपनी key के साथ "Spotify refused the request (Forbidden)"।** फ़रवरी 2026 से Spotify के *Development Mode* वाले ऐप सिर्फ़ वही प्लेलिस्ट पढ़ सकते हैं जो जुड़े हुए अकाउंट ने बनाई हैं या जिनमें वह साझेदार है: न दूसरों की, न Spotify की अपनी बनाई हुई (Discover Weekly, Release Radar, एडिटोरियल प्लेलिस्ट)। आपकी अपनी प्लेलिस्ट और पसंद किए गए गाने चलते हैं। ये ऐप सिर्फ़ उन्हीं अकाउंट के लिए काम करते हैं जो developer.spotify.com पर ऐप के *User Management* में दर्ज हैं। किसी और की प्लेलिस्ट के लिए उसके गाने Spotify में अपनी प्लेलिस्ट में कॉपी करें और उसे सिंक करें, या क्विक रूट (*Spotify (web)*) इस्तेमाल करें, जो हर वह प्लेलिस्ट पढ़ लेता है जिसे आपका अकाउंट खोल सकता है।

**"Spotify did not hand out a token"।** वेब सेशन को फिर से साइन-इन चाहिए: *Accounts → Spotify (web) → Disconnect*, फिर दोबारा कनेक्ट करें।

## Apple Music

**"The library needs an active Apple Music subscription"।** Apple सिर्फ़ सब्सक्राइबर को लाइब्रेरी पढ़ने और बदलने देता है। सब्सक्रिप्शन के बिना Apple Music न सोर्स बन सकता है, न टारगेट।

**Apple Music से गाने नहीं हटते।** डेवलपर टोकन के साथ Trackhop, Apple का API इस्तेमाल करता है, जो प्लेलिस्ट से गाने नहीं हटा सकता: mirror removals वाले सिंक Apple Music में सिर्फ़ जोड़ते हैं, और रिपोर्ट में यह लिखा होता है। Apple Music को Apple ID के साइन-इन से कनेक्ट करें, तब गाने हटेंगे भी।

## Amazon Music

**"The Amazon session has expired" या "served the player to a signed-out visitor"।** Amazon का सेशन खत्म हो गया है: *Accounts → Amazon Music → Disconnect*, फिर दोबारा कनेक्ट करें। अगर साइन-इन स्क्रीन अपने आप बंद न हो, तो *Done* पर टैप करें।

**"Amazon Music updated its web player (… is no longer known)"।** Amazon ने अपना प्लेयर बदल दिया है और कनेक्टर को अपडेट चाहिए। [Amazon Music capture](amazon-music-capture) (अंग्रेज़ी में) देखें और हमें बताएँ।

**Amazon की प्लेलिस्ट को Trackhop से पब्लिक या प्राइवेट नहीं किया जा सकता।** यह Amazon Music में बदलें। नाम बदला जा सकता है: GitHub या F-Droid वाले ऐप से, या Trackhop Bridge 1.11.0 या उससे नए वर्शन के साथ।

## YouTube Music

**पहले बड़े सिंक में लंबे विराम।** बहुत सारी खोजों के बाद Google उस पते को धीमा कर देता है जहाँ से वे आती हैं; ऐप बताए गए समय तक रुकता है और फिर आगे बढ़ता है। एक हज़ार गानों के पहले सिंक में एक-दो घंटे लग सकते हैं; उसके बाद सिर्फ़ नए गाने खोजे जाते हैं।

**आधिकारिक रूट: "Access blocked: Trackhop has not completed the Google verification process"।** अपनी Google key के साथ आपका Gmail पता उस key के **टेस्ट यूज़र** में होना चाहिए (Google Auth Platform › Audience › Test users), और आपको उसी अकाउंट से साइन इन करना होगा। यह और Google की बाकी सभी गड़बड़ियाँ (redirect_uri_mismatch, invalid_client, हर हफ़्ते साइन-आउट होना…) और उनका हल: [अपनी Google key के साथ YouTube Music](youtube-google-key) (अंग्रेज़ी में)।

**आधिकारिक रूट: "quota exceeded"।** YouTube Data API हर key पर दिन में करीब 100 खोजों की अनुमति देता है। बड़ी प्लेलिस्ट के लिए क्विक रूट इस्तेमाल करें।

## आपके अपने सर्वर {#personal-servers}

**Ampache: "Ampache refused the password"।** Trackhop, Ampache से उसके Subsonic API के ज़रिए, *Subsonic / Navidrome* के रूप में जुड़ता है। Ampache इन साइन-इन को एक अलग **Subsonic पासवर्ड** से जाँचता है, उसके वेब पेज वाले पासवर्ड से नहीं। Ampache में *Preferences → Account* खोलें, *Subsonic Password* सेट करें (या अपनी *API key* कॉपी करें), सेव करें और Trackhop में वही पासवर्ड के तौर पर डालें। यूज़रनेम वही रहता है।

**Plex: नई प्लेलिस्ट कहाँ जाती है?** "नई प्लेलिस्ट बनाने" वाला सिंक सर्वर पर एक म्यूज़िक प्लेलिस्ट बनाता है, जैसे Plex के अपने ऐप बनाते हैं; Plex में वह *Playlists* के नीचे दिखती है।

## वेब साइन-इन कनेक्ट नहीं होता

क्विक रूट सेवा के अपने पेज पर साइन इन करते हैं। अगर पेज को कोई पुराना अकाउंट याद है (अक्सर Google से साइन इन किया हुआ) और कनेक्टर जुड़ता नहीं, तो कनेक्टर पर *⋮ → Start over* इस्तेमाल करें: वह साइन आउट करता है और उस साइट का जो कुछ Trackhop ने रखा था, उसे भूल जाता है। फिर दोबारा कनेक्ट करें। सेवा पर आपके अकाउंट में कुछ नहीं बदलता। फिर भी न जुड़े, तो *Settings → Advanced → Log* से [रिपोर्ट करें](reporting-a-problem) (अंग्रेज़ी में): रिपोर्ट बताती है कि साइन-इन कहाँ तक पहुँचा।

## शेड्यूल किए गए सिंक नहीं चलते

कुछ फ़ोन (Samsung, Xiaomi, Huawei, Oppo) बैकग्राउंड के ऐप रोक देते हैं। *Settings → Syncing → Scheduled syncs not running? → Open battery settings* खोलें और Trackhop को बैटरी ऑप्टिमाइज़ेशन से बाहर रखें। सिस्टम ने जिस शेड्यूल किए गए सिंक को बीच में रोका हो, वह अपने आप आगे बढ़ता है (लॉग में "paused by the system … will resume" सामान्य है)।

## सिंक बहुत सारे गाने हटाना चाहता है

*Mirror removals* चालू होने पर, अगर सिंक 10 से ज़्यादा गाने और टारगेट के एक-चौथाई से ज़्यादा हिस्सा हटाने वाला हो, तो हटाना रोक लिया जाता है, जबकि नए गाने फिर भी जुड़ते हैं: उसका स्टेटस *Removals on hold* होता है। *Two-way* सिंक में दो गाने भी काफ़ी हैं, अगर वे दोनों तरफ़ के साझा गानों का एक-चौथाई हों। स्टेटस पर टैप करके **प्रीव्यू** खोलें: अगर सोर्स से वे गाने सच में हट गए हैं, तो *Remove these … tracks from the target* पर टिक करें और वहीं से चलाएँ; अगर नहीं, तो सेवा ने अधूरी सूची दी है और कुछ भी नहीं हटाना चाहिए। शेड्यूल किए गए सिंक अपने आप कभी इतने गाने नहीं हटाते, जब तक उनमें *This playlist changes by itself* चालू न हो। टारगेट के डुप्लिकेट (एक ही गाना दो बार, दो वर्शन में) भी यहीं दिखते हैं।

**Keep every track (archive)** पर सेट सिंक कभी कुछ नहीं हटाता, इसलिए उसमें कुछ रुका भी नहीं रहता: उसका टारगेट बस बढ़ता है।

## पेस्ट किया गया लिंक पहचाना नहीं जाता

प्लेलिस्ट का शेयर लिंक इस्तेमाल करें (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, Spotify के छोटे लिंक भी)। ऐल्बम और कलाकार के लिंक प्लेलिस्ट नहीं होते।

## पॉज़ और स्टॉप तुरंत असर नहीं करते

ये दो चरणों के बीच काम करते हैं। जब कोई लंबा चरण चल रहा हो (बड़ी प्लेलिस्ट पढ़ना, वेब प्लेयर शुरू करना), तो कार्ड बताता है कि यह मौजूदा चरण के बाद होगा।

[शुरुआत करें](shuruaat-karen) · [प्लेलिस्ट सिंक में रखें](playlist-sync-mein-rakhein) · [गाइड के सभी पेज](./)
