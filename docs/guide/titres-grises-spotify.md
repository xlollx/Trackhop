---
title: "Titres grisés ou disparus sur Spotify : que faire ?"
description: Pourquoi des titres sont grisés, indisponibles ou disparus sur Spotify, YouTube Music et TIDAL, quoi faire à la main et comment Trackhop les remplace gratuitement.
lang: fr
i18n: greyed-out
faq: page
questions:
  - q: "Peut-on récupérer un titre grisé ?"
    a: "Seuls ceux qui en ont les droits, ou le service, peuvent le faire revenir. Toi, tu peux chercher le même enregistrement sous une autre entrée : un single, une édition deluxe, une compilation, une réédition. S’il existe, tu le mets à la place de l’ancien."
  - q: "Pourquoi un titre est-il grisé dans ma playlist mais lisible depuis l’album ?"
    a: "La playlist pointe vers une ancienne copie. Quand un album est republié, ses titres reçoivent souvent de nouvelles entrées et les anciennes ne se lisent plus. Ajoute le titre depuis l’album et retire celui qui est grisé."
  - q: "Trackhop remplace-t-il des titres sans me demander ?"
    a: "Non. Il propose, tu décides, et rien ne change tant que tu n’as pas appliqué les modifications. La vérification hebdomadaire te dit seulement ce qu’elle a trouvé."
  - q: "Puis-je savoir quels titres ont disparu d’une playlist ?"
    a: "Oui, si Trackhop a sauvegardé la playlist quand les titres y étaient encore, ou si l’une de ses syncs les a enlevés : la page Titres disparus les liste. Sinon non, les services ne le disent pas."
  - q: "Est-ce gratuit ?"
    a: "Oui. Trackhop est gratuit et open source, sans offre payante et sans compte Trackhop."
---

# Titres grisés ou disparus de tes playlists

Tu parcours une vieille playlist et certains titres sont grisés : tu appuies, et rien ne se lance. D’autres ne sont plus là du tout, et tu ne le remarques que
parce que la playlist a raccourci. Voici pourquoi ça arrive, ce que tu peux faire à la main, et ce que **Trackhop**, une application gratuite et open source,
peut et ne peut pas faire.

## Pourquoi des titres sont-ils grisés ?

- **Retiré** : le label ou l’artiste a enlevé le titre du service.
- **Indisponible dans ton pays** : les droits pour ta région ont pris fin, ou n’ont jamais existé. Voyager, ou changer le pays de son compte, peut avoir le même
  effet.
- **Republié** : l’album est sorti dans une nouvelle édition. Ta playlist pointe encore vers l’ancienne copie, alors que le même titre se lit depuis la nouvelle.
- **Bloqué par un réglage ou par l’offre** : le filtre des contenus explicites de Spotify, par exemple, ou un titre que ton offre ne comprend pas.
- **Sur YouTube Music, une vidéo qui n’existe plus** : la personne qui l’avait mise en ligne l’a supprimée, rendue privée ou bloquée dans ton pays.

## Pourquoi des titres disparaissent-ils complètement ?

- **L’application les masque.** Spotify a un réglage pour afficher les titres impossibles à lire (en anglais, *Show unplayable songs*), dans les réglages de
  lecture. S’il est désactivé, les titres grisés ne s’affichent pas et semblent supprimés. Active-le avant de t’inquiéter.
- **Quelqu’un les a retirés** : dans une playlist partagée, ou dans celle d’une autre personne que tu suis.
- **La playlist change par nature** : une daylist, les Découvertes de la semaine, un classement.
- **Une sync ou une autre application les a retirés**, parce qu’elle était réglée pour reporter aussi les retraits.

## Ce que tu peux faire à la main

1. **Regarde les réglages** : le filtre des contenus explicites et, sur Spotify, l’affichage des titres impossibles à lire.
2. **Cherche le titre** dans le même service. Regarde dans l’album, le single et les compilations, et vérifie que la durée est la même : plus court ou plus long,
   c’est souvent une autre version.
3. **Ajoute la version qui se lit**, place-la à côté du titre grisé, puis retire celui-ci.
4. **Si aucune copie ne se lit**, ajouter de nouveau la même ne sert à rien. Retire-la, ou laisse-la : un titre revient parfois quand les droits sont renouvelés.

Pour trois titres, cela suffit. Pour une bibliothèque de plusieurs années, le plus long est de les trouver, et c’est là qu’un outil aide.

## Comment Trackhop trouve et remplace les titres grisés

1. **Installe Trackhop** sur Android ([télécharger](/fr/)), ou [Trackhop Desktop](desktop) sur un ordinateur.
2. **Connecte ton service** : *Comptes → Ajouter un connecteur*.
3. Ouvre **Outils**, choisis ton service dans *Service des outils* et, sous **Nettoyage**, touche **Titres injouables**.
4. Choisis une de tes playlists ou **Toutes mes playlists** et touche **Vérifier**.
5. Pour chaque entrée grisée, Trackhop cherche dans le même service et propose un **Remplaçant** avec un pourcentage de correspondance. S’il est sûr, il est déjà
   sélectionné ; s’il est douteux, il t’attend.
6. Décide entrée par entrée : accepte la proposition, ouvre-la pour **chercher une autre version** ou coller un lien, ou choisis **Pas maintenant** (l’entrée
   reste, et la prochaine vérification te la redemande), **Le garder, ne plus demander** ou **Le retirer**.
7. Touche **Appliquer les modifications** (le bouton en donne le nombre) et confirme. Les remplaçants sont ajoutés d’abord, puis les entrées mortes sont retirées.

Trackhop demande au service quelles entrées ne se lisent plus : rien n’est deviné d’après les titres. La copie qui se lit est cherchée comme dans une sync : par le
code de l’enregistrement (ISRC) quand le service le donne, puis par titre, artistes et durée. Les versions live, karaoké et accélérées passent en bas quand
l’original n’en est pas une.

Sur Desktop et Docker, l’outil a le même nom, avec *Analyser* à la place de *Vérifier*, et les choix sont *Remplacer par*, *Le retirer*, *Pas maintenant* et *Le
garder, ne plus demander*. Un remplaçant sûr est déjà coché ; sans lui, c’est *Pas maintenant* qui l’est. *Appliquer à* montre d’abord quels titres sont
remplacés et lesquels sont enlevés, et rien ne change tant que tu n’as pas confirmé.

## Ce qu’il peut voir sur chaque service

| Service | Ce qu’il trouve | Bon à savoir |
|---|---|---|
| Spotify | Les titres que tu ne peux pas lire, y compris dans les titres likés | Avec ta propre clé Spotify, il montre aussi la raison (pays, offre, filtre explicite) et l’édition que Spotify lit déjà à la place. La connexion sans clé dit seulement que le titre ne se lit pas |
| YouTube Music | Les entrées grisées | Dans l’application Android : celle de GitHub ou de F-Droid, ou celle des magasins avec [Trackhop Bridge](google-play-version), gratuit |
| YouTube Music avec ta propre clé Google | Les vidéos privées et supprimées, pas dans les titres likés | YouTube ne donne plus leur nom, il n’y a donc en général rien à chercher : tu peux les retirer |
| TIDAL | Les titres qui ne sont plus disponibles, y compris dans les titres likés | Le remplaçant prend la place de l’ancienne entrée |
| Apple Music | Les titres des playlists de ta bibliothèque | Android seulement. Avec la connexion par identifiant Apple, le titre grisé est remplacé ; avec un jeton développeur, celui qui se lit est ajouté et le grisé reste |
| Deezer | Les titres qui ne sont plus disponibles | Seulement avec une application développeur Deezer que tu as déjà. La connexion Deezer ordinaire ne peut pas vérifier |

Dans une playlist Spotify, YouTube Music, TIDAL ou Deezer, le remplaçant prend la place de l’ancienne entrée. Avec une clé Google et sur Apple Music, il va à la
fin. Dans les titres likés, le remplaçant est simplement un nouveau like.

## Ce que Trackhop ne fait pas

- Il **ne peut pas faire revenir** un titre que le service n’a plus, et il ne contourne pas les limites de pays. Quand aucune version n’est convaincante, il le dit,
  et c’est toi qui choisis.
- Il **ne peut pas vérifier** Amazon Music, Qobuz ni un serveur personnel comme Navidrome, Jellyfin et Plex : là, il n’a aucun moyen de demander quels titres ne se
  lisent plus.
- Il regarde **tes propres playlists**, pas celles d’autres personnes que tu suis.
- **Annuler la dernière correction** remet les entrées retirées et enlève les remplaçants, mais avec une clé Google et sur Apple Music les anciennes entrées vont à
  la fin de la playlist, et non à leur ancienne place.

## Être prévenu quand ça arrive

Dans les *Réglages*, active **Me prévenir quand un titre disparaît ou est remplacé**. Une fois par semaine, Trackhop parcourt tes playlists et te prévient quand
quelque chose ne se lit plus, ou quand le service a mis une autre version à sa place. Il ne change rien de lui-même : c’est toi qui décides. Sur Desktop et
Docker, l’interrupteur est dans *Outils › Du nouveau dans tes playlists*, et le message arrive par un [canal de notification](notification-channels) (en
anglais) qui reçoit *Du nouveau dans tes playlists* : ajoutes-en un d’abord.

## Retrouver les titres disparus

La page **Titres disparus**, dans l’onglet **Découvrir** de l’application et parmi les outils de Desktop et Docker, liste les titres qui étaient dans une
sauvegarde plus ancienne d’une playlist et qui manquent dans la plus récente, avec la date à laquelle ils ont été vus pour la dernière fois. Elle liste aussi ce qu’une
sync avec *Refléter les retraits* a enlevé.

- **Pour les autres, il faut des copies faites avant la perte.** Active dès maintenant la [sauvegarde automatique](backup-spotify-playlists) (en anglais), pour avoir quelque chose à
  comparer la prochaine fois. Les cinq dernières versions de chaque playlist sont conservées.
- **Un titre grisé encore dans la liste n’a pas disparu** : celui-là relève de *Titres injouables*.
- **Elle ne remet pas les titres d’elle-même.** Tu cherches chacun d’eux, ou tu récupères toute une playlist depuis
  [son fichier de sauvegarde](backup-spotify-playlists#how-do-i-restore-a-deleted-playlist).
- **Les playlists qui changent toutes seules sont laissées de côté**, tout comme les anciennes copies d’une playlist qui a perdu plus de la moitié de ses titres d’un
  coup.

Si tu gardes deux services synchronisés, n’oublie pas que *Refléter les retraits* reporte aussi les pertes. Avec *Ajout seul*, un titre qui quitte un service reste sur
l’autre.

[YouTube Music vers Spotify](transferer-youtube-music-spotify) · [Spotify vers TIDAL](transferer-spotify-tidal) · [Trouver les doublons d’un fichier de playlist](/fr/duplicates) · [Premiers pas](premiers-pas) · [Toutes les pages du guide](./)
