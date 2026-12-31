---
title: Una alternativa gratuita y de código abierto a Soundiiz
description: "Alternativa gratuita y de código abierto a Soundiiz, sin límite de canciones. Trackhop transfiere listas de reproducción entre Spotify, Apple Music y YouTube Music y las mantiene sincronizadas."
lang: es
i18n: soundiiz
---

# Una alternativa gratuita y de código abierto a Soundiiz

[Soundiiz](https://soundiiz.com) es un servicio web para transferir listas de reproducción
entre servicios de música. Trackhop hace esa misma transferencia y está
pensado para lo que viene después: **mantener las listas idénticas con el paso del tiempo**, de forma
programada, sin cuenta, sin suscripción y sin límites de canciones ni de listas de reproducción. Se
ejecuta en tu propio teléfono u ordenador, por lo que tus cuentas de música nunca se comparten con terceros.

## Comparación

| | Trackhop | Soundiiz |
|---|---|---|
| Precio | Gratis, con todo incluido | Plan gratuito con límites; más funciones en los planes de pago |
| Transferencia de listas de reproducción | Todas a la vez o una por una, sin límite de canciones | Plan gratuito: una lista cada vez, con un límite en las canciones que puedes seleccionar; las transferencias por lotes son de pago |
| Sincronización de listas de reproducción | En cada sincronización programada (de cada hora a cada semana), se añaden canciones y, si quieres, también se eliminan | Una sincronización en el plan gratuito; más en los planes de pago |
| Cuenta | Ninguna | Una cuenta de Soundiiz |
| Dónde se ejecuta | En tu teléfono Android, tu ordenador ([Windows, macOS, Linux](desktop)) o tu propio servidor ([Docker](docker)) | En el navegador o en sus apps para iPhone y Android |
| Quién guarda tus datos de acceso a las cuentas de música | Solo tu dispositivo, cifrados | Das al servicio acceso a cada cuenta de música |
| Tu propio servidor de música | Navidrome y otros servidores Subsonic, Jellyfin, Plex | También en su lista: Navidrome y otros servidores Subsonic, Jellyfin, Emby, Plex |
| Código fuente | Abierto (AGPL-3.0) | No se menciona en sus páginas |

{% include rival-facts.html of="soundiiz" %}

## Cuándo Soundiiz es la mejor opción

- Para **una transferencia puntual desde el navegador**, sin instalar nada.
- Para un servicio al que Trackhop no se conecta, como Beatport o Pandora.

## Cuándo Trackhop te conviene más

- Usas **dos servicios de forma habitual** (Spotify en casa, YouTube Music en el coche, un servidor
  Navidrome para tus propios archivos) y quieres tener las mismas listas en todos ellos, actualizadas automáticamente.
- Tienes **listas muy grandes** o muchas listas, y no quieres transferirlas por partes.
- Prefieres **no compartir tus cuentas de música con un servicio en línea**.
- Quieres **hacer copias de seguridad** de tus listas en archivos, de forma programada.

## Cómo pasarte a Trackhop

1. Instala [Trackhop](primeros-pasos) en Android o [Trackhop Desktop](desktop) en un ordenador.
2. Conecta los dos servicios en **Cuentas**.
3. **Sincros → Nueva sincronización**: elige la lista de reproducción de origen y la de destino y, después, con qué
   frecuencia debe ejecutarse. Para transferir toda la biblioteca de una vez: **Herramientas → Transferir muchas playlists**.
   Está en la app de Android; en Desktop y Docker, abre el servicio en **Playlists**, marca las playlists, elige el destino y
   pulsa **Copiar**.
4. Consulta en la **revisión** las pocas canciones que no están disponibles en el destino: Trackhop sugiere
   sustituciones. Ahí están también las coincidencias dudosas que ha añadido, para que las compruebes.

Guías paso a paso: [De Spotify a YouTube Music](pasar-playlist-spotify-youtube-music) ·
[De Apple Music a Spotify](pasar-apple-music-a-spotify) · [De Spotify a TIDAL](pasar-spotify-a-tidal) ·
[De Spotify a Navidrome, Jellyfin o Plex](playlists-de-spotify-en-navidrome-jellyfin-plex).

## Preguntas

**¿Trackhop es realmente gratis?** Sí: es software libre bajo la licencia AGPL-3.0, sin planes de pago
ni funciones exclusivas de pago. Ninguna versión muestra anuncios.

**¿Funciona en iPhone?** {% include iphone-app.html no="No hay una aplicación para iPhone." %} En un ordenador, [Trackhop Desktop](desktop) hace
lo mismo que la aplicación del teléfono; en un servidor doméstico,
[Docker](docker) ejecuta tus sincronizaciones las 24 horas y puedes añadir su página a la pantalla de inicio de un iPhone.
En Desktop y Docker, Spotify exige tu propia clave, que solo da a cuentas Premium.
Ahí Apple Music y Amazon Music están en vista previa, [con un navegador](desktop#sign-in-with-the-browser); en Linux y en Docker, Amazon Music solo funciona después de que aceptes un aviso.

{% include iphone-alpha.html %}

**¿Puedo seguir usando Soundiiz también?** Claro: Trackhop funciona con las propias listas de reproducción,
sin importar qué las haya transferido.

[Todas las guías](./) · [Una alternativa a TuneMyMusic](alternativa-gratis-tunemymusic)
