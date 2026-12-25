---
title: "Pasar playlists de Amazon Music a Spotify, gratis"
description: "Pasa tus playlists de Amazon Music a Spotify, o al revés, gratis y sin límites, y mantenlas sincronizadas con una app de Android de código abierto. Sin cuenta de Trackhop."
lang: es
i18n: amazon-music-to-spotify
faq: transfer
---

# Pasar playlists de Amazon Music a Spotify

Amazon Music no ofrece a otras apps una forma pública de leer tus playlists, así que la mayoría de los servicios de transferencia la omiten o cobran por ella. Trackhop entra en Amazon Music desde la propia página de Amazon y copia tus playlists a Spotify, o al revés, y puede **mantenerlas sincronizadas**. Gratis y de código abierto, en Android.

## Qué necesitas

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) de GitHub o de [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), en Android 8.0 o posterior. Con la versión de Google Play o AppGallery necesitas también la app gratuita [Trackhop Bridge](trackhop-de-google-play).
- Tu cuenta de Amazon Music (Prime o Unlimited) y una cuenta de Spotify.

## Paso a paso

1. **Conecta Amazon Music** (*Cuentas → Añadir conector → Amazon Music*) y entra en la página de Amazon.
2. **Conecta Spotify**.
3. *Sincros → Nueva sincronización*: origen *Amazon Music* y la playlist, destino *Spotify* y *Crear una playlist nueva* (o al revés). Para muchas playlists a la vez: *Herramientas → Transferir muchas playlists*.
4. Mira la **vista previa**, ejecuta la sincronización y abre la **revisión** (toca el estado en la tarjeta de
   la sincronización, por ejemplo *No encontradas: 3*) para lo que necesite una elección.

## Conviene saber

- Trackhop llega a Amazon Music por la interfaz de su reproductor web, que no es oficial: hoy funciona, y puede necesitar una actualización cuando Amazon cambie el reproductor.
- Solo funciona en el móvil: [Trackhop Desktop](desktop) y [Docker](docker) no entran en Amazon Music.
- Amazon Music no da el ISRC (el código de la grabación), así que cuentan sobre todo el título, el artista y la duración. Una coincidencia dudosa puede añadirse, y después aparece en la revisión.
- Hacia Amazon Music van también las canciones que te gustan, los álbumes guardados y los artistas seguidos: mira [de Spotify a Amazon Music](pasar-spotify-a-amazon-music).

[Primeros pasos](primeros-pasos) · [Solución de problemas](solucion-de-problemas) · [Todas las páginas de la guía](./)

{% include related-transfers.html %}
