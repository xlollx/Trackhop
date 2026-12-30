---
title: Playlists Spotify sur Navidrome, Jellyfin ou Plex
description: Recrée tes playlists Spotify sur Navidrome, Jellyfin ou Plex avec les fichiers que tu as déjà, garde-les synchronisées et vois quels titres manquent. Gratuit.
lang: fr
i18n: spotify-server
faq: transfer
questions:
  - q: "Trackhop télécharge-t-il les titres de Spotify ?"
    a: "Non. Il crée la playlist sur ton serveur à partir des fichiers de musique qui s’y trouvent déjà. Les titres que tu n’as pas sont listés, et tu décides quoi en faire."
  - q: "Faut-il installer un plugin sur Navidrome, Jellyfin ou Plex ?"
    a: "Non. Trackhop se connecte au serveur comme n’importe quelle application, avec son adresse et tes identifiants. Il peut tourner sur ton téléphone, sur un ordinateur ou à côté du serveur avec Docker."
  - q: "Que se passe-t-il quand j’ajoute un album manquant à ma bibliothèque ?"
    a: "Une fois que le serveur l’a analysé, la sync retrouve les titres et les ajoute à la playlist. Un passage planifié peut sauter une playlist Spotify qui n’a pas changé, donc cela peut prendre à peu près un jour : lance la sync à la main pour les avoir tout de suite. Sur les serveurs Subsonic autres que Navidrome, utilise le bouton qui réessaie les titres introuvables."
---

# Playlists Spotify sur Navidrome, Jellyfin ou Plex

Tu découvres de la musique sur Spotify et tu écoutes tes propres fichiers. Trackhop lit une playlist Spotify, cherche chaque titre **dans ta
bibliothèque** et crée la même playlist sur ton serveur. Les titres que tu ajoutes ensuite sur Spotify arrivent aussi sur le serveur ; ceux que
tu retires, seulement si tu le demandes.

Ça marche avec **Navidrome** et d’autres serveurs Subsonic (Gonic, Airsonic, Ampache), avec **Jellyfin**, **Plex** et Emby (aperçu). C’est
gratuit et open source, et l’application figure sur la [page des applications de Navidrome](https://www.navidrome.org/apps/).

**Trackhop ne télécharge pas de musique.** Les titres que tu n’as pas sont listés, jamais remplacés par autre chose.

## Ce qu’il te faut

- L’adresse de ton serveur et tes identifiants. Il n’y a rien à installer sur le serveur.
- Trackhop, dans une de ces versions. Toutes accèdent à ton serveur de la même façon ; ce qui change, c’est leur manière de lire Spotify :

| Version | Idéale pour | Spotify |
|---|---|---|
| Android, depuis [GitHub](https://github.com/xlollx/Trackhop/releases/latest) ou [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Commencer en quelques minutes | Connexion sur la page de Spotify : sans clé, même avec un compte gratuit |
| [Docker](docker), sur le serveur ou un NAS | Des syncs qui tournent jour et nuit | Ta propre clé Spotify, d’un compte Premium |
| [Desktop](desktop) (Windows, macOS, Linux) | Un ordinateur que tu utilises tous les jours | Ta propre clé Spotify, d’un compte Premium |
| Android, depuis Google Play ou AppGallery | Installer depuis le magasin du téléphone | Avec [Trackhop Bridge](google-play-version), gratuit : connexion sur la page de Spotify, sans clé. Sans lui : ta propre clé Spotify, d’un compte Premium |

Avec ta propre clé, Spotify ne montre à Trackhop que les playlists que tu as créées ou auxquelles tu collabores. Pour les autres, copie d’abord
leurs titres dans une playlist à toi.

La connexion sans clé passe par le lecteur web de Spotify, pas par son interface officielle : elle peut cesser de fonctionner quand Spotify
change ce lecteur.

## Étape par étape

1. **Connecte Spotify** : *Comptes → Ajouter un connecteur → Spotify* (*Services* sur Desktop et Docker).
2. **Connecte ton serveur** :
   - *Navidrome et autres serveurs Subsonic* : adresse, utilisateur et mot de passe. Sur Ampache, utilise le mot de passe Subsonic de tes
     préférences, pas celui du compte.
   - *Jellyfin* : adresse, utilisateur et mot de passe, ou **Quick Connect**, un code que tu approuves sur un appareil déjà connecté.
   - *Plex* : **Se connecter avec Plex** et choisir ton serveur, ou saisir son adresse et son jeton.
3. *Syncs → Nouvelle sync* : Spotify et la playlist comme source, ton serveur comme cible, et *Créer une nouvelle playlist*. Une sync ne fait qu’ajouter des titres.
   Pour que les titres retirés sur Spotify quittent aussi la playlist du serveur, active *Refléter les retraits* (*Copier la dernière version* sur Desktop et Docker).
   Si beaucoup devaient partir d’un coup, la sync attend que tu confirmes dans l’aperçu. Ce n’est pas le cas des playlists que Spotify fait pour toi, comme les
   Découvertes de la semaine : *La source se renouvelle toute seule* s’active aussi, et les anciens titres partent sans rien demander.
4. Regarde l’**aperçu**, puis lance la sync. Les titres sont ajoutés dans l’ordre de la playlist.
5. Pour que la playlist suive, donne une planification à la sync : toutes les heures, toutes les 6 heures, chaque jour ou chaque semaine.

Dans l’application Android, *Outils → Transférer plusieurs playlists* fait tout cela pour plusieurs playlists à la fois. Sur Desktop et Docker,
ouvre Spotify dans *Playlists*, coche-les, choisis la cible et clique sur *Copier*.

## Les titres que tu n’as pas

Après un passage, les titres absents de ta bibliothèque sont dans la liste des **introuvables**. Quand tu en ajoutes un et que le serveur l’a
analysé, la sync le met d’elle-même dans la playlist. Un passage planifié peut sauter une playlist Spotify qui n’a pas changé, donc cela peut
prendre à peu près un jour : lance la sync à la main pour l’avoir tout de suite. Les serveurs Subsonic autres que Navidrome ne signalent pas leurs
analyses à Trackhop : là, utilise le bouton qui réessaie les titres introuvables.

*Outils → [Manque sur mon serveur](missing-on-my-server)* les rassemble depuis toutes tes syncs dans une seule liste, par album. Tu peux
l’enregistrer dans un fichier, ou en faire une liste personnalisée que lit **Lidarr**.

## Les titres likés aussi

*Titres likés* peut être la source d’une sync, comme une playlist. Comme cible, tu peux choisir une nouvelle playlist ou les favoris du serveur :
titres étoilés sur Navidrome, favoris sur Jellyfin, cinq étoiles sur Plex. Sur Navidrome et Jellyfin, les albums enregistrés et les artistes suivis
peuvent aussi être synchronisés.

## Comment un titre est retrouvé dans ta bibliothèque

- Trackhop compare le titre, les artistes, l’album et la durée : une version remasterisée ou un tag écrit autrement est donc en général retrouvé.
  Quand deux fichiers sont proches, il te demande de choisir, une seule fois.
- **Les fichiers avec des tags MusicBrainz** sont reconnus à l’enregistrement lui-même, même si le titre est écrit différemment (« Oxygene, Pt. 4 »
  et « Oxygène (Part IV) »). Ça marche sur Navidrome, Jellyfin 10.9 ou plus récent, Emby et Plex. Les tags faits avec
  [MusicBrainz Picard](https://picard.musicbrainz.org/quick-start/) ou beets conviennent. Pour savoir à quel enregistrement correspond un titre
  Spotify, Trackhop interroge MusicBrainz, sans compte. Il lui faut pour cela le code du titre (ISRC) : ta propre clé Spotify le donne, et avec la
  connexion sans clé Trackhop le cherche dans le catalogue public de Deezer. Un titre sans code est retrouvé par son nom, comme plus haut.
- *Outils → Tags MusicBrainz* liste les titres de ton serveur qui n’ont pas ces tags. Trackhop ne modifie jamais tes fichiers.

## Dans l’autre sens : du serveur vers Spotify

Une playlist créée sur le serveur peut aller vers Spotify ou YouTube Music, pour la partager ou l’emporter. Deux serveurs peuvent aussi se suivre
l’un l’autre, par exemple quand tu passes de Plex à Jellyfin.

[Transférer des playlists entre tous les services](transferer-playlists) · [Premiers pas](premiers-pas) · En anglais : [synchroniser son propre serveur](self-hosted-playlist-sync), [Docker](docker), [sur un NAS](playlist-sync-nas) · [Toutes les pages du guide](./)
