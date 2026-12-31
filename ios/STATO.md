# iPhone: a che punto siamo

*Aggiornato il 30/12/2026. Ci sono due app: la **piccola alpha** (`app/`, schermate Swift, solo server Subsonic e liste), che ha aperto la
strada e si ferma qui, e l'**app intera** (`app-intera/`, le pagine di Docker e Desktop dentro l'app), che è quella da distribuire.
I capitoli 2–9 parlano della piccola alpha e delle misure di partenza.*

## 1. In breve

- **La piccola alpha gira su un iPhone vero**: iPhone 18 Pro, iOS 27.2, 4 prove su 4, dal file senza firma (24/12, corsa 51666709006,
  BrowserStack). Accesso al server, password sbagliata, lista → server, server → server, stop e ripresa, app chiusa e riaperta.
- **L'app intera, con l'aspetto di Android, passa tutte le prove su quattro iPhone veri**: SE 2022 (iOS 15.4), 16 (18.6), 17 (26.5), 18 Pro
  (27.2), corsa 51897802542. Mai provata l'installazione con SideStore. Tutto nel capitolo 10.
- Niente è pubblicato.

### Piccola alpha: che cosa è girato davvero, e dove

| Parte | Su Linux | Simulatore (iOS 26.5) | iPhone 18 Pro (iOS 27.2) |
|---|---|---|---|
| Test del motore | 750 su 752 | 738 su 740 (corsa 51439542795) | No |
| Facciata contro due Navidrome veri (0.58.0) | 5 su 5 | Usata dalle schermate | Usata dalle schermate |
| Schermate | – | Tutte le prove (51518213363), anche scuro e testo massimo | 4 prove su 4 |
| File scelto dall'app File | – | Sì; al primo uso su un simulatore nuovo la finestra di iOS resta aperta, causa non trovata | **No**: il nostro piano BrowserStack non mette file sul telefono |
| Rete con NSURLSession, http | No (socket semplici) | Sì | Sì, verso lo stesso telefono (127.0.0.1) |
| https; rete di casa, e la domanda che fa iOS | No | **No** | **No** |
| Portachiavi | Finto | Sì, anche svuotato: chiede di nuovo la password | Sì: chiusa e riaperta, sincronizza senza chiedere |
| `.ipa` senza firma | – | Costruito, 3,2 MB | Accettato e firmato da BrowserStack |
| SideStore: installazione, rinnovo, aggiornamento | – | – | **No** |

## 2. L'app

- **La logica resta in Kotlin.** `facade/src/common/Engine.kt` è tutto ciò che Swift vede: uno stato da disegnare e una decina di comandi.
- **Testi** in un file solo, `app/Trackhop/en.lproj/Localizable.strings`. I messaggi del motore vengono dallo `strings.xml` di Android.
- **Versione** in un posto solo, `app/Version.xcconfig`: va alzata a ogni build data a qualcuno, perché SideStore guarda solo quel numero.
- **Niente che chieda un account Apple a pagamento**: nessun permesso speciale, nessuna estensione.
- **http permesso verso qualunque indirizzo**: i server di casa spesso non hanno https. L'app spiega perché chiede la rete locale.
- **Password persa** (app firmata da un altro account Apple): server e sync restano, l'app chiede di nuovo la password.
- **A schermo spento o con l'app chiusa la sync si ferma**: iOS dà circa mezzo minuto. Alla riapertura è segnata "interrotta" e riparte
  senza aggiungere due volte.
- Rispetto al motore sono spenti: la rimozione dei brani e le ricerche su Deezer. MusicBrainz può essere interrogato, e l'app lo dice.

### Che cosa manca per un'alpha pubblica

Vale per l'app intera, che è quella da dare alle persone: capitolo 10.

## 3. Le prove

Da `ios/`, con `./gradlew … --max-workers=2`:

| Comando | Che cosa fa |
|---|---|
| `linuxX64Test` | i test del motore (2 esclusi, capitolo 6) |
| `prove/navidrome.sh up <cartella>`, poi `:facade:linuxX64Test` | la facciata contro due Navidrome veri |
| `compileKotlinIosArm64 :facade:compileKotlinIosArm64` | tutto il Kotlin per telefono |
| `compileTuttoKotlinIosSimulatorArm64` | il motore così com'è: deve fallire, gli errori sono la misura |

Su un Mac: `prove/ui.sh <cartella>` (app sul simulatore, con immagini) e `prove/ipa.sh <cartella>` (`.ipa` senza firma, controllata).
Tutto insieme: il workflow `ios.yml`, avviato a mano sul ramo. I runner macOS possono non arrivare per ore: il lavoro va rilanciato.

## 4. Quanti file servono (misura del 22/12)

Il percorso minimo (modello, abbinamento, lettura dei file, motore, Subsonic/Navidrome) tira dentro quasi tutto. Da qualunque
file si parta, le dipendenze portano allo stesso gruppo: 169 file su 237, 42 645 righe su 51 101. Le cause sono il registro dei
servizi (`Providers`, in `MusicProvider.kt`) e la catena `Features` → `FileStore` → il resto.
Tagliare rende poco: senza il registro restano 127 file, riscrivendo anche `FileStore`, `Env` e `Features` ne restano 117.
Conviene portarli tutti e non mostrare ciò che l'alpha non offre.

## 5. Quanti compilano

| Prova (compilatore vero, Kotlin 2.4.21) | Risultato sui 169 file |
|---|---|
| Così come sono | 43 senza errori propri; 126 con errori, su 1 613 righe |
| Di quei 43, compilabili anche da soli | **11** (1 026 righe): gli altri dipendono da file con errori |
| Con lo strato e le righe comuni | **169 su 169**, per telefono (`iosArm64`) e simulatore (`iosSimulatorArm64`) |

Il motivo è quasi sempre lo stesso: il codice usa nomi della JVM (`java.*`, `System`, `File`, `@Volatile`, `synchronized`) o di
OkHttp, che su iPhone non esistono. Lo strato dichiara quei nomi con lo stesso package, quindi i file non cambiano.

L'elenco completo, file per file, con righe, nomi mancanti e soluzione è in **`elenchi/misura.tsv`**. I più colpiti:

| File | Righe | Righe con errori | Motivo principale |
|---|---|---|---|
| `sync/SyncEngine.kt` | 3 645 | 79 | `java.*`, `System` |
| `notify/Notify.kt` | 735 | 75 | OkHttp |
| `net/Http.kt` | 249 | 72 | OkHttp |
| `data/FileStore.kt` | 1 110 | 63 | file su disco, blocchi tra thread |
| `shared/NtfyTransport.kt` | 478 | 63 | OkHttp, cifratura |
| `shared/Ed25519.kt` | 191 | 60 | `BigInteger` |
| `net/ServerAddresses.kt` | 264 | 55 | OkHttp, DNS |
| `providers/LocalFilesProvider.kt` | 365 | 55 | file su disco |
| `providers/SubsonicProvider.kt` | 537 | 11 | cifratura (MD5, numeri casuali) |
| `sync/Matcher.kt` | 1 066 | 5 | pochi nomi della JVM |

### Le righe comuni

Sono in un commit a parte, che tocca solo `android/core` e si può portare da solo su un altro ramo ("Core: the two locks written as
synchronized(this)…"): in `sync/TargetEntries.kt` (7 funzioni) e `net/ShopPacer.kt` (3) `@Synchronized` diventa
`synchronized(this) { … }`. Su Android il blocco resta lo stesso. Passano **152 test JVM su 152** (rete, revisione, due versi, cicli,
copie, rimozioni, merchandising). La suite JVM intera non è stata lanciata.

## 6. Quanto funziona

`linuxX64Test`: **752 test, 750 passati** (740 e 738 sul simulatore, dove mancano i 12 scritti solo per Linux). Vengono da
`android/core/src/test`, non modificati. I due che falliscono sono esclusi dal comando dal 23/12, così una prova
rossa vuol dire qualcosa di nuovo:

- `SchedulesTest.savedSchedulesTravel…`: chiede il backup cifrato (PBKDF2), fuori dall'alpha.
- `SignInFixesContractTest.aFirstSignInIsKept…` (Spotify): il server chiude senza rispondere. Il motore riceve un errore diverso da
  quello che ha sulla JVM. Causa probabile, non verificata: OkHttp riprova con l'altro indirizzo di "localhost", la rete di prova no.

I server finti dei test (`MockWebServer` e l'`HttpServer` di Java) sono riscritti in piccolo in `src/junit`. Il motore ha 2 694 test in
277 file: gli altri non sono stati provati.

### Rete (IP1)

- `Wire` (in `OkHttp.kt`) è l'interfaccia: una richiesta, una risposta. `src/ios/Wire.kt` la fa con NSURLSession, `src/prova-linux/Wire.kt`
  con i socket. Redirect, ripetizioni e scelta tra i due indirizzi restano al motore, come su Android.
- **Intestazioni**: le stesse di OkHttp, compreso `User-Agent: okhttp/4.12.0`. NSURLSession aggiunge `Accept` e `Accept-Language`: dove
  il motore non li scrive sono messi a `*/*` e `*`. Sul simulatore Navidrome le accetta; che cosa parte davvero non è stato letto.
- **Tempi**: NSURLSession non ha un limite per la sola connessione. Dove il motore ne chiede uno breve (4 secondi in casa) si apre
  prima una connessione vuota; se riesce non si ripete per 30 secondi.
- **Errori**: quelli di iOS diventano le eccezioni di OkHttp, con le stesse parole, perché il motore decide da lì se riprovare.
- La risposta arriva intera, non a pezzi. Due intestazioni con lo stesso nome arrivano unite da una virgola.

### File, orologio e segreti (IP2)

- **Interruzione vera**: un secondo processo salva senza pausa e viene ucciso in un momento a caso. 40 volte su 40 il file scritto con
  `AtomicFiles` è intero; 25 volte su 25 lo stato dell'app si riapre con le sync che aveva. Con una scrittura semplice, la stessa prova
  trova un file troncato: quindi la prova sa accorgersene.
- Uccidere il processo non è spegnere il telefono: la mancanza di corrente **non è provata**.
- **Portachiavi**: leggibile dopo il primo sblocco, mai nei backup né su un altro dispositivo.
- **Fusi orari**: aggiunta la libreria `kotlinx-datetime` 0.7.1. I nomi di giorni e mesi sono in inglese per ora.

## 7. Che cosa manca nello strato

Restano 31 punti che si fermano con "is not written yet": AES-GCM, HMAC, PBKDF2, firme e numeri grandi (backup e playlist condivise),
invio in più parti (copertine di YouTube), nomi di Paesi e lingue, ordine alfabetico. **Nessuno serve al percorso file → Navidrome**
per quanto provato qui.

## 8. Che cosa dice la documentazione

Letta il 22/12/2026.

- **Compilare da Linux**: le librerie per iPhone sì, se non usano cinterop proprio; programmi finali e test richiedono macOS
  ([target](https://kotlinlang.org/docs/native-target-support.html)). Attivo di serie da Kotlin 2.2.20
  ([novità](https://kotlinlang.org/docs/whatsnew2220.html)). Android usa 2.1.21, quindi `ios/` ha un Kotlin suo.
- **Versioni**: Kotlin 2.4.20–2.4.21 va con Xcode 26.4; 2.5.0 con Xcode 27
  ([tabella](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html)). Da Kotlin 2.4 il minimo è iOS 15
  ([novità](https://kotlinlang.org/docs/whatsnew24.html)).
- **Scegliere singoli file**: un source set di Kotlin è un `SourceDirectorySet`
  ([API](https://kotlinlang.org/api/kotlin-gradle-plugin/kotlin-gradle-plugin-api/org.jetbrains.kotlin.gradle.plugin/-kotlin-source-set/)),
  che accetta filtri ([Gradle](https://docs.gradle.org/8.14.3/javadoc/org/gradle/api/file/SourceDirectorySet.html)). Provato in questa build.
- **Rete**: Ktor ha un motore su NSURLSession ([motori](https://ktor.io/docs/client-engines.html)), ma **senza tempo massimo per la
  sola connessione** ([tempi](https://ktor.io/docs/client-timeout.html)). `ServerAddresses` lo usa (4 secondi per l'indirizzo di casa):
  lo strato usa NSURLSession diretto e un'attesa sua (capitolo 6). Ktor non serve.
- **Runner**: `macos-26` ha Xcode 26.4.1 tra quelli installati e simulatori iOS 26.2, 26.4 e 26.5
  ([immagini](https://github.com/actions/runner-images)). Per un iOS vecchio c'è `macos-15` (iOS 18), con altri Xcode.
- **SideStore**: iOS 15 o successivo, codice di blocco, un computer per la prima installazione, LocalDevVPN e Wi-Fi
  ([requisiti](https://docs.sidestore.io/docs/installation/prerequisites)). Tre app compreso SideStore, rinnovo ogni 7 giorni
  ([FAQ](https://docs.sidestore.io/docs/faq)). Al 30/12/2026 la sua fonte dà come stabili la 0.6.4 (9/9/2026) e una 0.7.0
  ([versioni](https://github.com/SideStore/SideStore/releases)). **Su iOS 27 non ho trovato una conferma ufficiale.**
- **Account Apple gratuito**: 10 App ID e profili validi 7 giorni, 3 dispositivi
  ([confronto](https://developer.apple.com/support/compare-memberships/)). Ha gruppi di app, portachiavi condiviso e lavoro in
  background; non ha notifiche push, domini associati, iCloud e Accedi con Apple
  ([tabella](https://developer.apple.com/help/account/reference/supported-capabilities-ios)). Il piano (7.7) mette i gruppi di app tra le
  funzioni a pagamento: secondo la tabella non lo sono.
- **MusicKit**: si attiva su un App ID registrato nella sezione degli account a pagamento
  ([MusicKit](https://developer.apple.com/help/account/services/musickit)). Che un account gratuito non possa usarlo è una deduzione: non contarci.

## 9. Proposta per il punto 0: andare avanti

La soglia era: fino a 40 file comuni e meno di circa 1 500 righe cambiate. Qui sono **2 file e 13 righe**. Per la regola scritta
si va avanti con la prima colonna.

Contro, da tenere presente:
- La soglia misura il codice comune, ma il costo si è spostato nello strato: 2 281 righe nuove da mantenere.
- Lo strato imita Java e OkHttp solo per ciò che il motore usa oggi. Un file comune che domani usa un nome nuovo non compila più
  per iPhone finché non lo si aggiunge.
- Tutti i `synchronized` passano da un solo blocco per tutta l'app: semplice e sicuro, forse lento con molti brani. Non misurato.
- Entrano 42 645 righe per usarne una parte. La dimensione dell'app non è misurata.
- Le difficoltà che possono fermare tutto (rete vera, app, SideStore) sono ancora davanti.

Per questo propongo di **fare prima solo file → Navidrome** e aggiungere Jellyfin dopo il punto 1. È una scelta di ordine, non un
restringimento: Jellyfin passa dalla stessa rete. Fermarsi non è giustificato da questi numeri.

## 10. Il rilascio dell'app intera, e gli iPhone veri

- **Rilascio**: `.github/workflows/ios-release.yml`. A mano costruisce soltanto; con l'etichetta `ios-v<versione>` pubblica la pre-release e la
  sorgente che SideStore legge. Tutto il resto è in `packaging/ios/README.md`, con l'elenco dei controlli in `CHECKLIST.md`.
- **Prove per iPhone veri**: `app-intera/TrackhopUITests/PhoneUITests.swift`, con il suo server musicale finto dentro il programma delle prove
  (nessun account, nessun servizio vero). Provano: avvio e sync, accesso, Portachiavi, una lista che arriva sul server, il mezzo minuto di
  iOS, il blocco dell'app. Girano prima sul simulatore (`prove/telefono.sh`), poi su BrowserStack (`browserstack.yml`), che riporta video e
  registri.
- **Che cosa BrowserStack non può dire**: la firma di SideStore, il rinnovo dopo 7 giorni, Face ID, la rete di casa.

### L'app intera sugli iPhone veri (26/12, corsa 51897802542: 28 prove su 28)

Aspetto nuovo, quello di Android (le differenze rimaste: punto 6). File provato: `Trackhop-iphone-0.1.0.ipa` della corsa 51892074604 (commit 1f101e7f2). Parte dalla
base `ios-whole` d6ee9d45a: le 12 lingue e i nuovi abbinamenti, arrivati dopo, **non** ci sono.

| Prova | SE 2022, 15.4 | 16, 18.6 | 17, 26.5 | 18 Pro, 27.2 |
|---|---|---|---|---|
| Si apre e mostra le sync | Sì | Sì | Sì | Sì |
| Accesso a un server, password sbagliata detta | Sì | Sì | Sì | Sì |
| Portachiavi: chiusa e riaperta, l'accesso resta | Sì | Sì | Sì | Sì |
| Una lista incollata arriva sul server (3 brani su 4, il quarto non esiste) | Sì | Sì | Sì | Sì |
| Mezzo minuto fuori: iOS la ferma dopo 27–31 secondi, al ritorno riprende da sola e arriva in fondo | Sì | Sì | Sì | Sì |
| I cinque schermi, una pagina lunga, una scheda con la tastiera, chiaro e scuro | Sì | Sì | Sì | Sì |
| Blocco dell'app, su un telefono senza codice: resta aperta, giusto | Sì | Sì | Sì | Sì |

L'avviso "Sync paused" c'è su tutti e quattro, nell'elenco delle notifiche; il riquadro che scende dall'alto non si è visto.

**Difetti piccoli visti, nessuno blocca:**

1. iOS 15: il campo dell'ora di una sync è troppo stretto e va a capo ("09:0 / 0").
2. iPhone SE: durante una sync lunga la striscia in basso copre Cancel e Save della scheda.
3. iOS 15: la posizione delle icone della barra detta a VoiceOver è spostata verso destra (`PhoneLook.kt`, `.tabs a:not(.on)>span`). Con il dito
   funziona.
4. Con la tastiera aperta la barra del titolo, con la freccia per tornare, non si vede.
5. Impostazioni › Appearance › Save non dice "Saved."; la scheda "Home page" parla di schermi larghi, inutile su un iPhone.
6. Strumenti e Impostazioni sono i due schermi più lontani da Android (altro ordine, altre icone). La tabella completa è nella memoria del
   progetto, `ios/android-iphone-schermate-2026-12-25.md`.

**Mai provato su un iPhone vero**: SideStore (installazione, rinnovo, aggiornamento, 7 giorni scaduti); un account vero di un servizio; ore
con lo schermo nero e la sync che va; un telefono con il codice e Face ID; la rete di casa e la domanda di iOS; un server https; la pagina
d'accesso di un servizio; un file scelto dall'app File; migliaia di brani; iOS 16; VoiceOver con una persona.

**Prima di darla a qualcuno**: prendere int-260 dopo il blocco del 31/12, rifare le due corse (circa 50 e 15 minuti), poi un telefono solo
con SideStore dall'inizio alla fine (`packaging/ios/CHECKLIST.md`).

**BrowserStack salta le prove in silenzio**: trova una prova dal suo simbolo Swift, che l'ottimizzatore può togliere. Per questo le prove si
compilano senza ottimizzazione e `prove/ipa.sh` controlla i simboli.

Corse precedenti: 51722507853, 51747832292, 51785521293 (il difetto della sync che non riprendeva, corretto in 36059b167), 51821219779,
51890227007.

## 11. Una sync che continua fuori dallo schermo, e il log da mandare

**La sync** (`app-intera/Trackhop/KeepGoing.swift`, `pagine/src/common/Onward.kt`):

- **iOS 26 e successivi**: al tocco si chiede a iOS un `BGContinuedProcessingTask`, uno solo per tutte le sync del momento. L'avanzamento
  si muove anche mentre un servizio fa aspettare e non è mai pieno prima della fine. Quando iOS, o la persona, lo ferma: ogni sync finisce
  il brano a cui è e aspetta, si salva, una notifica dice a che brano, e al ritorno si riparte da lì. iOS non dice chi dei due l'ha fermata.
- **Il nome del lavoro** nasce dall'identificativo vero dell'app. SideStore ci aggiunge il team. **La 0.6.3 non riscrive i nomi permessi, e
  allora iOS non concede niente**: provato su due iPhone veri con un id allungato allo stesso modo (corsa 52742626010); il nome largo in `Info.plist`
  non basta. L'app lo dice, chiede SideStore 0.6.4 e propone lo schermo acceso. Con i nomi riscritti (0.6.4, iloader): concesso su 3 telefoni su 4
  (corse 52744734662 e 52746951489).
- **iOS 15–18, o quando iOS rifiuta**: mezzo minuto e poi la pausa, oppure lo schermo acceso, nero e al minimo.
- **Misurato su iPhone veri** (120 e 700 brani, server finto lento; corse 52769534639 e 52834040852): tasto Home, 592 s senza un vuoto su iOS 26.6, 26.6.1 e
  27.2; bloccato davvero, circa 179 s su 26.6 e 26.6.1 (su 27.2 il tasto di blocco delle prove non fa niente: non misurato); fermata dal tasto di iOS: pausa,
  notifica, ripresa. iOS 18.6: 29 s. **iOS 26.6 chiede sulla schermata di blocco "Do you want to continue running this task in the background?"**, dopo circa 4
  minuti di sync lenta. Senza risposta è andata avanti per tutti i 21 minuti seguenti (iOS 26.6.1, un telefono, senza codice, corsa 52872290023). Spezzare la sync in
  lavori brevi non serve: iOS prende la richiesta fatta fuori dallo schermo ma non fa mai partire il lavoro (14 su 14), e chiede già prima dei 4 minuti.
- **Comandi Rapidi** (`Intents.swift`, iOS 16+): "Sincronizza ora" lavora circa 22 secondi, poi mette in pausa e lo dice.
- Non coperti: i lavori degli Strumenti, che fuori dallo schermo hanno ancora mezzo minuto; le sync a orario, che non partono da un tocco.

**Il log** (`Diary.swift`, `PhoneSettings.report`): "Condividi il log" e "Segnala su GitHub", nella pagina Log. Dentro c'è il rapporto di Android, con la
stessa pulizia (`Redact`, `PrivateData`), più quello che sa solo l'app: modello, iOS, firma e giorni rimasti (mai il team, il nome o i
telefoni scritti nel profilo), nomi permessi, risposte di iOS, memoria, com'è finita l'ultima volta, crash e blocchi secondo MetricKit.
Se il motore non parte il pulsante c'è lo stesso: lì la pulizia va solo per forma, perché nessuno sa quali sono i server e i nomi della
persona. Dopo una chiusura improvvisa con l'app sullo schermo, una riga in alto lo propone una volta. Niente parte senza un tocco.

**La scadenza dei 7 giorni** (`Signing.swift`, `Expiry.swift`): data letta da `embedded.mobileprovision`; da due giorni prima una riga in alto, e una
notifica solo a chi le ha già permesse. **Limite**: SideStore rinnova installando solo il profilo, senza toccare i file dell'app
(`RefreshAppOperation.swift`, 0.6.3), quindi dopo un suo rinnovo l'app legge ancora la data vecchia. Per questo la frase dice "se non
l'hai già rinnovato", la riga si chiude per quella data, e dalla seconda settimana l'app non sa più niente. Con iloader da solo ogni rinnovo
reinstalla l'app e la data è giusta. Prove senza telefono: `prove/firma/main.swift`.

Il log è diverso da Android in una cosa: nessuna domanda sul periodo (sempre gli ultimi 7 giorni, al massimo 2000 righe).
