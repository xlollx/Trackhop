---
title: "Trasferire playlist e preferiti da Spotify a TIDAL"
description: "Porta playlist, brani preferiti, album e artisti da Spotify a TIDAL, gratis e senza limite di brani, e tienili sincronizzati. Open source."
lang: it
i18n: spotify-tidal
faq: transfer
questions:
  - q: "Posso portare la mia libreria da Spotify a TIDAL senza un piano a pagamento?"
    a: "Con Trackhop sì: non c'è un piano a pagamento e non c'è un limite di brani. Servono un account su tutti e due i servizi e una chiave sviluppatore TIDAL gratuita, che l'app ti aiuta a creare."
  - q: "I Brani preferiti di Spotify diventano preferiti anche su TIDAL?"
    a: "Sì, se Brani preferiti è sia l'origine sia la destinazione: vanno tra i brani della tua raccolta TIDAL, non in una playlist qualsiasi. Anche album salvati e artisti seguiti hanno il loro posto nella raccolta. Nell'app Android, Trasferisci molte playlist sceglie da sé queste destinazioni, a meno che tu abbia già una sync per loro verso TIDAL: quella mantiene la sua destinazione."
  - q: "Funziona con un account Spotify gratuito?"
    a: "Nell'app Android sì: da GitHub o F-Droid così com'è, da Google Play o AppGallery aggiungendo l'app gratuita Trackhop Bridge. Desktop e Docker usano una tua chiave sviluppatore Spotify, che Spotify dà solo agli account Premium."
---

# Trasferire playlist e brani preferiti da Spotify a TIDAL

Trackhop copia su TIDAL **playlist, brani preferiti, album salvati e artisti seguiti** di Spotify, senza
limite di brani. Puoi fermarti lì, oppure farlo girare a orari fissi: finché usi tutti e due i servizi, i
brani che aggiungi su Spotify continuano ad arrivare su TIDAL. È gratuito e open source, e non c'è nessun
account Trackhop da creare.

## Cosa serve

- Trackhop, nella versione che fa per te (vedi la tabella).
- Un account TIDAL e una **chiave sviluppatore TIDAL gratuita**. L'app apre la pagina giusta e mostra ogni
  passo; tu riporti un codice.
- Un account Spotify.

| Versione | Spotify | TIDAL |
|---|---|---|
| Android, da [GitHub](https://github.com/xlollx/Trackhop/releases/latest) o [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Accedi sulla pagina di Spotify: niente chiave, va bene anche l'account gratuito | Una tua chiave gratuita |
| Android, da Google Play o AppGallery | Con [Trackhop Bridge](google-play-version), gratuito: accedi sulla pagina di Spotify, niente chiave. Senza: una tua chiave Spotify, da un account Premium | Una tua chiave gratuita |
| [Desktop](desktop) (Windows, macOS, Linux) e [Docker](docker) | Una tua chiave Spotify, da un account Premium | Una tua chiave gratuita |

Con una tua chiave, Spotify mostra a Trackhop solo le playlist che hai creato o a cui collabori. Per le altre, copia prima
i brani in una tua playlist.

L'accesso senza chiave passa dal player web di Spotify, non dalla sua interfaccia ufficiale: può smettere di
funzionare quando Spotify cambia il player. TIDAL si raggiunge dalla sua interfaccia ufficiale in ogni versione.

## Portare tutto, una volta sola

1. **Collega Spotify**: *Account → Aggiungi connettore → Spotify*.
2. **Collega TIDAL** e segui i passi per la chiave. Spunta tutti i permessi (*scopes*) che l'app elenca: su
   una chiave nuova TIDAL li lascia spenti, e senza di loro rifiuta le playlist o la raccolta.
3. Apri *Strumenti → Trasferisci molte playlist*, con Spotify da una parte e TIDAL dall'altra. Spunta le
   playlist che vuoi e, in cima all'elenco, *Brani preferiti*, *Album salvati* e *Artisti seguiti*.
4. Avvia. Le playlist vengono copiate una dopo l'altra, ciascuna in una nuova playlist TIDAL con lo stesso nome.
   Brani preferiti, album e artisti vanno al loro posto nella tua raccolta TIDAL. Ciò che ha già una sync verso
   TIDAL riusa quella, con le sue impostazioni e la sua destinazione: se i brani preferiti vanno già in una
   normale playlist, continuano ad andare lì.
5. Apri la **revisione** (tocca lo stato sulla scheda della sync, per esempio *Non trovati: 3*, o il link
   *Review* su Desktop e Docker). Lì trovi, con dei suggerimenti, i brani che TIDAL non ha e quelli su cui
   Trackhop non era sicuro. La tua scelta viene ricordata.

*Trasferisci molte playlist* è nell'app Android. Su Desktop e Docker, che sono in inglese, apri Spotify in
*Playlists*, spunta le playlist, scegli TIDAL in *Copy the ticked playlists to*, spunta *Keep them in sync
(daily)* se vuoi che continui, e premi *Copy*: la copia parte subito, senza anteprima. Lì brani preferiti, album
e artisti vogliono una sync ciascuno: in *New sync* scegli la stessa voce da tutte e due le parti (*Liked
songs*, *Saved albums* o *Followed artists*), perché il modulo propone una playlist nuova. Anche per una sola
playlist crea una sync: *Nuova sync* (*New sync* su Desktop e Docker), Spotify come origine, TIDAL come
destinazione e una nuova playlist. L'**anteprima** mostra che cosa verrà aggiunto prima di scrivere qualsiasi
cosa.

## Tenere Spotify e TIDAL al passo

Ogni trasferimento resta nell'elenco delle sync: puoi rifarlo o dargli una frequenza, cioè ogni ora, ogni 6
ore, ogni giorno o ogni settimana.

- **Solo i brani nuovi** è il comportamento normale: quello che aggiungi su Spotify viene aggiunto su TIDAL.
- **Rispecchia le rimozioni** toglie da TIDAL anche quello che togli da Spotify. Se una sync ne
  toglierebbe molti in una volta, aspetta la tua conferma, a meno che sia acceso *La sorgente si rinnova da
  sola*, l'opzione per una daylist o un Blend.
- **Bidirezionale** tiene uguali due playlist, da qualunque parte le cambi
  ([come funziona](two-way-sync), in inglese).

Quando hai scelto un servizio, elimina la sync. Le playlist restano come sono da tutte e due le parti.

## Come vengono abbinati i brani

Ogni registrazione ha un codice, l'**ISRC**, e TIDAL si può cercare con quello. Con una tua chiave Spotify il
codice lo dà Spotify, e si trova la stessa registrazione, se TIDAL ce l'ha. L'accesso senza chiave non dà il
codice: Trackhop lo cerca nel catalogo pubblico di Deezer, senza account, e puoi spegnere questa ricerca nelle
Opzioni. Quando il codice non c'è, decidono titolo, artista e durata, e i brani dubbi vanno nella revisione.

## Se ti basta una copia piccola, una volta sola

TIDAL ha una sua pagina per questo, `tidal.com/transfer-music`, gestita con TuneMyMusic. A dicembre 2026, quando
abbiamo guardato, era gratuita fino a 500 brani. Per poche playlist corte è meno lavoro che creare una
chiave. Trackhop ha senso per una libreria più grande, o quando i due servizi devono restare al passo.

[Trasferire playlist tra tutti i servizi](trasferire-playlist) · [Primi passi](iniziare) · [Tutte le pagine della guida](./)
