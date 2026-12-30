# iPhone: ogni connettore e ogni via, accanto ad Android con la Bridge

*Letto dal codice il 30/12/2026 (ramo `ios-whole`, 7babec60e), non a memoria. Android: `installConnectors()` (`providers/Connectors.kt`), i moduli `android/bridge`, `android/ytm`, `android/yandex`. iPhone: `installServerConnectors()` (`server/…/Main.kt`) dentro `ios/pagine`.*

**Prove.** **S** = cliccato nel simulatore contro un servizio finto. **M** = le prove del motore per quel servizio, contro server finti, passano nel simulatore (3.870 su 3.903, corsa 51872683065). **C** = compila, stesso codice di Docker, mai cliccato sull'iPhone. Nessuna riga è provata con un account vero.

## 1. Vie ufficiali

| Connettore | Via su Android | iPhone all'inizio (30/12) | Prova |
|---|---|---|---|
| Spotify | chiave propria, finestra di sistema | c'è | M |
| **Apple Music** | chiave sviluppatore propria, pagina MusicKit | **manca**: non è nemmeno nell'elenco, la pagina di Apple c'era solo in Android | – |
| YouTube Music (API di Google) | chiave propria; anche col file JSON di Google | c'è; il file JSON no (si copiano i due valori) | M |
| TIDAL | finestra di sistema | c'è | S |
| Deezer, iBroadcast, Jamendo, Audius | finestra di sistema | c'è | M |
| KKBOX, osu! | chiave | c'è | M |

## 2. Vie non ufficiali, con un account

| Connettore | Via su Android (Bridge) | iPhone all'inizio (30/12) | Prova |
|---|---|---|---|
| Spotify (web) | pagina del sito, poi lettore nascosto | il sito si apre, ma senza lettore nascosto il token non arriva | C |
| **Apple Music (web)** | pagina del sito; rinnovo in pagina nascosta | **manca** l'accesso; solo il codice incollato | C |
| **SoundCloud con account** | pagina del sito; rinnovo in pagina nascosta | **manca** l'accesso; solo il codice incollato, che dura un'ora | C |
| **Amazon Music** | pagina del sito, poi lettore nascosto | **manca**: la pagina dice "non su iPhone" | – |
| YouTube Music (web) | pagina di Google | si apre ma Google rifiuta le viste web delle app; si incolla | C |
| Deezer (web) | pagina del sito | c'è | S |
| Audiomack, Tunefind | pagina del sito | c'è, bastano i cookie | C |
| **Qobuz, Anghami** | pagina del sito, sessione letta dalle chiamate della pagina; o incollata | la pagina si apre ma **non basta**: la sessione non è nei cookie. Si incolla | C |
| **LiveOne, Gaana** | pagina del sito, sessione letta dalla memoria della pagina; o incollata | come sopra | C |
| Last.fm (sessione web, per i "mi piace") | cookie incollati | c'è | M |
| Più account dello stesso servizio | un profilo per account | c'è per tutti tranne quelli in grassetto | C |

## 3. Letture pubbliche, senza account

NetEase, QQ Music, JioSaavn, Gaana, Anghami, Tunefind, SoundCloud da link, Yandex Music, TikTok da link, Vivaticket: **ci sono**, stesso codice **[M]**.

| Manca | Perché |
|---|---|
| TicketOne (date dei concerti) | Android legge la pagina del sito in una vista nascosta; nemmeno Docker ce l'ha |
| TikTok, "suono originale" riconosciuto dal suono | sull'iPhone manca la lettura dell'MP3 |
| Radio: titoli delle stazioni https | la connessione a pezzi dell'iPhone sa solo http |

## 4. Server di casa, file, giochi

Navidrome e altri Subsonic, Jellyfin (anche Quick Connect), Emby, Plex (anche "Accedi con Plex"), Koel, Funkwhale, Synology, Lyrion, Mopidy, Kodi, Maloja, Last.fm, Libre.fm, ListenBrainz, 1001 Albums, Beat Saber, file, classifiche, Shazam, playlist da link: **ci sono [M]**.

| Manca | Perché |
|---|---|
| Clone Hero e YARG | chiedono il percorso di una cartella; su iPhone va scelta da File |
| Cartella dove scrivere le playlist dei giochi e di Kodi | la stessa cosa |

## 5. Altre vie di Android

| Via | iPhone |
|---|---|
| Servizi fai da te, dal sito aperto nell'app | c'è solo con un file HAR caricato e i cookie incollati |
| Browser di setlist.fm senza chiave | no; il link di una scaletta sì |
| Plugin in un'app a parte (la Bridge) | non serve: qui è già tutto dentro. iOS non lascia parlare due app così |
| Sessioni spostate con il backup completo | c'è |
| Verifica di Google ("Sorry…") mostrata per passarla a mano | no |
