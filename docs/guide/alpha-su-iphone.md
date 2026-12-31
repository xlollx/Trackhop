---
published: false
title: Prova l'alpha di Trackhop su iPhone
description: Due vie per installare la prima alpha di Trackhop per iPhone con un account Apple gratuito, cosa funziona e cosa no, il rinnovo ogni 7 giorni e cosa mandarci quando qualcosa non va.
lang: it
i18n: iphone-alpha
bridge: false
---

# Prova l'alpha di Trackhop su iPhone

> I passi qui sotto vengono dalle pagine degli strumenti, lette il 30 dicembre 2026. **Nessuno di noi li ha ancora fatti su un
> iPhone vero.** Ciò che solo quello può decidere è segnato *(non provato da noi)*.

Questa è un'**alpha**: un primo tentativo, per chi ama provare le cose. Può bloccarsi, sbagliare o perdere i suoi dati.
Usa playlist di prova, non quelle a cui tieni.

## Cosa funziona e cosa no

È Trackhop come su Android: gli stessi cinque posti in basso e gli stessi strumenti, sull'iPhone stesso. Niente di tuo passa
da un nostro server.

Funziona nelle nostre prove su quattro iPhone veri (SE 2022 con iOS 15.4, 16 con 18.6, 17 con 26.6, 18 Pro con 27.2), con un
server musicale finto:

- l'accesso al tuo server musicale (Navidrome e altri che parlano Subsonic), con indirizzo e password;
- le sincronizzazioni da un elenco a un server, con i brani che non ha trovato;
- un elenco scritto o incollato;
- una sincronizzazione lunga dopo che esci dall'app: su iOS 26.6 e 27.2 è andata avanti per tutta la prova di dieci minuti; su iOS 18
  iOS la ferma dopo circa mezzo minuto, e riprende da lì quando torni ([più sotto](#quando-esci-dallapp));
- il tema chiaro e quello scuro.

Per ora solo su un iPhone simulato: la pagina di accesso di un servizio musicale (finto), i doppioni, un elenco preso da un
file, il blocco dell'app (mai con un Face ID o un codice veri).

Non è ancora stato provato con un account vero di nessun servizio musicale. Se uno non accede, è proprio questo che vogliamo
sapere.

Non funziona, o non ancora:

- **sincronizzazioni che partono da sole a un'ora fissa**: iOS non lo permette a nessuna app. Quelle in scadenza partono quando apri
  Trackhop. Per farle ogni notte usa [Trackhop su Docker](docker) o [Desktop](desktop), e l'iPhone per guardarle;
- **accessi ufficiali senza chiave**: Spotify, TIDAL, Deezer e YouTube Music chiedono una chiave sviluppatore tua, gratuita, come su
  Docker. La pagina di ogni servizio in Trackhop dice come averla. La via ufficiale di **Apple Music** non c'è ancora;
- **lingue**: molte pagine sono solo in inglese;
- i widget e le scorciatoie dell'app Android.

## Quando esci dall'app

Che cosa succede a una sincronizzazione avviata da te quando vai alla schermata Home o blocchi l'iPhone dipende dalla versione di iOS:

- **iOS 26 e successivi**: continua. È iOS a mostrare a che punto è, in alto e sulla schermata di blocco, con un pulsante per fermarla.
  Quanto a lungo lo decide iOS, che può fermarla in ogni momento, per esempio quando gli serve memoria.
  Una sincronizzazione va avanti per almeno dieci minuti con l'app chiusa su iOS 26.6 e 27.2: è quanto abbiamo misurato.
- Dopo un po' iOS può chiedere sulla schermata di blocco se continuare: tocca **Continua**. Nelle nostre prove su iOS 26.6 l'ha chiesto dopo circa
  quattro minuti, e senza risposta la sincronizzazione andava ancora venti minuti dopo; non possiamo dire che sia sempre così.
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

L'app **non è ancora sull'App Store**. Apple permette di mettere un'app sul proprio iPhone con un account Apple gratuito,
passando da un computer. Gli strumenti che lo fanno sono gratuiti e a codice aperto, e fatti da altri, non da noi. Ti occorrono:

- un **iPhone o iPad con un codice di blocco**, con iOS 15 o successivo;
- un **computer** (Windows, Mac o Linux) e un **cavo**. Senza computer non c'è modo;
- un **account Apple**, gratuito. La sua password va scritta in questi strumenti. Dicono di mandarla solo ad Apple, ma non
  possiamo verificarlo per te: per questo consigliamo **un secondo account Apple fatto apposta**. Per ogni account nuovo Apple
  chiede un numero di telefono e un codice; il numero può essere quello che usi già. Usa sempre lo stesso account: con un
  altro l'app riparte da vuota;
- il **Wi-Fi**;
- un **posto libero**: Apple permette 3 app installate così su un iPhone.

**Che cosa rischi.** Apple lo permette agli sviluppatori che provano le proprie app; questi strumenti lo usano per le app di
tutti. Non abbiamo trovato segnalazioni di account chiusi per questo. La guida di SideStore dice che alcuni account sono stati
bloccati quando l'accesso passava da vecchi server di appoggio: un motivo in più per un secondo account. Per installare
accendi la *Modalità sviluppatore* (da iOS 16), che rende l'iPhone un po' meno protetto: spegnila quando smetti.

### Quale via?

| | **A. La via corta** | **B. Con SideStore** |
|---|---|---|
| Sul computer | iloader | iloader |
| Sull'iPhone | nient'altro | SideStore e WireGuard |
| Passi | 4 | 7 |
| Tempo, circa *(non provato da noi)* | 15 minuti | 30–40 minuti |
| Ogni 7 giorni | di nuovo cavo e computer, 3 minuti | sull'iPhone, con il Wi-Fi, 1 minuto |
| Aggiornamenti | scarichi tu il file nuovo | li mostra SideStore |
| Posti usati, su 3 | 1 | 2 |
| Password scritta | una volta, sul computer | due volte: computer e iPhone |

**Scegli A** per provare Trackhop una o due settimane. **Scegli B** se vuoi tenerla e rinnovarla senza computer.
Puoi passare da A a B più avanti senza perdere i dati, se usi lo stesso account Apple e non cancelli Trackhop
*(non provato da noi)*.

{% if site.data.iphone_alpha.sidestore_broken %}
> **Stato al 30 dicembre 2026.** Dal 26 dicembre molte persone non riescono ad accedere **dentro SideStore**: risponde *"Your
> account information was entered incorrectly (-20970)"* anche con la password giusta
> ([la loro issue 1861](https://github.com/SideStore/SideStore/issues/1861)). Una SideStore corretta non è ancora uscita.
> iloader è stato corretto il 26 dicembre (versione 2.4.8). **Finché SideStore non è corretta, scegli la via A.** Teniamo
> aggiornata questa riga.
{% endif %}

Il tuo computer e il tuo iOS cambiano solo questi punti:

- **Windows**: installa prima [iTunes](https://www.apple.com/itunes/download/win64), dal sito di Apple. A iloader servono i
  suoi driver. Windows a 32 bit e Windows 10 su Arm non vanno. **Mac**: nient'altro. **Linux**: `usbmuxd`, spesso c'è già.
- **iOS 15**: nessuna Modalità sviluppatore da accendere. **iOS 16 e 17**: Modalità sviluppatore. **iOS 18 e successivi**:
  Modalità sviluppatore, e l'iPhone si riavvia una volta in più quando autorizzi l'app.
- **iOS 16**: più persone segnalano che SideStore non raggiunge l'iPhone
  ([issue 1466](https://github.com/SideStore/SideStore/issues/1466)), qualcuno anche su iOS 18 e 26. Con iOS 16 scegli la
  via A.
- **iOS 27 e iPadOS 27**: qualche segnalazione di rinnovi che falliscono in SideStore. Se succede, passa alla via A e diccelo.

I nomi dei pulsanti di iloader, SideStore e WireGuard qui sono in inglese; quelli delle Impostazioni possono cambiare un po'
da una versione di iOS all'altra.

## A. La via corta

1. **Sul computer** installa [iloader](https://iloader.app) (su Windows: prima iTunes). Scarica **Trackhop.ipa** dalla
   [nostra pagina per iPhone](/it/ios).
2. Collega l'iPhone con il cavo e sbloccalo. Sull'iPhone tocca **Autorizza** e scrivi il codice. In iloader entra con
   l'account Apple e scegli il tuo iPhone.
3. Clicca **Import IPA** e scegli il file che hai scaricato (si chiama `Trackhop-iphone-` più la versione).
   Aspetta la fine.
4. **Sull'iPhone** apri **Impostazioni › Generali › VPN e gestione dispositivi**, tocca il tuo account Apple sotto *App
   sviluppatore* e autorizzalo. Da iOS 18 l'iPhone chiede di riavviarsi. Da iOS 16 accendi anche
   **Impostazioni › Privacy e sicurezza › Modalità sviluppatore** (in fondo): l'iPhone si riavvia e chiede conferma.

Apri Trackhop. I passi 3 e 4 con Trackhop sono *(non provati da noi)*.

**Ogni 7 giorni**, e a ogni aggiornamento: collega l'iPhone, apri iloader, **Import IPA** con l'ultimo file della
[nostra pagina per iPhone](/it/ios).
**Non** cancellare prima Trackhop: i dati restano solo se installi sopra *(non provato da noi)*.

**Troppo spesso?** Un Mac o un PC sempre acceso può rinnovarla da solo, senza cavo: [Rinnovo da sola](#rinnovo-da-sola).

## B. Con SideStore

Sono i passi della [guida di SideStore](https://docs.sidestore.io/docs/installation/prerequisites) (in inglese), com'è dal
26 dicembre 2026. Se le due non coincidono, segui la loro.

SideStore parla con il tuo stesso iPhone attraverso una piccola VPN. Niente esce dal telefono. La sua guida ora usa l'app
gratuita **WireGuard**. Le app che usava prima, LocalDevVPN e StosVPN, non sono più sull'App Store: se ne hai ancora una,
accendila al posto di WireGuard e salta i passi 1 e 5.

1. **Sull'iPhone** installa [WireGuard](https://apps.apple.com/app/wireguard/id1441195209) dall'App Store. Scarica
   [il file del tunnel di SideStore](https://github.com/SideStore/SideStore/releases/download/0.3.1/SideStore.conf). In
   WireGuard tocca **+**, **Create from file or archive**, scegli `SideStore.conf` e **consenti** la VPN. Accendi il tunnel
   **SideStore**.
2. **Sul computer** installa [iloader](https://iloader.app) (su Windows: prima iTunes).
3. Collega l'iPhone con il cavo e sbloccalo. Sull'iPhone tocca **Autorizza**. In iloader entra con l'account Apple, scegli
   il tuo iPhone, poi **SideStore (Stable)**. iloader mette sul telefono anche il *file di abbinamento*: è quello che
   permette a SideStore di installare le app.
4. **Sull'iPhone** autorizza l'app e accendi la Modalità sviluppatore, come al passo 4 della via A.
5. Con il tunnel di WireGuard acceso, apri **SideStore** e consenti la rete locale se lo chiede. Vai in
   **Settings › User Customizations**, accendi **EMProxy (WireGuard) Server**, tocca **Restart Now** e riapri SideStore.
6. In SideStore entra con **lo stesso account Apple**. In **My Apps** tocca il contatore **7 DAYS** accanto a SideStore. Se
   chiede del certificato, rispondi **Yes** o **Refresh Now**. SideStore si chiude e torna dopo qualche secondo.
7. Con il tunnel acceso, apri sull'iPhone la [nostra pagina per iPhone](/it/ios) e
   tocca **Add to SideStore**. In SideStore apri **Trackhop** e installala.

Tutta la via B è *(non provata da noi)*.

**Usi già WireGuard** per il server di casa? Allora l'app ce l'hai e il passo 1 lo conosci. Due cose da sapere: iOS tiene
acceso un tunnel alla volta, quindi quello di casa è spento mentre è acceso quello di SideStore. Il tunnel di SideStore serve
solo mentre installi, aggiorni o rinnovi: un minuto. E se il tunnel di casa si accende da solo (*On-Demand*), può
riprendersi il posto a metà: spegni On-Demand per quel minuto *(non provato da noi)*. Non unire i due tunnel in uno.

**Ogni 7 giorni**, sull'iPhone stesso:

- **A mano**: con il Wi-Fi (la rete mobile non basta), accendi il tunnel SideStore, apri SideStore, **My Apps › Refresh All**.
  Fallo ogni cinque o sei giorni. Se non riesce, chiudi del tutto SideStore, riaprila e riprova: con WireGuard è un difetto
  noto ([issue 1839](https://github.com/SideStore/SideStore/issues/1839)).
- **Da sola**: SideStore ci prova in background, ma decide iOS quando. Non farci conto. Nell'app Comandi Rapidi di Apple c'è
  anche **Refresh All Apps**, che puoi far partire a orari fissi; Wi-Fi e tunnel devono comunque essere accesi.
- **Trackhop te lo ricorda** da due giorni prima, con una riga in alto e, se le permetti, con una notifica. Dopo un rinnovo fatto da
  SideStore non può vedere la nuova data: chiudi la riga. Dalla seconda settimana non dice più niente: tieni un promemoria tuo.
- **Non lasciar scadere i 7 giorni.** SideStore scade insieme a Trackhop, e allora non si apre nemmeno lei. A quel punto
  serve il computer: rifai il passo 3 **senza cancellare niente**, poi rinnova *(non provato da noi)*.
- Il computer torna a servire anche se il file di abbinamento smette di funzionare: dopo un aggiornamento di iOS, a volte
  anche in altri giorni. [Sostituiscilo con iloader](https://docs.sidestore.io/docs/advanced/pairing-file).

**Aggiornamenti**: quando ce n'è uno, SideStore mostra **Update** accanto a Trackhop.

## Rinnovo da sola

Con un account gratuito i 7 giorni di Apple non si possono allungare. Si può però far rinnovare l'app a qualcos'altro.
**Tutto questo è *(non provato da noi)***: finché non l'hai visto riuscire due volte, guarda una volta a settimana quanti
giorni restano.

### Sull'iPhone, con SideStore (via B)

Niente computer, e nessuna password conservata in posti nuovi. Serve la via B già funzionante, e iOS 17 o successivo per il
passo 3 così com'è scritto.

1. **Tieni pronto il tunnel.** Se non usi altre VPN: in WireGuard apri il tunnel **SideStore**, tocca **Edit** e sotto
   **On-Demand Activation** accendi **Wi-Fi**. Il tunnel si accende da solo quando c'è il Wi-Fi. Raggiunge soltanto il tuo
   stesso iPhone, quindi non cambia nient'altro. Se usi un'altra VPN (il WireGuard di casa, Tailscale), salta questo passo
   e leggi più sotto.
2. Apri l'app **Comandi Rapidi** di Apple, **Automazione**, **+**, **Ora del giorno**. Scegli un'ora in cui l'iPhone è a casa
   con il Wi-Fi, per esempio le 04:00, **Ogni settimana**, in due giorni (per esempio lunedì e giovedì). Scegli **Esegui
   immediatamente**.
3. Aggiungi l'azione **Refresh All Apps** (è di SideStore). Tocca **Fine**.
4. Il giorno dopo la prima esecuzione apri SideStore: accanto a Trackhop dovrebbe esserci **7 DAYS** o **6 DAYS**.

**Usi un'altra VPN.** iOS ne tiene accesa una alla volta. Al passo 3 metti tre azioni in quest'ordine: **Imposta VPN** di
Apple (Connetti, *SideStore*), poi **Refresh All Apps**, poi di nuovo **Imposta VPN** (Disconnetti, *SideStore*). Se il
tunnel di casa è *On-Demand*, può riprendersi il posto prima che il rinnovo finisca.

**Se smette di funzionare**: chiudi del tutto SideStore e riaprila (un difetto noto con WireGuard,
[issue 1839](https://github.com/SideStore/SideStore/issues/1839)). Se funzioni anche con l'iPhone bloccato non lo sappiamo:
dicci che cosa vedi.

### Senza SideStore

Allora deve farlo un computer: deve restare acceso, sulla stessa rete Wi-Fi dell'iPhone, e tiene un accesso al tuo account
Apple. Usa per questo il **secondo account Apple**, mai quello principale.

- **Un Mac o un PC Windows sempre acceso**: [AltStore Classic](https://faq.altstore.io/altstore-classic/how-to-install-altstore-windows)
  con il suo programma AltServer rinnova in background. Chiede **iOS 17.4 o successivo** e usa 2 dei tuoi 3 posti. Aggiungi
  Trackhop ad AltStore dalla [nostra pagina per iPhone](/it/ios).
- **Un server di casa senza schermo** (NAS, Raspberry Pi, Docker): esistono strumenti a riga di comando che firmano e
  installano, ma oggi non ne possiamo consigliare nessuno e non pubblichiamo una configurazione pronta: terrebbe sul server
  un accesso al tuo account Apple, e nelle ultime settimane Apple ha cambiato l'accesso tre volte. Se ne costruisci una che
  funziona per un mese, raccontacelo nelle discussioni.

### Più di 7 giorni

Solo con un tuo account Apple Developer a pagamento: le app durano un anno. Trackhop non è ancora sull'App Store.

## Con tutte e due le vie

- **La prima volta che aggiungi un server di casa**, l'iPhone chiede se Trackhop può trovare dispositivi sulla **rete
  locale**: consentilo. Puoi cambiarlo in **Impostazioni › Privacy e sicurezza › Rete locale**.
- **Dopo 7 giorni senza rinnovo** Trackhop non si apre più. I tuoi dati ci sono ancora: rinnova, non cancellare
  *(non provato da noi)*.
- **Non cancellare mai Trackhop per "sistemare" qualcosa**: cancellandola perdi server, sincronizzazioni e password.

## Quando qualcosa non va

**iloader o SideStore non installa, non accede o non rinnova?** Non possiamo risolverlo noi, ma dicci dove ti sei fermato: è
la cosa che ci serve di più sapere. Il loro aiuto (in inglese):
[i problemi più comuni di SideStore](https://docs.sidestore.io/docs/troubleshooting/common-issues) e i suoi
[codici di errore](https://docs.sidestore.io/docs/troubleshooting/error-codes); per iloader, il Discord *idevice* indicato
sulla [sua pagina](https://iloader.app).

**Trackhop sbaglia qualcosa?** Diccelo con [questo modulo](https://github.com/xlollx/Trackhop/issues/new?template=iphone_alpha.yml),
in italiano o in inglese. Chiede:

- come l'hai installata (A o B), e le versioni di iloader e di SideStore (il log dice già il modello di iPhone, la versione di iOS e quella
  di Trackhop);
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

Funziona? [Diccelo lo stesso](https://github.com/xlollx/Trackhop/issues/new?template=iphone_alpha.yml), con il modello di iPhone, la versione di iOS e la via che hai preso. Non abbiamo un iPhone
nostro: è così che scopriamo dove gira.

## Smettere di provarla

Cancella Trackhop come qualsiasi altra app. Le playlist che ha creato restano sui tuoi servizi. Se non hai altre app
installate così, cancella anche SideStore, cancella il tunnel **SideStore** in WireGuard e spegni la Modalità sviluppatore.

[English](iphone-alpha)
