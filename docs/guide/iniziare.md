---
title: "Come installare Trackhop e avviare la prima sync"
description: "Dove scaricare l'app gratuita per Android o computer, come collegare Spotify, YouTube Music o Apple Music e creare la prima sincronizzazione delle playlist."
lang: it
i18n: start
---

# Primi passi

## Installa

| Dove | Note |
|---|---|
| [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Compilata da F-Droid dal codice sorgente, firmata con la stessa chiave dell'APK di GitHub (build riproducibile): le due si aggiornano a vicenda. Può restare indietro di più versioni rispetto a GitHub. |
| [Obtainium](https://github.com/ImranR98/Obtainium) | Aggiungi `https://github.com/xlollx/Trackhop`: ogni versione arriva sul telefono da sola. |
| [GitHub](https://github.com/xlollx/Trackhop/releases/latest) | L'APK firmato di ogni versione. |
| [Google Play](https://play.google.com/store/apps/details?id=com.xlollx.songport) | La versione dello store: solo API ufficiali. Il plugin gratuito Trackhop Bridge aggiunge le vie rapide ([come, in tre passi](google-play-version)). |
| [Huawei AppGallery](https://appgallery.huawei.com/app/C119677919) | La versione dello store: solo API ufficiali. Il plugin gratuito [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) aggiunge le vie rapide. |

Android 8.0 o successivo. Sul computer: [Trackhop Desktop](desktop) (Windows, macOS, Linux).

## Collega un servizio

*Account → Aggiungi connettore.* Molti servizi si collegano in due modi:

- **Via rapida** (Spotify, Apple Music, YouTube Music, Amazon Music): accedi dalla pagina del servizio,
  dentro l'app, come in un browser. Niente da creare. Non è un'interfaccia ufficiale, quindi può smettere
  di funzionare se il sito cambia (l'app lo dice prima del primo accesso).
- **Via ufficiale** (Spotify, YouTube Music, TIDAL, Apple Music): crei una chiave sviluppatore
  gratuita a tuo nome (Spotify la dà solo a chi ha Premium; per Apple Music serve il programma sviluppatori di Apple, a pagamento); l'app ti guida passo per passo, in pochi minuti (per YouTube ogni clic e ogni
  errore di Google sono anche in [questa guida, in inglese](youtube-google-key)). Con una chiave Google creata nel modo lungo, aggiungi la tua Gmail in *Google Auth Platform › Audience › Test users*, altrimenti Google risponde "Accesso bloccato: non ha completato la procedura di verifica di Google"; la modalità personale di Google non richiede utenti di test).
  Trackhop non ha un'app Deezer propria e Deezer non accetta più nuove app: la sua via ufficiale resta solo per chi ha
  già un App ID suo (la spiegazione è in app, in «Perché non c'è Deezer?»).

I server personali (Navidrome/Subsonic, Jellyfin, Emby, Plex) chiedono solo l'indirizzo e il tuo accesso.
Su **Jellyfin** puoi entrare anche con **Quick Connect**: scrivi l'indirizzo del server e approva il codice da un
dispositivo dove hai già fatto l'accesso (niente password, quindi va anche con il single sign-on).

**Più account dello stesso servizio**: aggiungi di nuovo lo stesso servizio (*Account → Aggiungi connettore*), per
esempio due account Spotify o due server Jellyfin, e dai a ciascuno un nome. Tra due account dello stesso servizio
musicale i brani si copiano così come sono, senza cercarli.
I file non chiedono nulla. Dopo il collegamento, *⋮ → Prova il collegamento* controlla accesso, playlist e
ricerca in un colpo solo.

**Pulisci e ricomincia**: un accesso web può ricordare un account precedente (per esempio entrato con Google) e
rimandarti subito lì. *⋮ → Pulisci e ricomincia* sul connettore scollega e dimentica ciò che Trackhop teneva di quel
sito, anche quando il connettore risulta scollegato; poi collegalo di nuovo. Il tuo account sul servizio non viene toccato.

Su **Plex** scegli **Accedi con Plex**: approvi Trackhop sulla pagina di Plex, poi scegli il tuo server.

**Last.fm**: da dicembre 2026 una chiave API di Last.fm funziona solo finché l'account che l'ha creata ha **Last.fm Pro**. Le versioni GitHub e F-Droid, Desktop e Docker leggono un profilo pubblico anche senza chiave, col solo nome utente. Le versioni Google Play, AppGallery e Microsoft Store hanno bisogno della chiave API (e dello shared secret) di un account Pro. Con quella chiave, aggiungi anche la password e *Brani preferiti* diventa una destinazione (la password serve una volta sola per ottenere una sessione e non viene conservata). Senza chiave, nelle versioni GitHub e F-Droid, su Desktop e su Docker puoi fare lo stesso accedendo al sito di last.fm (via non ufficiale; su Desktop e Docker incolli i cookie del browser).

## La prima sincronizzazione

*Sync → Nuova sync*: scegli la sorgente (una playlist, i brani che ti piacciono, una sezione della
libreria o un link), la destinazione (una playlist esistente o "crea una nuova playlist"; lascia il nome
vuoto per usare quello della sorgente) e la frequenza. Opzioni utili:

- **Rispecchia le rimozioni**: i brani tolti dalla sorgente vengono tolti anche dalla destinazione. Se
  un'esecuzione toglierebbe gran parte della destinazione, si ferma e aspetta la tua conferma nell'anteprima.
- **Mantieni l'ordine dell'origine**: dopo l'aggiunta, la destinazione viene riordinata come la sorgente.
- **Solo Wi-Fi**, **Attiva** e le regole di abbinamento.

Salvando si apre l'**anteprima**: in alto, da dove a dove vanno i brani e i passaggi mentre li calcola; poi i
numeri (da aggiungere, da togliere, già presenti, non trovati) e gli elenchi. *Esegui ora* resta in basso. I brani non
trovati finiscono nella **revisione**, dove cerchi tu sulla destinazione o scegli un suggerimento; l'app
ricorda la tua scelta.

**Le versioni di un brano si confondono?** Trackhop cerca la stessa versione. Se la destinazione ha il tuo brano solo dal vivo, in remix, in acustico o in karaoke, non lo aggiunge da solo: te lo mostra come suggerimento e scegli tu. Quando ha un piccolo dubbio (un'edizione che non conosce, o il tuo brano dal vivo che lì c'è solo in studio), lo aggiunge e lo segna *Da rivedere*: *Va bene* lo tiene, *Cambia* lo sostituisce. Una rimasterizzazione conta come lo stesso brano. Con **Solo versioni in studio** una versione dal vivo non viene mai usata al posto di una in studio. Un limite: se il servizio non dice che un brano è un'altra versione, Trackhop non può saperlo.

## Mettere ordine

- **Preferite**: *⋮ → Aggiungi alle preferite* dà una stella alla sync, che resta in cima (si spegne in
  Opzioni › Aspetto › Stile delle card › Preferite sempre in cima).
- **Etichette e tag**: *⋮ → Stile* sceglie il colore della scheda, e un nome a quel colore lo rende
  un'etichetta; nell'editor, i **Tag** raggruppano le sync a modo tuo (genere = metal). La ricerca sopra l'elenco
  c'è dalla prima sync, i filtri da cinque sync in su: trovano le sync per nome, etichetta o tag.
- **Dimensione delle card** e **Vista minimal** (piccoli riquadri in griglia) in Opzioni › Aspetto › **Stile
  delle card**, che raccoglie anche colori, stato ed esecuzioni passate sulle card; tieni premuta una
  scheda e trascinala per cambiare l'ordine.

Nell'app, Opzioni › Come fare raccoglie guide brevi su tutto, con una ricerca in cima.

[Trasferire playlist gratis](trasferire-playlist) · [Guida completa (inglese)](./)
