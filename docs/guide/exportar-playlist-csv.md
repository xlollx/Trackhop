---
title: "Exportar una playlist de Spotify o YouTube Music a CSV o M3U"
description: "Guarda playlists de Spotify, YouTube Music, Apple Music, TIDAL o Deezer en CSV, M3U, XSPF o JSON, y haz copias de todas a horas fijas. Gratis y de código abierto."
lang: es
i18n: export-playlist-csv
---

# Exportar una playlist a CSV o M3U

Trackhop guarda una playlist de cualquier servicio conectado en un archivo que es tuyo: **CSV** para una hoja de cálculo, **M3U** o **XSPF** para un reproductor, **JSON** para scripts. También hace copia de **todas** tus playlists a la vez, cuando quieras o a horas fijas, para que una cuenta borrada no se las lleve.

## Exportar una playlist

1. Conecta el servicio (*Cuentas → Añadir conector*): Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Amazon Music, Navidrome, Jellyfin, Plex…
2. *Herramientas → Exportar una playlist*: elige la playlist y el formato, y guarda el archivo donde quieras (memoria del móvil, Drive, Nextcloud…).

Los pódcasts que sigues también se exportan, en **OPML**, el formato de AntennaPod, Pocket Casts y Podcast Addict. Un archivo OPML se importa como una playlist, y una sincronización hacia los pódcasts seguidos de Spotify o Deezer los añade allí.

## Copia de todo

*Herramientas → Copia de seguridad y restauración → Hacer ahora la copia de todas las listas* guarda cada playlist y las canciones que te gustan de cada servicio conectado en archivos con fecha, y conserva las últimas versiones de cada una. Elige una carpeta y un horario y se hace sola, con los archivos copiados en una carpeta fuera de la app.

La misma página guarda toda tu configuración de Trackhop (sincronizaciones, ajustes, las coincidencias que elegiste) en un solo archivo `.trackhop`, para restaurarla en un móvil nuevo o en [Trackhop Desktop](desktop).

## Y de vuelta {#and-back-in}

Un archivo CSV, M3U, XSPF, JSPF, WPL/ZPL, XML de iTunes, XML de rekordbox, JSON o una lista de texto también puede ser el **origen** de una sincronización: *Herramientas → Playlists de archivo → Importar archivo*, y después sincronízalo con cualquier servicio. Así sacas una playlist de un servicio al que Trackhop no llega, o recuperas una de una copia.

- Las exportaciones personales se reconocen por su contenido, se llame como se llame el archivo: el CSV de **Shazam**, un CSV de **Exportify** (se conservan título, artistas, álbum, duración e ISRC) y **JSPF**, el formato de ListenBrainz.
- Vale un archivo de cualquier tamaño: una biblioteca grande se lee por partes y luego muestra sus playlists para que las marques. Un archivo cortado se rechaza, nunca se lee a medias.
- Tras importar, *Enviar a un servicio* convierte la lista en el origen de una sincronización nueva.
- Los archivos M3U, PLS y de texto suelen llevar solo un nombre por canción. «Artista - Título» se lee tal cual; si tu archivo está hecho de otra forma, elígelo en *Nombres de canciones en archivos* (menú ⋮) o escribe tu propio patrón: la sintaxis, con ejemplos, está en la [guía en inglés](export-playlist-csv#and-back-in).

[Primeros pasos](primeros-pasos) · [Solución de problemas](solucion-de-problemas) · [Todas las páginas de la guía](./)
