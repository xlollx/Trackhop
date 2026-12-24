---
title: Transférer tes playlists Apple Music vers Spotify
description: Transfère tes playlists et ta bibliothèque Apple Music vers Spotify, ou garde-les synchronisés, avec une application Android gratuite et open source. Aucun Mac ni iPhone n’est nécessaire.
lang: fr
i18n: apple-spotify
faq: transfer
---

# Transférer tes playlists Apple Music vers Spotify

Tu quittes Apple Music, ou tu utilises les deux ? Trackhop transfère tes playlists Apple Music vers Spotify et, si tu
le souhaites, **les garde synchronisées** ensuite. L’application fonctionne sur un téléphone Android : pas besoin de Mac,
d’iPhone ni de service de transfert payant. (La connexion à Apple Music s’effectue via une page web intégrée à l’application,
cette fonction est donc réservée au téléphone : Trackhop Desktop et Docker ne permettent pas d’accéder à Apple Music.)

## Prérequis

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) sur Android 8.0 ou une version ultérieure.
- Ton abonnement Apple Music et un compte Spotify.
  Un compte Spotify gratuit suffit dans l’application Android : celle de GitHub ou de F-Droid telle
  quelle, celle de Google Play ou d’AppGallery en ajoutant [Trackhop Bridge](google-play-version),
  gratuit. Sinon, il te faut ta propre clé Spotify, que Spotify ne donne qu’aux comptes Premium.

## Étape par étape

1. **Connecte Apple Music.** *Comptes → Ajouter un connecteur → Apple Music.* La connexion rapide s’effectue avec ton
   identifiant Apple sur la page officielle d’Apple ; aucune autre configuration n’est nécessaire.
2. **Connecte Spotify**, via la méthode rapide ou avec ta propre clé de développeur gratuite.
3. **Une playlist :** *Syncs → Nouvelle sync*, choisis *Apple Music* comme source, ainsi que la playlist, puis *Spotify*
   comme cible et *Créer une nouvelle playlist*. **Plusieurs à la fois :** *Outils → Transférer plusieurs playlists* transfère
   toute une sélection en une seule opération.
4. **Vérifie l’aperçu**, lance la synchronisation, puis consulte l’écran de **révision** pour les quelques titres qui
   nécessitent un choix.

## Bon à savoir

- La recherche de correspondances utilise le code ISRC de l’enregistrement lorsque les deux services le fournissent : la
  plupart des titres sont donc associés exactement. Les autres le sont d’après leur titre, leurs artistes et leur durée.
- Ta **bibliothèque** (les titres ajoutés à Apple Music qui ne figurent pas dans une playlist) peut aussi servir de source,
  tout comme tes albums enregistrés.
- Si tu laisses la synchronisation programmée, les nouveaux titres que tu ajoutes à Apple Music se retrouveront
  automatiquement sur Spotify.

## Autres transferts possibles

Spotify vers Apple Music fonctionne de la même façon, et tu peux également utiliser YouTube Music, TIDAL, Deezer,
Amazon Music ou ton propre serveur Navidrome, Jellyfin ou Plex : n’importe quelle source vers n’importe quelle cible.

[Premiers pas](premiers-pas) · [Dépannage](troubleshooting) · [Toutes les pages du guide](./)

{% include related-transfers.html %}
