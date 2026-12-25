---
title: "Pasar playlists de TIDAL a Spotify, gratis"
description: "Pasa playlists, canciones favoritas, álbumes guardados y artistas seguidos de TIDAL a Spotify, gratis y sin límite de canciones, y mantenlos sincronizados."
lang: es
i18n: tidal-to-spotify
faq: transfer
---

# Pasar playlists de TIDAL a Spotify

Trackhop lleva a Spotify tus playlists de TIDAL, tus canciones favoritas, los álbumes guardados y los artistas que sigues, y después puede **mantenerlos sincronizados**. Es gratis y de código abierto, sin cuenta de Trackhop y sin límite de canciones.

## Qué necesitas

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) en Android 8.0 o posterior (también en
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), o [Trackhop Desktop](desktop) /
  el [servidor Docker](docker).
- Tu cuenta de TIDAL y una cuenta de Spotify.
  Una cuenta gratuita de Spotify basta en la app de Android: la de GitHub o F-Droid tal cual, la de Google
  Play o AppGallery añadiendo [Trackhop Bridge](trackhop-de-google-play), que es gratis. Si no, necesitas tu
  propia clave de Spotify, que Spotify solo da a cuentas Premium.
- Una clave de desarrollador de TIDAL gratuita: la app abre la página adecuada y muestra cada paso.

## Paso a paso

1. **Conecta TIDAL** (*Cuentas → Añadir conector → TIDAL*): la app muestra cada paso.
2. **Conecta Spotify**.
3. *Sincros → Nueva sincronización*: origen *TIDAL* y una playlist, destino *Spotify* y *Crear una playlist nueva*. Para tus canciones favoritas elige *Canciones que te gustan* en los dos lados; los álbumes guardados y los artistas seguidos tienen una sincronización cada uno.
4. Abre la **Vista previa** y ejecuta la sincronización. Para lo que Spotify no tiene, toca el estado en la
   tarjeta de la sincronización, por ejemplo *No encontradas: 3*; en Desktop y Docker, que están en inglés, la
   tarjeta tiene el enlace *Review*.

**Muchas playlists a la vez**: en la app de Android, *Herramientas → Transferir muchas playlists*. En Desktop y Docker, abre TIDAL en *Playlists*, marca las playlists, elige Spotify en *Copy the ticked playlists to*, marca *Keep them in sync (daily)* si quieres que continúe y pulsa *Copy*: la copia empieza al momento, sin vista previa.

## Conviene saber

- Con una clave de Spotify propia, las canciones se buscan por ISRC, el código de la grabación, que TIDAL sí da: si Spotify tiene esa grabación, se encuentra justo esa. El acceso sin clave no puede buscar por ese código, así que deciden el título, el artista y la duración.
- En sentido contrario: [de Spotify a TIDAL](pasar-spotify-a-tidal).

[Primeros pasos](primeros-pasos) · [Solución de problemas](solucion-de-problemas) · [Todas las páginas de la guía](./)

{% include related-transfers.html %}
