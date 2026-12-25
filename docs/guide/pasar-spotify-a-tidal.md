---
title: Pasar playlists de Spotify a TIDAL gratis
description: Pasa playlists, canciones que te gustan, álbumes y artistas seguidos de Spotify a TIDAL, gratis y sin límite de canciones, y mantenlos sincronizados.
lang: es
i18n: spotify-tidal
faq: transfer
questions:
  - q: "¿Puedo pasar mis playlists de Spotify a TIDAL gratis?"
    a: "Con Trackhop, sí: no hay plan de pago ni límite de canciones. Necesitas una cuenta en los dos servicios y una clave de desarrollador de TIDAL, que es gratuita y que la app te ayuda a crear."
  - q: "¿Las canciones que me gustan en Spotify quedan como favoritas en TIDAL?"
    a: "Sí, si Canciones que te gustan es a la vez el origen y el destino: van a las canciones de tu colección de TIDAL, no a una playlist cualquiera. Los álbumes guardados y los artistas seguidos también tienen su sitio en la colección. En la app de Android, Transferir muchas playlists elige estos destinos por sí sola, salvo que ya tengas una sincronización para ellos con TIDAL: esa mantiene su destino."
  - q: "¿Funciona con una cuenta gratuita de Spotify?"
    a: "En la app de Android, sí: la de GitHub o F-Droid tal cual, la de Google Play o AppGallery añadiendo la app gratuita Trackhop Bridge. Desktop y Docker necesitan tu propia clave de desarrollador de Spotify, que Spotify solo da a cuentas Premium."
---

# Pasar playlists y canciones que te gustan de Spotify a TIDAL

Trackhop copia a TIDAL tus **playlists, canciones que te gustan, álbumes guardados y artistas seguidos** de Spotify, sin
límite de canciones. Puedes dejarlo ahí o programarlo para que se repita: mientras uses los dos servicios, lo que añadas en
Spotify seguirá llegando a TIDAL. Es gratuito y de código abierto, y no hay que crear ninguna cuenta de Trackhop.

## Lo que necesitas

- Trackhop, en la versión que te convenga (mira la tabla).
- Una cuenta de TIDAL y una **clave de desarrollador de TIDAL, gratuita**. La app abre la página correcta y te enseña cada
  paso; tú solo traes de vuelta un código.
- Una cuenta de Spotify.

| Versión | Spotify | TIDAL |
|---|---|---|
| Android, desde [GitHub](https://github.com/xlollx/Trackhop/releases/latest) o [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Inicias sesión en la página de Spotify: sin clave, también con cuenta gratuita | Tu propia clave gratuita |
| Android, desde Google Play o AppGallery | Con [Trackhop Bridge](google-play-version), que es gratis: inicias sesión en la página de Spotify, sin clave. Sin él: tu propia clave de Spotify, de una cuenta Premium | Tu propia clave gratuita |
| [Desktop](desktop) (Windows, macOS, Linux) y [Docker](docker) | Tu propia clave de Spotify, de una cuenta Premium | Tu propia clave gratuita |

Con una clave propia, Spotify solo le muestra a Trackhop las playlists que has creado tú o en las que colaboras. Para las
demás, copia antes sus canciones a una playlist tuya.

El inicio de sesión sin clave pasa por el reproductor web de Spotify, no por su interfaz oficial: puede dejar de funcionar
cuando Spotify cambie el reproductor. A TIDAL se llega por su interfaz oficial en todas las versiones.

## Pasar todo de una vez

1. **Conecta Spotify**: *Cuentas → Añadir conector → Spotify*.
2. **Conecta TIDAL** y sigue los pasos de la clave. Marca todos los permisos (*scopes*) que indica la app: en una clave nueva
   TIDAL los deja desactivados, y sin ellos rechaza las playlists o la colección.
3. Abre *Herramientas → Transferir muchas playlists*, con Spotify a un lado y TIDAL al otro. Marca las playlists que quieras
   y, al principio de la lista, *Canciones que te gustan*, *Álbumes guardados* y *Artistas seguidos*.
4. Empieza. Las playlists se copian una tras otra, cada una en una playlist nueva de TIDAL con el mismo nombre.
   Las canciones que te gustan, los álbumes y los artistas van a su sitio en tu colección de TIDAL. Lo que ya
   tiene una sincronización con TIDAL usa esa, con sus ajustes y su destino: si las canciones que te gustan ya
   van a una playlist normal, seguirán yendo allí.
5. Abre la **revisión** (toca el estado en la tarjeta de la sincronización, por ejemplo *No encontradas: 3*, o
   el enlace *Review* en Desktop y Docker). Ahí están, con sugerencias, las canciones que TIDAL no tiene y
   aquellas de las que Trackhop no estaba seguro. Tu elección se recuerda.

*Transferir muchas playlists* está en la app de Android. En Desktop y Docker, que están en inglés, abre Spotify
en *Playlists*, marca las playlists, elige TIDAL en *Copy the ticked playlists to*, marca *Keep them in sync
(daily)* si quieres que continúe y pulsa *Copy*: la copia empieza al momento, sin vista previa. Allí las
canciones que te gustan, los álbumes y los artistas necesitan una sincronización cada uno: en *New sync* elige
la misma entrada en los dos lados (*Liked songs*, *Saved albums* o *Followed artists*), porque el formulario
propone una playlist nueva. Para una sola playlist crea también una sincronización: *Nueva sincronización* (*New
sync* en Desktop y Docker), Spotify como origen, TIDAL como destino y una playlist nueva. La **vista previa**
enseña lo que se va a añadir antes de escribir nada.

## Mantener Spotify y TIDAL sincronizados

Cada transferencia se queda en tu lista de sincronizaciones: puedes repetirla o darle una frecuencia, que puede ser cada hora,
cada 6 horas, cada día o cada semana.

- **Solo añadir** es la opción por defecto: lo que añades en Spotify se añade en TIDAL.
- **Replicar eliminaciones** también quita de TIDAL lo que quitas de Spotify. Si una sincronización fuera a quitar muchas
  canciones de golpe, espera a que lo confirmes, salvo que esté activado *El origen se renueva solo*, la opción para una
  daylist o un Blend.
- **Bidireccional** mantiene iguales dos playlists, cambies el lado que cambies
  ([cómo funciona](two-way-sync), en inglés).

Cuando te hayas quedado con un servicio, borra la sincronización. Las playlists se quedan como están en los dos lados.

## Cómo se encuentran las canciones en TIDAL

Cada grabación tiene un código, el **ISRC**, y en TIDAL se puede buscar por él. Con tu propia clave de Spotify, Spotify da el
código y se encuentra la misma grabación, si TIDAL la tiene. El inicio de sesión sin clave no lo da, así que Trackhop lo busca
en el catálogo público de Deezer: sin cuenta, y puedes desactivarlo en Ajustes. Cuando no hay código, deciden el título, el
artista y la duración, y las canciones dudosas van a *Revisar*.

## Si te basta con una copia pequeña, una sola vez

TIDAL tiene su propia página para esto, `tidal.com/transfer-music`, hecha con TuneMyMusic. Para unas pocas playlists cortas da
menos trabajo que crear una clave; allí verás qué límites tiene en este momento. Trackhop tiene sentido con una biblioteca más
grande, o cuando los dos servicios tienen que seguir a la par.

[Transferir playlists entre todos los servicios](transferir-playlists) · [De Spotify a YouTube Music](pasar-playlist-spotify-youtube-music) · [De Spotify a Apple Music](pasar-spotify-a-apple-music) · [De Spotify a Amazon Music](pasar-spotify-a-amazon-music) · [Primeros pasos](primeros-pasos) · [De TIDAL a Spotify](pasar-tidal-a-spotify) · [Todas las páginas de la guía](./)
