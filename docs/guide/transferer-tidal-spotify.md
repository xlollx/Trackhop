---
title: "Transférer des playlists TIDAL vers Spotify, gratuitement"
description: "Transfère playlists, titres favoris, albums enregistrés et artistes suivis de TIDAL vers Spotify, gratuitement et sans limite de titres, et garde-les synchronisés."
lang: fr
i18n: tidal-to-spotify
faq: transfer
---

# Transférer des playlists TIDAL vers Spotify

Trackhop emmène vers Spotify tes playlists TIDAL, tes titres favoris, tes albums enregistrés et les artistes que tu suis, puis peut **les garder synchronisés**. C’est gratuit et open source, sans compte Trackhop et sans limite de titres.

## Ce qu’il te faut

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) sur Android 8.0 ou version ultérieure (également sur
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), ou [Trackhop Desktop](desktop) /
  le [serveur Docker](docker).
- Ton compte TIDAL et un compte Spotify.
  Un compte Spotify gratuit suffit dans l’application Android : celle de GitHub ou de F-Droid telle
  quelle, celle de Google Play ou d’AppGallery en ajoutant [Trackhop Bridge](trackhop-depuis-google-play),
  gratuit. Sinon, il te faut ta propre clé Spotify, que Spotify ne donne qu’aux comptes Premium.

## Étape par étape

1. **Connecte TIDAL** (*Comptes → Ajouter un connecteur → TIDAL*) : l’app montre chaque étape.
2. **Connecte Spotify**.
3. *Syncs → Nouvelle sync* : choisis *TIDAL* comme source et une playlist (ou *Titres likés*, tes titres favoris), puis *Spotify* comme cible et
   *Créer une nouvelle playlist*. Pour plusieurs playlists à la fois : *Outils → Transférer plusieurs playlists*.
   C’est dans l’application Android ; sur Desktop et Docker, ouvre le service dans *Playlists*, coche
   les playlists, choisis la cible et clique sur *Copy*.
4. Ouvre l’**Aperçu**, lance la synchronisation, puis consulte la **vérification** pour les titres qui nécessitent un choix.

## Bon à savoir

- Avec ta propre clé Spotify, les titres sont cherchés par ISRC, le code de l’enregistrement, que TIDAL fournit : si Spotify a cet enregistrement, c’est bien lui qui est trouvé. La connexion sans clé ne peut pas chercher par ce code ; le titre, l’artiste et la durée décident alors.
- Dans l’autre sens : [Spotify vers TIDAL](transferer-spotify-tidal).

[Premiers pas](premiers-pas) · [Dépannage](depannage) · [Toutes les pages du guide](./)

{% include related-transfers.html %}
