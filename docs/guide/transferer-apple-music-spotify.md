---
title: Transférer vos playlists Apple Music vers Spotify
description: Transférez vos playlists et votre bibliothèque Apple Music vers Spotify, ou gardez-les synchronisés, avec une application Android gratuite et open source. Aucun Mac ni iPhone n’est nécessaire.
lang: fr
i18n: apple-spotify
faq: transfer
---

# Transférer vos playlists Apple Music vers Spotify

Vous quittez Apple Music, ou vous utilisez les deux ? Trackhop transfère vos playlists Apple Music vers Spotify et, si vous
le souhaitez, **les garde synchronisées** ensuite. L’application fonctionne sur un téléphone Android : pas besoin de Mac,
d’iPhone ni de service de transfert payant. (La connexion à Apple Music s’effectue via une page web intégrée à l’application,
cette fonction est donc réservée au téléphone : Trackhop Desktop et Docker ne permettent pas d’accéder à Apple Music.)

## Prérequis

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) sur Android 8.0 ou une version ultérieure.
- Votre abonnement Apple Music et un compte Spotify.
  Un compte Spotify gratuit suffit dans l’application Android : celle de GitHub ou de F-Droid telle
  quelle, celle de Google Play ou d’AppGallery en ajoutant [Trackhop Bridge](google-play-version),
  gratuit. Sinon, il vous faut votre propre clé Spotify, que Spotify ne donne qu’aux comptes Premium.

## Étape par étape

1. **Connectez Apple Music.** *Comptes → Ajouter un connecteur → Apple Music.* La connexion rapide s’effectue avec votre
   identifiant Apple sur la page officielle d’Apple ; aucune autre configuration n’est nécessaire.
2. **Connectez Spotify**, via la méthode rapide ou avec votre propre clé de développeur gratuite.
3. **Une playlist :** *Syncs → Nouvelle sync*, choisissez *Apple Music* comme source, ainsi que la playlist, puis *Spotify*
   comme cible et *Créer une nouvelle playlist*. **Plusieurs à la fois :** *Outils → Transférer plusieurs playlists* transfère
   toute une sélection en une seule opération.
4. **Vérifiez l’aperçu**, lancez la synchronisation, puis consultez l’écran de **révision** pour les quelques titres qui
   nécessitent un choix.

## Bon à savoir

- La recherche de correspondances utilise le code ISRC de l’enregistrement lorsque les deux services le fournissent : la
  plupart des titres sont donc associés exactement. Les autres le sont d’après leur titre, leurs artistes et leur durée.
- Votre **bibliothèque** (les titres ajoutés à Apple Music qui ne figurent pas dans une playlist) peut aussi servir de source,
  tout comme vos albums enregistrés.
- Si vous laissez la synchronisation programmée, les nouveaux titres que vous ajoutez à Apple Music se retrouveront
  automatiquement sur Spotify.

## Autres transferts possibles

Spotify vers Apple Music fonctionne de la même façon, et vous pouvez également utiliser YouTube Music, TIDAL, Deezer,
Amazon Music ou votre propre serveur Navidrome, Jellyfin ou Plex : n’importe quelle source vers n’importe quelle cible.

[Premiers pas](getting-started) · [Dépannage](troubleshooting) · [Toutes les pages du guide](./)

{% include related-transfers.html %}
