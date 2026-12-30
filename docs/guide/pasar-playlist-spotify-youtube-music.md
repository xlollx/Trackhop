---
title: Sincroniza playlists de Spotify con YouTube Music
description: Copia una playlist de Spotify a YouTube Music y mantenla sincronizada automáticamente con una app gratuita y de código abierto en tu teléfono Android. Sin cuenta ni servidor.
lang: es
i18n: spotify-ytm
faq: transfer
---

# Sincroniza playlists de Spotify con YouTube Music

Trackhop copia una playlist de Spotify (o tus canciones favoritas) a YouTube Music y luego **la mantiene
sincronizada**: añade una canción en Spotify y aparecerá en YouTube Music en la siguiente ejecución, ya sea manual o
programada. Es gratis, de código abierto y funciona en tu teléfono Android: sin cuenta, sin suscripción y sin
ninguna web que vea tus playlists.

## Qué necesitas

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) en un teléfono Android (8.0 o posterior),
  desde F-Droid, Obtainium o GitHub. ¿No tienes teléfono? [Trackhop Desktop](desktop) también lo hace en Windows, macOS
  y Linux.
- Tus cuentas de Spotify y YouTube Music.
  Una cuenta gratuita de Spotify basta en la app de Android: la de GitHub o F-Droid tal cual, la de Google
  Play o AppGallery añadiendo [Trackhop Bridge](google-play-version), que es gratis. Si no, necesitas tu
  propia clave de Spotify, que Spotify solo da a cuentas Premium.

## Paso a paso

1. **Conecta Spotify.** **Cuentas → Añadir conector → Spotify.** La vía rápida inicia sesión en la propia página de
   Spotify, sin crear nada; la vía oficial usa una clave de desarrollador gratuita a tu nombre y la app te guía durante
   el proceso.
2. **Conecta YouTube Music** de la misma forma. La vía rápida no tiene límite diario; la vía oficial
   (la API de YouTube, con [tu propia clave gratuita de Google](youtube-google-key)) permite añadir unas 200 canciones
   al día y, si la playlist es más grande, continúa automáticamente al día siguiente.
3. **Crea la sincronización.** **Sincros → Nueva sincronización**: origen **Spotify**, la playlist (o **Canciones que te gustan**);
   destino **YouTube Music**, **Crear una playlist nueva**. Deja el nombre vacío para conservar el de Spotify.
4. **Abre la vista previa.** Muestra qué se añadirá antes de hacer ningún cambio.
5. **Ejecútala** y luego elige una frecuencia (cada hora, cada 6 horas, a diario o semanalmente) para mantenerlas
   sincronizadas.

## Consejos

- **Replicar eliminaciones** también elimina de YouTube Music lo que quites de Spotify. Si una ejecución fuera a eliminar
  gran parte de la playlist, se detiene y te lo pregunta antes.
- **Mantener el orden del origen** ordena la playlist de YouTube Music como la de Spotify después de añadir las canciones.
- Las playlists de YouTube Music **también aparecen en la app de YouTube**. Es normal: es la misma playlist, así que
  si la eliminas allí, desaparece también de YouTube Music. Las que crea Trackhop solo las ves tú.
- Las canciones que Trackhop no pueda encontrar con certeza van a la **revisión**: elige una de las sugerencias o
  pega un enlace, y la elección se recordará para la próxima vez.
- Videoclips, versiones en directo y remasterizaciones: el sistema de coincidencia compara el título, los artistas y la
  duración, y da preferencia al audio oficial.
- Con la clave de desarrollador de Spotify, Spotify solo permite que una app lea las playlists que **tú** has creado o
  en las que colaboras. Para una playlist creada por otra persona, usa la vía rápida o copia antes sus canciones en una
  playlist tuya.

## También al revés

Los mismos pasos sirven para pasar [de YouTube Music a Spotify](pasar-youtube-music-a-spotify), o en ambos sentidos a la vez: una sincronización
**Bidireccional** mantiene las dos playlists iguales, da igual cuál de las dos edites.

[Primeros pasos](primeros-pasos) · [Solución de problemas](troubleshooting) · [Todas las páginas de la guía](./)

{% include related-transfers.html %}
