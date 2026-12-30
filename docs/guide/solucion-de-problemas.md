---
title: "Solución de problemas: Spotify, Apple Music y más"
description: "Cómo resolver los errores que Trackhop muestra en su registro, servicio por servicio: Spotify, Apple Music, Amazon Music, YouTube Music y servidores propios."
lang: es
i18n: troubleshooting
---

# Solución de problemas

Cada error que ves en la app está también en *Ajustes → Avanzado → Registro*. Si lo que ves no está aquí, mira [Informar de un problema](informar-de-un-problema).

## Spotify

**«Spotify rechazó la solicitud (Forbidden)» con tu propia clave.** Desde febrero de 2026, las apps en el *Development Mode* de Spotify solo leen las playlists que la cuenta conectada creó o en las que colabora: ni las de otras personas ni las que hace Spotify (Discover Weekly, Release Radar, las mezclas editoriales). Tus playlists y tus canciones favoritas funcionan. Además, solo sirven para las cuentas que figuran en el *User Management* de la app, en developer.spotify.com. Para la playlist de otra persona, copia sus canciones a una playlist tuya en Spotify y sincroniza esa, o usa la vía rápida (*Spotify (web)*), que lee cualquier playlist que tu cuenta pueda abrir.

**«Spotify did not hand out a token».** La sesión web necesita que entres de nuevo: *Cuentas → Spotify (web) → Desconectar*, y vuelve a conectar.

## Apple Music

**«La biblioteca requiere una suscripción activa a Apple Music».** Apple solo deja leer y cambiar una biblioteca a quien está suscrito. Sin suscripción, Apple Music no puede ser ni origen ni destino.

**Las canciones no se quitan de Apple Music.** Con un token de desarrollador, Trackhop usa la API de Apple, que no puede quitar canciones de una playlist: las sincronizaciones que replican eliminaciones hacia Apple Music solo añaden, y el informe lo dice. Conecta Apple Music con tu ID de Apple y las eliminaciones sí funcionan.

## Amazon Music

**«The Amazon session has expired» o «served the player to a signed-out visitor».** La sesión de Amazon terminó: *Cuentas → Amazon Music → Desconectar*, y vuelve a conectar. Si la pantalla de acceso no se cierra sola, toca *Listo*.

**«Amazon Music updated its web player (… is no longer known)».** Amazon cambió su reproductor y hay que actualizar el conector. Mira [Amazon Music capture](amazon-music-capture) (en inglés) y abre una incidencia.

**Una playlist de Amazon no se puede hacer pública o privada desde Trackhop.** Cámbialo en Amazon Music. Cambiarle el nombre sí se puede: con la app de GitHub o F-Droid, o con Trackhop Bridge 1.11.0 o posterior.

## YouTube Music

**Pausas largas en una primera sincronización grande.** Después de muchas búsquedas, Google frena la dirección desde la que llegan; la app espera el tiempo que le piden y sigue. Una primera sincronización de mil canciones puede tardar una o dos horas; las siguientes solo buscan lo nuevo.

**Vía oficial: «Access blocked: Trackhop has not completed the Google verification process».** Con tu propia clave de Google, tu dirección de Gmail tiene que estar entre los **usuarios de prueba** de la clave (Google Auth Platform › Audience › Test users), y debes entrar justo con esa cuenta. Este y los demás errores de Google (redirect_uri_mismatch, invalid_client, sesión cerrada cada semana…), con su solución: [YouTube Music con tu propia clave de Google](youtube-google-key) (en inglés).

**Vía oficial: «quota exceeded».** La YouTube Data API permite unas 100 búsquedas al día por clave. Para playlists grandes usa la vía rápida.

## Servidores propios {#personal-servers}

**Ampache: «Ampache rechazó la contraseña».** Trackhop se conecta a Ampache por su API de Subsonic, con *Subsonic / Navidrome*. Ampache comprueba esos accesos con una **contraseña de Subsonic** aparte, nunca con la que usas en su página web. En Ampache abre *Preferencias → Cuenta*, pon una *contraseña de Subsonic* (o copia tu *clave API*), guarda y escribe esa en Trackhop como contraseña. El nombre de usuario no cambia.

**Plex: ¿dónde va una playlist nueva?** Una sincronización que «crea una playlist nueva» hace una playlist de música en el servidor, como las apps de Plex: la encuentras en *Playlists* dentro de Plex.

## Un acceso web no se conecta

Las vías rápidas entran por la página del propio servicio. Si la página recuerda una cuenta antigua (a menudo una con acceso de Google) y el conector sigue sin conectar, usa *⋮ → Empezar de cero* en el conector: cierra la sesión y olvida lo que Trackhop guardaba de ese sitio. Después conecta de nuevo. Tu cuenta en el servicio no se toca. Si aun así no conecta, [avísanos](informar-de-un-problema) desde *Ajustes → Avanzado → Registro*: el informe dice hasta dónde llegó el acceso.

## Las sincronizaciones programadas no se ejecutan

Algunos móviles (Samsung, Xiaomi, Huawei, Oppo) detienen las apps en segundo plano. Abre *Ajustes → Sincronización → ¿No se ejecutan las sincronizaciones programadas? → Abrir ajustes de batería* y excluye Trackhop de la optimización de batería. Una sincronización programada que el sistema interrumpe sigue después por sí sola («paused by the system … will resume» en el registro es normal).

**¿Es estable la sincronización en segundo plano?** Una sincronización programada funciona con la app cerrada y vuelve a activarse al reiniciar el móvil. El momento exacto lo decide Android: puede empezar unos minutos tarde, y más tarde aún con el ahorro de batería. La página *Sincros* muestra cuándo se ejecutó cada una por última vez y cuándo será la próxima. Si quieres horas fijas, de día y de noche, ejecútalas en un ordenador que esté siempre encendido, con [Docker](docker) o [Trackhop Desktop](desktop).

## Una sincronización quiere quitar muchas canciones

Con *Replicar eliminaciones* activado, si fuera a quitar más de 10 canciones y más de una cuarta parte del destino, las eliminaciones quedan en espera, aunque las canciones nuevas se añaden igual: su estado dice *Eliminaciones en espera*. En una sincronización *Bidireccional* bastan dos, si son una cuarta parte de las canciones en común. Toca el estado para abrir la **vista previa**: si el origen perdió de verdad esas canciones, marca *Quitar estas … pistas del destino* (en las canciones que te gustan, *Quitar el «me gusta» a estas … canciones*) y ejecútala desde ahí; si no, el servicio dio una lista incompleta y no hay que quitar nada. Solo una sincronización en un sentido con *El origen se renueva solo* activado quita tantas sin preguntar. Aquí también aparecen los duplicados del destino (la misma canción dos veces, en dos versiones). Si es el propio servicio el que cuenta más canciones de las que dio, la sincronización puede detenerse sin cambiar nada, y lo dice.

Una sincronización en **Guardar cada canción (archivo)** nunca quita nada, así que nunca hay eliminaciones en espera: su destino solo crece.

## No se reconoce un enlace pegado

Usa el enlace para compartir la playlist (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, también los enlaces cortos de Spotify). Los enlaces de álbumes y artistas no son playlists.

## Pausar y detener no actúan al momento

Actúan entre un paso y otro. Mientras dura un paso largo (leer una playlist grande, abrir un reproductor web), la tarjeta indica que se parará al terminar el paso en curso.

[Primeros pasos](primeros-pasos) · [Mantener las playlists sincronizadas](mantener-playlists-sincronizadas) · [Todas las páginas de la guía](./)
