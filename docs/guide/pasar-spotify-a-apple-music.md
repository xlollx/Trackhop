---
title: Transferir playlists de Spotify a Apple Music
description: Pasa tus playlists y canciones que te gustan de Spotify a Apple Music gratis y mantenlas sincronizadas con una app de Android de código abierto. Sin cuenta, sin límites y sin necesidad de un Mac.
lang: es
i18n: spotify-apple
faq: transfer
---

# Transferir playlists de Spotify a Apple Music

¿Te pasas a Apple Music o usas los dos? Trackhop copia tus playlists y tus canciones que te gustan de Spotify a Apple
Music y, si quieres, **las mantiene sincronizadas** después. Funciona en un teléfono Android: es gratis, de código
abierto, no requiere una cuenta de Trackhop ni limita el número de canciones.

## Qué necesitas

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) en Android 8.0 o posterior (también en
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)).
- Una suscripción a Apple Music y una cuenta de Spotify.
  Una cuenta gratuita de Spotify basta en la app de Android: la de GitHub o F-Droid tal cual, la de Google
  Play o AppGallery añadiendo [Trackhop Bridge](google-play-version), que es gratis. Si no, necesitas tu
  propia clave de Spotify, que Spotify solo da a cuentas Premium. Con tu propia clave, Spotify
  solo muestra a Trackhop las playlists que has creado o en las que colaboras.

## Paso a paso

1. **Conecta Spotify** (*Cuentas → Añadir conector → Spotify*).
2. **Conecta Apple Music**: inicia sesión con tu Apple ID en la página de Apple, dentro de la app.
3. **Una playlist:** *Sincros → Nueva sincronización*, origen *Spotify* y la playlist (o *Canciones que te gustan*),
   destino *Apple Music* y *Crear una playlist nueva*. **Varias a la vez:** *Herramientas → Transferir muchas
   playlists*.
4. **Comprueba la vista previa**, ejecuta la sincronización y usa la pantalla de **revisión** para elegir la
   coincidencia de las pocas canciones que lo necesiten.

## Conviene saber

- Las canciones se emparejan por el código ISRC de la grabación cuando Apple Music lo tiene y, después, por título,
  artista y duración. Una coincidencia dudosa también puede añadirse: después aparece
  en la revisión, junto a lo que no se ha encontrado, con sugerencias.
- Al iniciar sesión con el Apple ID, una sincronización hacia Apple Music también elimina las canciones que ya no
  están en la playlist de Spotify. Con un token de desarrollador no puede hacerlo: la API de Apple permite que las
  apps añadan canciones a una playlist, pero no que las eliminen, así que la sincronización añade las canciones nuevas
  y lo indica en su informe cuando alguna ha dejado de estar en la playlist.
- En un ordenador, [Trackhop Desktop](desktop) y [Docker](docker) inician sesión en Apple Music [con un navegador](desktop#sign-in-with-the-browser), en vista previa.

[Primeros pasos](primeros-pasos) · [De Apple Music a Spotify](pasar-apple-music-a-spotify) · [Todas las guías](./)

{% include related-transfers.html %}
