---
title: "Plugin web: playlist già pronte per qualsiasi servizio"
description: "Aggiungi a Trackhop brani per anno, Paese o genere, musica dei film, festival e cover come playlist, e sincronizzale su Spotify, TIDAL, Apple Music, YouTube Music o il tuo server. Gratis, nell'app GitHub e F-Droid, in Desktop e Docker."
lang: it
bridge: false
---

# Plugin web

Un **plugin web** dà a Trackhop playlist che da solo non ha. Lo aggiungi una volta, poi le sue playlist sono una
sorgente come le altre: le leggi, o ne tieni una sincronizzata sul servizio che usi.

È un indirizzo sul web che risponde con elenchi di brani. Trackhop legge quelle risposte e non esegue mai il codice
di un plugin. Ognuno chiede prima di fare qualcosa, e lo togli quando vuoi.

**Dove:** su Android, Desktop e Docker, dalla versione 2.6.0. Le versioni di Google Play, AppGallery e Microsoft Store
elencano quelli ufficiali; ogni altro si aggiunge con il suo indirizzo.

## I primi

Li fa Trackhop da dati aperti (Wikidata e MusicBrainz), nuovi ogni settimana, senza account.

| Plugin | Cosa c'è dentro |
|---|---|
| Songs by year | I brani più noti di ogni anno dal 1956, e di ogni decennio |
| Songs by genre and language | 38 generi, il Natale e 14 lingue |
| Songs by country and region | 65 Paesi e regioni |
| On this day in music | Brani usciti in ogni giorno dell'anno, e la playlist di questa settimana |
| Song contests | Eurovision dal 1956, per anno e per Paese; Sanremo, Melodifestivalen e i vincitori |
| Soundtracks | La musica di film, serie TV e giochi |
| Songs and their covers | Un brano famoso di chi l'ha fatto, poi di altri che l'hanno inciso |

L'elenco completo è nella [pagina dei plugin](/plugins) (in inglese).

## Aggiungerne uno

**Nell'app:** *Strumenti › Plugin web*, scegline uno dall'elenco. Un foglio dice chi l'ha fatto, quale indirizzo
risponde e cosa chiede: spunta quello che permetti e conferma.

**In Desktop e Docker:** *Strumenti › Plugin web*, *Aggiungi* accanto al nome; oppure da terminale
`trackhop plugins add <id>`. Su un server usato da più persone li aggiunge solo l'amministratore.

Poi crea una [nuova sincronizzazione](playlist-sincronizzate): il plugin è tra le sorgenti. Scegli una delle sue playlist e dove va.

## Aggiungerne uno che non è in elenco

Incolla il suo indirizzo. Trackhop non l'ha controllato, e il foglio lo dice: aggiungi solo quello che viene da
qualcuno di cui ti fidi. Vuoi farne uno? Basta una cartella di file su un sito gratuito:
[scrivere un plugin](https://github.com/xlollx/trackhop-plugins/blob/main/docs/write-a-plugin.md) (in inglese).

## Cosa viene a sapere un plugin

- **Le sue playlist:** solo che qualcuno le ha chieste. Il sito che lo ospita vede il tuo indirizzo internet, come ogni sito.
- **Link e ricerca:** solo se li permetti. Riceve il link che incolli, o il titolo e gli artisti del brano che cerchi.
- **Mai:** i tuoi account, le tue sessioni, le tue altre playlist. Una chiave che dai a un plugin va solo all'indirizzo di quel plugin.

L'elenco dei plugin è un file firmato su GitHub Pages: se qualcuno lo cambia per strada non viene usato. Trackhop lo chiede
quando apri la pagina, e una volta al giorno finché hai un plugin. Uno tolto dall'elenco si ferma da solo.

## Se qualcosa non va

- **"L'elenco dei plugin non è raggiungibile":** non c'è connessione. Quelli già aggiunti continuano a funzionare, finché il loro indirizzo risponde.
- **Una sincronizzazione dice che il plugin non ha risposto:** dalla tua playlist non viene tolto niente. Riprova al giro dopo.
- **Dopo il ripristino di un backup** i plugin tornano spenti: apri la pagina e permetti di nuovo ognuno.
