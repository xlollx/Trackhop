---
title: "Segnalare un problema di Trackhop"
description: "Come segnalare un problema di Trackhop con il suo log: che cosa scrivere, come esportare il log senza GitHub e che cosa rende utile una segnalazione."
lang: it
i18n: reporting-a-problem
---

# Segnalare un problema

1. Se puoi, fallo succedere un'altra volta, così il log è fresco.
2. *Opzioni → Avanzate → Log → Segnala su GitHub*: apre una nuova issue su GitHub con il resoconto già compilato. Le issue sono pubbliche: leggila, togli ciò che non vuoi mostrare, aggiungi una o due frasi su che cosa stavi facendo, e inviala.
3. Non hai un account GitHub? *Esporta log*, nella stessa pagina, salva il resoconto e tutto il log in un file di testo da allegare o mandare. Con *Opzioni → Avanzate → Mostra gli strumenti per sviluppatori* acceso, *Condividi dettagli tecnici* dà il resoconto come testo. Del log di Trackhop Bridge, se lo usi, entrano solo le ultime 600 righe.

Il resoconto contiene la versione dell'app e di Android, i connettori collegati, le sync con i servizi di origine e destinazione, le ultime esecuzioni con i conteggi e le ultime righe del log. Trackhop toglie ciò che riconosce come privato: token e password, gli indirizzi dei tuoi server, le e-mail, i nomi degli account e i nomi nei percorsi delle cartelle. Non può riconoscere tutto, e nel resoconto dell'app restano i nomi di playlist, brani e artisti: leggilo prima di pubblicarlo. (Il resoconto di un server Trackhop toglie anche quei nomi, se non chiedi il contrario. Un nome di una o due lettere però può restare: rileggi anche questo.)

## Senza account, da Trackhop

Dalla versione 2.6.0, nell'app presa da GitHub o F-Droid, in Desktop e in Docker:

1. Apri *Opzioni → Plugin web* (in Desktop e Docker *Opzioni → Plugin*) e aggiungi **Trackhop Community**. Aggiungerlo non invia niente.
2. *Segnala un problema* ora è nel log, nel menu di una sync e nella scheda di una sync fallita.
3. Leggi il testo: è esattamente quello che parte. I punti da guardare ti portano a ciò che può essere personale; *Nascondi i nomi delle playlist* e il log acceso o spento lo cambiano.
4. *Approva e invia*. Ricevi un codice, e il giorno in cui la segnalazione si cancella da sola, entro 30 giorni.

La risposta è in Trackhop, sotto *Già inviate*: nessuno ti scrive. *Cancella la mia segnalazione* la toglie subito. Da un'installazione partono al massimo
cinque segnalazioni al giorno, e un server usato da più persone non ne invia. Disinstallare l'app non cancella quello che hai inviato: togli prima il plugin,
o lascia che scadano. Che cosa parte e chi lo legge: [informativa sulla privacy](/privacy-policy).

Se dice che l'invio diretto non è disponibile, non è partito niente: usa uno dei modi qui sopra.

## Che cosa rende utile una segnalazione


- che cosa ti aspettavi, e che cosa è successo invece;
- la sync interessata e l'ora in cui è partita (il log è in ordine di tempo);
- per un abbinamento sbagliato: il brano di origine, quello scelto e, se lo sai, quello giusto.

Problemi di sicurezza: vedi [SECURITY.md](https://github.com/xlollx/Trackhop/blob/main/SECURITY.md) (in inglese), non una issue pubblica.

[Primi passi](iniziare) · [Risolvere i problemi](risoluzione-problemi) · [Tutte le pagine della guida](./)
