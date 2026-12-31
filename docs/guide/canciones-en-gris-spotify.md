---
title: "Canciones en gris o desaparecidas en Spotify: qué hacer"
description: Por qué hay canciones en gris o no disponibles en Spotify, YouTube Music y TIDAL, qué puedes hacer a mano y cómo Trackhop las sustituye gratis por una que suena.
lang: es
i18n: greyed-out
faq: page
questions:
  - q: "¿Se puede recuperar una canción que está en gris?"
    a: "Solo puede hacerlo quien tiene sus derechos, o el servicio. Lo que tú puedes hacer es buscar la misma grabación en otra entrada: un sencillo, una edición deluxe, un recopilatorio, una reedición. Si existe, la pones en el lugar de la antigua."
  - q: "¿Por qué una canción está en gris en mi playlist pero suena desde el álbum?"
    a: "La playlist apunta a una copia antigua. Cuando un álbum se vuelve a publicar, sus canciones suelen recibir entradas nuevas y las viejas dejan de sonar. Añade la canción desde el álbum y quita la que está en gris."
  - q: "¿Trackhop sustituye canciones sin preguntarme?"
    a: "No. Propone, tú decides, y no cambia nada hasta que aplicas los cambios. La comprobación semanal solo te dice lo que ha encontrado."
  - q: "¿Puedo saber qué canciones han desaparecido de una playlist?"
    a: "Sí, si Trackhop hizo una copia de seguridad de la playlist cuando las canciones aún estaban, o si las quitó una de sus sincronizaciones: la página Canciones desaparecidas las muestra. Si no, no: los servicios no lo dicen."
  - q: "¿Es gratis?"
    a: "Sí. Trackhop es gratuito y de código abierto, sin plan de pago y sin cuenta de Trackhop."
---

# Canciones en gris o desaparecidas de tus playlists

Repasas una playlist antigua y algunas canciones están en gris: las tocas y no suena nada. Otras ya ni siquiera están, y solo te das
cuenta porque la playlist es más corta. Aquí tienes por qué pasa, qué puedes hacer a mano y qué puede y qué no puede hacer
**Trackhop**, una app gratuita y de código abierto.

## Por qué hay canciones en gris

- **Retirada**: el sello o el artista ha quitado la canción del servicio.
- **No disponible en tu país**: los derechos para tu región han terminado, o nunca existieron. Viajar, o cambiar el país de la cuenta,
  puede tener el mismo efecto.
- **Publicada de nuevo**: el álbum salió en una edición nueva. Tu playlist sigue apuntando a la copia antigua, mientras la misma canción
  suena desde la nueva.
- **Bloqueada por un ajuste o por el plan**: por ejemplo, el filtro de contenido explícito de Spotify, o una canción que tu plan no
  incluye.
- **En YouTube Music, un vídeo que ya no está**: quien lo subió lo borró, lo hizo privado o lo bloqueó en tu país.

## Por qué desaparecen canciones de una playlist

- **La app las oculta.** Spotify tiene un ajuste para mostrar las canciones que no se pueden reproducir (en inglés, *Show unplayable
  songs*), entre los de reproducción. Si está desactivado, las canciones en gris no se ven y parecen borradas. Actívalo antes de
  preocuparte.
- **Alguien las quitó**: en una playlist compartida, o en una de otra persona que tú sigues.
- **La playlist cambia porque es así**: una daylist, Discover Weekly, una lista de éxitos.
- **Las quitó una sincronización u otra app**, porque estaba configurada para copiar también las eliminaciones.

## Qué puedes hacer a mano

1. **Mira los ajustes**: el filtro de contenido explícito y, en Spotify, el de mostrar las canciones no reproducibles.
2. **Busca la canción** en el mismo servicio. Mira en el álbum, el sencillo y los recopilatorios, y comprueba que dure lo mismo: si es
   más corta o más larga, a menudo es otra versión.
3. **Añade la versión que suena**, ponla junto a la que está en gris y luego quita esta última.
4. **Si no suena ninguna copia**, volver a añadir la misma no sirve. Quítala o déjala ahí: a veces una canción vuelve cuando se renuevan
   los derechos.

Para tres canciones basta con esto. En una biblioteca de años, lo largo es encontrarlas, y ahí ayuda una herramienta.

## Cómo encuentra y sustituye Trackhop las canciones en gris

1. **Instala Trackhop** en Android ([descargar](/es/)), o [Trackhop Desktop](desktop) en un ordenador.
2. **Conecta tu servicio**: *Cuentas → Añadir conector*.
3. Abre **Herramientas**, elige tu servicio en *Servicio de las herramientas* y, entre sus herramientas, toca **Canciones no reproducibles**.
4. Elige una de tus playlists o **Todas mis listas** y toca **Comprobar**.
5. Para cada entrada en gris, Trackhop busca en el mismo servicio y propone una **Sustituta** con un porcentaje de coincidencia. Si es
   segura, ya está seleccionada; si es dudosa, te espera.
6. Decide una por una: acepta la propuesta, ábrela para **buscar otra versión** o pegar un enlace, o elige **Ahora no** (se queda, y la
   próxima comprobación te pregunta otra vez), **Dejarla y no preguntar más** o **Quitarla**.
7. Toca **Aplicar cambios** (el botón dice cuántos) y confirma. Primero se añaden las sustitutas y después se quitan las entradas que no
   suenan.

Trackhop pregunta al servicio qué entradas ya no suenan: no adivina nada por los títulos. La copia que suena se busca igual que en una
sincronización: por el código de la grabación (ISRC) cuando el servicio lo da, y después por título, artistas y duración. Las versiones en
directo, de karaoke y aceleradas quedan al final cuando la original no lo era.

En Desktop y Docker la herramienta se llama igual, con *Escanear* en lugar de *Comprobar*, y las opciones son *Sustituir por*, *Quitarla*,
*Ahora no* y *Dejarla y no preguntar más*. Una sustituta segura ya está marcada; si no la hay, lo está *Ahora no*. *Aplicar a* muestra
primero qué canciones se sustituyen y cuáles se quitan, y nada cambia hasta que confirmas.

## Qué puede ver en cada servicio

| Servicio | Qué encuentra | Ten en cuenta |
|---|---|---|
| Spotify | Las canciones que no puedes reproducir, también entre las que te gustan | Con tu propia clave de Spotify muestra además el motivo (país, plan, filtro de explícitas) y la edición que Spotify ya reproduce en su lugar. El inicio de sesión sin clave solo dice que no suena |
| YouTube Music | Las entradas en gris | En la app de Android: la de GitHub o F-Droid, o la de las tiendas con [Trackhop Bridge](google-play-version), que es gratis |
| YouTube Music con tu propia clave de Google | Los vídeos privados y eliminados, no entre las canciones que te gustan | YouTube ya no dice cómo se llamaban, así que casi nunca hay nada que buscar: puedes quitarlos |
| TIDAL | Las canciones que ya no están disponibles, también entre las que te gustan | La sustituta ocupa el lugar de la entrada antigua |
| Apple Music | Las canciones de las playlists de tu biblioteca | Solo Android. Con el inicio de sesión con el Apple ID, la canción en gris se sustituye; con un token de desarrollador se añade la que suena y la gris se queda |
| Deezer | Las canciones que ya no están disponibles | Solo con una app de desarrollador de Deezer que ya tengas. El inicio de sesión normal de Deezer no puede comprobarlo |

En una playlist de Spotify, YouTube Music, TIDAL o Deezer, la sustituta ocupa el lugar de la entrada antigua. Con una clave de Google y en
Apple Music va al final. En las canciones que te gustan, la sustituta es simplemente un «me gusta» nuevo.

## Lo que Trackhop no hace

- **No puede recuperar** una canción que el servicio ya no tiene, ni se salta los límites de país. Cuando no hay una versión convincente, lo
  dice, y eliges tú.
- **No puede comprobar** Amazon Music, Qobuz ni un servidor propio como Navidrome, Jellyfin y Plex: ahí no tiene forma de preguntar qué
  canciones ya no suenan.
- Mira **tus propias playlists**, no las de otras personas que sigues.
- **Deshacer la última corrección** devuelve las entradas quitadas y saca las sustitutas, pero con una clave de Google y en Apple Music las
  antiguas van al final de la playlist, no a su sitio de antes.

## Recibir un aviso cuando pase

En *Ajustes*, activa **Avísame cuando una canción desaparezca o la cambien**. Una vez por semana Trackhop repasa tus playlists y te avisa
cuando algo ha dejado de sonar, o cuando el servicio ha puesto otra versión en su lugar. No cambia nada por su cuenta: decides tú. En
Desktop y Docker, el interruptor está en *Herramientas › Novedades de tus playlists*, y el aviso llega por un [canal de
notificación](notification-channels) (en inglés) que reciba *Novedades de tus playlists*: añade uno antes.

## Encontrar las canciones desaparecidas

La página **Canciones desaparecidas**, en la pestaña **Descubrir** de la app y entre las herramientas de Desktop y Docker,
muestra las canciones que estaban en una copia de seguridad antigua de una playlist y faltan en la más reciente, con la fecha en que se
vieron por última vez. También muestra las que quitó una sincronización con *Replicar eliminaciones*.

- **Para las demás necesita copias hechas antes de la pérdida.** Activa ya la [copia de seguridad automática](backup-spotify-playlists) (en inglés), para que
  la próxima vez haya algo que comparar. Se guardan las últimas cinco versiones de cada playlist.
- **Una canción en gris que sigue en la lista no ha desaparecido**: de esa se ocupa *Canciones no reproducibles*.
- **No devuelve las canciones por sí sola.** Buscas cada una de nuevo, o recuperas la playlist entera desde
  [el archivo de su copia](backup-spotify-playlists#how-do-i-restore-a-deleted-playlist).
- **Las playlists que cambian solas quedan fuera**, igual que las copias antiguas de una playlist que perdió más de la mitad de sus canciones de
  golpe.

Si mantienes dos servicios a la par, recuerda que *Replicar eliminaciones* también copia las pérdidas. Con *Solo añadir*, una canción que
desaparece de un servicio se queda en el otro.

[De YouTube Music a Spotify](pasar-youtube-music-a-spotify) · [De Spotify a TIDAL](pasar-spotify-a-tidal) · [Buscar canciones repetidas en un archivo](/es/duplicates) · [Primeros pasos](primeros-pasos) · [Todas las páginas de la guía](./)
