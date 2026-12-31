---
bridge: false
title: "Spotify e altri nella versione Google Play, in 3 passi"
description: "Trackhop di Google Play non accede a Spotify, YouTube Music o Amazon Music? Aggiungi l'app gratuita Trackhop Bridge, o passa alla versione di GitHub."
lang: it
i18n: google-play-version
---

# Spotify e gli altri nella versione di Google Play, in tre passi

Trackhop di Google Play usa solo le interfacce ufficiali dei servizi. Alcune chiedono cose che una persona di solito non ha: Spotify vuole un'app da sviluppatore intestata a te, YouTube Music una chiave di Google Cloud, Amazon Music non ha un'interfaccia aperta. L'app gratuita **Trackhop Bridge** aggiunge l'accesso rapido per tutti: entri dalla pagina del servizio, come in un browser, e nient'altro.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Scarica Trackhop Bridge</a></p>

## Prima di cominciare

L'accesso rapido usa le stesse interfacce web dei player dei servizi, non le loro API ufficiali. Va contro le condizioni d'uso di quei servizi, può smettere di funzionare quando un servizio cambia qualcosa e, nel peggiore dei casi, un servizio potrebbe limitare l'account con cui accedi. La password la scrivi solo sulla pagina del servizio e non viene mai conservata. I dettagli: [Connector plugins](/plugin-interface) (in inglese).

## 1. Scarica

Apri questa pagina sul telefono e tocca **Scarica Trackhop Bridge**. Nella pagina che si apre, tocca il file il cui nome finisce con `.apk` (sotto *Assets*). Il browser può dire che il file potrebbe essere dannoso: è l'avviso che compare per ogni app presa fuori da Google Play. Bridge è open source: il codice è su [GitHub](https://github.com/xlollx/Trackhop-Bridge).

## 2. Permetti l'installazione, una volta sola

Apri il file scaricato. Android chiede se il browser può installare app: tocca **Impostazioni**, accendi la voce che consente le installazioni da questa origine, torna indietro e tocca **Installa**. Si fa una volta sola; dopo puoi spegnere di nuovo l'interruttore.

## 3. Aprila e accedi

Apri **Trackhop Bridge** e tocca il servizio, per esempio **Spotify**. Leggi l'avviso, accedi sulla pagina di Spotify, e hai finito: tornando in Trackhop, *Account › Aggiungi connettore* mostra Spotify con l'accesso rapido. Bridge ti avvisa quando esce una sua nuova versione.

## Oppure: una sola app con tutto dentro

L'[APK di Trackhop da GitHub](https://github.com/xlollx/Trackhop/releases/latest) (e la versione di [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)) ha già questi accessi, quindi Bridge non serve, e la versione di GitHub installa i suoi aggiornamenti con un tocco. Prima di disinstallare la versione di Google Play, salva un backup (*Opzioni › Backup e ripristino*) e tieni il file fuori dall'app: disinstallare cancella i suoi dati. Poi disinstalla, installa questa versione e ripristina il backup, passo per passo in [Switching between builds](versions#switching-between-builds) (in inglese).

[Primi passi](iniziare) · [Risolvere i problemi](risoluzione-problemi) · [Tutte le pagine della guida](./)
