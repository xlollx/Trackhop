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
- Une clé de développeur TIDAL gratuite : l’app ouvre la bonne page et montre chaque étape.

## Étape par étape

1. **Connecte TIDAL** (*Comptes → Ajouter un connecteur → TIDAL*) : l’app montre chaque étape.
2. **Connecte Spotify**.
3. *Syncs → Nouvelle sync* : *TIDAL* et une playlist comme source, *Spotify* et *Créer une nouvelle playlist* comme cible. Pour tes titres favoris, choisis *Titres likés* des deux côtés ; les albums enregistrés et les artistes suivis ont chacun leur sync.
4. Ouvre l’**Aperçu** et lance la sync. Pour ce que Spotify n’a pas, touche l’état sur la carte de la sync, par
   exemple *Introuvables : 3* ; sur Desktop et Docker, la carte a un lien *Vérifier*.

**Plusieurs playlists à la fois** : dans l’app Android, *Outils → Transférer plusieurs playlists*. Sur Desktop et Docker, ouvre TIDAL dans *Playlists*, coche les playlists, choisis Spotify dans *Copier les playlists cochées vers*, coche *Les garder synchronisées (chaque jour)* si tu veux qu’elle continue, puis clique sur *Copier* : la copie démarre tout de suite, sans aperçu.

## Bon à savoir

- Avec ta propre clé Spotify, les titres sont cherchés par ISRC, le code de l’enregistrement, que TIDAL fournit : si Spotify a cet enregistrement, c’est bien lui qui est trouvé. La connexion sans clé ne peut pas chercher par ce code ; le titre, l’artiste et la durée décident alors.
- Dans l’autre sens : [Spotify vers TIDAL](transferer-spotify-tidal).

[Premiers pas](premiers-pas) · [Dépannage](depannage) · [Toutes les pages du guide](./)

{% include related-transfers.html %}
