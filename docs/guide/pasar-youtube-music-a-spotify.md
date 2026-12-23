---
title: Transferir playlists de YouTube Music a Spotify
description: Copia gratis tus playlists y canciones que te gustan de YouTube Music a Spotify y mantenlas sincronizadas. Código abierto, en Android, Windows, macOS, Linux y Docker, sin necesidad de cuenta.
lang: es
i18n: ytm-spotify
faq: transfer
---

# Transferir playlists de YouTube Music a Spotify

Trackhop transfiere tus playlists y canciones que te gustan de YouTube Music a Spotify y puede **mantenerlas sincronizadas**
después, de forma manual o programada. Es gratuito y de código abierto, sin necesidad de una cuenta de Trackhop: todo
se ejecuta en tu teléfono u ordenador.

## Lo que necesitas

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) en Android 8.0 o posterior (también en
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), o [Trackhop Desktop](desktop) para
  Windows, macOS y Linux, o el [servidor Docker](docker).
- Tu cuenta de Google para YouTube Music y una cuenta de Spotify.
  Una cuenta gratuita de Spotify basta en la app de Android: la de GitHub o F-Droid tal cual, la de Google
  Play o AppGallery añadiendo [Trackhop Bridge](google-play-version), que es gratis. Si no, necesitas tu
  propia clave de Spotify, que Spotify solo da a cuentas Premium.

## Paso a paso

1. **Conecta YouTube Music** (*Cuentas → Añadir conector → YouTube Music*): inicia sesión en la página de Google.
2. **Conecta Spotify**.
3. **Una playlist:** *Sincros → Nueva sincronización*, origen *YouTube Music* y la playlist (o *Canciones que te gustan*),
   destino *Spotify* y *Crear una playlist nueva*. **Muchas a la vez:** *Herramientas → Transferir muchas
   playlists*.
   Está en la app de Android; en Desktop y Docker, abre el servicio en *Playlists*, marca las playlists y
   pulsa *Copy*.
4. **Vista previa**, ejecuta la sincronización y comprueba la **revisión** para ver lo que no está disponible en Spotify.

## Ten en cuenta

- YouTube Music mezcla canciones y vídeos: el título de un vídeo se interpreta como "artista - título" para buscar la
  canción en Spotify, y las coincidencias dudosas pasan a la revisión en lugar de añadirse.
- Una sincronización programada mantiene Spotify al día a medida que crece la playlist de YouTube Music; **reflejar eliminaciones**
  también aplica las eliminaciones.
- Al contrario: [De Spotify a YouTube Music](spotify-to-youtube-music).

[Primeros pasos](primeros-pasos) · [Solución de problemas](troubleshooting) · [Todas las páginas de la guía](./)

{% include related-transfers.html %}
