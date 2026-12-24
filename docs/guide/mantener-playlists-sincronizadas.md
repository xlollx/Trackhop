---
title: "Mantener playlists sincronizadas: cómo funciona"
description: "Cómo funciona una sincronización programada en Trackhop: origen y destino, cada cuánto se ejecuta, qué añade y qué quita, y las parejas más usadas."
lang: es
i18n: sync-playlists
---

# Mantener las playlists sincronizadas, en automático

Copiar una playlist una vez es fácil; mantener iguales dos copias es lo pesado. Una **sincronización** de Trackhop recuerda una playlist de origen y otra de destino, y pone al día el destino cuando tú digas o a horas fijas: se añaden las canciones nuevas y, con **Replicar eliminaciones**, las que borras también desaparecen allí.

## Qué hace una sincronización

- **Origen y destino**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; también las canciones que te gustan y los álbumes guardados.
- **Cuándo**: cada hora, cada 6 horas, cada día, cada semana el día que elijas, o en días concretos. En el móvil, en [Trackhop Desktop](desktop) (mientras el ordenador esté encendido) o en un [servidor Docker](docker) siempre en marcha. Una sincronización creada en el móvil se puede [pasar a tu servidor](phone-and-server). (Estas tres páginas están en inglés.)
- **Prudente de serie**: la vista previa muestra qué cambiaría antes de escribir nada; las eliminaciones grandes esperan tu confirmación, salvo que la sincronización tenga activado *El origen se renueva solo*; si no pudo leerlo todo, no quita nada.
- **Cuando cambia el origen**: añadir solo las canciones nuevas (lo predeterminado), **copiar la última versión** (con eliminaciones) o **guardar cada canción** (un archivo: nunca se quita nada y lo nuevo va al final). El archivo está pensado para las playlists que cambian solas, como Discover Weekly, Release Radar, un daylist o una lista de éxitos: con esos orígenes las dos opciones aparecen justo debajo, y las páginas de Desktop y Docker tienen las mismas tres.
- **Basta un servicio**: origen y destino pueden ser dos playlists de la misma cuenta (Discover Weekly en una playlist tuya, en el mismo Spotify), y si solo tienes un servicio la app te propone ideas ya preparadas.
- **Orden**: si quieres, el destino conserva el orden del origen, en Spotify, TIDAL, YouTube Music, Deezer, Jellyfin y Navidrome (no en un archivo).
- **Bidireccional**: un interruptor añade la sincronización inversa, así lo que añades en un lado llega al otro; con **También las eliminaciones**, lo que quitas en un lado desaparece también del otro. Más detalles: [two-way playlist sync](two-way-sync) (en inglés).
- **Ordenadas**: marca tus favoritas con una estrella, ponles nombre a los colores, añade etiquetas y úsalas para buscar y filtrar ([cómo](organise-syncs), en inglés). Las [notificaciones](notification-channels) (en inglés) por Telegram, ntfy, Discord y otros te dicen qué cambió.

## Las parejas más usadas

- [De Spotify a YouTube Music](pasar-playlist-spotify-youtube-music) · [De YouTube Music a Spotify](pasar-youtube-music-a-spotify)
- [De Spotify a Apple Music](pasar-spotify-a-apple-music) · [De Apple Music a Spotify](pasar-apple-music-a-spotify)
- [De Spotify a TIDAL](pasar-spotify-a-tidal) · [De Spotify a Amazon Music](pasar-spotify-a-amazon-music)
- [De Deezer a Spotify](pasar-deezer-a-spotify) · [De TIDAL a Spotify](pasar-tidal-a-spotify) · [De Amazon Music a Spotify](pasar-amazon-music-a-spotify)
- [Transferir tus canciones favoritas](transferir-canciones-favoritas)
- [De Spotify a tu Navidrome, Jellyfin o Plex](playlists-de-spotify-en-navidrome-jellyfin-plex)
- En inglés: [Spotify y Qobuz](spotify-qobuz) · [Apple Music y YouTube Music](apple-music-to-youtube-music)

Lo que cuesta (nada) y lo que necesitas: [transferir playlists gratis](transferir-playlists). ¿Algo falla? [Solución de problemas](solucion-de-problemas).

[Primeros pasos](primeros-pasos) · [Todas las páginas de la guía](./)
