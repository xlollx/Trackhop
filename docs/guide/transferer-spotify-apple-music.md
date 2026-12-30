---
title: Transférer des playlists Spotify vers Apple Music
description: Transfère gratuitement tes playlists Spotify et tes titres likés vers Apple Music et garde-les synchronisés avec une application Android open source. Sans compte, sans limite et sans Mac.
lang: fr
i18n: spotify-apple
faq: transfer
---

# Transférer des playlists Spotify vers Apple Music

Tu passes à Apple Music ou tu utilises les deux ? Trackhop copie tes playlists Spotify et tes
titres likés vers Apple Music et, si tu le souhaites, **les garde synchronisés** par la suite.
L’application fonctionne sur un téléphone Android : elle est gratuite, open source, sans compte
Trackhop et sans limite du nombre de titres.

## Ce qu’il te faut

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) sous Android 8.0 ou version
  ultérieure (également sur [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)).
- Un abonnement Apple Music et un compte Spotify.
  Un compte Spotify gratuit suffit dans l’application Android : celle de GitHub ou de F-Droid telle
  quelle, celle de Google Play ou d’AppGallery en ajoutant [Trackhop Bridge](google-play-version),
  gratuit. Sinon, il te faut ta propre clé Spotify, que Spotify ne donne qu’aux comptes Premium.
  Avec ta propre clé, Spotify ne montre à Trackhop que les playlists que tu as créées ou auxquelles tu collabores.

## Étape par étape

1. **Connecte Spotify** (*Comptes → Ajouter un connecteur → Spotify*).
2. **Connecte Apple Music** : connecte-toi avec ton identifiant Apple sur la page officielle
   d’Apple, dans l’application.
3. **Une playlist :** *Syncs → Nouvelle sync*, source *Spotify* et la playlist (ou *Titres likés*),
   cible *Apple Music* et *Créer une nouvelle playlist*. **Plusieurs à la fois :** *Outils →
   Transférer plusieurs playlists*.
4. **Vérifie l’aperçu**, lance la synchronisation, puis consulte la **vérification** pour les
   quelques titres qui demandent un choix.

## Bon à savoir

- Les titres sont associés grâce au code ISRC de l’enregistrement lorsqu’il est disponible sur Apple
  Music, puis par titre, artiste et durée. Une correspondance incertaine peut aussi être ajoutée :
  elle figure ensuite dans la vérification, comme les titres introuvables, avec des suggestions.
- Avec la connexion via l’identifiant Apple, une synchronisation vers Apple Music supprime également
  les titres retirés de la playlist Spotify. Avec un jeton de développeur, ce n’est pas possible :
  l’API d’Apple permet aux applications d’ajouter des titres à une playlist, mais pas d’en supprimer.
  La synchronisation ajoute donc les nouveaux titres et le signale dans son rapport lorsqu’un titre
  a été retiré.
- Sur un ordinateur, [Trackhop Desktop](desktop) et [Docker](docker) se connectent à Apple Music [avec un navigateur](desktop#sign-in-with-the-browser), en aperçu.

[Premiers pas](premiers-pas) · [D’Apple Music vers Spotify](transferer-apple-music-spotify) · [Toutes les pages du guide](./)

{% include related-transfers.html %}
