# iPhone: ogni connettore e ogni via, accanto ad Android con la Bridge

*Scritto dal codice, non a memoria. "Prima" = ramo `ios-whole`, 7babec60e (30/12/2026). "Ora" = ramo `ios-connectors`. Android: `installConnectors()` (`providers/Connectors.kt`), `android/bridge`, `android/ytm`, `android/yandex`. iPhone: `installServerConnectors()` (`server/…/Main.kt`) dentro `ios/pagine`.*

**Prove.** Nessuna riga è provata con un account vero. Corse del 30 e 31/12: simulatore 52914854711 (13 accessi su 13, cartella dopo un riavvio, setlist.fm), 52879771804 (le 14 prove solite dell'app), motore nel simulatore 52760222581, Linux 52912305616 (ramo `ios-260`: pagine, accessi, rinnovo, secondo account, profili, TicketOne).
- **S** = cliccato nel simulatore, in WebKit, contro un sito finto (`WaysInTests`).
- **L** = cliccato su Linux: il programma dell'app, un Chrome al posto delle viste web, siti finti (`ios/prove/accessi.py`, `cartelle.py`).
- **M** = le prove del motore per quel servizio passano nel simulatore contro server finti (corsa 51872683065, prima di questo ramo).
- **C** = compila, mai provato sull'iPhone.
- **P** = la prima pagina vera del sito è stata aperta nel simulatore e guardata; niente è stato scritto.

## 1. Vie ufficiali

| Connettore | Via su Android | iPhone prima | iPhone ora | Prova |
|---|---|---|---|---|
| Spotify, TIDAL, Deezer, iBroadcast, Jamendo, Audius | finestra di sistema | c'è | uguale | TIDAL S, altri M |
| **Apple Music** | gettone sviluppatore proprio, pagina MusicKit | mancava | c'è: la stessa pagina MusicKit in una finestra dell'app, la finestra di Apple sopra | S, L |
| YouTube Music (API di Google) | chiave propria, anche dal file JSON di Google | c'era, senza il file | c'è anche il file (anche su Docker e Desktop) | M; file: prova JVM |
| KKBOX, osu! | chiave | c'è | uguale | M |

## 2. Vie non ufficiali, con un account

Una vista web dell'app (WebKit, il motore di Safari) fa da browser: la finestra per l'accesso, una pagina nascosta per lavorare, i cookie in un archivio per ogni account. Si presenta sempre come WebKit di questo iPhone, mai come Chrome o un altro dispositivo.

| Connettore | Come si presenta | Dopo l'accesso | Prima | Ora: prova |
|---|---|---|---|---|
| **YouTube Music (web)** | la vista così com'è, come Android; se Google la rifiuta, una sola volta con la fine di Safari | si chiude da sola; le chiamate partono da una pagina nascosta di music.youtube.com; sessione rinnovata dalla pagina; scelta del profilo; blocco di Google mostrato alla persona | "Google rifiuta", si incollava | S, P (la pagina di Google si apre e non rifiuta), L |
| **Apple Music (web)** | la vista così com'è | si chiude da sola; rinnovo in pagina nascosta | mancava | S, P, L |
| Spotify (web) | telefono sulla pagina d'accesso, sito da computer per il lettore nascosto | si chiude da sola; il gettone lo chiede il lettore di Spotify | senza gettone | S, L |
| **SoundCloud** | la vista così com'è | si chiude da sola; rinnovo in pagina nascosta | mancava | S, P, L |
| **Amazon Music** | "Sito desktop" di iOS; prima il suo avviso da accettare, come su Docker | si chiude da sola; lavora in pagina nascosta | mancava | S, L |
| Deezer (web), Audiomack | sito desktop | si chiude da sola | c'era | S, L; Deezer anche P |
| Tunefind | sito desktop | "Fine" a mano | c'era | S, P, L |
| **Qobuz** | sito desktop, largo 1280 | "Fine" a mano; sessione letta dalle chiamate della pagina | non bastava | S, L |
| **Anghami** | sito desktop, largo 1280 | si chiude da sola; sessione letta dalle chiamate della pagina | non bastava | S, P, L |
| **LiveOne, Gaana** | sito desktop | si chiude da sola; sessione letta dalla memoria della pagina | non bastava | S, L; Gaana anche P |
| Last.fm (sessione web, "mi piace") | – | cookie incollati, come su Android | c'è | M |
| Più account dello stesso servizio | – | un archivio di cookie per account | non per tutti | L (YouTube Music, anche il profilo di un account di marca) |

Resta, piegato sotto, "incolla la sessione di un browser".

## 3. Letture pubbliche, senza account

| Fonte | Prima | Ora | Prova |
|---|---|---|---|
| NetEase, QQ Music, JioSaavn, Gaana, Anghami, Tunefind, SoundCloud da link, Yandex Music, TikTok da link, Vivaticket | c'è | uguale | M |
| TicketOne (date dei concerti) | mancava | pagina nascosta con gli stessi script di Android | L |
| TikTok, "suono originale" riconosciuto dal suono | mancava | c'è, il suono lo legge iOS | la lettura di un MP3 passa nel simulatore (M); con un video vero mai provato |
| Radio https: titoli in onda | mancava | c'è | M, contro una radio finta |

## 4. Server di casa, file, giochi

| | Prima | Ora | Prova |
|---|---|---|---|
| Navidrome e altri Subsonic, Jellyfin (anche Quick Connect), Emby, Plex, Koel, Funkwhale, Synology, Lyrion, Mopidy, Kodi, Maloja, Last.fm, Libre.fm, ListenBrainz, 1001 Albums, Beat Saber, file, classifiche, Shazam, playlist da link | c'è | uguale | M |
| Clone Hero e YARG | mancava | cartella scelta da File, ritrovata al riavvio | S, L |
| Cartella dei giochi (Beat Saber, osu!), di Kodi, dei brani cercati, dei backup | mancava | lo stesso pulsante | L |

## 5. Altre vie di Android

| Via | iPhone ora | Prova |
|---|---|---|
| setlist.fm senza chiave, dal suo sito | c'è: finestra, si apre un concerto, "Fine" | S, L |
| Pagina di Google quando blocca YouTube Music | c'è, mostrata alla persona | L |
| Servizi fai da te | spenti, come oggi su Android | – |
| Plugin in un'app a parte (la Bridge) | non serve: qui è già tutto dentro; iOS non lascia parlare due app così | – |
| Sessioni spostate con il backup completo | c'è | M |

## 6. Limiti noti

- **iOS può fermare l'app fuori dallo schermo**, e con lei le pagine nascoste: quei servizi lavorano con l'app aperta.
- **iOS 15 e 16**: l'archivio dei cookie per account vive finché l'app è aperta; al riavvio la pagina riceve i cookie salvati con l'account.
- **Le richieste fatte da un worker della pagina non si vedono**: se Spotify, Qobuz o Anghami chiedessero il gettone da lì, l'accesso non si chiuderebbe. Solo un account vero lo dice.
- **Prime pagine vere a volte ancora bianche dopo 15 secondi** nel simulatore: SoundCloud nella corsa 52909658480, YouTube Music e Apple Music nella 52914854711; nelle altre si aprono (quella di Google in 4 corse su 5). La causa non è accertata: da guardare su un iPhone vero.
- **Pagine vere mai aperte nelle prove**, perché il loro robots.txt non lo permette: Spotify, Audiomack, LiveOne, Qobuz, Amazon.

## 7. Schermate: Android e iPhone

| Android | iPhone | Cosa cambia e perché |
|---|---|---|
| Foglio "Connessione a…" prima dell'accesso | scheda nella pagina del servizio, con le stesse frasi | una pagina, non un foglio; "Keychain" al posto di "Android Keystore" |
| Avviso di responsabilità | scheda, una volta sola, stesse parole | una pagina, non una finestra di dialogo |
| Finestra del sito (LoginActivity, WebLoginActivity) | finestra dell'app con "Annulla" e "Fine" | la barra è quella di iOS |
| Apple Music, la chiave passo per passo | passi in un elenco, campo, "Connetti" | Android mostra un passo alla volta |
| Cartella di Clone Hero | "Scegli una cartella" apre File | la finestra è quella di iOS |
| setlist.fm: pulsanti sotto la pagina del concerto | "Fine", poi la scaletta con "Salva come playlist" | la scelta tra playlist nuova e una che c'è già si fa dopo |
