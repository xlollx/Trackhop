---
bridge: false
title: "Spotify y más en la versión de Google Play, en 3 pasos"
description: "¿Trackhop de Google Play no entra en Spotify, YouTube Music o Amazon Music? Añade la app gratuita Trackhop Bridge, o pásate a la versión de GitHub."
lang: es
i18n: google-play-version
---

# Spotify y más en la versión de Google Play, en tres pasos

Trackhop de Google Play usa solo las interfaces oficiales de los servicios. Algunas piden cosas que una persona normal no tiene: Spotify quiere una app de desarrollador propia, YouTube Music una clave de Google Cloud, y Amazon Music no tiene ninguna interfaz abierta. La app gratuita **Trackhop Bridge** añade el acceso rápido para todos: entras en la página del propio servicio, como en un navegador, y nada más.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Descargar Trackhop Bridge</a></p>

## Antes de empezar

El acceso rápido usa las mismas interfaces web que los reproductores de los servicios, no sus API oficiales. Eso va contra las condiciones de uso de esos servicios, puede dejar de funcionar cuando un servicio cambie algo y, en el peor de los casos, un servicio podría limitar la cuenta con la que entras. La contraseña solo la escribes en la página del servicio y nunca se guarda. Más detalles: [Connector plugins](/plugin-interface) (en inglés).

## 1. Descarga

Abre esta página en el móvil y toca **Descargar Trackhop Bridge**. En la página que se abre, toca el archivo cuyo nombre termina en `.apk` (en *Assets*). Tu navegador puede decir que el archivo podría ser dañino: es el aviso que sale con cualquier app de fuera de Google Play. Bridge es de código abierto: el código está en [GitHub](https://github.com/xlollx/Trackhop-Bridge).

## 2. Permite la instalación, una sola vez

Abre el archivo descargado. Android pregunta si tu navegador puede instalar apps: toca **Ajustes**, permite las instalaciones de esa fuente, vuelve atrás y toca **Instalar**. Solo se hace una vez; después puedes volver a apagar el interruptor.

## 3. Ábrela y entra

Abre **Trackhop Bridge** y toca el servicio, por ejemplo **Spotify**. Lee el aviso, entra en la página de Spotify y listo: de vuelta en Trackhop, *Cuentas › Añadir conector* ya muestra Spotify con el acceso rápido. Bridge te avisa cuando sale una versión nueva.

## O bien: una sola app con todo dentro

El [APK de Trackhop de GitHub](https://github.com/xlollx/Trackhop/releases/latest) (y la versión de [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)) ya trae estos accesos, así que no hace falta Bridge, y la versión de GitHub instala sus actualizaciones con un toque. Antes de desinstalar la versión de Google Play, guarda una copia de seguridad (*Ajustes › Copia de seguridad y restauración*) y conserva el archivo fuera de la app: al desinstalar se borran sus datos. Después desinstala, instala esta versión y restaura la copia, paso a paso en [Switching between builds](versions#switching-between-builds) (en inglés).

[Primeros pasos](primeros-pasos) · [Solución de problemas](solucion-de-problemas) · [Todas las páginas de la guía](./)
