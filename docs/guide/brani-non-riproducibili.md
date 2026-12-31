---
title: "Brani in grigio su Spotify: perché, e cosa fare"
description: "Perché i brani diventano grigi o spariscono su Spotify, YouTube Music, TIDAL o Apple Music, cosa fare a mano e come sostituirli con una versione che suona."
lang: it
i18n: greyed-out
faq: page
questions:
  - q: "Un brano in grigio può tornare?"
    a: "Solo per scelta di chi ne ha i diritti, o del servizio. Tu puoi cercare la stessa registrazione sotto un'altra voce: un singolo, un'edizione deluxe, una raccolta, una ristampa. Se c'è, la metti al posto di quella vecchia."
  - q: "Perché un brano è grigio nella playlist ma dall'album si ascolta?"
    a: "La playlist punta a una copia vecchia. Quando un album viene ripubblicato, i brani ricevono spesso voci nuove e quelle vecchie smettono di suonare. Aggiungi il brano dall'album e togli quello grigio."
  - q: "Trackhop sostituisce i brani senza chiedermelo?"
    a: "No. Propone, decidi tu, e non cambia niente finché non premi Applica. Il controllo settimanale ti dice soltanto che cosa ha trovato."
  - q: "Posso sapere quali brani sono spariti da una playlist?"
    a: "Sì, se Trackhop ha fatto il backup della playlist quando i brani c'erano ancora, o se li ha tolti una sua sync: la pagina Canzoni scomparse li elenca. Altrimenti no, i servizi non lo dicono."
  - q: "È gratis?"
    a: "Sì. Trackhop è gratuito e open source, senza piani a pagamento e senza un account Trackhop."
---

# Brani in grigio o spariti dalle playlist

Scorri una vecchia playlist e qualche brano è grigio: lo tocchi e non parte. Altri non ci sono proprio più, e te
ne accorgi solo perché la playlist si è accorciata. Ecco perché succede, che cosa puoi fare a mano, e che cosa può
e non può fare **Trackhop**, un'app gratuita e open source.

## Perché un brano diventa grigio

- **Tolto**: l'etichetta o l'artista ha ritirato il brano dal servizio.
- **Non nel tuo paese**: i diritti per la tua zona sono scaduti, o non ci sono mai stati. Viaggiare, o cambiare il
  paese dell'account, può avere lo stesso effetto.
- **Ripubblicato**: l'album è uscito in una nuova edizione. La tua playlist punta ancora alla copia vecchia,
  mentre lo stesso brano si ascolta da quella nuova.
- **Nascosto da un'impostazione o dal piano**: il filtro dei contenuti espliciti di Spotify, per esempio, o un
  brano che il tuo piano non comprende.
- **Su YouTube Music, un video che non c'è più**: chi l'ha caricato lo ha eliminato, reso privato o bloccato nel
  tuo paese.

## Perché un brano sparisce del tutto

- **L'app lo nasconde.** Spotify ha un'impostazione per mostrare i brani non riproducibili (in inglese *Show
  unplayable songs*), tra quelle della riproduzione. Se è spenta, i brani grigi non si vedono e sembrano cancellati.
  Accendila prima di preoccuparti.
- **L'ha tolto qualcuno**: in una playlist condivisa, o in una fatta da un'altra persona che tu segui.
- **La playlist cambia per natura**: una daylist, Discover Weekly, una classifica.
- **L'ha tolto una sync o un'altra app**, perché era impostata per copiare anche le rimozioni.

## Cosa puoi fare a mano

1. **Guarda le impostazioni**: il filtro dei contenuti espliciti e, su Spotify, i brani non riproducibili.
2. **Cerca il brano** nello stesso servizio. Guarda l'album, il singolo e le raccolte, e controlla che la durata
   sia la stessa: se è più corta o più lunga, spesso è un'altra versione.
3. **Aggiungi la versione che si ascolta**, spostala accanto a quella grigia, poi togli quella grigia.
4. **Se nessuna copia si ascolta**, riaggiungere la stessa non serve. Togli il brano, oppure lascialo lì: a volte
   torna, quando i diritti vengono rinnovati.

Per tre brani basta questo. In una libreria di anni la parte lunga è trovarli, ed è lì che uno strumento aiuta.

## Come Trackhop li trova e li sostituisce

1. **Installa Trackhop** su Android ([download](/it/)), oppure [Trackhop Desktop](desktop) su un computer.
2. **Collega il tuo servizio**: *Account → Aggiungi connettore*.
3. Apri **Strumenti**, scegli il servizio in *Servizio per gli strumenti* e tra i suoi strumenti tocca
   **Brani non riproducibili**.
4. Scegli una delle tue playlist o **Tutte le mie playlist** e tocca **Controlla**.
5. Per ogni voce grigia Trackhop cerca nello stesso servizio e propone un **Sostituto** con una percentuale di
   somiglianza. Uno sicuro è già selezionato; uno dubbio aspetta te.
6. Decidi voce per voce: accetta la proposta, aprila per **cercare un'altra versione** o incollare un link, oppure
   scegli **Non ora** (la voce resta e il prossimo controllo te la richiede), **Tienila, non chiedermelo più** o
   **Toglila dalla playlist**.
7. Tocca **Applica** e conferma. Prima vengono aggiunti i sostituti, poi vengono tolte le voci morte.

Trackhop chiede al servizio quali voci non si ascoltano più: niente viene indovinato dai titoli. La copia che
suona viene cercata come fa una sync: con il codice della registrazione (ISRC) dove il servizio lo dà, poi con
titolo, artisti e durata. Le versioni live, karaoke e accelerate vengono messe in fondo quando l'originale non lo
era.

Su Desktop e Docker lo strumento ha lo stesso nome, con *Scansiona* al posto di *Controlla*, e le scelte sono
*Sostituisci con*, *Toglila dalla playlist*, *Non ora* e *Tienila, non chiedermelo più*. Un sostituto sicuro è già
selezionato; se non c'è, lo è *Non ora*. *Applica a* mostra prima quali brani vengono sostituiti e quali tolti, e
niente cambia finché non confermi.

## Cosa riesce a vedere su ogni servizio

| Servizio | Cosa trova | Da sapere |
|---|---|---|
| Spotify | I brani che non puoi ascoltare, anche tra i preferiti | Con una tua chiave Spotify mostra anche il motivo (paese, piano, filtro espliciti) e l'edizione che Spotify suona già al suo posto. L'accesso senza chiave dice solo che il brano non si ascolta |
| YouTube Music | Le voci in grigio | Nell'app Android: da GitHub o F-Droid, oppure dagli store con [Trackhop Bridge](google-play-version), gratuito |
| YouTube Music con una tua chiave Google | I video privati ed eliminati, non tra i preferiti | YouTube non ne dice più il nome, quindi di solito non c'è niente da cercare: puoi toglierli |
| TIDAL | I brani non più disponibili, anche tra i preferiti | Il sostituto prende il posto della vecchia voce |
| Apple Music | I brani delle playlist della tua libreria | Solo Android. Con l'accesso con ID Apple quello grigio viene sostituito; con un developer token quello che suona viene aggiunto e quello grigio resta |
| Deezer | I brani non più disponibili | Solo con un'app sviluppatore Deezer che hai già. L'accesso normale a Deezer non può controllare |

In una playlist di Spotify, YouTube Music, TIDAL o Deezer il sostituto prende il posto della vecchia voce. Con una
chiave Google e su Apple Music va in fondo. Tra i preferiti il sostituto è semplicemente un preferito nuovo.

## Cosa Trackhop non fa

- **Non può riportare** un brano che il servizio non ha più, e non aggira i limiti del paese. Quando non c'è una
  versione convincente lo dice, e scegli tu.
- **Non può controllare** Amazon Music, Qobuz o un server personale come Navidrome, Jellyfin e Plex: lì non ha
  modo di chiedere quali brani non si ascoltano più.
- Guarda **le tue playlist**, non quelle di altri che segui.
- **Annulla ultima correzione** rimette le voci tolte e toglie i sostituti, ma con una chiave Google e su Apple
  Music le vecchie voci vanno in fondo alla playlist, non al loro posto di prima.

## Farsi avvisare quando succede

In *Opzioni* accendi **Avvisami quando un brano sparisce o viene cambiato**. Una volta a settimana Trackhop guarda
le tue playlist e ti avvisa quando qualcosa non si ascolta più, o quando il servizio ha messo un'altra versione al
suo posto. Non cambia niente da solo: decidi tu. Su Desktop e Docker l'interruttore è in *Strumenti › Novità sulle
tue playlist*, e l'avviso arriva dai [canali di notifica](notification-channels) (in inglese) che lo ricevono.

## Trovare i brani spariti

La pagina **Canzoni scomparse**, nella scheda **Scopri** dell'app e tra gli strumenti di Desktop e Docker, elenca
i brani che c'erano in un backup più vecchio di una playlist e mancano nel più recente, con la data in cui c'erano
ancora. Elenca anche quelli tolti da una sync con *Rispecchia le rimozioni*.

- **Per tutti gli altri servono copie fatte prima della perdita.** Accendi adesso il [backup automatico](backup-playlist-spotify), così
  la prossima volta c'è qualcosa da confrontare. Di ogni playlist restano le ultime cinque versioni.
- **Un brano grigio ancora in elenco non è sparito**: di quello si occupa *Brani non riproducibili*.
- **Non rimette i brani da sola.** Li cerchi uno per uno, oppure riporti tutta la playlist dal
  [file del suo backup](backup-playlist-spotify).
- **Le playlist che cambiano da sole restano fuori**, e così le copie più vecchie di una playlist che ha perso
  più di metà dei brani in una volta.

Se tieni due servizi al passo, ricorda che *Rispecchia le rimozioni* copia anche le perdite. Aggiungendo solo i
brani nuovi, come fa una sync normale, un brano che lascia un servizio resta sull'altro.

[Rimuovere i brani doppi](rimuovere-duplicati-playlist) · [Backup delle playlist](backup-playlist-spotify) · [Da YouTube Music a Spotify](trasferire-playlist-youtube-music-spotify) · [Primi passi](iniziare) · [Tutte le pagine della guida](./)
