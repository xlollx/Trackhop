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
- una sincronizzazione lunga dopo che esci dall'app: su iOS 26.6 e 27.2 è andata avanti per tutta la prova di dieci minuti; su iOS 18
  iOS la ferma dopo circa mezzo minuto, e riprende da lì quando torni ([più sotto](#quando-esci-dallapp));
- il tema chiaro e quello scuro.

Per ora solo su un iPhone simulato: la pagina di accesso di un servizio musicale (finto), i doppioni, un elenco preso da un file,
il blocco dell'app (mai con un Face ID o un codice veri).

Non è ancora stato provato con un account vero di nessun servizio musicale. Se uno non accede, è proprio questo che vogliamo
sapere.

Non funziona, o non ancora:

- **sincronizzazioni che partono da sole a un'ora fissa**: iOS non lo permette a nessuna app. Quelle in scadenza partono quando apri
  Trackhop. Per farle ogni notte usa [Trackhop su Docker](docker) o [Desktop](desktop), e l'iPhone per guardarle;
- **accessi ufficiali senza chiave**: Spotify, TIDAL, Deezer e YouTube Music chiedono una chiave sviluppatore tua, gratuita, come su
  Docker. La pagina di ogni servizio in Trackhop dice come averla. la via ufficiale di **Apple Music** non c'è ancora;
- **lingue**: molte pagine sono solo in inglese;
- i widget e le scorciatoie dell'app Android.

## Quando esci dall'app

Che cosa succede a una sincronizzazione avviata da te quando vai alla schermata Home o blocchi l'iPhone dipende dalla versione di iOS:

- **iOS 26 e successivi**: continua. È iOS a mostrare a che punto è, in alto e sulla schermata di blocco, con un pulsante per fermarla.
  Quanto a lungo lo decide iOS, che può fermarla in ogni momento, per esempio quando gli serve memoria.
  Misurato su iOS 26.6 e 27.2: andava ancora alla fine di una prova di dieci minuti; su 26.6 anche di altri tre con l'iPhone bloccato. Più a lungo non
  abbiamo provato.
- Durante una sincronizzazione lunga iOS può chiedere sulla schermata di blocco se continuare l'attività in background (in inglese: "Do you want to
  continue running this task in the background?"). Tocca **Continua**. Se nessuno risponde, iOS può fermarla *(da confermare)*: non contarci per una
  sincronizzazione lunga di notte.
- **iOS da 15 a 18**: iOS ferma ogni app circa mezzo minuto dopo che ne esci. Lascia Trackhop aperto: può tenere acceso lo schermo per te,
  nero e con la luminosità al minimo. Meglio in carica: sotto il 20% di batteria lascia che lo schermo si spenga.

In ogni caso, una sincronizzazione fermata aspetta al brano a cui era arrivata, una notifica te lo dice, e riprende quando apri Trackhop. Niente
viene aggiunto due volte.

Se hai installato Trackhop con **SideStore 0.6.3 o precedente**, le sincronizzazioni si fermano dopo mezzo minuto anche da iOS 26 in poi: aggiorna
SideStore alla 0.6.4 o successiva e installa di nuovo Trackhop. Controlla anche che **Impostazioni › Generali › Aggiorna app in background** sia attivo per Trackhop.

**Con Comandi Rapidi di Apple** (iOS 16 e successivi): Trackhop ha un'azione, **Sincronizza ora**, per una tua automazione, per esempio a un'ora
del giorno o quando colleghi il caricabatterie. Senza aprire l'app iOS le concede circa mezzo minuto. Basta quando è cambiato poco; il resto aspetta la volta
dopo, o quando apri Trackhop *(da confermare su un iPhone vero)*.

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
- **Trackhop te lo ricorda** da due giorni prima, con una riga in alto e, se le permetti, con una notifica. Dopo un rinnovo fatto da
  SideStore non può vedere la nuova data: chiudi la riga. Dalla seconda settimana non dice più niente: tieni un promemoria tuo.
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

- la versione di SideStore (il log dice già il modello di iPhone, la versione di iOS e quella di Trackhop);
- quali servizi musicali o quale server usi (per esempio Navidrome 0.58), e se l'iPhone era in casa o fuori;
- cosa hai fatto, cosa ti aspettavi e cosa hai visto. Un'immagine aiuta;
- il log: **Impostazioni › Log**, poi **Segnala su GitHub**, che compila la issue per te. Se il log è troppo lungo, è tutto negli appunti,
  da incollare.

Preferisci non usare GitHub? **Impostazioni › Log › Condividi il log** crea un file di testo e apre la condivisione di iOS: Mail, Messaggi,
File. Se Trackhop non si avvia, o la pagina resta vuota, **Condividi il log** c'è anche lì, su quella stessa schermata. Se Trackhop si
chiude da solo, alla prossima apertura una riga in alto ti propone il log.

**Niente parte mai senza un tuo tocco.** Trackhop toglie dal log chiavi, indirizzi e nomi degli account che riconosce; i nomi di playlist,
brani e artisti restano. Le issue sono pubbliche: leggi il log, guarda bene l'immagine e togli ciò che è tuo prima di mandarli. Non
mandare mai password, l'indirizzo del tuo server o il tuo account Apple.

Funziona? Diccelo lo stesso, con il modello di iPhone e la versione di iOS. Non abbiamo un iPhone nostro: è così che scopriamo
dove gira.

## Smettere di provarla

Cancella Trackhop come qualsiasi altra app. Le playlist che ha creato restano sui tuoi servizi. Se non hai altre app da
SideStore, cancella anche SideStore e l'app VPN, e disattiva la Modalità sviluppatore.

[English](iphone-alpha)
