---
title: Une alternative gratuite et open source à Soundiiz
description: "Une alternative gratuite et open source à Soundiiz, sans limite de titres. Trackhop transfère vos playlists entre Spotify, Apple Music et YouTube Music et les maintient synchronisées."
lang: fr
i18n: soundiiz
---

# Une alternative gratuite et open source à Soundiiz

[Soundiiz](https://soundiiz.com) est un service web pour transférer des playlists entre
services de musique. Trackhop effectue le même transfert et est conçu pour ce
qui vient ensuite : **conserver des playlists identiques au fil du temps**, à la fréquence choisie,
sans compte, sans abonnement et sans limite de titres ou de playlists. Il fonctionne sur votre
propre téléphone ou ordinateur : vos comptes de musique ne sont donc jamais confiés à un tiers.

## Comparaison directe

| | Trackhop | Soundiiz |
|---|---|---|
| Prix | Gratuit, toutes les fonctionnalités incluses | Offre gratuite limitée ; davantage dans les offres payantes |
| Transfert de playlists | Toutes en même temps ou une par une, sans limite de titres | Offre gratuite : une playlist à la fois, avec un nombre limité de titres sélectionnables ; les transferts par lot sont payants |
| Synchronisation des playlists | À chaque synchronisation, à la fréquence choisie (de toutes les heures à toutes les semaines), les ajouts et, si vous le souhaitez, les retraits | Une synchronisation dans l’offre gratuite ; davantage dans les offres payantes |
| Compte | Aucun | Un compte Soundiiz |
| Où il fonctionne | Sur votre téléphone Android, votre ordinateur ([Windows, macOS, Linux](desktop)) ou votre propre serveur ([Docker](docker)) | Dans le navigateur, ou dans ses apps pour iPhone et Android |
| Qui détient vos identifiants de connexion | Uniquement votre appareil, sous forme chiffrée | Vous donnez au service l’accès à chaque compte de musique |
| Votre propre serveur de musique | Navidrome et autres serveurs Subsonic, Jellyfin, Plex | Aussi dans sa liste : Navidrome et autres serveurs Subsonic, Jellyfin, Emby, Plex |
| Code source | Ouvert (AGPL-3.0) | Ses pages n’en parlent pas |

{% include rival-facts.html of="soundiiz" %}

## Quand Soundiiz est le meilleur choix

- Un **transfert ponctuel depuis un navigateur**, sans rien installer.
- Un service auquel Trackhop ne se connecte pas, comme Beatport ou Pandora.

## Quand Trackhop convient mieux

- Vous utilisez **deux services au quotidien** (Spotify à la maison, YouTube Music en voiture, un
  serveur Navidrome pour vos propres fichiers) et voulez retrouver les mêmes playlists partout,
  mises à jour automatiquement.
- Vous avez **des playlists volumineuses** ou de nombreuses playlists, et vous ne voulez pas les
  transférer par petits bouts.
- Vous préférez **ne pas confier vos comptes de musique à un service en ligne**.
- Vous voulez **sauvegarder** vos playlists sous forme de fichiers, à la fréquence de votre choix.

## Passer à Trackhop

1. Installez [Trackhop](premiers-pas) sur Android, ou [Trackhop Desktop](desktop) sur un ordinateur.
2. Connectez les deux services dans **Comptes**.
3. **Syncs → Nouvelle sync** : choisissez la playlist source et la cible, puis la fréquence de
   synchronisation. Pour toute une bibliothèque en une fois : **Outils → Transférer plusieurs playlists**.
   C’est dans l’application Android ; sur Desktop et Docker, ouvrez le service dans **Playlists**, cochez
   les playlists, choisissez la cible et cliquez sur **Copier**.
4. Consultez l’écran de **vérification** pour les quelques titres introuvables sur le service cible :
   Trackhop propose des remplacements. Les correspondances incertaines qu’il a ajoutées y figurent aussi, à vérifier.

Guides pas à pas : [De Spotify à YouTube Music](transferer-spotify-youtube-music) ·
[D’Apple Music à Spotify](transferer-apple-music-spotify) · [De Spotify à TIDAL](transferer-spotify-tidal) ·
[De Spotify vers Navidrome, Jellyfin ou Plex](playlists-spotify-sur-navidrome-jellyfin-plex).

## Questions

**Trackhop est-il vraiment gratuit ?** Oui : c’est un logiciel libre sous licence AGPL-3.0, sans
formule payante ni fonctionnalité payante. Aucune version n’affiche de publicité.

**Est-ce que ça fonctionne sur iPhone ?** {% include iphone-app.html no="Il n’existe pas d’application pour iPhone." %} Sur un
ordinateur, [Trackhop Desktop](desktop) reprend les fonctions de l’application mobile ; sur un serveur domestique, [Docker](docker) exécute vos
synchronisations en continu et sa page peut être ajoutée à l’écran d’accueil d’un iPhone.
Sur Desktop et Docker, Spotify demande votre propre clé, qu’il ne donne qu’aux comptes Premium.
Apple Music et Amazon Music y sont en aperçu, [avec un navigateur](desktop#sign-in-with-the-browser) ; sur Linux et dans Docker, Amazon Music ne fonctionne qu’après acceptation d’un avertissement.

{% include iphone-alpha.html %}

**Puis-je continuer à utiliser Soundiiz en parallèle ?** Bien sûr : Trackhop travaille directement
sur les playlists, peu importe comment elles ont été transférées.

[Toutes les pages du guide](./) · [Une alternative à TuneMyMusic](alternative-gratuite-tunemymusic)
