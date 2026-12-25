---
title: "Informar de un problema de Trackhop"
description: "Cómo informar de un problema de Trackhop con su registro: qué incluir, cómo exportar el registro sin GitHub y qué hace útil un informe."
lang: es
i18n: reporting-a-problem
---

# Informar de un problema

1. Si puedes, haz que vuelva a pasar, para que el registro esté fresco.
2. *Ajustes → Avanzado → Registro → Informar en GitHub* abre una incidencia nueva en GitHub con el informe ya rellenado. Las incidencias son públicas: léela, quita lo que no quieras mostrar, añade una o dos frases sobre lo que estabas haciendo y envíala.
3. ¿No tienes cuenta de GitHub? *Exportar registro*, en la misma página, guarda el informe y todo el registro en un archivo de texto para adjuntarlo o enviarlo. Con *Ajustes → Avanzado → Mostrar herramientas de desarrollador* activado, *Compartir detalles técnicos* da el informe como texto. Del registro de Trackhop Bridge, si lo usas, entran solo las últimas 600 líneas.

El informe contiene la versión de la app y de Android, los conectores conectados, las sincronizaciones con sus servicios de origen y destino, las últimas ejecuciones con sus cifras y las últimas líneas del registro. Trackhop quita lo que reconoce como privado: tokens y contraseñas, las direcciones de tus servidores, correos, nombres de cuenta y los nombres en las rutas de carpetas. No puede reconocerlo todo, y los nombres de playlists, canciones y artistas se quedan en el informe de la app: léelo antes de publicarlo. (El informe de un servidor Trackhop también quita esos nombres, salvo que pidas incluirlos. Aun así, un nombre de una o dos letras puede quedar: revisa también ese informe.)

Qué hace útil un informe:

- qué esperabas y qué pasó en su lugar;
- la sincronización afectada y la hora a la que se ejecutó (el registro va en orden cronológico);
- si una coincidencia es errónea: la canción de origen, la que se eligió y, si la sabes, la correcta.

Problemas de seguridad: mira [SECURITY.md](https://github.com/xlollx/Trackhop/blob/main/SECURITY.md) (en inglés), no una incidencia pública.

[Primeros pasos](primeros-pasos) · [Solución de problemas](solucion-de-problemas) · [Todas las páginas de la guía](./)
