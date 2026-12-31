---
title: Una alternativa gratuita y de código abierto a TuneMyMusic
description: "Gratis y de código abierto, sin límite de canciones: Trackhop transfiere playlists entre Spotify, Apple Music y YouTube Music, y las mantiene sincronizadas automáticamente."
lang: es
i18n: tunemymusic
---

# Una alternativa gratuita y de código abierto a TuneMyMusic

[TuneMyMusic](https://www.tunemymusic.com) es un servicio web para transferir playlists de un
servicio de música a otro. Trackhop hace la misma transferencia y además va un paso más allá: **mantiene las
playlists sincronizadas** según un horario, gratis, sin cuenta y sin límite de canciones. Funciona en tu
propio teléfono u ordenador, así que tus cuentas de música se quedan contigo.

## Comparación

| | Trackhop | TuneMyMusic |
|---|---|---|
| Precio | Gratis, con todo incluido | Prueba gratis, con un límite de canciones gratuitas; transferencias ilimitadas en Premium |
| Mantenimiento de las playlists sincronizadas | En cada sincronización, según un horario (de cada hora a cada semana), se añaden canciones y, si quieres, también se eliminan | Sincronización automática en Premium |
| Cuenta | Ninguna | Tus servicios de música, a través de su sitio web |
| Dónde funciona | En tu teléfono Android, tu ordenador ([Windows, macOS, Linux](desktop)) o tu propio servidor ([Docker](docker)) | En el navegador |
| Quién guarda tus accesos a los servicios de música | Solo tu dispositivo, cifrados | Das al servicio acceso a cada cuenta de música |
| Tu propio servidor de música | Navidrome y otros servidores Subsonic, Jellyfin, Plex | No figura entre los servicios disponibles |
| Código fuente | Abierto (AGPL-3.0) | No se menciona en sus páginas |

{% include rival-facts.html of="tunemymusic" %}

## Cuándo conviene más TuneMyMusic

- Una **transferencia rápida desde el navegador**, sin instalar nada.
- Un servicio al que Trackhop no se conecta, como KKBOX o Pandora.

## Cuándo encaja mejor Trackhop

- **Cambiaste de servicio, pero conservaste el anterior**, o usas dos a la vez, y quieres tener las mismas
  playlists en ambos, actualizadas automáticamente.
- Tienes **playlists muy grandes** o toda una biblioteca que transferir, sin límites ni suscripción.
- Prefieres **no dar acceso a tus cuentas de música a un servicio en línea**.
- Quieres usar **Navidrome, Jellyfin o Plex**: tu propia música, en las mismas playlists que tu
  servicio de streaming.

## Cómo pasarte a Trackhop

1. Instala [Trackhop](primeros-pasos) en Android o [Trackhop Desktop](desktop) en un ordenador.
2. Conecta los dos servicios en **Cuentas**.
3. **Sincros → Nueva sincronización**: elige la playlist de origen y la de destino y, después, con qué frecuencia debe
   ejecutarse. Para muchas playlists a la vez: **Herramientas → Transferir muchas playlists**. Está en la app de Android;
   en Desktop y Docker, abre el servicio en **Playlists**, marca las playlists, elige el destino y pulsa **Copiar**.
4. Consulta la **revisión** de las pocas canciones que el servicio de destino no tiene: Trackhop sugiere
   alternativas. Ahí están también las coincidencias dudosas que ha añadido, para que las compruebes.

Guías paso a paso: [De Spotify a YouTube Music](pasar-playlist-spotify-youtube-music) ·
[De Apple Music a Spotify](pasar-apple-music-a-spotify) · [De Spotify a TIDAL](pasar-spotify-a-tidal) ·
[De Spotify a Navidrome, Jellyfin o Plex](playlists-de-spotify-en-navidrome-jellyfin-plex).

## Preguntas

**¿Trackhop es realmente gratis?** Sí: es software libre bajo la licencia AGPL-3.0, sin planes de pago ni
límite de canciones. Ninguna versión muestra anuncios.

**¿Funciona en iPhone?** {% include iphone-app.html no="No hay una app para iPhone." %} En un ordenador, [Trackhop Desktop](desktop) hace
lo mismo que la app del teléfono; en un servidor doméstico, [Docker](docker) ejecuta tus sincronizaciones las 24 horas
y su página puede añadirse a la pantalla de inicio de un iPhone.
En Desktop y Docker, Spotify exige tu propia clave, que solo da a cuentas Premium.
Ahí Apple Music y Amazon Music están en vista previa, [con un navegador](desktop#sign-in-with-the-browser); en Linux y en Docker, Amazon Music solo funciona después de que aceptes un aviso.

{% include iphone-alpha.html %}

**¿También transfiere las canciones que te gustan y los álbumes?** Las canciones que te gustan, los álbumes
guardados y los artistas que sigues pueden ser el origen de una sincronización, además de las playlists.

[Todas las guías](./) · [Una alternativa a Soundiiz](alternativa-gratis-soundiiz)
