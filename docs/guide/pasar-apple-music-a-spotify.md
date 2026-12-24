---
title: Pasar playlists de Apple Music a Spotify
description: Pasa tus playlists y tu biblioteca de Apple Music a Spotify, o mantenlas sincronizadas, con una app gratuita y de código abierto para Android. No necesitas Mac ni iPhone.
lang: es
i18n: apple-spotify
faq: transfer
---

# Pasar playlists de Apple Music a Spotify

¿Dejas Apple Music o usas ambos servicios? Trackhop transfiere tus playlists de Apple Music a Spotify y, si
quieres, **las mantiene sincronizadas** después. Funciona en un teléfono Android: no necesitas Mac, iPhone ni un
servicio de transferencia de pago. (Inicias sesión en Apple Music a través de una página web dentro de la app, así
que esta opción solo está disponible en el teléfono: Trackhop Desktop y Docker no pueden acceder a Apple Music).

## Qué necesitas

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) en Android 8.0 o posterior.
- Una suscripción a Apple Music y una cuenta de Spotify.
  Una cuenta gratuita de Spotify basta en la app de Android: la de GitHub o F-Droid tal cual, la de Google
  Play o AppGallery añadiendo [Trackhop Bridge](google-play-version), que es gratis. Si no, necesitas tu
  propia clave de Spotify, que Spotify solo da a cuentas Premium.

## Paso a paso

1. **Conecta Apple Music.** *Cuentas → Añadir conector → Apple Music.* Con el método rápido, inicias sesión
   con tu Apple ID en la propia página de Apple; no tienes que configurar nada más.
2. **Conecta Spotify** con el método rápido o con tu propia clave de desarrollador gratuita.
3. **Una playlist:** *Sincros → Nueva sincronización*, origen *Apple Music* y la playlist, destino *Spotify* y
   *Crear una playlist nueva*. **Varias a la vez:** *Herramientas → Transferir muchas playlists* envía toda una
   selección de una sola vez.
4. **Comprueba la vista previa**, inicia la transferencia y abre la pantalla de **revisión** para elegir una
   coincidencia para las pocas canciones que lo necesiten.

## Ten en cuenta

- La búsqueda de coincidencias usa el código ISRC de la grabación cuando ambos servicios lo tienen, por lo que la
  mayoría de las canciones se emparejan de forma exacta; el resto se empareja por título, artistas y duración.
- Tu **biblioteca** (las canciones añadidas a Apple Music que no están en una playlist) también puede ser el origen,
  igual que tus álbumes guardados.
- Mantén la sincronización programada y las canciones nuevas que añadas a Apple Music pasarán a Spotify automáticamente.

## Otras transferencias

De Spotify a Apple Music funciona de la misma manera, al igual que con YouTube Music, TIDAL, Deezer, Amazon Music y tu
propio servidor de Navidrome, Jellyfin o Plex: de cualquier origen a cualquier destino.

[Primeros pasos](primeros-pasos) · [Solución de problemas](troubleshooting) · [Todas las páginas de la guía](./)

{% include related-transfers.html %}
