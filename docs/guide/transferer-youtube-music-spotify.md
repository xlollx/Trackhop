---
title: Transférer ses playlists YouTube Music vers Spotify
description: Transfère playlists et titres likés de YouTube Music vers Spotify, gratuitement et sans limite, et garde-les synchronisés. Ce qu’il te faut et ce qui ne passe pas.
lang: fr
i18n: ytm-spotify
faq: transfer
questions:
  - q: "Puis-je transférer gratuitement une playlist YouTube Music vers Spotify ?"
    a: "Avec Trackhop, oui : il n’y a ni offre payante ni limite de titres ou de playlists. Il te faut ton compte Google et un compte Spotify."
  - q: "Faut-il Spotify Premium ?"
    a: "Pas dans l’application Android : celle de GitHub ou de F-Droid marche telle quelle avec un compte gratuit, celle de Google Play ou d’AppGallery en ajoutant l’application gratuite Trackhop Bridge. Desktop et Docker demandent ta propre clé développeur Spotify, que Spotify ne donne qu’aux comptes Premium."
  - q: "Mes « J’aime » de YouTube Music deviennent-ils des titres likés sur Spotify ?"
    a: "Oui, si Titres likés est à la fois la source et la cible : les titres que tu aimes sur YouTube Music vont dans les Titres likés de Spotify. Dans l’application Android, Transférer plusieurs playlists choisit cette cible tout seul, sauf si tu as déjà une sync pour eux vers Spotify : celle-là garde sa cible. Les vidéos que tu as aimées sur YouTube et qui ne sont pas dans cette liste ne sont pas copiées."
  - q: "Pourquoi certains titres ne sont-ils pas arrivés sur Spotify ?"
    a: "Le plus souvent parce que Spotify ne les a pas : un extrait de concert, une reprise, un remix ou une vidéo de fan n’existe souvent que sur YouTube. Trackhop les liste après le passage, avec des suggestions quand il en a. Si Spotify n’a qu’une autre version d’un titre, Trackhop peut ajouter celle-là. Les correspondances dont il n’est pas sûr sont dans Vérifier, pour que tu les contrôles."
---

# Transférer ses playlists YouTube Music vers Spotify

Trackhop copie vers Spotify tes **playlists et titres likés** de YouTube Music, sans limite de titres. Tu peux t’arrêter là, ou le laisser tourner selon
une planification : tant que tu utilises les deux services, ce que tu ajoutes sur YouTube Music continue d’arriver sur Spotify. C’est gratuit et open
source, et il n’y a aucun compte Trackhop à créer.

## Ce qu’il te faut

- Trackhop, dans la version qui te convient (voir le tableau).
- Le compte Google que tu utilises pour YouTube Music.
- Un compte Spotify.

| Version | YouTube Music | Spotify |
|---|---|---|
| Android, depuis [GitHub](https://github.com/xlollx/Trackhop/releases/latest) ou [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Connexion avec Google : sans clé | Connexion sur la page de Spotify : sans clé, même avec un compte gratuit |
| Android, depuis Google Play ou AppGallery | Avec [Trackhop Bridge](google-play-version), gratuit : connexion avec Google, sans clé. Sans lui : ta propre [clé Google](youtube-google-key), gratuite | Avec [Trackhop Bridge](google-play-version), gratuit : connexion sur la page de Spotify, sans clé. Sans lui : ta propre clé Spotify, d’un compte Premium |
| [Desktop](desktop) (Windows, macOS, Linux) et [Docker](docker) | Ta propre [clé Google](youtube-google-key), gratuite, ou les [cookies de ton navigateur](docker#youtube-music-unofficial) (expérimental) | Ta propre clé Spotify, d’un compte Premium |

Les connexions sans clé, et les cookies, passent par les lecteurs web des services, pas par leurs interfaces officielles : elles peuvent cesser de
fonctionner quand Google ou Spotify change quelque chose. Les deux clés utilisent les interfaces officielles.

Avec une clé Google, Trackhop lit tes **playlists et titres likés**. Les autres voies lisent aussi tes **albums enregistrés et les artistes que tu
suis**.

## Tout transférer en une fois

1. **Connecte YouTube Music** : *Comptes → Ajouter un connecteur → YouTube Music*. Si tes playlists appartiennent à une chaîne ou à un compte de marque,
   choisis celui-là.
2. **Connecte Spotify** de la même façon.
3. Ouvre *Outils → Transférer plusieurs playlists*, avec YouTube Music d’un côté et Spotify de l’autre. Coche les playlists voulues et, en haut de la
   liste, *Titres likés*, *Albums enregistrés* et *Artistes suivis*.
4. Lance le transfert. Les playlists sont copiées l’une après l’autre, chacune dans une nouvelle playlist
   Spotify du même nom. Les likes, les albums et les artistes vont à leur place dans ta bibliothèque Spotify. Ce
   qui a déjà une sync vers Spotify se sert de celle-là, avec ses réglages et sa cible : si tes likes vont déjà
   dans une playlist ordinaire, ils continuent d’y aller.
5. Ouvre la **vérification** (touche l’état sur la carte de la sync, par exemple *Introuvables : 3*, ou le lien
   *Review* sur Desktop et Docker). Tu y trouves, avec des suggestions, les titres que Spotify n’a pas et ceux
   dont Trackhop n’était pas sûr. Ton choix est retenu.

*Transférer plusieurs playlists* se trouve dans l’application Android. Sur Desktop et Docker, qui sont en
anglais, ouvre YouTube Music dans *Playlists*, coche les playlists, choisis Spotify dans *Copy the ticked
playlists to*, coche *Keep them in sync (daily)* si tu veux qu’elle continue, puis clique sur *Copy* : la copie
démarre tout de suite, sans aperçu. Là, les titres likés, les albums et les artistes demandent une sync chacun :
dans *New sync*, choisis la même entrée des deux côtés (*Liked songs*, *Saved albums* ou *Followed artists*),
car le formulaire propose une nouvelle playlist. Pour une seule playlist, crée aussi une sync : *Nouvelle sync*
(*New sync* sur Desktop et Docker), YouTube Music comme source, Spotify comme cible, et une nouvelle playlist.
L’**aperçu** montre ce qui sera ajouté avant que quoi que ce soit ne soit écrit.

Si quelqu’un t’a envoyé le lien d’une playlist YouTube, pas besoin de l’enregistrer d’abord : voir [YouTube to Spotify](youtube-to-spotify) (en anglais).

## Ce qui ne passe pas

- **Les vidéos qui ne sont pas un titre.** YouTube Music joue des extraits de concerts, des reprises, des remixes et des vidéos de fans qui n’ont jamais
  été sur Spotify. Ils finissent dans *Vérifier* ou dans la liste des titres introuvables.
- **Les vidéos aimées.** Trackhop lit les titres que tu as aimés. Une vidéo qui n’est pas un titre, ou que YouTube Music ne montre pas parmi tes titres
  aimés, reste sur YouTube.
- **Les titres que tu as importés toi-même.** Trackhop ne lit pas la partie de ta bibliothèque réservée à tes *imports*. Spotify a sa propre façon de lire
  les fichiers d’un ordinateur ou d’un téléphone, les fichiers locaux.
- **Les podcasts.** Sans ta propre clé Spotify, les émissions que tu suis restent derrière.
- **Les dates et le nombre d’écoutes.** Sur Spotify, les titres portent la date de la copie, et ce que tu as écouté sur YouTube Music ne compte pas pour les
  recommandations de Spotify.
- **Les vidéos privées ou supprimées.** Avec une clé Google, elles sont ignorées : YouTube ne donne plus leur nom.

Rien n’est supprimé sur YouTube Music : un transfert ne fait que lire.

## Comment les titres sont associés

YouTube Music ne donne pas le code de l’enregistrement (ISRC) : c’est donc surtout le titre, l’artiste et la durée qui comptent. Quand l’entrée est une
vidéo, son titre est lu comme les gens l’écrivent : `Daft Punk - Get Lucky (Official Video)` devient *Get Lucky* de *Daft Punk*. Avec ta propre clé Spotify,
Trackhop cherche aussi le code dans le catalogue public de Deezer et s’en sert pour chercher sur Spotify : sans compte, et tu peux désactiver cette recherche
dans les Réglages.

Si Spotify n’a qu’une autre version d’un titre, par exemple la version studio à la place d’un live, Trackhop peut l’ajouter. Elle apparaît ensuite dans
*Vérifier*, comme tous les titres dont il n’était pas sûr : regarde-y après le passage et change ce qui ne va pas.
Toutes les autres versions n’y figurent pas, par exemple une version remasterisée : si la version compte pour toi, regarde aussi la playlist.

## Garder YouTube Music et Spotify synchronisés

Chaque transfert reste dans ta liste de syncs : tu peux le relancer ou lui donner une planification, toutes les heures, toutes les 6 heures, chaque jour ou
chaque semaine.

- **Ajout seul** est le réglage par défaut : ce que tu ajoutes sur YouTube Music est ajouté sur Spotify.
- **Refléter les retraits** enlève aussi de Spotify ce qui n’est plus dans la playlist YouTube Music, y compris les titres que tu as ajoutés à la main sur
  Spotify. Une sync qui en retirerait beaucoup d’un coup attend ta confirmation, sauf si *La source se renouvelle toute seule* est activé, l’option pour les
  playlists qui changent toutes seules.
- **Bidirectionnelle** garde deux playlists identiques, quel que soit le côté que tu modifies ([comment ça marche](two-way-sync), en anglais).

Une fois ton service choisi, supprime la sync. Les playlists restent telles quelles des deux côtés.

[Spotify vers YouTube Music](transferer-spotify-youtube-music) · [Remplacer les titres grisés](titres-grises-spotify) · [Transférer des playlists entre tous les services](transferer-playlists) · [Premiers pas](premiers-pas) · [Toutes les pages du guide](./)
