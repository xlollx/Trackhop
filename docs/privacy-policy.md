---
title: Trackhop Privacy Policy
description: "How Trackhop handles your data: service tokens and server passwords are stored encrypted on your device only, never sent to the developer or third parties."
---
# Trackhop – Privacy Policy / Informativa sulla privacy

_Last updated / Ultimo aggiornamento: 2026-12-31_

## English

_This policy covers the app **Trackhop** (called Songport up to version 1.1), published on GitHub, F-Droid, Google Play and Huawei AppGallery: the same app, with no ads and no advertising SDK in any version._

**Controller**: Lorenzo Cannillo, the independent developer of Trackhop, xlollx@trackhop.org.

**What the app does**: syncs playlists between music services you connect (Spotify, Apple Music, YouTube Music,
TIDAL, Deezer) and local files. All processing happens **on your device**.

**Data processed**
- **Web sessions** of the built-in web connectors (the quick sign-in to
  YouTube Music, Amazon Music, Spotify, Apple Music and the other services that have one; GitHub and
  F-Droid version only): the cookies set by the service's own sign-in page,
  stored **only on the device**, encrypted, used only towards that service. Signing out deletes them.
- **Access tokens** for the connected music services (OAuth), stored **only on the device**, encrypted
  with the Android Keystore, and used solely to read and modify your playlists at your request. They
  are never sent to the developer or third parties. Remove them with "Disconnect" or by uninstalling.
- **Personal server credentials** (Subsonic/Navidrome, Jellyfin, Plex and the others) and Last.fm/ListenBrainz **usernames** entered by the user: stored encrypted on the device only, used only towards the server you specify.
- **Play counts of your personal server (optional, on by default)**: once a month the app reads how many times
  you played each song from your own Navidrome/Subsonic, Jellyfin, Emby, Plex or Lyrion server and keeps a copy
  (title, artist, number of plays), so that Hopback can tell your month and your year. The copies stay on the
  device (on your server or computer with Docker and Desktop): they are never sent anywhere and are not in logs
  or problem reports; a backup file you make carries a few of them. Turn it off, or delete them, where you
  choose what a Hopback is made from.
- **Yandex Music token (experimental; GitHub and F-Droid version, Docker and Desktop, not the store versions)**: the
  token you paste is kept on your device or server and sent only to Yandex Music (api.music.yandex.net), to
  read your account's number and name, your playlists and your liked songs. Nothing is written there. "Disconnect" deletes it.
- **Playlist content** (titles, artists, ISRC) read from the connected services to run syncs, plus a
  local match cache. Stays on the device.
- **Exact recording lookups (optional, on by default)**: for a track without an ISRC, the app asks Deezer's
  public catalogue (api.deezer.com) for the recording's ISRC: an anonymous search by title and artist, no
  account or token. Off in Settings › General.
- **MusicBrainz lookups in syncs (optional, on by default)**: when a sync writes to Navidrome/Subsonic,
  Jellyfin, Emby or Plex, the app asks the public music database MusicBrainz (musicbrainz.org) which
  recordings a track's ISRC stands for, to find the file tagged with that recording, and, for songs not
  found, the piece's other titles and, for Lidarr's list, the artist's id by name. When an artist's name
  is written in another script than Latin, a sync to any service asks for the artist's other names.
  Anonymous requests carrying the ISRC, an id MusicBrainz gave, or the artist's name (with an album's title
  when several artists share it): no account, token or playlist. Answers are kept on the device. Off with the
  same switch, Exact recording via Deezer in Settings › General: syncs then ask MusicBrainz nothing. The
  features below that name MusicBrainz (Concerts, Setlists, Records, Artist alerts…) still ask it, when each says.
- **Podcast directory lookups (only for followed podcasts)**: to match a show across services and to write
  an OPML file, the app asks Apple's public podcast directory (itunes.apple.com) for a show by its name or
  its Apple id. An anonymous request with the show's name or id only: no account, token or other data.
  Answers are kept on the device.
- **Spotify web connector (GitHub and F-Droid version)**: to talk to Spotify's web player backend the app
  reads the player's public JavaScript and, at most every six hours, a public list of the player's
  query identifiers hosted on GitHub (raw.githubusercontent.com). Both are anonymous downloads: no
  account data, token or playlist is sent with them.
- **Update check**: the version downloaded from GitHub asks GitHub's public API (api.github.com), at
  most twice a day, which is the latest Trackhop release, to show an arrow at the top when a newer one
  exists. It is an anonymous request: no account, token, playlist or device identifier is sent. It is not
  made when F-Droid or Obtainium installed the app, and it can be turned off in Settings › About. The
  Google Play version asks Google Play instead, through Google Play's own update service.
- **Notices from Trackhop**: at most once a day while you use it, Trackhop reads a small file on GitHub Pages
  (xlollx.github.io) that says whether a service has a known problem, and shows it to you in a sentence. It is an
  anonymous download: no account, token, playlist or device identifier is sent; as with any web request, GitHub sees
  your internet address. It is on where the automatic update check is on, and in the
  store versions. It is off, until you turn it on, in the F-Droid
  version, when F-Droid, Obtainium or a similar app installed Trackhop, and where you turned the update check off. You can
  turn it off in Settings › About.
- **Playlist generator (optional)**: if you connect your own AI account (OpenAI, Anthropic, Google Gemini
  or a compatible server you choose), the description you type, the optional reference tracks and the
  number of tracks are sent to that provider, under its own policy; your API key is stored encrypted on
  the device only. Nothing else (playlists, tokens) is sent for this. The feature is off until you add a key.
- **Songs from a text (Tools)**: the text you paste, or share to the app, is read on the device. The links to
  songs in it are looked up on the music services they belong to (as for "Music links from another service"
  below); no other address in it is opened. Only if you also tick "Ask your AI too", for that one text, the
  text itself is sent to the AI provider you connected, under its own policy: that can be a whole discussion
  or chat, with the names and words of other people in it. The box says so, with the provider's name and how
  much is sent, and is off again for the next text. Trackhop keeps the text only while you work on it.
  **An exported chat** (Telegram Desktop, WhatsApp) opened there is read on the device, once: only what names a
  song is taken from it (audio files' names, links to songs, "Artist - Title" lines). The other messages, and
  the names and numbers of the people in it, are not shown, kept, logged or sent, and it never goes to an AI.
  The links to songs are looked up as above.
- **Playlist generator without a key (optional)**: when you use it, the artist names you type (or the
  most frequent artists of the playlist you pick) are sent to the public music databases MusicBrainz
  (musicbrainz.org) and ListenBrainz (api.listenbrainz.org, labs.api.listenbrainz.org), and, for artists
  ListenBrainz has no data on, to Deezer's public catalogue (api.deezer.com): anonymous lookups, no
  account. If you connected ListenBrainz with your token, that token goes along to ListenBrainz.
- **Hopback from your listening (optional)**: when you make a Hopback from what you listened to
  (Discover › Hopback), the app reads the songs and artists you played most in the period you
  choose from the one service you pick: Last.fm or ListenBrainz (public statistics of your user name),
  Spotify (your top tracks and artists: this needs the Spotify permission "user-top-read", asked when
  you sign in; an older sign-in asks for it again only if you choose to sign in again) or, in the
  GitHub and F-Droid version, YouTube Music's listening history. For up to thirty of those songs that
  the service does not date, the title and artist are looked up in Deezer's public catalogue
  (api.deezer.com) for their release year and cover: anonymous searches, one at a time, no account.
  Hopback keeps only its figures and top five songs and artists, on the device.
- **Concerts (optional)**: when you tap Find concerts (Discover › Concerts), the names of the artists
  of the playlist you picked and the country you chose are sent to Ticketmaster's Discovery API
  (app.ticketmaster.com, under Ticketmaster's own privacy policy) and to the public music database
  MusicBrainz (musicbrainz.org). Only when you ask, never in the background; no account, no location,
  nothing else about you. If you add your own Ticketmaster key it goes along to Ticketmaster and is
  kept encrypted on the device. In the GitHub and F-Droid builds (and on Docker and Desktop, and in
  the store builds through a connector plugin that reads it), when the country is Italy, the artist
  names also go to Vivaticket (apigatewayb2cstore.vivaticket.com, read unofficially, under
  Vivaticket's own privacy policy). In the Android app, when the country is
  Italy and the app can open TicketOne's pages, the artist names are searched on TicketOne
  (www.ticketone.it) in a web view the app opens out of sight on your phone, like your own browser
  would (read unofficially, it may stop working): TicketOne sees your phone's connection and keeps its
  own cookies in that web view (only the necessary ones when it asks), under TicketOne's own privacy
  policy. No account, no sign-in, nothing typed but the artist's name. Ticket and search links open in your browser.
  The concerts' pictures and the records' covers are loaded from Ticketmaster's, Vivaticket's,
  TicketOne's and Discogs' image servers, like any web picture (turn them off in Settings › Images in Discover).
  The artists' own official sites are read too, for the dates they publish: their robots.txt, home page
  and tour page, and the public event list of the tour widget the site embeds (Bandsintown,
  rest.bandsintown.com, with the site's own widget id; Seated, cdn.seated.com). The site is the one
  MusicBrainz lists, else the one Wikidata (www.wikidata.org) lists for the artist: the artist's name is
  sent to Wikidata's public API. Those sites see your phone's connection and that a page was asked, like
  any visit; no account, no cookie, nothing about you.
- **Setlists (optional)**: when you tap Find setlists (Discover › Setlists), the names of the artists
  of the playlist you picked are sent to the setlist.fm API (api.setlist.fm, under setlist.fm's own
  privacy policy) when a setlist.fm key is set, otherwise to MusicBrainz (musicbrainz.org); a setlist.fm link you share or paste sends its setlist's id (or, without a key,
  opens its public page). Only when you ask, never in the background; no account, no location,
  nothing else about you. If you add your own setlist.fm key it goes along to setlist.fm and is kept
  encrypted on the device.
- **Records and merch (optional)**: when you tap Find records (Discover › Records and merch), the names
  of the artists of the playlist you picked are sent to the Discogs API (api.discogs.com, under Discogs'
  own privacy policy) and to MusicBrainz (musicbrainz.org). Only when you ask, never in the background;
  nothing else about you. If you add your own Discogs token it goes along to Discogs and is kept
  encrypted on the device. For the records and merch sold in their own shops, the app also asks the
  artist's own shops that MusicBrainz lists (an official shop on Shopify, the official site, the
  artist's Bandcamp) for their public product list: their robots.txt, `/products.json` and
  `/meta.json` on a Shopify shop, `/merch` on Bandcamp; on other shops, the public catalogue their
  platform gives every shopper (WooCommerce's Store API, Big Cartel's `/products.json`, a Squarespace
  shop page) or the product data their shop page carries for search engines. When MusicBrainz lists no
  site or shop for an artist, the artist's name is sent to Wikidata's public API (www.wikidata.org) for
  their official site; with the Spotify (web) connector connected, the artist's page on Spotify is read
  with your sign-in for its links and merch, never in the background. Those shops see your phone's connection and
  that a product list was asked, like any visit; no account, no cookie, nothing about you. Product
  pictures load from the shops' image servers (cdn.shopify.com, bcbits.com and the shops' own), like any web picture
  (turn them off in Settings › Images in Discover). Shop, Discogs and official-site links open in your
  browser, without any affiliate tag.
- **Artist alerts (optional)**: for the artists you follow in Discover (Followed artists), the app asks
  the same services as New releases, Concerts and Records and merch once a day (or a week), in the
  background: Deezer, MusicBrainz, Discogs, the artists' own shops, Ticketmaster only with your own key,
  and the country you last searched in Concerts. Only the names of the artists you follow are sent;
  what was found stays on the device. Turn it off in Settings or unfollow the artists. While you search
  for an artist to follow, the name you type is sent to MusicBrainz for the suggestions, and the
  artists shown are looked up on Deezer for their picture (not when Images in Discover is off).
- **Radio syncs (optional)**: to find a station by name, the name you type is sent to the public
  radio directory radio-browser.info (anonymous, no account). While a radio sync's window is open, the
  app briefly opens the station's stream every 2 minutes to read the title of the song on air, as any
  radio player would; the audio is not kept. The songs heard are saved in a playlist file on the device.
- **Links that carry songs (optional)**: when you share a playlist or a song as a trackhop.org/open link, its
  name and its songs (titles, artists, ISRC) are written in the link itself, after the "#". Your browser
  does not send that part to any server, ours included, and nothing is stored online. But the link is the
  list: whoever receives it, or is sent it on, can read it, and so can the messaging app it travels through.
  If you leave the choice on, a playlist's link also says where the same playlist is on the streaming services
  you ticked, as the playlist's own number there; never your account's name nor the address of a personal server.
  On the page, tapping a song opens a search for it on the music service you choose.
- **Shared playlists (optional)**: in a group, the members' Trackhop exchange the playlist's songs, who
  added or removed each one and when, and the name and service each member gave. They travel where the
  group's creator chose: a folder you already share (not encrypted: the company that stores it can read
  the files), an ntfy server (ntfy.sh or your own; encrypted on the device, so the server sees only that
  messages pass, and from which internet address) or the Trackhop server of someone in the group (whoever
  runs it can read them). An invite link carries the group's name and, for the last two, its key after
  the "#": anyone who has it can read the group.
- **Letting others follow a playlist (optional, off by default)**: turned on for a playlist, its link also
  carries a key: whoever has the link can read that playlist's songs and when each one came, and your name if
  you gave one. The songs travel through the ntfy server you choose (encrypted, as above) or your own
  Trackhop server. Whoever follows sends nothing, unless they choose to give a name; that name goes to you.
  The key stays after the "#" and never reaches trackhop.org.
- **Music links from another service**: when you share a song's link to the app, or paste one, the link may
  be sent to song.link (api.song.link) to find the same song on your service, and the song's public page,
  or Deezer's or Apple's public catalogue, may be read for its title. No account, token or playlist.
- **Synced lyrics (optional)**: when you ask Trackhop to look up lyrics for the songs on your own server,
  each song's artist, title, album and length are sent to LRCLIB (lrclib.net): no account.
- **Known AI artists (optional, off by default)**: with "Skip known AI artists" on, the app downloads the list
  from trackhop.org at most once a week. The comparison is made on the device.
- **Pictures from trackhop.org**: when no AI is set up, the Roast page shows a photo from
  trackhop.org (a short list and the picture, asked at most once a day and kept on the device). It is an
  anonymous request for a picture: nothing about you, your accounts or your playlists is sent.
- **Connections log**: the app keeps, on the device, the list of host names it has contacted and how
  many times (Settings › Developer options › Show connections), so you can verify the above yourself. Only host
  names, never content; you can clear it at any time.
- **Your own files in a Spotify playlist (optional)**: only in a sync where you turn on "Your own files too",
  the title, artist and album of those files are searched on the sync's other service, as for any other song.
  The files themselves are never read or sent.
- **On-device AI (Gemini Nano, optional)**: on phones that have it, the Roast, the playlist generator and "Songs from a text" can use
  Google's Gemini Nano through Android's AICore and Google's ML Kit library. The text it works on (playlist name,
  artists, titles, or the text you pasted) is processed on the phone and is not sent anywhere. ML Kit may send Google technical usage
  data (for example which feature ran and whether it worked, not your playlists), under Google's terms:
  https://developers.google.com/ml-kit/terms.

- **Web plugins (optional, not in the store versions)**: the list of plugins is a file on GitHub Pages, asked for when you open
  *Settings › Web plugins* and once a day while you have one; GitHub sees your internet address. A plugin you add is asked at its own address for its
  playlists; if you allow it, it also gets the links you paste for it or the title and artists of a song you look for, and a key
  you gave for it. It never gets your accounts or your other playlists. Trackhop's own plugins are files on GitHub Pages too.

- **"Report a problem" (Trackhop Community; optional, not in the store versions)**: you add it on the page of the web plugins. A report leaves only when
  you have read its text and approved it, one at a time. What is sent: that text (version, system, connected services, syncs and their last runs and, if you leave it on, the
  log of the last 24 hours), your note if you write one, and the fingerprint of a random key that serves to delete the report and to read its
  answer. Trackhop takes out what it recognizes as passwords, sign-ins, e-mails and addresses of your servers; titles and names can
  remain, of other people too: read it before you send it. No account, no e-mail and no number that recognizes your device.
  - Why, and on what basis: to find and fix the problem, with your consent (article 6(1)(a) GDPR), given for each report and withdrawn by deleting it.
  - Who reads it: the developer. A program on GitHub (USA) may read the reports at night to count them, and does not keep their text. No AI assistant reads them.
  - Where: a database in the European Union at Supabase, a US company that may also process data outside the EU under standard
    contractual clauses. Our tables do not store your internet address; Supabase's technical logs have it for a time of their own, and show it to us for one day.
  - How long: less than 30 days, the date is written on each report; if the database is stopped that day, until it starts again. *Delete my report* deletes it from our
    database at once. If you lost the device, write to the address above with the report's code.
  - Trackhop asks trackhop.org, on GitHub Pages, whether reports are open: like any connection it shows your internet address, and nothing else about you.

**This website (trackhop.org)**: no cookies, no analytics, no account. It is hosted on GitHub Pages, so GitHub
sees your internet address, like any web host, under its own privacy policy. A few choices (language,
colours) are kept in your browser only. The files you drop on the tools (converter, Hopback, duplicates and
the others) are read in your browser and never uploaded. The tools that look something up ask the public
service directly from your browser: Deezer, Apple's iTunes catalogue, Spotify's public link preview,
MusicBrainz, ListenBrainz, Last.fm or Wikidata, with the title, artist, link or user name you gave. Some
buttons and badges are pictures loaded from the site they belong to, which then sees that a page asked for
them.

**What we do NOT do**: no Trackhop account, no developer servers (but for the problem reports you approve, above), no collection of e-mail,
contacts, location or files; no ads and no advertising ID; no sale of data.

**Third parties**: requests go directly to the official APIs of the connected services (Spotify,
Apple, Google/YouTube, TIDAL, Deezer) under their own policies. Use of the YouTube API is subject to the
YouTube API Terms of Service (https://www.youtube.com/t/terms) and Google's Privacy Policy
(https://policies.google.com/privacy); you can revoke access at https://myaccount.google.com/permissions.

**Your rights**: revoke access at any time from the services or by uninstalling the app. For a problem report you sent you can ask for a copy,
a correction or its deletion, with its code, at the address above; you can also complain to your country's data protection authority.
Questions: xlollx@trackhop.org.

**Children**: the app is not intended for children under 16.

## Italiano

_Questa informativa riguarda l'app **Trackhop** (chiamata Songport fino alla versione 1.1), pubblicata su GitHub, F-Droid, Google Play e Huawei AppGallery: la stessa app, senza pubblicità né SDK pubblicitari in nessuna versione._

**Titolare**: Lorenzo Cannillo, sviluppatore indipendente dell'app Trackhop, xlollx@trackhop.org.

**Cosa fa l'app**: sincronizza playlist tra i servizi musicali che l'utente collega (Spotify, Apple Music,
YouTube Music, TIDAL, Deezer) e file locali. Tutta l'elaborazione avviene **sul dispositivo**.

**Dati trattati**
- **Sessioni web** dei connettori web integrati (l'accesso rapido a YouTube Music,
  Amazon Music, Spotify, Apple Music e agli altri servizi che lo hanno; solo versione GitHub e F-Droid): i cookie impostati dalla pagina di accesso del servizio,
  salvati **solo sul dispositivo**, cifrati, usati solo verso quel servizio. Uscendo vengono cancellati.
- **Token di accesso** ai servizi musicali collegati (OAuth). Sono salvati **solo sul dispositivo**, cifrati
  con l'Android Keystore, e usati esclusivamente per leggere e modificare le playlist dell'utente su sua
  richiesta. Non vengono mai inviati allo sviluppatore né a terzi. Si eliminano con "Scollega" o
  disinstallando l'app.
- **Credenziali dei server personali** (Subsonic/Navidrome, Jellyfin, Plex e gli altri) e **nomi utente** Last.fm/ListenBrainz inseriti dall'utente: salvati cifrati solo sul dispositivo, usati solo verso il server indicato.
- **Ascolti del tuo server personale (facoltativo, acceso all'inizio)**: una volta al mese l'app legge dal tuo
  server Navidrome/Subsonic, Jellyfin, Emby, Plex o Lyrion quante volte hai ascoltato ogni brano e ne conserva
  una copia (titolo, artista, numero di ascolti), così Hopback può raccontare il tuo mese e il tuo anno. Le copie
  restano sul dispositivo (sul tuo server o computer con Docker e Desktop): non vengono mai inviate e non sono
  nei log né nelle segnalazioni; un file di backup fatto da te ne contiene alcune. Si spegne, e si eliminano,
  dove scegli da cosa nasce un Hopback.
- **Token di Yandex Music (sperimentale; versione GitHub e F-Droid, Docker e Desktop, non le versioni degli
  store)**: il token che incolli resta sul tuo dispositivo o server e viene inviato solo a Yandex Music
  (api.music.yandex.net), per leggere numero e nome dell'account, le tue playlist e i brani che ti piacciono.
  Lì non viene scritto nulla. "Scollega" lo cancella.
- **Contenuto delle playlist** (titoli, artisti, ISRC) letto dai servizi collegati per eseguire le sync e
  una cache locale degli abbinamenti. Restano sul dispositivo.
- **Ricerca della registrazione esatta (facoltativa, accesa all'inizio)**: per un brano senza ISRC, l'app
  chiede al catalogo pubblico di Deezer (api.deezer.com) l'ISRC della registrazione: una ricerca anonima
  per titolo e artista, senza account né token. Si spegne in Impostazioni › Generale.
- **Ricerche su MusicBrainz (solo con un server personale come destinazione)**: quando una sync scrive su
  Navidrome/Subsonic, Jellyfin, Emby o Plex, l'app chiede al database musicale pubblico MusicBrainz
  (musicbrainz.org) a quali registrazioni corrisponde l'ISRC di un brano, per trovare il file con quel tag.
  È una richiesta anonima con il solo ISRC: niente account, token o playlist. Le risposte restano sul dispositivo.
- **Ricerche nella directory dei podcast (solo per i podcast seguiti)**: per abbinare uno show fra i servizi e
  per scrivere un file OPML, l'app chiede alla directory pubblica dei podcast di Apple (itunes.apple.com) uno
  show per nome o per id Apple. È una richiesta anonima con il solo nome o id dello show: niente account,
  token o altri dati. Le risposte restano sul dispositivo.
- **Connettore web di Spotify (versione GitHub e F-Droid)**: per parlare con il web player di Spotify l'app
  legge il JavaScript pubblico del player e, al massimo ogni sei ore, un elenco pubblico degli
  identificativi delle sue richieste ospitato su GitHub (raw.githubusercontent.com). Sono download
  anonimi: non viene inviato alcun dato dell'account, token o playlist.
- **Controllo aggiornamenti**: la versione scaricata da GitHub chiede all'API pubblica di GitHub
  (api.github.com), al massimo due volte al giorno, qual è l'ultima versione di Trackhop, per mostrare una
  freccia in alto quando ne esiste una più recente. È una richiesta anonima: non vengono inviati account,
  token, playlist o identificativi del dispositivo. Non avviene se l'app è stata installata da F-Droid o
  Obtainium e si può spegnere in Impostazioni › Informazioni. La versione Google Play lo chiede invece a
  Google Play, tramite il servizio di aggiornamento di Google Play.
- **Avvisi da Trackhop**: al massimo una volta al giorno, mentre lo usi, Trackhop legge un piccolo file su GitHub Pages
  (xlollx.github.io) che dice se un servizio ha un problema noto, e te lo mostra in una frase. È un download
  anonimo: non vengono inviati account, token, playlist né identificativi del dispositivo; come per ogni richiesta web,
  GitHub vede il tuo indirizzo internet. È attivo dove è attivo il controllo automatico degli aggiornamenti, e
  nelle versioni degli store. È spento,
  finché non lo accendi tu, nella versione di F-Droid, quando Trackhop è stato installato da F-Droid, Obtainium o app simili, e
  dove hai spento il controllo degli aggiornamenti. Puoi spegnerlo in Opzioni › Informazioni.
- **Generatore di playlist (facoltativo)**: se colleghi il tuo account AI (OpenAI, Anthropic, Google Gemini
  o un server compatibile a tua scelta), la descrizione che scrivi, gli eventuali brani di riferimento e il
  numero di brani vengono inviati a quel fornitore, secondo la sua informativa; la chiave API resta cifrata
  solo sul dispositivo. Per questo non viene inviato nient'altro (playlist, token). La funzione è spenta finché non aggiungi una chiave.
- **Brani da un testo (Strumenti)**: il testo che incolli, o che condividi con l'app, viene letto sul
  dispositivo. I link a brani che contiene vengono cercati sui servizi musicali a cui appartengono (come per i
  link musicali di un altro servizio, più sotto); nessun altro indirizzo del testo viene aperto. Solo se spunti
  anche "Chiedi anche alla tua AI", per quel solo testo, il testo stesso viene inviato al fornitore AI che hai
  collegato, secondo la sua informativa: può essere un'intera discussione o chat, con nomi e parole di altre
  persone. La casella lo dice, con il nome del fornitore e quanto viene inviato, e torna spenta per il testo
  successivo. Trackhop tiene il testo solo mentre ci lavori.
  **Una chat esportata** (Telegram Desktop, WhatsApp) aperta lì viene letta sul dispositivo, una volta: se ne
  prende solo ciò che indica un brano (nomi dei file audio, link a brani, righe "Artista - Titolo"). Gli altri
  messaggi, i nomi e i numeri delle persone non vengono mostrati, conservati, scritti nel registro né inviati,
  e il file non va mai a un'AI. I link a brani vengono cercati come sopra.
- **Generatore di playlist senza chiave (facoltativo)**: quando lo usi, i nomi degli artisti che scrivi (o
  gli artisti più presenti nella playlist che scegli) vengono inviati ai database musicali pubblici
  MusicBrainz (musicbrainz.org) e ListenBrainz (api.listenbrainz.org, labs.api.listenbrainz.org) e, per gli
  artisti di cui ListenBrainz non ha dati, al catalogo pubblico di Deezer (api.deezer.com): ricerche
  anonime, senza account. Se hai collegato ListenBrainz con il tuo token, quel token viene inviato a ListenBrainz.
- **Hopback dai tuoi ascolti (facoltativo)**: quando crei un Hopback da quello che hai ascoltato
  (Scopri › Hopback), l'app legge i brani e gli artisti che hai ascoltato di più nel periodo
  scelto dall'unico servizio che indichi: Last.fm o ListenBrainz (statistiche pubbliche del tuo nome
  utente), Spotify (i tuoi brani e artisti più ascoltati: serve il permesso Spotify "user-top-read",
  chiesto all'accesso; un accesso precedente lo chiede di nuovo solo se scegli di accedere di nuovo)
  oppure, nella versione GitHub e F-Droid, la cronologia di ascolto di YouTube Music. Per un massimo di
  trenta di quei brani che il servizio non data, titolo e artista vengono cercati nel catalogo pubblico
  di Deezer (api.deezer.com) per l'anno di uscita e la copertina: ricerche anonime, una alla volta,
  senza account. Hopback conserva solo i suoi numeri e i primi cinque brani e artisti, sul dispositivo.
- **Concerti (facoltativo)**: quando tocchi Cerca concerti (Scopri › Concerti), i nomi degli artisti
  della playlist scelta e il paese indicato vengono inviati alla Discovery API di Ticketmaster
  (app.ticketmaster.com, secondo l'informativa di Ticketmaster) e al database musicale pubblico
  MusicBrainz (musicbrainz.org). Solo quando lo chiedi, mai in background; nessun account, nessuna
  posizione, nient'altro su di te. Se aggiungi la tua chiave Ticketmaster, viene inviata a Ticketmaster
  e resta cifrata sul dispositivo. Nelle versioni GitHub e F-Droid (e su Docker e Desktop, e nelle versioni
  degli store tramite un plugin connettore che lo legge), quando il paese è l'Italia, i nomi degli artisti
  vanno anche a Vivaticket (apigatewayb2cstore.vivaticket.com, lettura non ufficiale, secondo
  l'informativa di Vivaticket). Nell'app Android, quando il paese è l'Italia e l'app può aprire le
  pagine di TicketOne, i nomi degli artisti vengono cercati su TicketOne (www.ticketone.it) in una
  pagina web che l'app apre in background sul telefono, come farebbe il tuo browser (lettura non
  ufficiale, potrebbe smettere di funzionare): TicketOne vede la connessione del telefono e tiene i
  propri cookie in quella pagina (solo quelli necessari quando lo chiede), secondo l'informativa di
  TicketOne. Nessun account, nessun accesso, nient'altro che il nome dell'artista. I link ai biglietti
  e alle ricerche si aprono nel browser. Le foto dei concerti e le copertine dei dischi arrivano dai
  server di immagini di Ticketmaster, Vivaticket, TicketOne e Discogs, come
  ogni immagine web (si spengono in Opzioni › Immagini in Scopri). Vengono letti anche i siti ufficiali
  degli artisti, per le date che pubblicano: robots.txt, pagina iniziale e pagina del tour, e l'elenco
  pubblico di date del widget che il sito incorpora (Bandsintown, rest.bandsintown.com, con l'id del widget
  del sito stesso; Seated, cdn.seated.com). Il sito è quello elencato da MusicBrainz, altrimenti quello che
  Wikidata (www.wikidata.org) indica per l'artista: il nome dell'artista viene inviato all'API pubblica di
  Wikidata. Quei siti vedono la connessione del telefono e che è stata chiesta una pagina, come per ogni
  visita; nessun account, nessun cookie, niente su di te.
- **Scalette (facoltativo)**: quando tocchi Cerca scalette (Scopri › Scalette), i nomi degli artisti
  della playlist scelta vengono inviati all'API di setlist.fm (api.setlist.fm, secondo l'informativa di
  setlist.fm) se c'è una chiave setlist.fm, altrimenti a MusicBrainz (musicbrainz.org); un link di setlist.fm che condividi o incolli invia l'id della sua scaletta (o, senza
  chiave, apre la sua pagina pubblica). Solo quando lo chiedi, mai in background; nessun account,
  nessuna posizione, nient'altro su di te. Se aggiungi la tua chiave setlist.fm, viene inviata a
  setlist.fm e resta cifrata sul dispositivo.
- **Dischi e merch (facoltativo)**: quando tocchi Cerca dischi (Scopri › Dischi e merch), i nomi degli
  artisti della playlist scelta vengono inviati all'API di Discogs (api.discogs.com, secondo
  l'informativa di Discogs) e a MusicBrainz (musicbrainz.org). Solo quando lo chiedi, mai in background;
  nient'altro su di te. Se aggiungi il tuo token Discogs, viene inviato a Discogs e resta cifrato sul
  dispositivo. Per i dischi e il merch venduti nei loro negozi, l'app chiede anche ai negozi
  dell'artista elencati da MusicBrainz (un negozio ufficiale su Shopify, il sito ufficiale, il Bandcamp
  dell'artista) il loro elenco pubblico di prodotti: robots.txt, `/products.json` e `/meta.json` su un
  negozio Shopify, `/merch` su Bandcamp; sugli altri negozi, il catalogo pubblico che la loro piattaforma
  dà a ogni cliente (la Store API di WooCommerce, `/products.json` di Big Cartel, una pagina negozio di
  Squarespace) o i dati dei prodotti che la pagina del negozio porta per i motori di ricerca. Quando
  MusicBrainz non elenca né un sito né un negozio dell'artista, il nome dell'artista viene inviato all'API
  pubblica di Wikidata (www.wikidata.org) per il sito ufficiale; con il connettore Spotify (web) collegato,
  la pagina dell'artista su Spotify viene letta con il tuo accesso per i suoi link e il suo merch, mai in
  background. Quei negozi vedono la connessione del telefono e che è stato
  chiesto l'elenco, come per ogni visita; nessun account, nessun cookie, niente su di te. Le foto dei
  prodotti arrivano dai server di immagini dei negozi (cdn.shopify.com, bcbits.com e quelli dei negozi), come ogni immagine
  web (si spengono in Opzioni › Immagini in Scopri). I link a negozi, Discogs e siti ufficiali si aprono
  nel browser, senza codici di affiliazione.
- **Avvisi per artista (facoltativi)**: per gli artisti che segui in Scopri (Artisti seguiti), l'app
  chiede agli stessi servizi di Nuove uscite, Concerti e Dischi e merch una volta al giorno (o alla
  settimana), in background: Deezer, MusicBrainz, Discogs, i negozi degli artisti, Ticketmaster solo con
  la tua chiave, e il paese dell'ultima ricerca in Concerti. Vengono inviati solo i nomi degli artisti
  che segui; quello che si trova resta sul dispositivo. Si spengono in Opzioni o smettendo di seguirli.
  Mentre cerchi un artista da seguire, il nome che scrivi viene inviato a MusicBrainz per i suggerimenti,
  e gli artisti mostrati vengono cercati su Deezer per la foto (non se Immagini in Scopri è spento).
- **Sync da radio (facoltative)**: per cercare una stazione per nome, il nome che scrivi viene inviato
  all'elenco pubblico di radio radio-browser.info (in forma anonima, senza account). Mentre la finestra di
  una sync da radio è aperta, l'app apre per qualche secondo il flusso della stazione ogni 2 minuti per
  leggere il titolo della canzone in onda, come farebbe qualsiasi lettore radio; l'audio non viene
  conservato. Le canzoni ascoltate sono salvate in un file playlist sul dispositivo.
- **Link che contengono brani (facoltativi)**: quando condividi una playlist o un brano come link
  trackhop.org/open, il nome e i brani (titoli, artisti, ISRC) sono scritti nel link stesso, dopo il "#".
  Il browser non invia quella parte a nessun server, nemmeno al nostro, e nulla viene salvato online. Ma il
  link è l'elenco: chi lo riceve, o a chi viene inoltrato, può leggerlo, e così l'app di messaggistica da
  cui passa. Se lasci attiva la scelta, il link di una playlist dice anche dove si trova la stessa playlist sui
  servizi di streaming che hai spuntato, con il suo numero su ciascuno; mai il nome del tuo account né
  l'indirizzo di un server personale. Nella pagina, toccare un brano ne apre la ricerca sul servizio musicale che scegli.
- **Playlist condivise (facoltative)**: in un gruppo, i Trackhop dei membri si scambiano i brani della
  playlist, chi ha aggiunto o tolto ognuno e quando, e il nome e il servizio indicati da ogni membro.
  Passano da dove ha scelto chi ha creato il gruppo: una cartella che condividete già (non cifrata: chi la
  ospita può leggere i file), un server ntfy (ntfy.sh o il vostro; cifrati sul dispositivo, quindi il server
  vede solo che passano messaggi e da quale indirizzo internet) oppure il server Trackhop di qualcuno del
  gruppo (chi lo gestisce può leggerli). Il link di invito contiene il nome del gruppo e, negli ultimi due
  casi, la sua chiave dopo il "#": chiunque lo abbia può leggere il gruppo.
- **Far seguire una playlist ad altri (facoltativo, spento all'inizio)**: acceso per una playlist, il suo link
  contiene anche una chiave: chi ha il link può leggere i brani di quella playlist e quando è arrivato ognuno, e
  il tuo nome se lo hai dato. I brani passano dal server ntfy che scegli (cifrati, come sopra) o dal tuo server
  Trackhop. Chi segue non invia nulla, a meno che non scelga di dare un nome; quel nome arriva a te. La chiave
  resta dopo il "#" e non raggiunge mai trackhop.org.
- **Link musicali di un altro servizio**: quando condividi con l'app il link di un brano, o ne incolli uno, il
  link può essere inviato a song.link (api.song.link) per trovare lo stesso brano sul tuo servizio, e la
  pagina pubblica del brano, o il catalogo pubblico di Deezer o di Apple, può essere letta per il titolo.
  Niente account, token o playlist.
- **Testi sincronizzati (facoltativi)**: quando chiedi a Trackhop di cercare i testi dei brani sul tuo server,
  artista, titolo, album e durata di ogni brano vengono inviati a LRCLIB (lrclib.net), senza account.
- **Artisti AI noti (facoltativo, spento all'inizio)**: con "Salta gli artisti AI noti" acceso, l'app scarica
  l'elenco da trackhop.org al massimo una volta alla settimana. Il confronto avviene sul dispositivo.
- **Immagini da trackhop.org**: senza un'AI impostata, la pagina del Roast mostra una foto presa da
  trackhop.org (un breve elenco e l'immagine, chiesti al massimo una volta al giorno e conservati sul
  dispositivo). È una richiesta anonima di un'immagine: non viene inviato nulla su di te, sui tuoi account o
  sulle tue playlist.
- **Registro delle connessioni**: l'app conserva, sul dispositivo, l'elenco degli host che ha contattato e quante
  volte (Impostazioni › Opzioni sviluppatore › Mostra le connessioni), così puoi verificare tu stesso quanto sopra. Solo nomi
  di host, mai contenuti; puoi svuotarlo quando vuoi.
- **I tuoi file in una playlist di Spotify (facoltativo)**: solo in una sincronizzazione in cui accendi "Anche i
  tuoi file", titolo, artista e album di quei file vengono cercati sull'altro servizio della sincronizzazione,
  come per ogni altro brano. I file in sé non vengono mai letti né inviati.
- **AI sul telefono (Gemini Nano, facoltativa)**: sui telefoni che lo hanno, il Roast, il generatore di playlist
  e "Brani da un testo" possono usare Gemini Nano di Google tramite AICore di Android e la libreria ML Kit di Google.
  Il testo su cui lavora (nome della playlist, artisti, titoli, o il testo che hai incollato) è elaborato sul telefono e non viene inviato altrove. ML Kit può
  inviare a Google dati tecnici d'uso (per esempio quale funzione è stata usata e se ha funzionato, non le tue
  playlist), secondo i termini di Google: https://developers.google.com/ml-kit/terms.

- **Plugin web (facoltativi, non nelle versioni degli store)**: l'elenco dei plugin è un file su GitHub Pages, chiesto quando apri
  *Opzioni › Plugin web* e una volta al giorno finché ne hai uno; GitHub vede il tuo indirizzo internet. A un plugin che aggiungi si chiedono le sue
  playlist, al suo indirizzo; se lo permetti riceve anche i link che incolli per lui o il titolo e gli artisti di un brano che cerchi, e la chiave
  che gli hai dato. Non riceve mai i tuoi account né le tue altre playlist. Anche i plugin di Trackhop sono file su GitHub Pages.

- **"Segnala un problema" (Trackhop Community; facoltativo, non nelle versioni degli store)**: lo aggiungi tu nella pagina dei plugin web. Una segnalazione parte solo
  quando ne hai letto il testo e l'hai approvata, una alla volta. Cosa parte: quel testo (versione, sistema, servizi collegati, sync e ultime esecuzioni e, se lo lasci
  acceso, il log delle ultime 24 ore), la tua nota se la scrivi, e l'impronta di una chiave casuale che serve a cancellare la segnalazione e a
  leggerne la risposta. Trackhop toglie quello che riconosce come password, accessi, email e indirizzi dei tuoi server; possono restare titoli e nomi,
  anche di altre persone: leggi prima di inviare. Nessun account, nessuna email e nessun numero che riconosca il tuo dispositivo.
  - Perché, e su quale base: per trovare e correggere il problema, con il tuo consenso (articolo 6, paragrafo 1, lettera a, GDPR), dato per ogni segnalazione e revocato cancellandola.
  - Chi la legge: lo sviluppatore. Un programma su GitHub (USA) può leggere le segnalazioni di notte per contarle, e non ne tiene il testo. Nessun assistente AI le legge.
  - Dove: un database nell'Unione Europea presso Supabase, azienda statunitense che può trattare dati anche fuori dall'UE con clausole contrattuali
    standard. Le nostre tabelle non salvano il tuo indirizzo internet; i registri tecnici di Supabase lo hanno per un tempo deciso da loro, e a noi lo mostrano per un giorno.
  - Per quanto: meno di 30 giorni, la data è scritta su ogni segnalazione; se quel giorno il database è fermo, fino a quando riparte. *Cancella la mia segnalazione* la toglie
    subito dal nostro database. Se hai perso il dispositivo, scrivi all'indirizzo qui sopra con il codice della segnalazione.
  - Trackhop chiede a trackhop.org, su GitHub Pages, se le segnalazioni sono aperte: come ogni connessione mostra il tuo indirizzo internet, e nient'altro di te.

**Questo sito (trackhop.org)**: niente cookie, niente statistiche di visita, niente account. È ospitato su
GitHub Pages, quindi GitHub vede il tuo indirizzo internet, come ogni host, secondo la sua informativa.
Poche scelte (lingua, colori) restano solo nel tuo browser. I file che trascini negli strumenti
(convertitore, Hopback, duplicati e gli altri) sono letti nel browser e mai caricati. Gli strumenti che
cercano qualcosa lo chiedono al servizio pubblico direttamente dal tuo browser: Deezer, il catalogo iTunes
di Apple, l'anteprima pubblica dei link di Spotify, MusicBrainz, ListenBrainz, Last.fm o Wikidata, con il
titolo, l'artista, il link o il nome utente che hai dato. Alcuni pulsanti e badge sono immagini caricate dal
sito a cui appartengono, che vede così che una pagina le ha chieste.

**Cosa NON facciamo**: nessun account Trackhop, nessun server dello sviluppatore (tranne le segnalazioni che approvi, qui sopra), nessuna
raccolta di e-mail, contatti, posizione o file; nessuna pubblicità e nessun identificatore pubblicitario; nessuna vendita di dati.

**Terze parti**: le richieste vanno direttamente alle API ufficiali dei servizi collegati (Spotify,
Apple, Google/YouTube, TIDAL, Deezer), soggette alle rispettive informative. L'uso dell'API di YouTube è
soggetto ai Termini di servizio delle API YouTube (https://www.youtube.com/t/terms) e all'informativa
Google (https://policies.google.com/privacy); l'utente può revocare l'accesso da
https://myaccount.google.com/permissions.

**Diritti**: l'utente può revocare l'accesso in qualsiasi momento dai servizi o disinstallando l'app. Per una segnalazione inviata si può chiedere
una copia, una correzione o la cancellazione, con il suo codice, all'indirizzo qui sopra; si può anche fare reclamo all'autorità per la protezione dei dati (in Italia il Garante).
Per domande: xlollx@trackhop.org.

**Minori**: l'app non è destinata a minori di 16 anni.
