---
bridge: false
title: Un vecchio telefono Android come server per la tua musica
description: Hai un iPhone e un vecchio Android in un cassetto? Lascialo a casa in carica con Trackhop - tiene le tue playlist sincronizzate giorno e notte, senza computer né NAS. Che cosa impostare, che cosa puoi e non puoi fare dall'iPhone, e come tenere sicura la batteria.
lang: it
i18n: android-server
---

# Un vecchio telefono Android come server per la tua musica

{% if site.data.iphone_alpha.show %}L'[alpha di Trackhop per iPhone](alpha-su-iphone) non sincronizza da sola ogni notte, e per un [server](docker) serve{% else %}Un'app Trackhop per iPhone non c'è, e per un [server](docker) serve{% endif %} un computer o un NAS sempre acceso. Se hai
un vecchio telefono Android in un cassetto, c'è una via più facile: lascialo a casa in carica, con
Trackhop dentro. Sincronizza le playlist da solo, e sull'iPhone vedi il risultato nelle app di musica che
usi già.

{% include iphone-alpha.html %}

È la normale app Trackhop, gratuita: niente di speciale da installare e nessun indirizzo da aprire su internet.

## Che cosa ci guadagni con un iPhone

- **Cambi una playlist sull'iPhone, le altre seguono.** Aggiungi un brano in Spotify sull'iPhone: alla
  prossima esecuzione programmata il vecchio telefono lo copia su Apple Music, YouTube Music o dove hai scelto.
- **Accessi come su qualsiasi telefono.** Entri dalla pagina di ogni servizio, dentro l'app, senza chiavi
  sviluppatore e senza cookie da copiare.
- **Amazon Music, e Apple Music con il tuo solito ID Apple**, con l'accesso dentro l'app. [Desktop](desktop) e [Docker](docker) li hanno in anteprima, [con un browser](desktop#sign-in-with-the-browser); su Linux e in Docker, Amazon Music funziona solo dopo che accetti un avviso.
- **Avvisi sull'iPhone.** Un messaggio su Telegram o ntfy quando una sync cambia qualcosa o non riesce.

## Che cosa serve

- Un telefono con **Android 8.0 o successivo** che si carica ancora e tiene la carica.
- Il Wi-Fi di casa e un caricatore.
- Trackhop da **[GitHub](https://github.com/xlollx/Trackhop/releases/latest)** o da
  **[F-Droid](https://f-droid.org/packages/com.xlollx.songport/)**: queste versioni hanno già dentro gli accessi qui sopra. Quelle di
  Google Play e AppGallery usano solo le interfacce ufficiali, a meno di aggiungere un plugin
  ([Quale Trackhop?](versions), in inglese).

Tra le due, quella di **GitHub** è più adatta a un telefono che nessuno guarda: può installare da sola i suoi
aggiornamenti. Quella di F-Droid può restare indietro di più versioni.

## Preparalo

1. **Pulisci il telefono.** La cosa migliore è riportarlo alle impostazioni di fabbrica e metterci solo Trackhop. Tieni un
   blocco schermo: il telefono contiene i tuoi accessi.
2. **Installa Trackhop** e collega i servizi: *Account › Aggiungi connettore*.
3. **Crea le sync** e avviale una volta a mano, guardando prima l'anteprima.
4. **Dai un orario a ogni sync**: ogni ora, ogni 6 ore, ogni giorno, ogni settimana o nei giorni che scegli. Il momento
   esatto lo decide Android, quindi può partire qualche minuto dopo.
5. **Accendi gli avvisi per l'iPhone**: *Opzioni › Notifiche › Canali di notifica*, e aggiungi un canale. Scegli **Telegram**, oppure **ntfy**
   con l'app ntfy sull'iPhone, spunta *Una sync non è riuscita*, *Brani da controllare* e *Rimozioni in attesa della tua conferma*, manda
   il messaggio di prova e, quando è arrivato, tocca **Salva** ([tutti i passi](notification-channels), in inglese).
6. **Lascia che si aggiorni da solo** (versione GitHub, Android 12 o successivo): installa a mano il primo aggiornamento, poi accendi
   *Opzioni › Informazioni › Installa gli aggiornamenti da solo*. Mette una nuova versione tre giorni dopo l'uscita, con il
   Wi-Fi e il telefono in carica, con Trackhop chiuso e mai durante una sync.

## Perché Android non lo fermi

Un telefono che nessuno tocca è proprio quello che Android mette a dormire. Quattro cose da impostare una volta:

- **Ottimizzazione della batteria**: in Trackhop, *Opzioni › Sincronizzazione › Le sync programmate non partono? › Apri le impostazioni batteria*, ed
  escludi Trackhop.
- **App non usate**: da Android 12 in poi, nelle impostazioni di Android apri *App › Trackhop* e spegni la voce che sospende l'app se non la usi (il nome
  cambia con la versione). Altrimenti, dopo alcuni mesi in cui nessuno apre Trackhop, Android lo ferma.
- **Risparmio energetico**: spento. Ritarda le sync.
- **I risparmi del produttore**: i telefoni Xiaomi, Huawei, Oppo e Samsung hanno elenchi loro di app da fermare. Togli Trackhop da
  lì, e lascialo partire da solo dove il telefono lo chiede.

Dopo un **riavvio**, un'interruzione di corrente o un aggiornamento di sistema, sblocca il telefono una volta: fino ad allora Android non avvia
Trackhop e nessuna sync parte. Dopo un giorno apri *Opzioni › Avanzate › Log* e controlla che le sync siano partite da sole.

## Tieni sicura la batteria

La batteria di un telefono non ama stare per mesi al 100% e al caldo: invecchia prima, e una vecchia può gonfiarsi.

- **Limita la carica** a circa l'80%, se il telefono lo permette: cerca *Protezione batteria*, *Ottimizzazione della ricarica* o una voce
  simile nelle impostazioni della batteria.
- **Se non può, usa una presa a tempo** che dia corrente qualche ora al giorno, quanto basta perché il telefono non si scarichi.
- **Tienilo al fresco**: senza custodia, lontano dal sole, non sotto un cuscino né in un cassetto chiuso, e su una superficie che non brucia. Usa un buon
  caricatore e un cavo non rovinato.
- **Guardalo ogni tanto.** Se il retro si solleva, lo schermo si stacca o il telefono scotta, staccalo dalla corrente, non usarlo più e portalo dove
  raccolgono le batterie. Non premerlo e non aprirlo.

Se non ti senti tranquillo con un vecchio telefono sempre attaccato alla corrente, usa un [Raspberry Pi o un NAS](playlist-sync-nas) (in inglese).

## Che cosa puoi e non puoi fare dall'iPhone

| Dall'iPhone | |
|---|---|
| Cambiare le playlist in Spotify, Apple Music e negli altri | sì: la prossima esecuzione copia i brani aggiunti. Per quelli tolti accendi *Rispecchia le rimozioni* nella sync; per le modifiche fatte anche sull'altro servizio, *Bidirezionale*, dove i servizi lo permettono |
| Sapere che una sync ha aggiunto brani, o non è riuscita | sì, con Telegram, ntfy o [un altro canale](notification-channels) |
| Avviare una sync, cambiarne l'orario, crearne una | no: sul telefono Android |
| Scegliere il brano giusto quando uno non si trova, confermare molte rimozioni | no: il messaggio te lo dice, poi lo fai sul telefono Android |
| Accedere di nuovo quando un servizio chiude la sessione | no: sul telefono Android |

L'app Android non ha una pagina da aprire da un altro dispositivo. Se vuoi comandare tutto dall'iPhone ti serve il
[server Trackhop](trackhop-su-iphone), la cui pagina sta nella schermata Home come un'app.

Puoi anche avere tutti e due: [il telefono e il server](phone-and-server) (in inglese) fanno a turno su ogni playlist, e il vecchio telefono
tiene i servizi che il server non ha.

## I limiti, detti chiaramente

- **È affidabile quanto un vecchio telefono.** Senza Wi-Fi o corrente non parte niente. Quando tornano, le sync
  ricominciano da sole; se la mancanza di corrente lo ha spento, devi riaccenderlo e sbloccarlo.
- **Gli accessi rapidi non sono interfacce ufficiali.** Possono smettere di funzionare quando un servizio cambia il suo sito, fino a
  una nuova versione di Trackhop.
- **Le sessioni possono finire.** Trackhop le rinnova due volte al giorno, ma un servizio può chiederti lo stesso di accedere di nuovo. Sull'iPhone
  lo scopri quando la sync dopo non riesce, se hai spuntato *Una sync non è riuscita*.
- **Un vecchio Android non riceve più aggiornamenti di sicurezza.** Usa il telefono solo per questo, non installare altre app e
  tienilo sul Wi-Fi di casa.
- **Ogni sync in un posto solo.** Se usi Trackhop anche altrove, non avviare la stessa sync in tutti e due.

[English](android-phone-server) · [Trackhop su iPhone e iPad](trackhop-su-iphone) · [Tutte le pagine della guida](./)
