---
title: Playlists de Spotify en Navidrome, Jellyfin o Plex
description: Recrea tus playlists de Spotify en Navidrome, Jellyfin o Plex con los archivos que ya tienes, mantenlas sincronizadas y mira qué canciones te faltan. Gratis.
lang: es
i18n: spotify-server
faq: transfer
questions:
  - q: "¿Trackhop descarga las canciones de Spotify?"
    a: "No. Crea la playlist en tu servidor con los archivos de música que ya están ahí. Las canciones que no tienes aparecen en una lista, y tú decides qué hacer con ellas."
  - q: "¿Tengo que instalar un plugin en Navidrome, Jellyfin o Plex?"
    a: "No. Trackhop entra en el servidor como cualquier otra app, con su dirección y tu usuario. Puede funcionar en el móvil, en un ordenador o junto al servidor con Docker."
  - q: "¿Qué pasa cuando añado a mi biblioteca un álbum que faltaba?"
    a: "En cuanto el servidor lo ha escaneado, la sincronización encuentra las canciones y las añade a la playlist. Una ejecución programada puede saltarse una playlist de Spotify que no ha cambiado, así que puede tardar un día más o menos: ejecútala a mano si las quieres al momento. En los servidores Subsonic distintos de Navidrome, usa el botón que reintenta las canciones no encontradas."
---

# Playlists de Spotify en Navidrome, Jellyfin o Plex

Descubres música en Spotify y escuchas tus propios archivos. Trackhop lee una playlist de Spotify, busca cada canción **en tu
biblioteca** y crea la misma playlist en tu servidor. Las canciones que añadas después en Spotify también llegan al servidor;
las que quites, solo si tú lo pides.

Funciona con **Navidrome** y otros servidores Subsonic (Gonic, Airsonic, Ampache), con **Jellyfin**, **Plex** y Emby (vista
previa). Es gratuito y de código abierto, y aparece en la
[página de apps de Navidrome](https://www.navidrome.org/apps/).

**No descarga música.** Las canciones que no tienes se muestran en una lista; nunca se cambian por otra cosa.

## Lo que necesitas

- La dirección de tu servidor y tu usuario. En el servidor no hay que instalar nada.
- Trackhop, en una de estas versiones. Todas llegan a tu servidor de la misma forma; lo que cambia es cómo leen Spotify:

| Versión | Va bien para | Spotify |
|---|---|---|
| Android, desde [GitHub](https://github.com/xlollx/Trackhop/releases/latest) o [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Empezar en pocos minutos | Inicias sesión en la página de Spotify: sin clave, también con cuenta gratuita |
| [Docker](docker), en el servidor o en un NAS | Sincronizaciones que funcionan día y noche | Tu propia clave de Spotify, de una cuenta Premium |
| [Desktop](desktop) (Windows, macOS, Linux) | Un ordenador que usas a diario | Tu propia clave de Spotify, de una cuenta Premium |
| Android, desde Google Play o AppGallery | Instalar desde la tienda del móvil | Con [Trackhop Bridge](google-play-version), que es gratis: inicias sesión en la página de Spotify, sin clave. Sin él: tu propia clave de Spotify, de una cuenta Premium |

Con una clave propia, Spotify solo le muestra a Trackhop las playlists que has creado tú o en las que colaboras. Para las
demás, copia antes sus canciones a una playlist tuya.

El inicio de sesión sin clave pasa por el reproductor web de Spotify, no por su interfaz oficial: puede dejar de funcionar
cuando Spotify cambie el reproductor.

## Paso a paso

1. **Conecta Spotify**: *Cuentas → Añadir conector → Spotify* (*Servicios* en Desktop y Docker).
2. **Conecta tu servidor**:
   - *Navidrome y otros servidores Subsonic*: dirección, usuario y contraseña. En Ampache usa la contraseña de Subsonic de tus
     preferencias, no la de la cuenta.
   - *Jellyfin*: dirección, usuario y contraseña, o **Quick Connect**, un código que apruebas en un dispositivo donde ya has
     iniciado sesión.
   - *Plex*: **Iniciar sesión con Plex** y elegir tu servidor, o escribir su dirección y su token.
3. *Sincros → Nueva sincronización*: Spotify y la playlist como origen, tu servidor como destino y *Crear una playlist nueva*.
   Una sincronización solo añade canciones. Si quieres que lo que quitas en Spotify salga también de la playlist del servidor,
   activa *Replicar eliminaciones* (*Copiar la última versión* en Desktop y Docker). Cuando fueran a salir muchas a la vez, la
   sincronización espera a que lo confirmes en la vista previa. No ocurre con las playlists que Spotify hace para ti, como
   Discover Weekly: ahí se activa también *El origen se renueva solo*, y las canciones antiguas salen sin preguntar.
4. Mira la **vista previa** y ejecútala. Las canciones se añaden en el orden de la playlist.
5. Si quieres que se mantenga al día, dale una frecuencia: cada hora, cada 6 horas, cada día o cada semana.

En la app de Android, *Herramientas → Transferir muchas playlists* hace esto con muchas playlists a la vez. En Desktop y
Docker, abre Spotify en *Playlists*, márcalas, elige el destino y pulsa *Copiar*.

## Las canciones que no tienes

Después de cada ejecución, las canciones que no están en tu biblioteca aparecen en la lista de **no encontradas**. Cuando
añades una y el servidor la ha escaneado, la sincronización la pone sola en la playlist. Una ejecución programada puede saltarse
una playlist de Spotify que no ha cambiado, así que puede tardar un día más o menos: ejecútala a mano si la quieres al momento.
Los servidores Subsonic distintos de Navidrome no avisan a Trackhop de sus escaneos: en ellos, usa el botón que reintenta las
canciones no encontradas.

*Herramientas → [Falta en mi servidor](missing-on-my-server)* las reúne de todas tus sincronizaciones en una sola lista, por
álbum. Puedes guardarla como archivo, o como lista personalizada que lee **Lidarr**.

## También las canciones que te gustan

*Canciones que te gustan* puede ser el origen de una sincronización, como una playlist. Como destino puedes elegir una playlist
nueva o los favoritos del propio servidor: canciones con estrella en Navidrome, favoritos en Jellyfin, cinco estrellas en Plex.
En Navidrome y Jellyfin también se pueden sincronizar los álbumes guardados y los artistas seguidos.

## Cómo encuentra una canción en tu biblioteca

- Trackhop compara título, artistas, álbum y duración, así que suele encontrar una remasterización o una etiqueta escrita de otra
  forma. Cuando dos archivos se parecen mucho, te pide que elijas, una sola vez.
- **Los archivos con etiquetas de MusicBrainz** se reconocen por la propia grabación, aunque el título esté escrito de otra manera
  («Oxygene, Pt. 4» y «Oxygène (Part IV)»). Funciona en Navidrome, Jellyfin 10.9 o posterior, Emby y Plex. Valen las etiquetas
  hechas con [MusicBrainz Picard](https://picard.musicbrainz.org/quick-start/) o beets. Para saber qué grabación es una canción de
  Spotify, Trackhop pregunta a MusicBrainz, sin cuenta. Para eso necesita el código de la canción (ISRC): tu propia clave de
  Spotify lo da, y con el inicio de sesión sin clave Trackhop lo busca en el catálogo público de Deezer. Una canción sin código se
  busca por el título, como arriba.
- *Herramientas → Etiquetas de MusicBrainz* muestra las canciones de tu servidor que no tienen esas etiquetas. Trackhop nunca
  cambia tus archivos.

## Al revés: del servidor a Spotify

Una playlist que has creado en el servidor puede ir a Spotify o a YouTube Music, para compartirla o para llevártela. Dos
servidores también pueden seguirse el uno al otro, por ejemplo cuando pasas de Plex a Jellyfin.

[Transferir playlists entre todos los servicios](transferir-playlists) · [Primeros pasos](primeros-pasos) · En inglés: [sincronizar tu propio servidor](self-hosted-playlist-sync), [Docker](docker), [en un NAS](playlist-sync-nas) · [Todas las páginas de la guía](./)
