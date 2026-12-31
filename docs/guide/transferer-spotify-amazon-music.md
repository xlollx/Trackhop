---
title: Transférer Spotify vers Amazon Music gratuitement
description: Transfère playlists, titres likés, albums et artistes suivis de Spotify vers Amazon Music, gratuitement et sans limite de titres. Application Android open source.
lang: fr
i18n: spotify-amazon
faq: transfer
questions:
  - q: "Les titres likés de Spotify peuvent-ils aller dans les titres likés d’Amazon Music ?"
    a: "Oui, depuis Trackhop 2.4.6. Choisis les Titres likés de Spotify comme source et, sur Amazon Music, la playlist avec le cœur comme cible. Les titres sont likés un par un, donc une longue liste prend un moment."
  - q: "Les albums enregistrés et les artistes suivis passent-ils aussi vers Amazon Music ?"
    a: "Oui, chacun avec sa propre sync : Albums enregistrés vers Albums enregistrés, Artistes suivis vers Artistes suivis. Ce qu’Amazon Music n’a pas est listé après le passage."
  - q: "Est-ce que ça marche avec le Trackhop de Google Play, ou sur un ordinateur ?"
    a: "Le Trackhop de Google Play ou d’AppGallery n’a pas Amazon Music à lui seul : il lui faut l’application séparée Trackhop Bridge, à partir de la 1.11.0 pour les albums et les artistes et de la 1.15.6 pour les titres likés. Sur Desktop et Docker, Amazon Music est en aperçu, avec un navigateur ; sur Linux et dans Docker, il ne fonctionne qu’après acceptation d’un avertissement."
---

# De Spotify vers Amazon Music : playlists, titres likés, albums et artistes

Trackhop copie tes playlists Spotify vers Amazon Music et, depuis la version 2.4.6, met tes **titres likés** parmi les titres likés d’Amazon Music,
pas seulement dans une playlist. Les **albums enregistrés** et les **artistes suivis** passent aussi. C’est gratuit et open source, sans limite de
titres, et les deux services peuvent rester synchronisés.

## Avant de commencer

Amazon n’a pas d’interface ouverte pour les applications de ce genre. Trackhop te connecte sur la page d’Amazon, puis utilise l’**interface du
lecteur web**. Ce n’est pas une voie officielle : elle fonctionne aujourd’hui, et elle peut s’arrêter quand Amazon change son lecteur. L’application
te le dit avant la première connexion.

| Version | Amazon Music |
|---|---|
| Android, depuis [GitHub](https://github.com/xlollx/Trackhop/releases/latest) ou [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Intégré. Titres likés à partir de la 2.4.6 ; F-Droid publie les nouvelles versions plus tard, regarde donc laquelle s’y trouve |
| Android, depuis Google Play ou AppGallery | Pas dans l’application elle-même : seulement avec [Trackhop Bridge](google-play-version), une application à part, à partir de la 1.11.0 pour les albums et les artistes et de la 1.15.6 pour les titres likés |
| Desktop et Docker | En aperçu, [avec un navigateur](desktop#sign-in-with-the-browser) ; sur Linux et dans Docker, seulement après acceptation d’un avertissement |

Il te faut aussi ton compte Spotify et un compte Amazon Music (Prime ou Unlimited). Amazon a laissé quelques comptes, en Europe, sur son ancien
lecteur : avec ceux-là, les albums enregistrés et les artistes suivis ne fonctionnent pas.

## Transférer tes playlists Spotify vers Amazon Music

1. **Connecte Spotify**, puis **Amazon Music** : *Comptes → Ajouter un connecteur*. Pour Amazon, choisis la boutique à laquelle ton compte appartient
   et connecte-toi sur la page d’Amazon.
2. *Outils → Transférer plusieurs playlists* : Spotify d’un côté, Amazon Music de l’autre. Coche les playlists et, si tu les veux, *Albums
   enregistrés* et *Artistes suivis*.
3. Lance le transfert, puis ouvre la **vérification** (touche l’état sur la carte de la sync, par exemple
   *Introuvables : 3*) : tu y trouves, avec des suggestions, ce qu’Amazon Music n’a pas et ce dont Trackhop
   n’était pas sûr.

## Transférer tes titres likés

Les titres likés ont une sync à eux :

1. *Syncs → Nouvelle sync*, avec *Spotify* et *Titres likés* comme source.
2. Comme cible, choisis *Amazon Music* et la playlist **avec le cœur**, en haut de la liste. Son nom est dans la langue de ton compte.
3. Regarde l’**aperçu** et lance la sync.

Amazon accepte les likes un par un, à peu près une demi-seconde chacun : mille titres prennent environ huit minutes, en arrière-plan. Si Amazon demande
de ralentir, Trackhop s’arrête là, et le passage suivant continue avec le reste. Si tu préfères une playlist normale, choisis plutôt *Créer une nouvelle
playlist* comme cible.

## Garder Spotify et Amazon Music synchronisés

Donne une planification à l’une de ces syncs (toutes les heures, toutes les 6 heures, chaque jour ou chaque semaine), et ce que tu ajoutes sur Spotify
arrive tout seul sur Amazon Music.

- **Refléter les retraits** suit aussi ce que tu retires sur Spotify. Attention avec les titres likés : cela enlève le like de **tous** les titres
  d’Amazon Music que tu n’as pas likés sur Spotify. Laisse-le désactivé si tu avais déjà des likes là-bas.
- Les titres sont associés par nom, artiste et durée. Quand Trackhop n’est pas sûr, il te demande dans *Vérifier* et retient la réponse.

## Dans l’autre sens : d’Amazon Music vers Spotify

Tout cela marche aussi d’Amazon Music vers Spotify : voir [Amazon Music vers Spotify](transferer-amazon-music-spotify).

[Transférer des playlists entre tous les services](transferer-playlists) · [Spotify vers TIDAL](transferer-spotify-tidal) · [Spotify vers YouTube Music](transferer-spotify-youtube-music) · [Premiers pas](premiers-pas) · [Toutes les pages du guide](./)
