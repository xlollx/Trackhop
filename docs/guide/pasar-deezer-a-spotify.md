---
title: Transferir playlists de Deezer a Spotify
description: Transfiere playlists y canciones favoritas de Deezer a Spotify gratis y mantenlas sincronizadas. Código abierto, en Android, Windows, macOS, Linux y Docker.
lang: es
i18n: deezer-spotify
faq: transfer
---

# Transferir playlists de Deezer a Spotify

Trackhop copia tus playlists y canciones favoritas de Deezer a Spotify y puede **mantenerlas sincronizadas**.
Gratis y de código abierto, sin cuenta de Trackhop ni límite en el número de canciones.

## Qué necesitas

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) en Android 8.0 o posterior (también en
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), o [Trackhop Desktop](desktop) /
  el [servidor Docker](docker).
- Tu cuenta de Deezer y una cuenta de Spotify.
  Una cuenta gratuita de Spotify basta en la app de Android: la de GitHub o F-Droid tal cual, la de Google
  Play o AppGallery añadiendo [Trackhop Bridge](google-play-version), que es gratis. Si no, necesitas tu
  propia clave de Spotify, que Spotify solo da a cuentas Premium.

## Paso a paso

1. **Conecta Deezer** (*Cuentas → Añadir conector → Deezer*) e inicia sesión en la página de Deezer. Trackhop no tiene una aplicación propia de Deezer, así que el inicio de sesión oficial de Deezer no se ofrece a los nuevos usuarios (la aplicación lo explica en *¿Por qué no aparece Deezer?*); este inicio de sesión está disponible en las versiones de GitHub, F-Droid, Desktop y Docker.
2. **Conecta Spotify**.
3. *Sincros → Nueva sincronización*: origen *Deezer* y una playlist, destino *Spotify* y *Crear una playlist
   nueva*. Para tus canciones favoritas elige *Canciones que te gustan* en los dos lados. Los álbumes guardados
   y los artistas seguidos solo pasan con la API oficial de Deezer (ver más abajo), no con este inicio de
   sesión.
4. Abre la **Vista previa** y ejecuta la sincronización. Para lo que Spotify no tiene, toca el estado en la
   tarjeta de la sincronización, por ejemplo *No encontradas: 3*; en Desktop y Docker, que están en inglés, la
   tarjeta tiene el enlace *Review*.

**Muchas playlists a la vez**: en la app de Android, *Herramientas → Transferir muchas playlists*. En Desktop y Docker, abre Deezer en *Playlists*, marca las playlists, elige Spotify en *Copy the ticked playlists to*, marca *Keep them in sync (daily)* si quieres que continúe y pulsa *Copy*: la copia empieza al momento, sin vista previa.

## Conviene saber

- En un plan Deezer Family, elige el perfil cuyas playlists quieres (la aplicación te lo pregunta después de
  iniciar sesión; más adelante, en *Cuentas → ⋮ → Perfil de Deezer*).
- A través de la API oficial de Deezer (solo para quienes ya tienen un id de aplicación: Trackhop no tiene uno propio y Deezer ya no
  crea otros nuevos), las playlists no incluyen el código ISRC, por lo que las canciones se emparejan por título,
  artista, álbum y duración; el inicio de sesión rápido también lee el ISRC. Una coincidencia dudosa puede
  añadirse: después aparece en la revisión para que la compruebes.
- Puedes sincronizar una playlist pública de Deezer solo con su enlace, sin iniciar sesión en Deezer.
- Lo mismo funciona hacia YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin y
  Plex.

[Primeros pasos](primeros-pasos) · [Solución de problemas](troubleshooting) · [Todas las páginas de la guía](./)

{% include related-transfers.html %}
