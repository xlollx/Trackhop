---
title: Transférer des playlists Deezer vers Spotify
description: Transférez gratuitement vos playlists Deezer et vos titres favoris vers Spotify, et gardez-les synchronisés. Open source, sur Android, Windows, macOS, Linux et Docker.
lang: fr
i18n: deezer-spotify
faq: transfer
---

# Transférer des playlists Deezer vers Spotify

Trackhop copie vos playlists Deezer et vos titres favoris vers Spotify et peut **les garder synchronisés**.
Gratuit et open source, sans compte Trackhop ni limite du nombre de titres.

## Ce qu’il vous faut

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) sur Android 8.0 ou version ultérieure (également sur
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), ou [Trackhop Desktop](desktop) /
  le [serveur Docker](docker).
- Votre compte Deezer et un compte Spotify.
  Un compte Spotify gratuit suffit dans l’application Android : celle de GitHub ou de F-Droid telle
  quelle, celle de Google Play ou d’AppGallery en ajoutant [Trackhop Bridge](google-play-version),
  gratuit. Sinon, il vous faut votre propre clé Spotify, que Spotify ne donne qu’aux comptes Premium.

## Étape par étape

1. **Connectez Deezer** (*Comptes → Ajouter un connecteur → Deezer*) et connectez-vous sur la page de Deezer. Trackhop n’a pas sa propre application Deezer : la connexion officielle à Deezer n’est donc pas proposée aux nouveaux utilisateurs (la section *Pourquoi Deezer n’est-il pas disponible ?* de l’application l’explique) ; la méthode décrite ici est disponible dans les versions GitHub, F-Droid, Desktop et Docker.
2. **Connectez Spotify**.
3. *Syncs → Nouvelle sync* : choisissez *Deezer* comme source et une playlist (ou *Titres likés*, vos titres favoris), puis *Spotify* comme cible et
   *Créer une nouvelle playlist*. Pour plusieurs playlists à la fois : *Outils → Transférer plusieurs playlists*.
   C’est dans l’application Android ; sur Desktop et Docker, ouvrez le service dans *Playlists*, cochez
   les playlists et cliquez sur *Copy*.
4. Ouvrez l’**Aperçu**, lancez la synchronisation, puis consultez la **vérification** pour les titres qui nécessitent un choix.

## Bon à savoir

- Avec un abonnement Deezer Famille, choisissez le profil dont vous voulez récupérer les playlists (l’application vous le demande après la
  connexion ; ensuite, *Comptes → ⋮ → Profil Deezer*).
- Avec l’API officielle de Deezer (uniquement si vous avez déjà un identifiant d’application : Trackhop n’en possède pas et Deezer n’en
  crée plus), les playlists ne contiennent pas de code ISRC ; les titres sont donc associés d’après leur titre,
  l’artiste, l’album et la durée. La connexion rapide lit aussi l’ISRC. Les correspondances incertaines passent par la
  vérification : elles ne sont jamais ajoutées au hasard.
- Une playlist Deezer publique peut être synchronisée à partir de son seul lien, sans se connecter à Deezer.
- La même méthode fonctionne vers YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin et
  Plex.

[Premiers pas](getting-started) · [Dépannage](troubleshooting) · [Toutes les pages du guide](./)

{% include related-transfers.html %}
