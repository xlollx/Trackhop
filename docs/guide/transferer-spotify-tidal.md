---
title: Transférer ses playlists Spotify vers TIDAL gratuitement
description: Transfère playlists, titres likés, albums enregistrés et artistes suivis de Spotify vers TIDAL, gratuitement et sans limite de titres, et garde-les synchronisés.
lang: fr
i18n: spotify-tidal
faq: transfer
questions:
  - q: "Puis-je transférer gratuitement mes playlists Spotify vers TIDAL ?"
    a: "Avec Trackhop, oui : il n’y a ni offre payante ni limite de titres. Il te faut un compte sur les deux services et une clé développeur TIDAL, gratuite, que l’application t’aide à créer."
  - q: "Mes titres likés de Spotify deviennent-ils des favoris sur TIDAL ?"
    a: "Oui, si Titres likés est à la fois la source et la cible : ils vont dans les titres de ta collection TIDAL, pas dans une playlist ordinaire. Les albums enregistrés et les artistes suivis ont aussi leur place dans la collection. Dans l’application Android, Transférer plusieurs playlists choisit ces cibles tout seul, sauf si tu as déjà une sync pour eux vers TIDAL : celle-là garde sa cible."
  - q: "Est-ce que ça marche avec un compte Spotify gratuit ?"
    a: "Dans l’application Android, oui : celle de GitHub ou de F-Droid telle quelle, celle de Google Play ou d’AppGallery en ajoutant l’application gratuite Trackhop Bridge. Desktop et Docker demandent ta propre clé développeur Spotify, que Spotify ne donne qu’aux comptes Premium."
---

# Transférer ses playlists et ses titres likés de Spotify vers TIDAL

Trackhop copie vers TIDAL tes **playlists, titres likés, albums enregistrés et artistes suivis** de Spotify, sans limite de titres.
Tu peux t’arrêter là, ou le laisser tourner selon une planification : tant que tu utilises les deux services, ce que tu ajoutes sur
Spotify continue d’arriver sur TIDAL. C’est gratuit et open source, et il n’y a aucun compte Trackhop à créer.

## Ce qu’il te faut

- Trackhop, dans la version qui te convient (voir le tableau).
- Un compte TIDAL et une **clé développeur TIDAL gratuite**. L’application ouvre la bonne page et montre chaque étape ; tu n’as qu’un code
  à rapporter.
- Un compte Spotify.

| Version | Spotify | TIDAL |
|---|---|---|
| Android, depuis [GitHub](https://github.com/xlollx/Trackhop/releases/latest) ou [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Connexion sur la page de Spotify : sans clé, même avec un compte gratuit | Ta propre clé gratuite |
| Android, depuis Google Play ou AppGallery | Avec [Trackhop Bridge](google-play-version), gratuit : connexion sur la page de Spotify, sans clé. Sans lui : ta propre clé Spotify, d’un compte Premium | Ta propre clé gratuite |
| [Desktop](desktop) (Windows, macOS, Linux) et [Docker](docker) | Ta propre clé Spotify, d’un compte Premium | Ta propre clé gratuite |

Avec ta propre clé, Spotify ne montre à Trackhop que les playlists que tu as créées ou auxquelles tu collabores. Pour les autres, copie d’abord
leurs titres dans une playlist à toi.

La connexion sans clé passe par le lecteur web de Spotify, pas par son interface officielle : elle peut cesser de fonctionner quand
Spotify change ce lecteur. TIDAL passe par son interface officielle dans toutes les versions.

## Tout transférer en une fois

1. **Connecte Spotify** : *Comptes → Ajouter un connecteur → Spotify*.
2. **Connecte TIDAL** et suis les étapes pour la clé. Coche toutes les autorisations (*scopes*) indiquées par l’application : sur une
   nouvelle clé, TIDAL les laisse désactivées, et sans elles il refuse les playlists ou la collection.
3. Ouvre *Outils → Transférer plusieurs playlists*, avec Spotify d’un côté et TIDAL de l’autre. Coche les playlists voulues et, en haut de
   la liste, *Titres likés*, *Albums enregistrés* et *Artistes suivis*.
4. Lance le transfert. Les playlists sont copiées l’une après l’autre, chacune dans une nouvelle playlist TIDAL
   du même nom. Les titres likés, les albums et les artistes vont à leur place dans ta collection TIDAL. Ce qui
   a déjà une sync vers TIDAL se sert de celle-là, avec ses réglages et sa cible : si tes titres likés vont déjà
   dans une playlist ordinaire, ils continuent d’y aller.
5. Ouvre la **vérification** (touche l’état sur la carte de la sync, par exemple *Introuvables : 3*, ou le lien
   *Review* sur Desktop et Docker). Tu y trouves, avec des suggestions, les titres que TIDAL n’a pas et ceux
   dont Trackhop n’était pas sûr. Ton choix est retenu.

*Transférer plusieurs playlists* se trouve dans l’application Android. Sur Desktop et Docker, qui sont en
anglais, ouvre Spotify dans *Playlists*, coche les playlists, choisis TIDAL dans *Copy the ticked playlists to*,
coche *Keep them in sync (daily)* si tu veux qu’elle continue, puis clique sur *Copy* : la copie démarre tout de
suite, sans aperçu. Là, les titres likés, les albums et les artistes demandent une sync chacun : dans *New
sync*, choisis la même entrée des deux côtés (*Liked songs*, *Saved albums* ou *Followed artists*), car le
formulaire propose une nouvelle playlist. Pour une seule playlist aussi, crée une sync : *Nouvelle sync* (*New
sync* sur Desktop et Docker), Spotify comme source, TIDAL comme cible, et une nouvelle playlist. L’**aperçu**
montre ce qui sera ajouté avant que quoi que ce soit ne soit écrit.

## Garder Spotify et TIDAL synchronisés

Chaque transfert reste dans ta liste de syncs : tu peux le relancer ou lui donner une planification, toutes les heures, toutes les 6 heures,
chaque jour ou chaque semaine.

- **Ajout seul** est le réglage par défaut : ce que tu ajoutes sur Spotify est ajouté sur TIDAL.
- **Refléter les retraits** enlève aussi de TIDAL ce que tu retires de Spotify. Une sync qui en retirerait beaucoup d’un coup attend ta
  confirmation, sauf si *La source se renouvelle toute seule* est activé, l’option pour une daylist ou un Blend.
- **Bidirectionnelle** garde deux playlists identiques, quel que soit le côté que tu modifies
  ([comment ça marche](two-way-sync), en anglais).

Une fois ton service choisi, supprime la sync. Les playlists restent telles quelles des deux côtés.

## Comment les titres sont retrouvés sur TIDAL

Chaque enregistrement a un code, l’**ISRC**, et TIDAL permet de chercher avec. Avec ta propre clé Spotify, Spotify donne ce code et le même
enregistrement est retrouvé, si TIDAL l’a. La connexion sans clé ne le donne pas : Trackhop le cherche alors dans le catalogue public de
Deezer, sans compte, et tu peux désactiver cette recherche dans les Réglages. Quand il n’y a pas de code, ce sont le titre, l’artiste et la
durée qui décident, et les titres douteux vont dans *Vérifier*.

## Si une petite copie ponctuelle te suffit

TIDAL a sa propre page pour ça, `tidal.com/transfer-music`, assurée par TuneMyMusic. Pour quelques playlists courtes, c’est moins de travail
que de créer une clé ; les limites du moment y sont indiquées. Trackhop a du sens pour une bibliothèque plus grande, ou quand les deux services
doivent rester à jour.

[Transférer des playlists entre tous les services](transferer-playlists) · [Spotify vers YouTube Music](transferer-spotify-youtube-music) · [Spotify vers Apple Music](transferer-spotify-apple-music) · [Spotify vers Amazon Music](transferer-spotify-amazon-music) · [Premiers pas](premiers-pas) · [TIDAL vers Spotify](transferer-tidal-spotify) · [Toutes les pages du guide](./)
