---
title: Trasferire playlist da YouTube Music a Spotify, gratis
description: "Porta playlist e brani preferiti da YouTube Music a Spotify, gratis e senza limite di brani. Cosa serve, passo per passo, e che cosa non passa."
lang: it
i18n: ytm-spotify
faq: transfer
questions:
  - q: "Posso trasferire gratis una playlist da YouTube Music a Spotify?"
    a: "Con Trackhop sì: non c'è un piano a pagamento e non c'è un limite di brani o di playlist. Servono il tuo account Google e un account Spotify."
  - q: "Serve Spotify Premium?"
    a: "Nell'app Android no: da GitHub o F-Droid funziona con un account gratuito così com'è, da Google Play o AppGallery aggiungendo l'app gratuita Trackhop Bridge. Desktop e Docker usano una tua chiave sviluppatore Spotify, che Spotify dà solo agli account Premium."
  - q: "I Mi piace di YouTube Music diventano brani preferiti su Spotify?"
    a: "Sì, se Brani preferiti è sia l'origine sia la destinazione: i brani che ti piacciono su YouTube Music vanno tra i Brani che ti piacciono di Spotify. Nell'app Android, Trasferisci molte playlist sceglie da sé questa destinazione, a meno che tu abbia già una sync per loro verso Spotify: quella mantiene la sua destinazione. I video a cui hai messo Mi piace su YouTube e che non sono in quell'elenco non vengono copiati."
  - q: "Perché alcuni brani non sono arrivati su Spotify?"
    a: "Di solito perché Spotify non li ha: un video dal vivo, una cover, un remix o un caricamento di un fan spesso esistono solo su YouTube. Trackhop li elenca dopo la sync, con dei suggerimenti quando ne ha. Se Spotify ha solo un'altra versione di un brano, Trackhop può aggiungere quella. Gli abbinamenti di cui non è sicuro sono nella revisione, perché tu li controlli."
---

# Trasferire le playlist da YouTube Music a Spotify

Trackhop copia su Spotify **playlist e brani preferiti** di YouTube Music, senza limite di brani. Puoi
fermarti lì, oppure farlo girare a orari fissi: finché usi tutti e due i servizi, i brani che aggiungi su
YouTube Music continuano ad arrivare su Spotify. È gratuito e open source, e non c'è nessun account Trackhop
da creare.

## Cosa serve

- Trackhop, nella versione che fa per te (vedi la tabella).
- L'account Google che usi per YouTube Music.
- Un account Spotify.

| Versione | YouTube Music | Spotify |
|---|---|---|
| Android, da [GitHub](https://github.com/xlollx/Trackhop/releases/latest) o [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Accedi con Google: niente chiave | Accedi sulla pagina di Spotify: niente chiave, va bene anche l'account gratuito |
| Android, da Google Play o AppGallery | Con [Trackhop Bridge](google-play-version), gratuito: accedi con Google, niente chiave. Senza: una tua [chiave Google](youtube-google-key) gratuita | Con [Trackhop Bridge](google-play-version), gratuito: accedi sulla pagina di Spotify, niente chiave. Senza: una tua chiave Spotify, da un account Premium |
| [Desktop](desktop) (Windows, macOS, Linux) e [Docker](docker) | Una tua [chiave Google](youtube-google-key) gratuita, oppure i [cookie del tuo browser](docker#youtube-music-unofficial) (sperimentale) | Una tua chiave Spotify, da un account Premium |

Gli accessi senza chiave, e i cookie, passano dai player web dei servizi, non dalle loro interfacce ufficiali:
possono smettere di funzionare quando Google o Spotify cambia qualcosa. Le due chiavi usano quelle ufficiali.

Con una chiave Google Trackhop legge **playlist e brani preferiti**. Gli altri modi leggono anche gli **album
salvati e gli artisti che segui**.

## Portare tutto, una volta sola

1. **Collega YouTube Music**: *Account → Aggiungi connettore → YouTube Music*. Se le playlist sono di un
   canale o di un account del brand, scegli quello.
2. **Collega Spotify** allo stesso modo.
3. Apri *Strumenti → Trasferisci molte playlist*, con YouTube Music da una parte e Spotify dall'altra. Spunta
   le playlist che vuoi e, in cima all'elenco, *Brani preferiti*, *Album salvati* e *Artisti seguiti*.
4. Avvia. Le playlist vengono copiate una dopo l'altra, ciascuna in una nuova playlist Spotify con lo stesso
   nome. Preferiti, album e artisti vanno al loro posto nella tua libreria Spotify. Ciò che ha già una sync
   verso Spotify riusa quella, con le sue impostazioni e la sua destinazione: se i preferiti vanno già in una
   normale playlist, continuano ad andare lì.
5. Apri la **revisione** (tocca lo stato sulla scheda della sync, per esempio *Non trovati: 3*, o il link
   *Review* su Desktop e Docker). Lì trovi, con dei suggerimenti, i brani che Spotify non ha e quelli su cui
   Trackhop non era sicuro. La tua scelta viene ricordata.

*Trasferisci molte playlist* è nell'app Android. Su Desktop e Docker, che sono in inglese, apri YouTube Music in
*Playlists*, spunta le playlist, scegli Spotify in *Copy the ticked playlists to*, spunta *Keep them in sync
(daily)* se vuoi che continui, e premi *Copy*: la copia parte subito, senza anteprima. Lì brani preferiti, album
e artisti vogliono una sync ciascuno: in *New sync* scegli la stessa voce da tutte e due le parti (*Liked
songs*, *Saved albums* o *Followed artists*), perché il modulo propone una playlist nuova. Anche per una sola
playlist crea una sync: *Nuova sync* (*New sync* su Desktop e Docker), YouTube Music come origine, Spotify come
destinazione e una nuova playlist. L'**anteprima** mostra che cosa verrà aggiunto prima di scrivere qualsiasi
cosa.

Se ti hanno mandato il link di una playlist di YouTube, non serve salvarla prima: vedi
[YouTube to Spotify](youtube-to-spotify) (in inglese).

## Cosa non passa

- **I video che non sono un brano.** YouTube Music suona concerti, cover, remix e caricamenti dei fan che su
  Spotify non ci sono mai stati. Finiscono nella revisione o nell'elenco dei brani non trovati.
- **I video che ti piacciono.** Trackhop legge i brani che ti piacciono. Un video che non è un brano, o che
  YouTube Music non mostra tra i tuoi *Mi piace*, resta su YouTube.
- **I brani che hai caricato tu.** Trackhop non legge la parte *Caricamenti* della tua libreria. Spotify ha un
  modo suo per ascoltare i file del computer o del telefono, i file locali.
- **I podcast.** Senza una tua chiave Spotify, i programmi che segui restano indietro.
- **Date e numero di ascolti.** Su Spotify i brani hanno la data della copia, e quello che hai ascoltato su
  YouTube Music non conta per i consigli di Spotify.
- **I video privati o eliminati.** Con una chiave Google vengono saltati: YouTube non ne dice più il nome.

Su YouTube Music non viene cancellato niente: un trasferimento legge soltanto.

## Come vengono abbinati i brani

YouTube Music non dà il codice della registrazione (ISRC), quindi contano soprattutto titolo, artista e durata.
Se la voce è un video, il titolo viene letto come lo scrivono le persone: `Daft Punk - Get Lucky (Official
Video)` diventa *Get Lucky* di *Daft Punk*. Con una tua chiave Spotify, Trackhop cerca anche il codice nel
catalogo pubblico di Deezer e lo usa per cercare su Spotify: senza account, e puoi spegnere questa ricerca
nelle Opzioni.

Se Spotify ha solo un'altra versione di un brano, per esempio quella in studio al posto di un live, Trackhop può
aggiungerla. Gli abbinamenti di cui non era sicuro sono nella revisione: guardala dopo la sync e cambia ciò che non va.
Non tutte le altre versioni compaiono lì, per esempio una rimasterizzata: se la versione per te conta, guarda anche la
playlist.

## Tenere YouTube Music e Spotify al passo

Ogni trasferimento resta nell'elenco delle sync: puoi rifarlo o dargli una frequenza, cioè ogni ora, ogni 6
ore, ogni giorno o ogni settimana.

- **Solo i brani nuovi** è il comportamento normale: quello che aggiungi su YouTube Music viene aggiunto su
  Spotify.
- **Rispecchia le rimozioni** toglie da Spotify anche quello che nella playlist di YouTube Music non c'è più,
  compresi i brani che hai aggiunto a mano su Spotify. Se una sync ne toglierebbe molti in una volta, aspetta la
  tua conferma, a meno che sia acceso *La sorgente si rinnova da sola*, l'opzione per le playlist che cambiano
  da sole.
- **Bidirezionale** tiene uguali due playlist, da qualunque parte le cambi
  ([come funziona](two-way-sync), in inglese).

Quando hai scelto un servizio, elimina la sync. Le playlist restano come sono da tutte e due le parti.

[Da Spotify a YouTube Music](trasferire-playlist-spotify-youtube-music) · [Sistemare i brani in grigio](brani-non-riproducibili) · [Trasferire playlist tra tutti i servizi](trasferire-playlist) · [Primi passi](iniziare) · [Tutte le pagine della guida](./)
