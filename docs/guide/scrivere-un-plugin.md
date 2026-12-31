---
title: "Scrivere un plugin per Trackhop: tre file JSON su un sito gratuito"
description: "Come funziona un plugin web di Trackhop e come farne uno: il manifest, le playlist, i brani, un piccolo server in Python per i link, come provarlo, metterlo gratis su GitHub Pages e farlo entrare nell'elenco."
lang: it
bridge: false
---

# Scrivere un plugin

Un plugin dà a Trackhop playlist prese da un posto che non conosce: una radio, i brani dell'anno di una rivista, le tue
scelte. Farne uno è meno di quanto sembri: **sono pochi file su un sito**, non c'è un'app da costruire e non costa niente.

Vuoi solo aggiungerli e usarli? È in [Plugin web](plugin-web).

## Come funziona

1. Una persona aggiunge il tuo plugin, dall'elenco o con il suo indirizzo.
2. Trackhop legge lì `manifest.json`: chi sei e cosa fa il plugin. La persona lo vede e lo permette, oppure no.
3. Trackhop chiede le tue playlist, e i brani di quella scelta.
4. Trackhop cerca ogni brano sul servizio della persona, per titolo, artisti, album, durata e ISRC, e lo scrive lì.

Il tuo plugin risponde e basta. **Trackhop non esegue mai il suo codice**, non gli dà account né elenchi della persona, e
il plugin non può toccare le sue playlist. Per questo basta una cartella di file.

## Il plugin più piccolo

Tre file. Al posto di `tuonome` metti il tuo nome su GitHub.

**`manifest.json`** dice chi è. I testi sono in inglese, perché li leggono tutti:

```json
{
  "manifest": 1,
  "id": "io.github.tuonome.mioplugin",
  "kind": "web",
  "name": "Summer picks",
  "version": "1.0.0",
  "description": "My songs for the summer, new every June.",
  "author": "Il tuo nome",
  "license": "0BSD",
  "source": "https://github.com/tuonome/mioplugin",
  "official": true,
  "minAppVersion": { "android": "2.6.0", "desktop": "2.6.0", "docker": "2.6.0" },
  "capabilities": { "playlists": true },
  "auth": { "type": "none" },
  "web": { "base": "https://tuonome.github.io/mioplugin" }
}
```

**`playlists.json`** elenca le playlist:

```json
{ "playlists": [ { "id": "summer", "name": "Summer", "count": 2 } ] }
```

**`playlist/summer.json`** ha i brani di quella playlist:

```json
{
  "playlist": { "id": "summer", "name": "Summer", "count": 2 },
  "tracks": [
    { "id": "s1", "title": "Crazy Blues", "artists": ["Mamie Smith"], "durationMs": 201000 },
    { "id": "s2", "title": "Say Say Say", "artists": ["Paul McCartney", "Michael Jackson"], "album": "Pipes of Peace" }
  ]
}
```

Un brano ha bisogno di `id`, titolo (`title`) e artisti (`artists`). Album, durata in millesimi di secondo (`durationMs`) e
`isrc` sono facoltativi, ma con quelli Trackhop trova più spesso la registrazione giusta. Lascia fuori quello che non sai, e
scrivi i titoli come sul disco.

## Farlo dal modello

Il JSON non devi scriverlo a mano. Il [modello](https://github.com/xlollx/trackhop-plugins/tree/main/template) è un plugin completo:
scrivi i brani in un foglio di calcolo e lui prepara i file. Servono Python 3.10 o più nuovo e un account GitHub.

1. [Scarica la repository](https://github.com/xlollx/trackhop-plugins/archive/refs/heads/main.zip) e copia la sua cartella `template`.
2. In `playlists/` ogni playlist è un `.txt` con il nome e un `.csv` con i brani (`title,artists,album,seconds,isrc`).
3. In `plugin.json` scrivi il tuo nome, l'id e l'indirizzo.
4. Esegui `python3 build.py`: il plugin è nella cartella `site`.
5. Metti la cartella in una repository **pubblica** su GitHub, scegli *Settings → Pages → Source: GitHub Actions*, poi *Actions → Site → Run workflow*.

Ogni passo con i comandi: [la guida completa](https://github.com/xlollx/trackhop-plugins/blob/main/docs/write-a-plugin.md) (in inglese).

## Provarlo

Dalla repository scaricata, questo comando chiama il tuo plugin come fa Trackhop e dice cosa non va:

```sh
python3 tools/conformance.py https://tuonome.github.io/mioplugin
```

Poi aggiungilo al tuo Trackhop: *Strumenti › Plugin web*, e incolla `https://tuonome.github.io/mioplugin` nel campo
dell'indirizzo. Funziona subito, anche se non è nell'elenco, e puoi dare quell'indirizzo ai tuoi amici.

## Brani che cambiano da soli

Fai scrivere i file a un programma, ogni giorno o ogni settimana: nel modello cambia `playlists()` in `build.py` e accendi
lo `schedule` di `.github/workflows/site.yml`. GitHub lo esegue gratis. Per esempio, brani presi da un file JSON pubblico:

```python
import json, urllib.request

def playlists():
    with urllib.request.urlopen('https://example.org/chart.json', timeout=30) as r:
        songs = json.load(r)
    if len(songs) < 50:
        raise SystemExit('Solo %d brani: il sito resta com\'era' % len(songs))
    yield 'chart', 'This week', 'The fifty most played', [
        {'id': s['id'], 'title': s['title'], 'artists': s['artists']} for s in songs]
```

- **Meglio un errore che un elenco a metà.** Una sincronizzazione può togliere i brani che non sono più nella tua playlist.
  Se la fonte non risponde, o ne dà solo una parte, fermati con un errore, come qui sopra.
- **Lo stesso brano tiene lo stesso id**, ovunque sia nell'elenco.
- **La fonte deve permetterlo.** I dati aperti e le interfacce documentate spesso lo fanno; copiare una pagina web quasi mai.

## Un plugin che legge i link

Con `"links": true` il tuo plugin apre i link che le persone incollano. Serve un piccolo server, perché risponde a una domanda:
Trackhop manda `POST resolve` con `{"url": "…"}` e tu rispondi con una playlist e i suoi brani, o con un brano solo. Nel
manifest dici quali link sono tuoi:

```json
"capabilities": { "playlists": true, "links": true },
"urlPatterns": ["https://example.org/show/*"]
```

Va bene qualsiasi linguaggio. Un server completo in un solo file Python, con playlist, link e chiave, è
[il plugin dimostrativo](https://github.com/xlollx/trackhop-plugins/blob/main/examples/demo-source/server.py).

## Cosa chiede Trackhop, in breve

| Chiede | Rispondi |
|---|---|
| `GET manifest.json` | il manifest |
| `GET playlists.json` | `{"playlists": […]}` |
| `GET playlist/<id>.json` | `{"playlist": …, "tracks": […]}`, e `"next"` quando c'è un'altra pagina |
| `POST resolve` con un link | `{"playlist": …, "tracks": […]}` oppure `{"track": …}` |

- Un indirizzo in `https`, senza rinvii ad altri indirizzi. JSON rigoroso: niente commenti, niente virgole finali.
- Al massimo 2 MB e 5.000 brani in una risposta, 20.000 brani in una playlist.
- Se qualcosa non va, rispondi con un errore HTTP (4xx o 5xx), mai con un elenco vuoto.
- Un plugin che ha bisogno di un account usa una chiave che la persona incolla, mai una password.

Tutti i campi e i limiti, in inglese: [il contratto](https://github.com/xlollx/trackhop-plugins/blob/main/docs/contract.md) e
[il manifest](https://github.com/xlollx/trackhop-plugins/blob/main/docs/manifest.md).

## Farlo entrare nell'elenco

I plugin in elenco compaiono a tutti in *Strumenti › Plugin web*. Apri una pull request su
[trackhop-plugins](https://github.com/xlollx/trackhop-plugins) con il tuo manifest come `plugins/<id>.json`:
[cosa si chiede](https://github.com/xlollx/trackhop-plugins/blob/main/CONTRIBUTING.md) (in inglese). In breve: codice aperto, brani che
puoi pubblicare, nessun dato sulle persone e un modo per contattarti. Il plugin resta tuo, e per nuove playlist o nuovi brani non
serve chiedere altro.

## Se qualcosa non funziona

| Cosa vedi | Cos'è |
|---|---|
| `HTTP 404` per `manifest.json` | Il sito non c'è ancora, o l'indirizzo ha un errore: le maiuscole contano |
| `redirected to …` | Spesso `http` invece di `https`, o una `/` in fondo: scrivi l'ultimo indirizzo |
| `not strict JSON` | Una virgola di troppo, un commento, o una pagina d'errore al posto del file |

Bloccato? [Chiedi nelle Discussioni](https://github.com/xlollx/Trackhop/discussions/categories/q-a), anche in italiano.
