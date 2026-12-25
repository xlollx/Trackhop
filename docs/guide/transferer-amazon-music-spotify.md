---
title: "Transférer Amazon Music vers Spotify, gratuitement"
description: "Transfère tes playlists Amazon Music vers Spotify, ou l’inverse, gratuitement et sans limite, et garde-les synchronisées avec une app Android open source."
lang: fr
i18n: amazon-music-to-spotify
faq: transfer
---

# Transférer des playlists Amazon Music vers Spotify

Amazon Music n’offre aux autres apps aucun moyen public de lire tes playlists ; la plupart des services de transfert l’ignorent donc, ou le font payer. Trackhop se connecte à Amazon Music sur la page d’Amazon et copie tes playlists vers Spotify, ou l’inverse, et peut **les garder synchronisées**. Gratuit et open source, sur Android.

## Ce qu’il te faut

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) depuis GitHub ou [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), sur Android 8.0 ou plus récent. Avec la version de Google Play ou d’AppGallery, il faut aussi l’app gratuite [Trackhop Bridge](trackhop-depuis-google-play).
- Ton compte Amazon Music (Prime ou Unlimited) et un compte Spotify.

## Étape par étape

1. **Connecte Amazon Music** (*Comptes → Ajouter un connecteur → Amazon Music*) sur la page d’Amazon.
2. **Connecte Spotify**.
3. *Syncs → Nouvelle sync* : *Amazon Music* et la playlist comme source, *Spotify* et *Créer une nouvelle playlist* comme cible (ou l’inverse). Pour plusieurs playlists à la fois : *Outils → Transférer plusieurs playlists*.
4. Regarde l’**aperçu**, lance la sync, puis ouvre la **vérification** (touche l’état sur la carte de la sync,
   par exemple *Introuvables : 3*) pour ce qui demande un choix.

## Bon à savoir

- Trackhop atteint Amazon Music par l’interface de son lecteur web, qui n’est pas officielle : ça marche aujourd’hui, et une mise à jour peut être nécessaire quand Amazon change son lecteur.
- C’est réservé au téléphone : [Trackhop Desktop](desktop) et [Docker](docker) ne se connectent pas à Amazon Music.
- Amazon Music ne donne pas l’ISRC (le code de l’enregistrement) ; le titre, l’artiste et la durée comptent donc avant tout. Une correspondance incertaine peut être ajoutée, et elle figure ensuite dans la vérification.
- Vers Amazon Music, les titres likés, les albums enregistrés et les artistes suivis passent aussi : voir [Spotify vers Amazon Music](transferer-spotify-amazon-music).

[Premiers pas](premiers-pas) · [Dépannage](depannage) · [Toutes les pages du guide](./)

{% include related-transfers.html %}
