---
title: Pasar playlists de YouTube Music a Spotify gratis
description: Pasa tus playlists y canciones que te gustan de YouTube Music a Spotify, gratis y sin límite, y mantenlas sincronizadas. Qué necesitas y qué no se pasa.
lang: es
i18n: ytm-spotify
faq: transfer
questions:
  - q: "¿Puedo pasar gratis una playlist de YouTube Music a Spotify?"
    a: "Con Trackhop, sí: no hay plan de pago ni límite de canciones o de playlists. Necesitas tu cuenta de Google y una cuenta de Spotify."
  - q: "¿Hace falta Spotify Premium?"
    a: "En la app de Android, no: la de GitHub o F-Droid funciona tal cual con una cuenta gratuita, la de Google Play o AppGallery añadiendo la app gratuita Trackhop Bridge. Desktop y Docker necesitan tu propia clave de desarrollador de Spotify, que Spotify solo da a cuentas Premium."
  - q: "¿Los «me gusta» de YouTube Music pasan a las canciones que te gustan de Spotify?"
    a: "Sí, si Canciones que te gustan es a la vez el origen y el destino: las canciones que te gustan en YouTube Music van a las canciones que te gustan de Spotify. En la app de Android, Transferir muchas playlists elige ese destino por sí sola, salvo que ya tengas una sincronización para ellas con Spotify: esa mantiene su destino. Los vídeos a los que diste «me gusta» en YouTube y que no están en esa lista no se copian."
  - q: "¿Por qué algunas canciones no han llegado a Spotify?"
    a: "Casi siempre porque Spotify no las tiene: una grabación de un concierto, una versión, un remix o un vídeo subido por un fan a menudo solo existen en YouTube. Trackhop las muestra al terminar, con sugerencias cuando las hay. Si Spotify solo tiene otra versión de una canción, Trackhop puede añadir esa. Las coincidencias de las que no está seguro quedan en Revisar para que las compruebes."
---

# Pasar playlists de YouTube Music a Spotify

Trackhop copia a Spotify tus **playlists y canciones que te gustan** de YouTube Music, sin límite de canciones. Puedes dejarlo ahí
o programarlo para que se repita: mientras uses los dos servicios, lo que añadas en YouTube Music seguirá llegando a Spotify. Es
gratuito y de código abierto, y no hay que crear ninguna cuenta de Trackhop.

## Lo que necesitas

- Trackhop, en la versión que te convenga (mira la tabla).
- La cuenta de Google que usas en YouTube Music.
- Una cuenta de Spotify.

| Versión | YouTube Music | Spotify |
|---|---|---|
| Android, desde [GitHub](https://github.com/xlollx/Trackhop/releases/latest) o [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Inicias sesión con Google: sin clave | Inicias sesión en la página de Spotify: sin clave, también con cuenta gratuita |
| Android, desde Google Play o AppGallery | Con [Trackhop Bridge](google-play-version), que es gratis: inicias sesión con Google, sin clave. Sin él: tu propia [clave de Google](youtube-google-key), gratuita | Con [Trackhop Bridge](google-play-version), que es gratis: inicias sesión en la página de Spotify, sin clave. Sin él: tu propia clave de Spotify, de una cuenta Premium |
| [Desktop](desktop) (Windows, macOS, Linux) y [Docker](docker) | Tu propia [clave de Google](youtube-google-key), gratuita, o las [cookies de tu navegador](docker#youtube-music-unofficial) (experimental) | Tu propia clave de Spotify, de una cuenta Premium |

Los inicios de sesión sin clave, y las cookies, pasan por los reproductores web de los servicios, no por sus interfaces oficiales:
pueden dejar de funcionar cuando Google o Spotify cambien algo. Las dos claves usan las oficiales.

Con una clave de Google, Trackhop lee tus **playlists y canciones que te gustan**. Las otras vías leen también tus **álbumes
guardados y los artistas que sigues**.

## Pasar todo de una vez

1. **Conecta YouTube Music**: *Cuentas → Añadir conector → YouTube Music*. Si tus playlists son de un canal o de una cuenta de
   marca, elige esa.
2. **Conecta Spotify** de la misma forma.
3. Abre *Herramientas → Transferir muchas playlists*, con YouTube Music a un lado y Spotify al otro. Marca las playlists que quieras
   y, al principio de la lista, *Canciones que te gustan*, *Álbumes guardados* y *Artistas seguidos*.
4. Empieza. Las playlists se copian una tras otra, cada una en una playlist nueva de Spotify con el mismo
   nombre. Las canciones que te gustan, los álbumes y los artistas van a su sitio en tu biblioteca de Spotify.
   Lo que ya tiene una sincronización con Spotify usa esa, con sus ajustes y su destino: si las canciones que te
   gustan ya van a una playlist normal, seguirán yendo allí.
5. Abre la **revisión** (toca el estado en la tarjeta de la sincronización, por ejemplo *No encontradas: 3*, o
   el enlace *Review* en Desktop y Docker). Ahí están, con sugerencias, las canciones que Spotify no tiene y
   aquellas de las que Trackhop no estaba seguro. Tu elección se recuerda.

*Transferir muchas playlists* está en la app de Android. En Desktop y Docker, que están en inglés, abre YouTube
Music en *Playlists*, marca las playlists, elige Spotify en *Copy the ticked playlists to*, marca *Keep them in
sync (daily)* si quieres que continúe y pulsa *Copy*: la copia empieza al momento, sin vista previa. Allí las
canciones que te gustan, los álbumes y los artistas necesitan una sincronización cada uno: en *New sync* elige
la misma entrada en los dos lados (*Liked songs*, *Saved albums* o *Followed artists*), porque el formulario
propone una playlist nueva. Para una sola playlist, crea también una sincronización: *Nueva sincronización*
(*New sync* en Desktop y Docker), YouTube Music como origen, Spotify como destino y una playlist nueva. La
**vista previa** enseña lo que se va a añadir antes de escribir nada.

Si te han enviado el enlace de una playlist de YouTube, no hace falta guardarla antes: mira
[YouTube to Spotify](youtube-to-spotify) (en inglés).

## Lo que no se pasa

- **Los vídeos que no son una canción.** YouTube Music reproduce conciertos, versiones, remixes y vídeos de fans que nunca han estado
  en Spotify. Acaban en *Revisar* o en la lista de canciones no encontradas.
- **Los vídeos que te gustan.** Trackhop lee las canciones que te gustan. Un vídeo que no es una canción, o que YouTube Music no muestra
  entre las que te gustan, se queda en YouTube.
- **Las canciones que has subido tú.** Trackhop no lee la parte de *subidas* de tu biblioteca. Spotify tiene su propia forma de
  reproducir archivos del ordenador o del móvil, los archivos locales.
- **Los pódcasts.** Sin tu propia clave de Spotify, los programas que sigues se quedan atrás.
- **Las fechas y las reproducciones.** En Spotify las canciones llevan la fecha de la copia, y lo que has escuchado en YouTube Music no
  cuenta para las recomendaciones de Spotify.
- **Los vídeos privados o eliminados.** Con una clave de Google se saltan: YouTube ya no dice cómo se llamaban.

En YouTube Music no se borra nada: una transferencia solo lee.

## Cómo se emparejan las canciones

YouTube Music no da el código de la grabación (ISRC), así que cuentan sobre todo el título, el artista y la duración. Cuando la entrada
es un vídeo, su título se lee como lo escribe la gente: `Daft Punk - Get Lucky (Official Video)` pasa a ser *Get Lucky* de *Daft Punk*.
Con tu propia clave de Spotify, Trackhop busca además el código en el catálogo público de Deezer y lo usa para buscar en Spotify: sin
cuenta, y puedes desactivarlo en Ajustes.

Si Spotify solo tiene otra versión de una canción, por ejemplo la de estudio en lugar de una en directo, Trackhop puede añadirla. Después
aparece en *Revisar*, como todas aquellas de las que no estaba seguro: míralo al terminar y cambia lo que no encaje.
No todas las demás versiones aparecen ahí, por ejemplo una remasterizada: si te importa la versión, mira también la playlist.

## Mantener YouTube Music y Spotify sincronizados

Cada transferencia se queda en tu lista de sincronizaciones: puedes repetirla o darle una frecuencia, que puede ser cada hora, cada 6
horas, cada día o cada semana.

- **Solo añadir** es la opción por defecto: lo que añades en YouTube Music se añade en Spotify.
- **Replicar eliminaciones** también quita de Spotify lo que ya no está en la playlist de YouTube Music, incluidas las canciones que
  añadiste a mano en Spotify. Si una sincronización fuera a quitar muchas de golpe, espera a que lo confirmes, salvo que esté activado
  *El origen se renueva solo*, la opción para las playlists que cambian solas.
- **Bidireccional** mantiene iguales dos playlists, cambies el lado que cambies
  ([cómo funciona](two-way-sync), en inglés).

Cuando te hayas quedado con un servicio, borra la sincronización. Las playlists se quedan como están en los dos lados.

[De Spotify a YouTube Music](pasar-playlist-spotify-youtube-music) · [Arreglar las canciones en gris](canciones-en-gris-spotify) · [Transferir playlists entre todos los servicios](transferir-playlists) · [Primeros pasos](primeros-pasos) · [Todas las páginas de la guía](./)
