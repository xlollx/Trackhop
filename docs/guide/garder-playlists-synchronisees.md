---
title: "Garder ses playlists synchronisées : comment ça marche"
description: "Comment fonctionne une sync planifiée dans Trackhop : source et cible, fréquence, ce qui est ajouté et ce qui est retiré, et les paires les plus utilisées."
lang: fr
i18n: sync-playlists
---

# Garder ses playlists synchronisées, automatiquement

Copier une playlist une fois, c’est facile ; garder deux copies identiques, c’est la partie pénible. Une **sync** Trackhop retient une playlist source et une cible, et met la cible à jour à la demande ou à heures fixes : les nouveaux titres sont ajoutés et, avec **Refléter les retraits**, les titres supprimés partent aussi.

## Ce que fait une sync

- **Source et cible** : Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy ; les titres likés et les albums enregistrés aussi.
- **Fréquence** : toutes les heures, toutes les 6 heures, chaque jour, chaque semaine le jour de ton choix, ou certains jours. Sur le téléphone, avec [Trackhop Desktop](desktop) (tant que l’ordinateur est allumé) ou sur un [serveur Docker](docker) toujours allumé. Une sync créée sur le téléphone peut être [confiée à ton serveur](phone-and-server). (Ces trois pages sont en anglais.)
- **Prudente par défaut** : l’aperçu montre ce qui changerait avant que quoi que ce soit soit écrit ; les gros retraits attendent ta confirmation, sauf si *La source se renouvelle toute seule* est activé dans la sync ; si elle n’a pas pu tout lire, elle ne retire rien.
- **Quand la source change** : n’ajouter que les nouveaux titres (par défaut), **copier la dernière version** (avec les retraits) ou **garder chaque titre** (une archive : rien n’est jamais retiré, les nouveautés vont à la fin). L’archive est faite pour les playlists qui changent toutes seules, comme Discover Weekly, Release Radar, une daylist ou un classement : pour ces sources, les deux choix sont juste en dessous, et les pages de Desktop et Docker ont les trois mêmes.
- **Un seul service suffit** : source et cible peuvent être deux playlists du même compte (Discover Weekly dans une playlist à toi, sur le même Spotify), et si tu n’as qu’un service, l’app te propose des idées toutes prêtes. Voir [Avec un seul service](premiers-pas#avec-un-seul-service).
- **Ordre** : si tu veux, la cible garde l’ordre de la source, sur Spotify, TIDAL, YouTube Music, Deezer, Jellyfin et Navidrome (pas pour une archive).
- **Bidirectionnelle** : un interrupteur ajoute la sync inverse, et ce que tu ajoutes d’un côté arrive de l’autre ; avec **Les retraits aussi**, ce que tu retires d’un côté part aussi de l’autre. En détail : [two-way playlist sync](two-way-sync) (en anglais).
- **Bien rangée** : mets une étoile à tes syncs préférées, nomme les couleurs, ajoute des étiquettes, puis cherche et filtre avec ([comment](organise-syncs), en anglais). Les [notifications](notification-channels) (en anglais) sur Telegram, ntfy, Discord et d’autres te disent ce qu’une sync a changé.

## Les paires les plus utilisées

- [Spotify vers YouTube Music](transferer-spotify-youtube-music) · [YouTube Music vers Spotify](transferer-youtube-music-spotify)
- [Spotify vers Apple Music](transferer-spotify-apple-music) · [Apple Music vers Spotify](transferer-apple-music-spotify)
- [Spotify vers TIDAL](transferer-spotify-tidal) · [Spotify vers Amazon Music](transferer-spotify-amazon-music)
- [Deezer vers Spotify](transferer-deezer-spotify) · [TIDAL vers Spotify](transferer-tidal-spotify) · [Amazon Music vers Spotify](transferer-amazon-music-spotify)
- [Transférer tes titres likés](transferer-titres-likes)
- [Spotify vers ton Navidrome, Jellyfin ou Plex](playlists-spotify-sur-navidrome-jellyfin-plex)
- En anglais : [Spotify et Qobuz](spotify-qobuz) · [Apple Music et YouTube Music](apple-music-to-youtube-music)

Ce que ça coûte (rien) et ce qu’il faut : [transférer des playlists gratuitement](transferer-playlists). Un souci ? [Dépannage](depannage).

[Premiers pas](premiers-pas) · [Toutes les pages du guide](./)
