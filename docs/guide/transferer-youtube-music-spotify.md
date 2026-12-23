---
title: Transférer des playlists YouTube Music vers Spotify
description: Copiez gratuitement vos playlists YouTube Music et vos titres likés vers Spotify, et gardez-les synchronisés. Open source, sur Android, Windows, macOS, Linux et Docker, sans compte.
lang: fr
i18n: ytm-spotify
faq: transfer
---

# Transférer des playlists YouTube Music vers Spotify

Trackhop transfère vos playlists YouTube Music et vos titres likés vers Spotify et peut ensuite
**les maintenir synchronisés**, manuellement ou selon une planification. Gratuit et open source,
sans compte Trackhop : tout fonctionne sur votre téléphone ou votre ordinateur.

## Ce qu’il vous faut

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) sur Android 8.0 ou une version
  ultérieure (également sur [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), ou
  [Trackhop Desktop](desktop) pour Windows, macOS et Linux, ou le [serveur Docker](docker).
- Votre compte Google pour YouTube Music et un compte Spotify.
  Un compte Spotify gratuit suffit dans l’application Android : celle de GitHub ou de F-Droid telle
  quelle, celle de Google Play ou d’AppGallery en ajoutant [Trackhop Bridge](google-play-version),
  gratuit. Sinon, il vous faut votre propre clé Spotify, que Spotify ne donne qu’aux comptes Premium.

## Étape par étape

1. **Connectez YouTube Music** (*Comptes → Ajouter un connecteur → YouTube Music*) : connectez-vous
   sur la page de Google.
2. **Connectez Spotify**.
3. **Une playlist :** *Syncs → Nouvelle sync*, choisissez *YouTube Music* comme source et la
   playlist (ou *Titres likés*), puis *Spotify* comme cible et *Créer une nouvelle playlist*.
   **Plusieurs à la fois :** *Outils → Transférer plusieurs playlists*.
   C’est dans l’application Android ; sur Desktop et Docker, ouvrez le service dans *Playlists*, cochez
   les playlists et cliquez sur *Copy*.
4. **Aperçu**, lancez la synchronisation, puis consultez l’écran de **vérification** pour repérer
   ce qui est absent de Spotify.

## Bon à savoir

- YouTube Music mélange morceaux et vidéos : le titre d’une vidéo est interprété comme
  « artiste - titre » pour retrouver le morceau sur Spotify, et les correspondances incertaines
  sont placées dans l’écran de vérification au lieu d’être ajoutées.
- Une synchronisation planifiée maintient Spotify à jour au fil des ajouts à la playlist YouTube
  Music ; **Refléter les retraits** tient également compte des suppressions.
- Dans l’autre sens : [Spotify vers YouTube Music](spotify-to-youtube-music).

[Premiers pas](getting-started) · [Dépannage](troubleshooting) · [Toutes les pages du guide](./)

{% include related-transfers.html %}
