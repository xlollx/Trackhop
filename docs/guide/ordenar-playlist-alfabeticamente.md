---
title: "Ordenar una playlist alfabéticamente, por artista o por fecha de adición"
description: "Pon una playlist en orden de la A a la Z por título o artista, de la más antigua a la más reciente o al revés, o mézclala. Con la app en Spotify, YouTube Music, Apple Music y más, o desde un archivo de playlist en tu navegador. Gratis y de código abierto."
lang: es
i18n: sort-alpha
---

# Ordenar una playlist alfabéticamente

Una playlist conserva el orden en que se añadieron sus canciones. Para tenerla de la A a la Z por
título, de la A a la Z por artista, de la más antigua a la más reciente o al revés, o en orden
aleatorio, Trackhop ofrece dos caminos: en la app, en el servicio donde está la playlist, o desde un
archivo de playlist en tu navegador. En ambos casos la playlist original se queda como está.

## ¿Cómo ordeno una playlist en Spotify, YouTube Music o Apple Music?

1. **Conecta el servicio** en Trackhop (*Cuentas → Añadir conector*): Spotify, YouTube Music, Apple
   Music, TIDAL, Deezer y los demás.
2. Abre *Herramientas → Nueva playlist a partir de…* y elige la playlist.
3. Elige cómo crearla: **ordenada** (por artista, título, álbum, año, fecha de adición o duración, o
   en orden inverso) o **mezclada**.
4. Trackhop crea una **playlist nueva** con ese orden. La antigua no se toca; bórrala después si solo
   quieres la ordenada.

La misma pantalla permite también
[unir, dividir y quitar canciones duplicadas](merge-playlists-remove-duplicates) (en inglés).

## ¿Sin cuenta? Ordena un archivo de playlist en tu navegador

[Reordenar una playlist](/es/reorder) funciona con un archivo, sin servicio y sin iniciar sesión:

1. **Consigue la playlist como archivo.** Trackhop exporta cualquier playlist del servicio
   ([Export a playlist to CSV or M3U](export-playlist-csv), en inglés); también se abren un CSV de
   Exportify, un archivo M3U o XSPF, una biblioteca de iTunes o de Apple Music y una exportación de
   rekordbox.
2. **Suelta el archivo** en la página.
3. **Elige un orden**: por título o por artista, de la A a la Z o de la Z a la A, de la más antigua a
   la más reciente o al revés, o mezclado. La página muestra las canciones en el nuevo orden, así que
   ves el resultado antes de guardar nada.
4. **Descarga** la playlist en el formato que quieras: CSV, M3U, XSPF, JSPF, WPL, ZPL o una lista
   simple.

El archivo se lee en la página. No se sube nada.

## Qué significa «de la A a la Z» aquí

- Las mayúsculas y los acentos no cuentan: «Émilie» queda con las E.
- Los números se ordenan como números: «Track 2» va antes que «Track 10».
- Los nombres se ordenan tal como están escritos, así que «The Beatles» queda en la T.
- Dos canciones empatadas se ordenan por el otro campo: el mismo artista, por título; el mismo
  título, por artista. Las que empatan en ambos conservan el orden que tenían.
- Una canción sin nada por lo que ordenarla, por ejemplo sin artista, va al final, tanto de la A a la
  Z como de la Z a la A.

## Ordenar por la fecha en que se añadieron las canciones

De la más antigua a la más reciente (o al revés) funciona cuando el archivo dice cuándo se añadió cada
canción: un CSV de Exportify lo dice, igual que una biblioteca de iTunes o de Apple Music, una
exportación de rekordbox y algunos archivos JSON. Un M3U simple o un CSV de otra herramienta
normalmente no: la página lo avisa y desactiva esos dos órdenes. Las canciones sin fecha van al final.

## Mezclar

**Mezclar** da un orden aleatorio, y **Mezclar otra vez** otro distinto. Todos los órdenes posibles
son igual de probables, y el archivo nuevo es la playlist en ese orden, para que te la quedes.

## Devolver el archivo ordenado a un servicio

Un archivo de playlist puede ser el **origen** de una sincronización: *Herramientas → Playlists de
archivo → Importar archivo*, y luego *Enviar a un servicio* lo convierte en una playlist en cualquier
servicio en el que Trackhop pueda escribir. Paso a paso en
[Export a playlist to CSV or M3U](export-playlist-csv#and-back-in) (en inglés).
