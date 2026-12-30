---
published: false
title: Prova l'alpha di Trackhop su iPhone
description: Come installare la prima alpha di Trackhop per iPhone con SideStore, cosa funziona e cosa no, il rinnovo ogni 7 giorni senza computer e cosa mandarci quando qualcosa non va.
lang: it
i18n: iphone-alpha
---

# Prova l'alpha di Trackhop su iPhone

> **Bozza, non pubblicata.** I punti segnati *(da confermare)* non sono ancora stati provati su un iPhone vero.

Questa è un'**alpha**: un primo tentativo, per chi ama provare le cose. Può bloccarsi, sbagliare o perdere i suoi dati.
Usa playlist di prova, non quelle a cui tieni.

## Cosa funziona e cosa no

È Trackhop come su Android: gli stessi cinque posti in basso e gli stessi strumenti, sull'iPhone stesso. Niente di tuo passa da un nostro server.

Funziona nelle nostre prove su quattro iPhone veri (SE 2022 con iOS 15.4, 16 con 18.6, 17 con 26.5, 18 Pro con 27.2), con un
server musicale finto:

- l'accesso al tuo server musicale (Navidrome e altri che parlano Subsonic), con indirizzo e password;
- le sincronizzazioni da un elenco a un server, con i brani che non ha trovato;
- un elenco scritto o incollato;
- una sincronizzazione lunga che iOS ferma quando esci dall'app: riprende da lì quando torni;
- il tema chiaro e quello scuro.

Per ora solo su un iPhone simulato: la pagina di accesso di un servizio musicale (finto), i doppioni, un elenco preso da un file,
il blocco dell'app (mai con un Face ID o un codice veri).

Non è ancora stato provato con un account vero di nessun servizio musicale. Se uno non accede, è proprio questo che vogliamo
sapere.

Non funziona, o non ancora:

- **sincronizzazioni da sole, o con l'iPhone bloccato.** iOS ferma ogni app circa mezzo minuto dopo che ne esci. Avvia una
  sincronizzazione e lascia Trackhop aperto: può tenere acceso lo schermo per te. Per farle ogni notte usa
  [Trackhop su Docker](docker) o [Desktop](desktop), e l'iPhone per guardarle;
- **accessi ufficiali senza chiave**: Spotify, TIDAL, Deezer e YouTube Music chiedono una chiave sviluppatore tua, gratuita, come su
  Docker. La pagina di ogni servizio in Trackhop dice come averla. la via ufficiale di **Apple Music** non c'è ancora;
- **lingue**: molte pagine sono solo in inglese;
- i widget e le scorciatoie dell'app Android.

## Prima di iniziare

L'app non è sull'App Store. Si installa con [SideStore](https://sidestore.io), un'app gratuita fatta da altri, non da noi.
Per la prima installazione prenditi un po' di tempo: non sempre riesce al primo colpo. Ti occorrono:

- un iPhone o iPad con un codice di blocco. SideStore chiede **iOS 15 o successivo**, ma c'è chi segnala problemi su iOS 16,
  e iOS 27 è *(da confermare)*;
- un **computer** (Windows, Mac o Linux) e un cavo, solo per la prima installazione;
- il **Wi-Fi**: la rete mobile non basta;
- un **account Apple**, gratuito. La sua password va scritta in iloader e in SideStore, quindi ti consigliamo un secondo
  account fatto apposta. Usa sempre lo stesso: con un altro account l'app riparte da vuota;
- un posto libero: Apple permette **3 app** installate così, e SideStore è una delle tre.

### L'app VPN

SideStore ha bisogno di una piccola app VPN per parlare con il tuo stesso iPhone. Niente esce dal telefono. La sua guida chiede
**LocalDevVPN**, ma Apple l'ha tolta dall'App Store.

- **L'avevi già**: scaricala di nuovo dai tuoi acquisti nell'App Store.
- **Non l'hai mai avuta**: usa l'app gratuita **WireGuard** dell'App Store, preparata come al passo 4 *(da confermare)*.
- **Oppure senza VPN**: [AltStore Classic](https://faq.altstore.io/altstore-classic/how-to-install-altstore-windows), da cui è
  nato SideStore, installa le app allo stesso modo con un programma sul computer, AltServer. Per il rinnovo serve quel computer
  acceso, con AltServer aperto, sulla stessa rete Wi-Fi *(da confermare: con Trackhop non l'abbiamo provato)*.

## Installa SideStore

Sono i passi della [guida di SideStore](https://docs.sidestore.io/docs/installation/prerequisites) (in inglese): se le due non
coincidono, segui la loro. I nomi dei pulsanti di iloader e SideStore qui sono in inglese; quelli delle Impostazioni possono
cambiare un po' da una versione di iOS all'altra.

1. **Sul computer** installa [iloader](https://iloader.app). Su Windows installa prima
   [iTunes](https://www.apple.com/itunes/download/win64).
2. Collega l'iPhone con il cavo e tocca **Autorizza**. In iloader entra con l'account Apple, scegli il tuo iPhone, poi
   **Install SideStore (Stable)**. iloader mette sul telefono anche il *file di abbinamento*: è quello che permette a
   SideStore di installare le app.
3. **Sull'iPhone** apri **Impostazioni › Generali › VPN e gestione dispositivi**, tocca il tuo account Apple e autorizzalo. Da
   iOS 18 l'iPhone si riavvia. Da iOS 16 attiva anche **Impostazioni › Privacy e sicurezza › Modalità sviluppatore**:
   l'iPhone si riavvia.
4. **La VPN.** Con LocalDevVPN: aprila e tocca **Connect**. Con WireGuard *(da confermare)*:
   1. in SideStore apri **Settings › User Customizations** e con **Export WireGuard Config** manda il file a WireGuard;
   2. nello stesso punto accendi **EMProxy (WireGuard) Server**: SideStore si chiude, riaprila;
   3. in **Settings › Connection Config**, sotto **User Configuration**, scrivi `10.7.0.1` in **Device IP**;
   4. accendi il tunnel in WireGuard.
5. Apri SideStore ed entra con **lo stesso account Apple**. In **My Apps** tocca il contatore **7 DAYS** accanto a SideStore. Se
   chiede del certificato, rispondi di sì. SideStore si chiude e torna dopo qualche secondo.

## Installa Trackhop

1. Con la VPN accesa, apri questo link sull'iPhone: `sidestore://source?url=https://trackhop.org/ios/source.json`
   *(non ancora online)*. Aggiunge Trackhop a SideStore.
2. In SideStore apri **Trackhop** e installala.
3. La prima volta che aggiungi un server di casa, l'iPhone chiede se Trackhop può trovare dispositivi sulla **rete locale**:
   consentilo. Puoi cambiarlo in **Impostazioni › Privacy e sicurezza › Rete locale**.

## Ogni 7 giorni

Apple fa funzionare le app installate così per **7 giorni**. Poi non si aprono più finché non le rinnovi. È la regola di Apple
per gli account gratuiti e non possiamo cambiarla. **Si rinnova sull'iPhone stesso, senza computer**:

- **A mano**: con il Wi-Fi, accendi la VPN, apri SideStore, **My Apps › Refresh All**. Fallo ogni cinque o sei giorni. Se con
  WireGuard non riesce, chiudi del tutto SideStore, riaprila e riprova.
- **Da sola**: SideStore ci prova in background, ma decide iOS quando. Non farci conto. Nell'app Comandi Rapidi di Apple c'è
  anche **Refresh All Apps**, che puoi far partire a orari fissi; Wi-Fi e VPN devono comunque essere accesi.
- **I tuoi dati restano** quando rinnovi. Se i 7 giorni sono passati, non cancellare l'app: rinnovala
  *(da confermare su un iPhone vero)*.
- Il computer torna a servire solo se il file di abbinamento smette di funzionare: dopo un aggiornamento di iOS, a volte anche in altri giorni. Collega l'iPhone
  al computer e [sostituiscilo con iloader](https://docs.sidestore.io/docs/advanced/pairing-file).

## Aggiornamenti

Quando c'è un **aggiornamento**, SideStore lo mostra accanto a Trackhop. Non cancellare prima l'app: cancellandola perdi i dati.

## Quando qualcosa non va

**SideStore non installa, non accede o non rinnova?** Non possiamo risolverlo noi: guarda
[l'elenco dei suoi problemi più comuni](https://docs.sidestore.io/docs/troubleshooting/common-issues) (in inglese).

**Trackhop sbaglia qualcosa?** Diccelo in una
[issue](https://github.com/xlollx/Trackhop/issues/new/choose), in italiano o in inglese. Scrivi:

- il modello di iPhone e la versione di iOS;
- la versione di Trackhop, in fondo a **Settings**, e quella di SideStore;
- quali servizi musicali o quale server usi (per esempio Navidrome 0.58), e se l'iPhone era in casa o fuori;
- cosa hai fatto, cosa ti aspettavi e cosa hai visto. Un'immagine aiuta;
- il registro: **Settings › Log**, poi **Report an issue on GitHub**, che lo scrive per te.

**Non mandare mai password, l'indirizzo del tuo server o il tuo account Apple.** Nel registro possono esserci l'indirizzo del tuo
server, il tuo nome utente e i nomi di brani e playlist. Le issue sono pubbliche: leggi il registro, guarda bene l'immagine e
togli ciò che è tuo prima di mandarli.

Funziona? Diccelo lo stesso, con il modello di iPhone e la versione di iOS. Non abbiamo un iPhone nostro: è così che scopriamo
dove gira.

## Smettere di provarla

Cancella Trackhop come qualsiasi altra app. Le playlist che ha creato restano sui tuoi servizi. Se non hai altre app da
SideStore, cancella anche SideStore e l'app VPN, e disattiva la Modalità sviluppatore.

[English](iphone-alpha)
