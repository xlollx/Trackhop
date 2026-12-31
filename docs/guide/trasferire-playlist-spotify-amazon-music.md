---
title: Da Spotify ad Amazon Music, anche preferiti e artisti
description: Porta playlist, brani preferiti, album salvati e artisti seguiti da Spotify ad Amazon Music, gratis e senza limite di brani. App open source per Android.
lang: it
i18n: spotify-amazon
faq: transfer
questions:
  - q: "I Brani preferiti di Spotify possono diventare preferiti di Amazon Music?"
    a: "Sì, da Trackhop 2.4.6. Scegli i Brani preferiti di Spotify come origine e, su Amazon Music, la playlist con il cuore come destinazione. I brani vengono aggiunti uno alla volta, quindi un elenco lungo richiede un po' di tempo."
  - q: "Passano su Amazon Music anche album salvati e artisti seguiti?"
    a: "Sì, ognuno con la sua sync: Album salvati verso Album salvati, Artisti seguiti verso Artisti seguiti. Quello che Amazon Music non ha viene elencato alla fine."
  - q: "Funziona con Trackhop preso da Google Play, o sul computer?"
    a: "Trackhop di Google Play o AppGallery da solo non ha Amazon Music: serve l'app separata Trackhop Bridge, dalla 1.11.0 per album e artisti e dalla 1.15.6 per i brani preferiti. Su Desktop e Docker, Amazon Music è in anteprima, con un browser; su Linux e in Docker funziona solo dopo che accetti un avviso."
---

# Da Spotify ad Amazon Music: playlist, preferiti, album e artisti

Trackhop copia le tue playlist di Spotify su Amazon Music e, dalla versione 2.4.6, mette i tuoi **brani preferiti**
tra i preferiti di Amazon Music, non solo in una playlist. Passano anche **album salvati** e **artisti seguiti**.
È gratuito e open source, non ha limite di brani e può tenere i due servizi sincronizzati.

## Prima di cominciare

Amazon non ha un'interfaccia aperta per app come questa. Trackhop fa l'accesso sulla pagina di Amazon e poi usa
l'**interfaccia del player web**. Non è una via ufficiale: oggi funziona, e può fermarsi quando Amazon cambia il
player. L'app lo dice prima del primo accesso.

| Versione | Amazon Music |
|---|---|
| Android, da [GitHub](https://github.com/xlollx/Trackhop/releases/latest) o [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Già dentro. Brani preferiti dalla 2.4.6; F-Droid pubblica le versioni nuove più tardi, quindi controlla quale c'è |
| Android, da Google Play o AppGallery | Non nell'app: solo con [Trackhop Bridge](google-play-version), un'app a parte, dalla 1.11.0 per album e artisti e dalla 1.15.6 per i brani preferiti |
| Desktop e Docker | In anteprima, [con un browser](desktop#sign-in-with-the-browser); su Linux e in Docker solo dopo che accetti un avviso |

Servono anche il tuo account Spotify e un account Amazon Music (Prime o Unlimited). Amazon ha lasciato pochi
account, in Europa, sul suo player precedente: con quelli album salvati e artisti seguiti non funzionano.

## Copiare le playlist

1. **Collega Spotify**, poi **Amazon Music**: *Account → Aggiungi connettore*. Per Amazon scegli il negozio a cui
   appartiene il tuo account e accedi sulla pagina di Amazon.
2. *Strumenti → Trasferisci molte playlist*: Spotify da una parte, Amazon Music dall'altra. Spunta le playlist e,
   se li vuoi, *Album salvati* e *Artisti seguiti*.
3. Avvia, poi apri la **revisione** (tocca lo stato sulla scheda della sync, per esempio *Non trovati: 3*): lì
   trovi, con dei suggerimenti, quello che Amazon Music non ha e quello su cui Trackhop non era sicuro.

## Copiare i brani preferiti

I brani preferiti hanno una sync tutta loro:

1. *Sync → Nuova sync*, con *Spotify* e *Brani preferiti* come origine.
2. Come destinazione scegli *Amazon Music* e la playlist **con il cuore**, in cima all'elenco ("I miei brani
   preferiti" se il tuo account è in italiano).
3. Guarda l'**anteprima** e avvia.

Amazon accetta i preferiti uno alla volta, circa mezzo secondo ciascuno: mille brani richiedono più o meno otto
minuti, in sottofondo. Se Amazon chiede di rallentare, Trackhop si ferma lì e la sync successiva riprende dal
resto. Se preferisci una playlist normale, come destinazione scegli *Crea una nuova playlist*.

## Tenerli sincronizzati

Dai a queste sync una frequenza (ogni ora, ogni 6 ore, ogni giorno o ogni settimana) e quello che aggiungi su
Spotify arriva da solo su Amazon Music.

- **Rispecchia le rimozioni** segue anche quello che togli da Spotify. Attenzione con i brani preferiti: toglie
  dai preferiti di Amazon Music **ogni** brano che non è tra i preferiti di Spotify. Lascialo spento se lì avevi
  già dei preferiti.
- I brani si abbinano per titolo, artista e durata. Quando Trackhop non è sicuro te lo chiede nella
  revisione, e ricorda la risposta.

## Al contrario

Tutto questo funziona anche da Amazon Music a Spotify: vedi
[Da Amazon Music a Spotify](trasferire-playlist-amazon-music-spotify).

[Trasferire playlist tra tutti i servizi](trasferire-playlist) · [Primi passi](iniziare) · [Tutte le pagine della guida](./)
