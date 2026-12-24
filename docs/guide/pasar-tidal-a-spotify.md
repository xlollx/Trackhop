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

## Paso a paso

1. **Conecta TIDAL** (*Cuentas → Añadir conector → TIDAL*): la app muestra cada paso.
2. **Conecta Spotify**.
3. *Sincros → Nueva sincronización*: origen *TIDAL* y una playlist (o *Canciones que te gustan*, tus canciones favoritas), destino *Spotify* y
   *Crear una playlist nueva*. Para muchas playlists a la vez: *Herramientas → Transferir muchas playlists*.
   Está en la app de Android; en Desktop y Docker, abre el servicio en *Playlists*, marca las playlists, elige el destino y
   pulsa *Copy*.
4. **Previsualiza**, ejecútala y comprueba la **revisión** para las canciones que necesiten que elijas una opción.

## Conviene saber

- Con una clave de Spotify propia, las canciones se buscan por ISRC, el código de la grabación, que TIDAL sí da: si Spotify tiene esa grabación, se encuentra justo esa. El acceso sin clave no puede buscar por ese código, así que deciden el título, el artista y la duración.
- En sentido contrario: [de Spotify a TIDAL](pasar-spotify-a-tidal).

[Primeros pasos](primeros-pasos) · [Solución de problemas](solucion-de-problemas) · [Todas las páginas de la guía](./)

{% include related-transfers.html %}
