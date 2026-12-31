---
title: Transférer des playlists Deezer vers Spotify
description: Transfère gratuitement tes playlists Deezer et tes titres favoris vers Spotify, et garde-les synchronisés. Open source, sur Android, Windows, macOS, Linux et Docker.
lang: fr
i18n: deezer-spotify
faq: transfer
---

# Transférer des playlists Deezer vers Spotify

Trackhop copie tes playlists Deezer et tes titres favoris vers Spotify et peut **les garder synchronisés**.
Gratuit et open source, sans compte Trackhop ni limite du nombre de titres.

## Ce qu’il te faut

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) sur Android 8.0 ou version ultérieure (également sur
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), ou [Trackhop Desktop](desktop) /
  le [serveur Docker](docker).
- Ton compte Deezer et un compte Spotify.
  Un compte Spotify gratuit suffit dans l’application Android : celle de GitHub ou de F-Droid telle
  quelle, celle de Google Play ou d’AppGallery en ajoutant [Trackhop Bridge](google-play-version),
  gratuit. Sinon, il te faut ta propre clé Spotify, que Spotify ne donne qu’aux comptes Premium.

## Étape par étape

1. **Connecte Deezer** (*Comptes → Ajouter un connecteur → Deezer*) et connecte-toi sur la page de Deezer. Trackhop n’a pas sa propre application Deezer : la connexion officielle à Deezer n’est donc pas proposée aux nouveaux utilisateurs (la section *Pourquoi Deezer n’est-il pas disponible ?* de l’application l’explique) ; la méthode décrite ici est disponible dans les versions GitHub, F-Droid, Desktop et Docker.
2. **Connecte Spotify**.
3. *Syncs → Nouvelle sync* : *Deezer* et une playlist comme source, *Spotify* et *Créer une nouvelle playlist*
   comme cible. Pour tes titres favoris, choisis *Titres likés* des deux côtés. Les albums enregistrés et les
   artistes suivis ne passent que par l’API officielle de Deezer (voir plus bas), pas avec cette connexion.
4. Ouvre l’**Aperçu** et lance la sync. Pour ce que Spotify n’a pas, touche l’état sur la carte de la sync, par
   exemple *Introuvables : 3* ; sur Desktop et Docker, la carte a un lien *Vérifier*.

**Plusieurs playlists à la fois** : dans l’app Android, *Outils → Transférer plusieurs playlists*. Sur Desktop et Docker, ouvre Deezer dans *Playlists*, coche les playlists, choisis Spotify dans *Copier les playlists cochées vers*, coche *Les garder synchronisées (chaque jour)* si tu veux qu’elle continue, puis clique sur *Copier* : la copie démarre tout de suite, sans aperçu.

## Bon à savoir

- Avec un abonnement Deezer Famille, choisis le profil dont tu veux récupérer les playlists (l’application te le demande après la
  connexion ; ensuite, *Comptes → ⋮ → Profil Deezer*).
- Avec l’API officielle de Deezer (uniquement si tu as déjà un identifiant d’application : Trackhop n’en possède pas et Deezer n’en
  crée plus), les playlists ne contiennent pas de code ISRC ; les titres sont donc associés d’après leur titre,
  l’artiste, l’album et la durée. La connexion rapide lit aussi l’ISRC. Une correspondance incertaine peut être
  ajoutée : elle figure ensuite dans la vérification, pour que tu la contrôles.
- Une playlist Deezer publique peut être synchronisée à partir de son seul lien, sans se connecter à Deezer.
- La même méthode fonctionne vers YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin et
  Plex.

[Premiers pas](premiers-pas) · [Dépannage](troubleshooting) · [Toutes les pages du guide](./)

{% include related-transfers.html %}
