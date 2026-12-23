---
title: Usare il Trackhop del tuo computer dall'iPhone o da Android
description: "Apri il Trackhop Desktop del tuo computer da iPhone, iPad o Android e tienilo nella schermata Home, gratis: come si accende, che cosa è sicuro e che cosa no, e fuori casa con Tailscale."
published: false
bridge: false
lang: it
i18n: phone-desktop
---

# Usare il Trackhop del tuo computer dal telefono

[Trackhop non è nell'App Store](trackhop-su-iphone). Il tuo iPhone può però usare il Trackhop che gira sul **tuo computer**
(Windows, Mac, Linux) o sul **tuo server di casa** (Docker), e tenerlo nella schermata Home come un'app: le tue
sincronizzazioni, le playlist e gli strumenti, gratis. Gli stessi passi valgono per un telefono Android.

Il lavoro lo fa il computer, che deve quindi essere **acceso e sveglio** mentre lo usi. Le sincronizzazioni automatiche
girano lì, con il telefono in tasca. Le pagine di Trackhop sul computer sono in inglese: qui trovi i nomi dei pulsanti come li vedi.

## Con Trackhop sul computer

Servono Trackhop Desktop 2.5.0 o più recente e l'iPhone sullo **stesso Wi-Fi** del computer. Fallo **a casa**, sul tuo
Wi-Fi: non in un bar, in albergo o in ufficio.

1. Sul computer apri **Settings › Use from your phone**. È spento finché non lo accendi.
2. Conserva la password proposta, o scrivi la tua. Serve solo per un telefono che non può inquadrare il codice.
3. Premi **Turn on and show the code**. Se Windows chiede se Trackhop può usare la rete, scegli **Consenti**, per le reti
   private: se annulli, Windows blocca i telefoni e non lo chiede più.
4. Inquadra il codice con la **fotocamera** dell'iPhone, apri il link e tocca **Pair**.
5. La pagina che si apre mostra come aggiungere Trackhop alla schermata Home. In **Safari**: **Condividi › Aggiungi alla
   schermata Home › Aggiungi**. Nelle versioni più recenti di iOS, Condividi può essere dentro **•••**.
6. Apri **Trackhop** dalla schermata Home. Se chiede di entrare, scrivi un nuovo codice preso dal computer, una volta sola.
7. Sul computer premi **Done**: un codice che nessuno ha usato smette di funzionare.

Il codice vale una volta, per cinque minuti. Per un altro telefono premi **Add a phone**.

### Che cosa può fare un telefono, e che cosa resta sul computer

Un telefono che hai fatto entrare può vedere, avviare, cambiare ed eliminare le tue sincronizzazioni, le playlist e i file. Un
telefono però si può perdere, quindi alcune cose si fanno solo sul computer: aggiungere un servizio o una radio, accedere a un
servizio, i backup, la scelta delle cartelle, i plugin, gli aggiornamenti, e dove puntano notifiche e chiavi. Un telefono può
seguire una playlist dal suo link, ma non un link che porta a un indirizzo dentro casa tua.

### Far uscire un telefono

Sul computer, **Settings › Use from your phone** elenca i telefoni entrati. **Sign out** ne fa uscire uno, **Sign out all
phones** tutti, **Turn off** chiude la porta a chiunque. Un telefono esce da solo dopo 30 giorni senza uso, e in ogni caso dopo
180 giorni. La stessa pagina dice se qualcuno ha provato un codice o una password sbagliati.

### Su un altro Wi-Fi

Trackhop fa entrare i telefoni solo sulle reti che hai scelto. In un bar o in ufficio si chiude da solo, e a casa si riapre. Per
una tua seconda casa, apri lì la stessa pagina e premi **Let phones in here too**.

### È sicuro?

Senza il codice o la password nessuno supera la pagina di accesso. A casa però la pagina viaggia in semplice `http`, **senza
cifratura**, ed è giusto che tu sappia che cosa significa:

- Chi è sul tuo Wi-Fi e ne è capace può **leggere** quello che vede il telefono e **cambiarlo** lungo la strada, e usare Trackhop
  come quel telefono finché non lo fai uscire. Vale per un ospite che ha la password del Wi-Fi e le capacità, o per un
  apparecchio di casa violato; non per il vicino, se il tuo Wi-Fi ha una buona password.
- Non ottiene gli accessi ai tuoi servizi: un telefono non li vede mai. Ottiene la password dei telefoni solo se viene scritta su
  un telefono, quindi usa il codice. Se una pagina che dice di essere Trackhop ti chiede sul telefono la password di
  Spotify o di Google, non è Trackhop.
- La chiave del telefono va a chi ha l'indirizzo scritto nell'icona. **Non aprire l'icona di casa sul Wi-Fi di altri**: lì un altro
  apparecchio può avere lo stesso numero. Quella chiave serve solo a chi può raggiungere anche la tua rete di casa; se
  l'hai aperta, fai uscire il telefono e abbinalo di nuovo.
- A un nome che finisce in `.local` può rispondere qualunque apparecchio del Wi-Fi. Se lo usano persone che non conosci, apri
  l'indirizzo con il numero.

Per una pagina che nessuno può leggere o cambiare lungo la strada usa Tailscale, qui sotto: funziona anche in casa.

## Fuori casa, con Tailscale

[Tailscale](https://tailscale.com) unisce i tuoi dispositivi in una rete privata, gratis per uso personale. Niente viene messo su
internet, e l'indirizzo è `https`, cifrato.

1. Installa Tailscale sul computer e sull'iPhone, ed entra su entrambi con lo stesso account.
2. Sul computer, **Settings › Use from your phone › Away from home**: premi **Let my phones in from Tailscale**.
3. Scrivi una volta il comando mostrato dalla pagina (`tailscale serve --bg 8643`). La prima volta Tailscale può darti un link per attivare https.
4. Premi **Add a phone**, scegli **Tailscale** e inquadra il codice: questo indirizzo vuole un codice suo.

Ogni dispositivo della tua rete Tailscale può aprire la pagina di accesso, e così le persone con cui lì hai condiviso il computer:
serve comunque un codice o la password. Non usare **Funnel** di Tailscale: apre l'indirizzo a tutta internet. Trackhop
rifiuta quei visitatori.

## Con Trackhop su un server (Docker)

Apri **Settings › Use from your phone** sulla pagina del server, inquadra il codice (contiene solo l'indirizzo), entra con la tua
password, poi **Condividi › Aggiungi alla schermata Home**. L'app della schermata Home può chiedere la password ancora una volta.
Su un indirizzo `http` la password attraversa il tuo Wi-Fi senza cifratura: a casa può andarti bene, da fuori usa https.
[Di più su Docker](docker#on-your-phone-as-an-app) (in inglese).

## L'iPhone non apre la pagina

- È sullo stesso Wi-Fi? Non sui dati mobili, non sul Wi-Fi degli ospiti.
- **Windows**: *Sicurezza di Windows › Protezione firewall e della rete › Consenti app tramite firewall*. Spunta Trackhop per **Privata**.
  Se c'è due volte o è bloccato, rimuovilo, poi spegni e riaccendi la funzione e scegli **Consenti**. Se Windows considera
  *Pubblica* la tua rete di casa, non spuntare Pubblica, che lascerebbe passare Trackhop in ogni bar: cambia la rete in
  *Privata* in *Impostazioni › Rete e Internet › Wi-Fi*, nelle proprietà della rete.
- **Mac**, se il firewall è acceso: *Impostazioni di Sistema › Rete › Firewall › Opzioni*.
- Alcuni router tengono separati i dispositivi ("AP isolation"): disattivalo per il tuo Wi-Fi.
- Un ripetitore o un secondo router può mettere il suo numero al posto di quello del telefono: collega il telefono al Wi-Fi principale.
- Metti in pausa una VPN sul telefono o sul computer.
- Funzionava e poi ha smesso: il router può aver dato al computer un altro numero. La pagina sul computer mostra l'indirizzo di
  adesso; riservalo nelle impostazioni del router, così resta quello.

[English](phone-desktop) · [Tutte le pagine della guida](./)
