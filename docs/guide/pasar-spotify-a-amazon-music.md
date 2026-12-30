---
title: Pasar playlists de Spotify a Amazon Music gratis
description: Pasa playlists, canciones que te gustan, álbumes y artistas de Spotify a Amazon Music, gratis y sin límite, y mantenlos sincronizados. App para Android.
lang: es
i18n: spotify-amazon
faq: transfer
questions:
  - q: "¿Las canciones que me gustan en Spotify pueden quedar como favoritas en Amazon Music?"
    a: "Sí, desde Trackhop 2.4.6. Elige Canciones que te gustan de Spotify como origen y, en Amazon Music, la playlist con el corazón como destino. Las canciones se marcan de una en una, así que una lista larga tarda un rato."
  - q: "¿También se pasan a Amazon Music los álbumes guardados y los artistas seguidos?"
    a: "Sí, cada cosa con su propia sincronización: Álbumes guardados a Álbumes guardados, Artistas seguidos a Artistas seguidos. Lo que Amazon Music no tiene aparece en una lista al terminar."
  - q: "¿Funciona con el Trackhop de Google Play o en un ordenador?"
    a: "El Trackhop de Google Play o AppGallery no tiene Amazon Music por sí solo: necesita la app aparte Trackhop Bridge, desde la 1.11.0 para álbumes y artistas y desde la 1.15.6 para las canciones que te gustan. En Desktop y Docker, Amazon Music está en vista previa, con un navegador; en Linux y en Docker solo funciona después de que aceptes un aviso."
---

# De Spotify a Amazon Music: playlists, canciones que te gustan, álbumes y artistas

Trackhop copia tus playlists de Spotify a Amazon Music y, desde la versión 2.4.6, pone las **canciones que te gustan** entre las
que te gustan en Amazon Music, no solo en una playlist. Los **álbumes guardados** y los **artistas seguidos** también pasan. Es
gratuito y de código abierto, no tiene límite de canciones y puede mantener los dos servicios sincronizados.

## Antes de empezar

Amazon no tiene una interfaz abierta para apps como esta. Trackhop inicia sesión en la propia página de Amazon y después usa la
**interfaz del reproductor web**. No es una vía oficial: hoy funciona, y puede dejar de hacerlo cuando Amazon cambie el
reproductor. La app te lo dice antes del primer inicio de sesión.

| Versión | Amazon Music |
|---|---|
| Android, desde [GitHub](https://github.com/xlollx/Trackhop/releases/latest) o [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Incluido. Canciones que te gustan desde la 2.4.6; F-Droid publica las versiones nuevas más tarde, así que mira cuál tiene |
| Android, desde Google Play o AppGallery | No en la propia app: solo con [Trackhop Bridge](google-play-version), una app aparte, desde la 1.11.0 para álbumes y artistas y desde la 1.15.6 para las canciones que te gustan |
| Desktop y Docker | En vista previa, [con un navegador](desktop#sign-in-with-the-browser); en Linux y en Docker, solo después de que aceptes un aviso |

También necesitas tu cuenta de Spotify y una cuenta de Amazon Music (Prime o Unlimited). Amazon dejó unas pocas cuentas, en
Europa, en su reproductor antiguo: con esas, los álbumes guardados y los artistas seguidos no funcionan.

## Pasar tus playlists de Spotify a Amazon Music

1. **Conecta Spotify** y después **Amazon Music**: *Cuentas → Añadir conector*. Para Amazon, elige la tienda a la que pertenece tu
   cuenta e inicia sesión en la página de Amazon.
2. *Herramientas → Transferir muchas playlists*: Spotify a un lado, Amazon Music al otro. Marca las playlists y, si quieres,
   *Álbumes guardados* y *Artistas seguidos*.
3. Empieza y luego abre la **revisión** (toca el estado en la tarjeta de la sincronización, por ejemplo *No
   encontradas: 3*): ahí está, con sugerencias, lo que Amazon Music no tiene y aquello de lo que Trackhop no
   estaba seguro.

## Pasar las canciones que te gustan

Las canciones que te gustan tienen su propia sincronización:

1. *Sincros → Nueva sincronización*, con *Spotify* y *Canciones que te gustan* como origen.
2. Como destino elige *Amazon Music* y la playlist **con el corazón**, al principio de la lista. Su nombre está en el idioma de tu
   cuenta.
3. Mira la **vista previa** y ejecútala.

Amazon acepta los «me gusta» de uno en uno, más o menos medio segundo cada uno: mil canciones tardan unos ocho minutos, en segundo
plano. Si Amazon pide ir más despacio, Trackhop se detiene ahí y la siguiente ejecución continúa con el resto. Si prefieres una
playlist normal, elige *Crear una playlist nueva* como destino.

## Mantener Spotify y Amazon Music sincronizados

Dale una frecuencia a cualquiera de estas sincronizaciones (cada hora, cada 6 horas, cada día o cada semana) y lo que añadas en
Spotify llegará solo a Amazon Music.

- **Replicar eliminaciones** sigue también lo que quitas en Spotify. Cuidado con las canciones que te gustan: le quita el «me
  gusta» a **todas** las canciones de Amazon Music que no te gustan también en Spotify. Déjalo desactivado si ya tenías canciones
  marcadas allí.
- Las canciones se emparejan por título, artista y duración. Cuando Trackhop no está seguro, te pregunta en *Revisar* y recuerda la
  respuesta.

## Al revés: de Amazon Music a Spotify

Todo esto también funciona de Amazon Music a Spotify: mira
[De Amazon Music a Spotify](pasar-amazon-music-a-spotify).

[Transferir playlists entre todos los servicios](transferir-playlists) · [De Spotify a TIDAL](pasar-spotify-a-tidal) · [De Spotify a YouTube Music](pasar-playlist-spotify-youtube-music) · [Primeros pasos](primeros-pasos) · [Todas las páginas de la guía](./)
