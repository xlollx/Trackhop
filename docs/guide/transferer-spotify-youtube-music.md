---
title: Synchroniser des playlists Spotify avec YouTube Music
description: Copie une playlist Spotify vers YouTube Music et garde-la synchronisée automatiquement, gratuitement et en open source, sur ton téléphone Android. Aucun compte, aucun serveur.
lang: fr
i18n: spotify-ytm
faq: transfer
---

# Synchroniser des playlists Spotify avec YouTube Music

Trackhop copie une playlist Spotify (ou tes titres likés) vers YouTube Music, puis **la maintient
synchronisée** : ajoute un titre sur Spotify et il apparaît sur YouTube Music à la prochaine exécution,
lancée à la main ou planifiée. L’application est gratuite, open source et fonctionne sur ton téléphone
Android : aucun compte, aucun abonnement, aucun site web qui voit tes playlists.

## Ce qu’il te faut

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) sur un téléphone Android (8.0 ou version
  ultérieure), depuis F-Droid, Obtainium ou GitHub. Pas de téléphone ? [Trackhop Desktop](desktop) fonctionne
  aussi sous Windows, macOS et Linux.
- Tes comptes Spotify et YouTube Music.
  Un compte Spotify gratuit suffit dans l’application Android : celle de GitHub ou de F-Droid telle
  quelle, celle de Google Play ou d’AppGallery en ajoutant [Trackhop Bridge](google-play-version),
  gratuit. Sinon, il te faut ta propre clé Spotify, que Spotify ne donne qu’aux comptes Premium.

## Guide pas à pas

1. **Connecte Spotify.** *Comptes → Ajouter un connecteur → Spotify.* La méthode rapide te connecte sur
   la page officielle de Spotify, sans rien créer ; la méthode officielle utilise une clé de développeur
   gratuite à ton nom et l’application te guide tout au long de la procédure.
2. **Connecte YouTube Music** de la même façon. La méthode rapide n’a pas de limite quotidienne ; la méthode
   officielle (l’API de YouTube, avec [ta propre clé Google gratuite](youtube-google-key)) permet d’ajouter
   environ 200 titres par jour. Pour une playlist plus grande, le transfert reprend tout seul le lendemain.
3. **Crée la synchronisation.** *Syncs → Nouvelle sync* : source *Spotify*, la playlist (ou *Titres likés*) ;
   cible *YouTube Music*, *Créer une nouvelle playlist*. Laisse le nom vide pour conserver celui de Spotify.
4. **Ouvre l’aperçu.** Il montre ce qui sera ajouté avant toute modification.
5. **Lance-la**, puis choisis une fréquence (toutes les heures, toutes les 6 heures, tous les jours ou
   toutes les semaines) pour garder les deux playlists synchronisées.

## Conseils

- **Refléter les retraits** supprime aussi de YouTube Music les titres que tu retires de Spotify. Si une
  exécution risque de supprimer une grande partie de la playlist, elle s’arrête et te demande confirmation.
- **Garder l'ordre de la source** réorganise la playlist YouTube Music dans l’ordre de Spotify après l’ajout.
- Les playlists de YouTube Music **apparaissent aussi dans l’appli YouTube**. C’est normal : c’est la même playlist,
  donc si tu la supprimes là-bas, elle disparaît aussi de YouTube Music. Celles que Trackhop crée sont privées.
- Les titres que Trackhop n’a pas pu identifier avec certitude apparaissent dans l’écran de **vérification** :
  choisis l’une des suggestions ou colle un lien, et ton choix sera mémorisé pour la prochaine fois.
- Clips musicaux, versions live et remasters : la recherche de correspondances compare le titre, les artistes
  et la durée, et privilégie la version audio officielle.
- Avec la clé de développeur Spotify, Spotify autorise une application à lire uniquement les playlists que
  **tu** as créées ou sur lesquelles tu collabores. Pour une playlist créée par quelqu’un d’autre,
  utilise la méthode rapide ou copie d’abord ses titres dans l’une de tes playlists.

## Dans l’autre sens

Les mêmes étapes permettent aussi de synchroniser [YouTube Music vers Spotify](transferer-youtube-music-spotify), ou dans les deux sens à la fois :
le mode **Bidirectionnelle** garde les deux playlists identiques, quelle que soit celle que tu modifies.

[Bien démarrer](premiers-pas) · [Dépannage](troubleshooting) · [Toutes les pages du guide](./)

{% include related-transfers.html %}
