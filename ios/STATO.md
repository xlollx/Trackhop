# iPhone: che cosa si è misurato (pacchetto IP0, 22/12/2026)

Domanda: un'alpha per iPhone (SideStore, `.ipa`) può usare il motore Kotlin dell'app così com'è, o va riscritto?
Base: `main` a 25b02fdf. In `android/` e `server/` non è cambiato niente. Il ramo non è stato pubblicato.

## In breve

- Dei **169 file** (42 645 righe) che servono da "file" a "Navidrome", solo **11 compilano per iPhone senza nessun aiuto**.
- Con uno strato di compatibilità (**1 502 righe**, in `src/strato` e `src/ios`) compilano **tutti e 169**. Nel codice comune
  cambiano **2 file**, con 13 righe tolte e 14 messe.
- **454 dei 455 test del motore** provati, senza toccarli, passano su Kotlin/Native. L'unico che fallisce chiede la rete, che non è scritta.
- Quei test girano **su Linux**, non su un iPhone. Su un simulatore o un telefono non è ancora girato niente.
- **Proposta per il punto 0: andare avanti**, con Navidrome prima e Jellyfin solo dopo il punto 1 (motivi in fondo).

## 1. Quanti file servono

Il percorso minimo (modello, abbinamento, lettura dei file, motore, Subsonic/Navidrome) tira dentro quasi tutto. Da qualunque
file si parta, le dipendenze portano allo stesso gruppo: 169 file su 237, 42 645 righe su 51 101. Le cause sono il registro dei
servizi (`Providers`, in `MusicProvider.kt`) e la catena `Features` → `FileStore` → il resto.
Tagliare rende poco: senza il registro restano 127 file, riscrivendo anche `FileStore`, `Env` e `Features` ne restano 117.
Conviene portarli tutti e non mostrare ciò che l'alpha non offre.

## 2. Quanti compilano

| Prova (compilatore vero, Kotlin 2.4.21) | Risultato sui 169 file |
|---|---|
| Così come sono | 43 senza errori propri; 126 con errori, su 1 613 righe |
| Di quei 43, compilabili anche da soli | **11** (1 026 righe): gli altri dipendono da file con errori |
| Con lo strato e la modifica ai 2 file | **169 su 169**, per telefono (`iosArm64`) e simulatore (`iosSimulatorArm64`) |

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

### File comuni da cambiare (proposta per `core-kmp-prep`)

Il testo esatto è in `modifiche-comuni.patch`; la build lo applica a una copia.

| File | Modifica |
|---|---|
| `sync/TargetEntries.kt` | 7 funzioni: `@Synchronized` diventa `synchronized(this) { … }` |
| `net/ShopPacer.kt` | 3 funzioni: lo stesso |

Su Android il blocco resta lo stesso. Con la modifica, su una copia del motore, passano **68 test JVM su 68** (`ShopPacerTest`,
`ReviewRemovalTest`, `TwoWay*`, `SyncLoopsTest`, `DestinationCopiesTest`). La suite JVM intera con la modifica non è stata lanciata.

## 3. Quanto funziona

Test del motore presi da `android/core/src/test`, non modificati, compilati con Kotlin/Native ed eseguiti su Linux x64:
**455 test di 60 file, 454 passati**. Coprono abbinamento, CSV e M3U, importazione di un file e sincronizzazione completa con un
servizio finto, dati salvati su disco e riletti, due versi, revisione, copie della destinazione.

- Fallisce `TranslitTest.theSyncSearchesTheLatinName`: arriva a `Http`, dove leggere un indirizzo non è ancora scritto.
- Il motore ha 2 694 test in 277 file. Gli altri non sono stati provati: molti usano un server finto che esiste solo sulla JVM,
  altri provano file fuori dal percorso.
- Linux e iPhone hanno in comune il compilatore, la libreria standard e lo strato. **Non** hanno in comune `src/ios` (cifratura,
  lingua, date, normalizzazione del testo), che è compilato ma mai eseguito.
- L'`Env` dei test è una copia ridotta di quello del motore (`src/junit/ContractEnv.kt`).

## 4. Che cosa manca nello strato

Restano 68 punti che si fermano con "is not written yet" invece di dare un risultato sbagliato.

| Che cosa | Serve all'alpha? |
|---|---|
| **Rete**: leggere e costruire indirizzi (`HttpUrl`), chiamate (`newCall`), tipo di indirizzo e DNS | **Sì: senza, niente Navidrome** (IP1) |
| Fusi orari, date con nomi di giorni e mesi | In parte (registri, orari) (IP2) |
| Ordine alfabetico, nomi di Paesi e lingue | Poco |
| AES-GCM, HMAC, PBKDF2, firme, numeri grandi | No: backup e playlist condivise sono fuori dall'alpha |
| Invio di file in più parti | No: copertine di YouTube |

Fuori dallo strato mancano anche le password nel portachiavi (IP2) e tutta l'app (IP4).

## 5. Che cosa dice la documentazione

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
  va sostituito con un'attesa nostra, con Ktor o con NSURLSession diretto.
- **Runner**: `macos-26` ha Xcode 26.4.1 tra quelli installati e simulatori iOS 26.2, 26.4 e 26.5
  ([immagini](https://github.com/actions/runner-images)). Per un iOS vecchio c'è `macos-15` (iOS 18), con altri Xcode.
- **SideStore**: iOS 15 o successivo, codice di blocco, un computer per la prima installazione, LocalDevVPN e Wi-Fi
  ([requisiti](https://docs.sidestore.io/docs/installation/prerequisites)). Tre app compreso SideStore, rinnovo ogni 7 giorni
  ([FAQ](https://docs.sidestore.io/docs/faq)). L'ultima versione stabile è la 0.6.3; la "Latest" è un'alpha, 0.7.0
  ([versioni](https://github.com/SideStore/SideStore/releases)). **Su iOS 27 non ho trovato una conferma ufficiale.**
- **Account Apple gratuito**: 10 App ID e profili validi 7 giorni, 3 dispositivi
  ([confronto](https://developer.apple.com/support/compare-memberships/)). Ha gruppi di app, portachiavi condiviso e lavoro in
  background; non ha notifiche push, domini associati, iCloud e Accedi con Apple
  ([tabella](https://developer.apple.com/help/account/reference/supported-capabilities-ios)). Il piano (7.7) mette i gruppi di app tra le
  funzioni a pagamento: secondo la tabella non lo sono.
- **MusicKit**: si attiva su un App ID registrato nella sezione degli account a pagamento
  ([MusicKit](https://developer.apple.com/help/account/services/musickit)). Che un account gratuito non possa usarlo è una deduzione: non contarci.

## 6. Proposta per il punto 0: andare avanti

La soglia era: fino a 40 file comuni e meno di circa 1 500 righe cambiate. Qui sono **2 file e 14 righe**. Per la regola scritta
si va avanti con la prima colonna.

Contro, da tenere presente:
- La soglia misura il codice comune, ma il costo si è spostato nello strato: 1 502 righe nuove da mantenere, e la rete manca ancora.
- Lo strato imita Java e OkHttp solo per ciò che il motore usa oggi. Un file comune che domani usa un nome nuovo non compila più
  per iPhone finché non lo si aggiunge.
- Tutti i `synchronized` passano da un solo blocco per tutta l'app: semplice e sicuro, forse lento con molti brani. Non misurato.
- Entrano 42 645 righe per usarne una parte. La dimensione dell'app non è misurata.
- Le difficoltà che possono fermare tutto (rete vera, app, SideStore) sono ancora davanti.

Per questo propongo di **fare prima solo file → Navidrome** e aggiungere Jellyfin dopo il punto 1. È una scelta di ordine, non un
restringimento: Jellyfin passa dalla stessa rete. Fermarsi non è giustificato da questi numeri.

## 7. Che cosa blocca il passo dopo

1. **Decisione dell'utente: pubblicare il ramo.** Il repository è pubblico e solo un runner macOS può eseguire qualcosa per iPhone.
   `.github/workflows/ios.yml` è pronto e mai eseguito: **parte da solo appena si pubblica un ramo `ios-…`**. Non usa segreti e non
   pubblica niente. Esegue i test sul simulatore.
2. **Rete (IP1).** Si può scrivere e compilare da Linux, ma provarla davvero richiede il punto 1.

## 8. Non provato

- Qualunque esecuzione su simulatore o iPhone; il workflow; una `.ipa`; SideStore.
- Una chiamata di rete vera, quindi Navidrome.
- Tempi, memoria e dimensione su un telefono.
- L'interruzione a metà scrittura di un file.

## Rifare le misure

Da `ios/`, sempre con `/home/user/wt/gradle-locked.sh … --max-workers=2`:

| Comando | Che cosa fa |
|---|---|
| `compileKotlinIosArm64` | i 169 file per telefono |
| `linuxX64Test` | i 455 test |
| `compileTestKotlinIosSimulatorArm64` | i test per simulatore, solo compilati |
| `compileTuttoKotlinIosSimulatorArm64` | il motore così com'è: deve fallire, gli errori sono la misura |
| `compileSoliKotlinIosSimulatorArm64` | gli 11 file senza aiuto |

La compilazione con i test ha richiesto circa 4 minuti dopo l'attesa del turno. Il compilatore occupa 1,8 GB in `~/.konan`.
