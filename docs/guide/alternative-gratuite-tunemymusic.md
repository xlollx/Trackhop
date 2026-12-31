---
title: Une alternative gratuite et open source à TuneMyMusic
description: "Gratuit et open source, sans limite de titres : Trackhop transfère les playlists entre Spotify, Apple Music et YouTube Music, puis les maintient synchronisées automatiquement."
lang: fr
i18n: tunemymusic
---

# Une alternative gratuite et open source à TuneMyMusic

[TuneMyMusic](https://www.tunemymusic.com) est un service web pour transférer des playlists
d’un service de musique à un autre. Trackhop effectue le même transfert, puis va plus loin : il
**maintient les playlists synchronisées** automatiquement, gratuitement, sans compte ni limite de
titres. Il fonctionne sur votre propre téléphone ou ordinateur, ce qui vous permet de garder le
contrôle de vos comptes musicaux.

## Comparaison

| | Trackhop | TuneMyMusic |
|---|---|---|
| Prix | Gratuit, tout est inclus | Essai gratuit, avec une limite de titres gratuits ; transferts illimités avec Premium |
| Synchronisation des playlists | À chaque sync, selon la fréquence choisie (d’une fois par heure à une fois par semaine) : ajouts et, si vous le souhaitez, retraits | Synchronisation automatique avec Premium |
| Compte | Aucun | Vos services musicaux, via son site web |
| Où il fonctionne | Sur votre téléphone Android, votre ordinateur ([Windows, macOS, Linux](desktop)) ou votre propre serveur ([Docker](docker)) | Dans le navigateur |
| Qui conserve vos identifiants musicaux | Uniquement votre appareil, où ils sont chiffrés | Vous donnez au service l’accès à chaque compte de musique |
| Votre propre serveur musical | Navidrome et autres serveurs Subsonic, Jellyfin, Plex | Ne figure pas parmi les services proposés |
| Code source | Ouvert (AGPL-3.0) | Ses pages n’en parlent pas |

{% include rival-facts.html of="tunemymusic" %}

## Quand TuneMyMusic est préférable

- Un **transfert rapide depuis un navigateur**, sans rien installer.
- Un service auquel Trackhop ne se connecte pas, comme KKBOX ou Pandora.

## Quand Trackhop est préférable

- Vous **avez changé de service tout en conservant l’ancien**, ou vous en utilisez deux à la fois,
  et vous voulez retrouver les mêmes playlists sur les deux, mises à jour automatiquement.
- Vous avez **de grandes playlists** ou toute une bibliothèque à transférer, sans limite ni abonnement.
- Vous préférez **ne pas confier vos comptes musicaux à un service en ligne**.
- Vous voulez **Navidrome, Jellyfin ou Plex** : votre propre musique, dans les mêmes playlists que
  votre service de streaming.

## Passer à Trackhop

1. Installez [Trackhop](premiers-pas) sur Android, ou [Trackhop Desktop](desktop) sur un ordinateur.
2. Connectez les deux services dans **Comptes**.
3. **Syncs → Nouvelle sync** : choisissez la playlist source et la cible, puis la fréquence d’exécution.
   Pour plusieurs playlists à la fois : **Outils → Transférer plusieurs playlists**. C’est dans
   l’application Android ; sur Desktop et Docker, ouvrez le service dans **Playlists**, cochez les
   playlists, choisissez la cible et cliquez sur **Copier**.
4. Consultez l’écran de **vérification** pour les quelques titres que le service cible ne propose
   pas : Trackhop suggère des remplacements. Les correspondances incertaines qu’il a ajoutées y figurent aussi, à vérifier.

Guides pas à pas : [De Spotify à YouTube Music](transferer-spotify-youtube-music) ·
[D’Apple Music à Spotify](transferer-apple-music-spotify) · [De Spotify à TIDAL](transferer-spotify-tidal) ·
[De Spotify à Navidrome, Jellyfin ou Plex](playlists-spotify-sur-navidrome-jellyfin-plex).

## Questions

**Trackhop est-il vraiment gratuit ?** Oui : c’est un logiciel libre sous licence AGPL-3.0, sans
formule payante ni limite de titres. Aucune version n’affiche de publicités.

**Fonctionne-t-il sur iPhone ?** {% include iphone-app.html no="Il n’existe pas d’application iPhone." %} Sur un ordinateur,
[Trackhop Desktop](desktop) reprend les fonctions de l’application pour téléphone ; sur un serveur domestique, [Docker](docker) exécute vos syncs en continu
et sa page peut être ajoutée à l’écran d’accueil d’un iPhone.
Sur Desktop et Docker, Spotify demande votre propre clé, qu’il ne donne qu’aux comptes Premium.
Apple Music et Amazon Music y sont en aperçu, [avec un navigateur](desktop#sign-in-with-the-browser) ; sur Linux et dans Docker, Amazon Music ne fonctionne qu’après acceptation d’un avertissement.

{% include iphone-alpha.html %}

**Transfère-t-il aussi les titres likés et les albums ?** Les titres likés, les albums enregistrés
et les artistes suivis peuvent être la source d’une sync, tout comme les playlists.

[Toutes les pages du guide](./) · [Une alternative à Soundiiz](alternative-gratuite-soundiiz)
