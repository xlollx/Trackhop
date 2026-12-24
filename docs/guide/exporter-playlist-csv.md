---
title: "Exporter une playlist Spotify ou YouTube Music en CSV ou M3U"
description: "Enregistre des playlists Spotify, YouTube Music, Apple Music, TIDAL ou Deezer en CSV, M3U, XSPF ou JSON, et sauvegarde-les toutes à heures fixes. Gratuit, open source."
lang: fr
i18n: export-playlist-csv
---

# Exporter une playlist en CSV ou M3U

Trackhop enregistre une playlist de n’importe quel service connecté dans un fichier qui reste à toi : **CSV** pour un tableur, **M3U** ou **XSPF** pour un lecteur de musique, **JSON** pour des scripts. Il sauvegarde aussi **toutes** tes playlists d’un coup, à la demande ou à heures fixes, pour qu’un compte supprimé ne les emporte pas.

## Exporter une playlist

1. Connecte le service (*Comptes → Ajouter un connecteur*) : Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Amazon Music, Navidrome, Jellyfin, Plex…
2. *Outils → Exporter une playlist* : choisis la playlist et le format, puis enregistre le fichier où tu veux (stockage du téléphone, Drive, Nextcloud…).

Les podcasts que tu suis s’exportent aussi, en **OPML**, le format d’AntennaPod, Pocket Casts et Podcast Addict. Un fichier OPML s’importe comme une playlist, et une sync vers les podcasts suivis de Spotify ou Deezer les y ajoute.

## Tout sauvegarder

*Outils → Sauvegarde et restauration → Sauvegarder toutes les playlists maintenant* enregistre chaque playlist et les titres likés de chaque service connecté dans des fichiers datés, en gardant les dernières versions de chacune. Choisis un dossier et une fréquence, et ça se fait tout seul, avec les fichiers copiés dans un dossier hors de l’app.

La même page enregistre toute ta configuration de Trackhop (syncs, réglages, correspondances que tu as choisies) dans un seul fichier `.trackhop`, à restaurer sur un nouveau téléphone ou dans [Trackhop Desktop](desktop).

## Et le retour {#and-back-in}

Un fichier CSV, M3U, XSPF, JSPF, WPL/ZPL, XML d’iTunes, XML de rekordbox, JSON ou une simple liste de texte peut aussi être la **source** d’une sync : *Outils → Playlists de fichiers → Importer un fichier*, puis synchronise-le avec n’importe quel service. C’est ainsi qu’on sort une playlist d’un service que Trackhop n’atteint pas, ou qu’on en restaure une depuis une sauvegarde.

- Les exports personnels sont reconnus à leur contenu, quel que soit le nom du fichier : le CSV de **Shazam**, un CSV d’**Exportify** (titre, artistes, album, durée et ISRC sont gardés) et **JSPF**, le format de ListenBrainz.
- Un fichier de n’importe quelle taille convient : une grosse bibliothèque est lue morceau par morceau, puis affiche ses playlists à cocher. Un fichier tronqué est refusé, jamais lu à moitié.
- Après l’import, *Envoyer vers un service* fait de la liste la source d’une nouvelle sync.
- Les fichiers M3U, PLS et texte n’ont souvent qu’un nom par titre. « Artiste - Titre » est lu tel quel ; si ton fichier est fait autrement, choisis dans *Noms des titres dans les fichiers* (menu ⋮) ou écris ton propre modèle : la syntaxe, avec des exemples, est dans le [guide en anglais](export-playlist-csv#and-back-in).

[Premiers pas](premiers-pas) · [Dépannage](depannage) · [Toutes les pages du guide](./)
