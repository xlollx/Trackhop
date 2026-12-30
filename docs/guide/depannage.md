---
title: "Dépannage : erreurs de Spotify, d’Apple Music et de sync"
description: "Comment régler les erreurs que Trackhop affiche dans son journal, service par service : Spotify, Apple Music, Amazon Music, YouTube Music et tes serveurs."
lang: fr
i18n: troubleshooting
---

# Dépannage

Chaque erreur affichée dans l’app se trouve aussi dans *Réglages → Avancé → Journal*. Si ce que tu vois n’est pas ici, regarde [Signaler un problème](signaler-un-probleme).

## Spotify

**« Spotify a refusé la requête (Forbidden) » avec ta propre clé.** Depuis février 2026, les apps en *Development Mode* de Spotify ne lisent que les playlists que le compte connecté a créées ou auxquelles il collabore : ni celles d’autres personnes, ni celles de Spotify (Discover Weekly, Release Radar, sélections éditoriales). Tes propres playlists et tes titres likés fonctionnent. Elles ne servent aussi que les comptes inscrits dans le *User Management* de l’app, sur developer.spotify.com. Pour la playlist de quelqu’un d’autre, copie ses titres dans une playlist à toi sur Spotify et synchronise celle-ci, ou prends la voie rapide (*Spotify (web)*), qui lit toute playlist que ton compte peut ouvrir.

**« Spotify did not hand out a token ».** La session web demande une nouvelle connexion : *Comptes → Spotify (web) → Déconnecter*, puis reconnecte-toi.

## Apple Music

**« La bibliothèque nécessite un abonnement Apple Music actif ».** Apple ne laisse lire et modifier une bibliothèque qu’aux abonnés. Sans abonnement, Apple Music ne peut être ni source ni cible.

**Les titres ne sont pas retirés d’Apple Music.** Avec un jeton de développeur, Trackhop utilise l’API d’Apple, qui ne sait pas retirer des titres d’une playlist : les syncs qui reflètent les retraits vers Apple Music ne font qu’ajouter, et le compte rendu le dit. Connecte plutôt Apple Music avec ton identifiant Apple et les retraits fonctionnent.

## Amazon Music

**« The Amazon session has expired » ou « served the player to a signed-out visitor ».** La session Amazon est terminée : *Comptes → Amazon Music → Déconnecter*, puis reconnecte-toi. Si l’écran de connexion ne se ferme pas tout seul, touche *Terminé*.

**« Amazon Music updated its web player (… is no longer known) ».** Amazon a changé son lecteur et le connecteur doit être mis à jour. Regarde [Amazon Music capture](amazon-music-capture) (en anglais) et signale-le.

**Une playlist Amazon ne peut pas être rendue publique ou privée depuis Trackhop.** Change-le dans Amazon Music. La renommer est possible : avec l’app de GitHub ou de F-Droid, ou avec Trackhop Bridge 1.11.0 ou plus récent.

## YouTube Music

**Longues pauses pendant une grosse première sync.** Après beaucoup de recherches, Google ralentit l’adresse d’où elles viennent ; l’app attend le temps demandé et reprend. Une première sync de mille titres peut prendre une heure ou deux ; les suivantes ne cherchent que ce qui est nouveau.

**Voie officielle : « Access blocked: Trackhop has not completed the Google verification process ».** Avec ta propre clé Google, ton adresse Gmail doit figurer parmi les **utilisateurs de test** de la clé (Google Auth Platform › Audience › Test users), et tu dois te connecter avec ce compte-là. Cette erreur et toutes les autres de Google (redirect_uri_mismatch, invalid_client, déconnexion chaque semaine…), avec leur solution : [YouTube Music avec ta propre clé Google](youtube-google-key) (en anglais).

**Voie officielle : « quota exceeded ».** La YouTube Data API autorise environ 100 recherches par jour et par clé. Pour les grosses playlists, prends la voie rapide.

## Serveurs personnels {#personal-servers}

**Ampache : « Ampache a refusé le mot de passe ».** Trackhop se connecte à Ampache par son API Subsonic, avec *Subsonic / Navidrome*. Ampache vérifie ces connexions avec un **mot de passe Subsonic** à part, jamais avec celui de sa page web. Dans Ampache, ouvre *Préférences → Compte*, définis un *mot de passe Subsonic* (ou copie ta *clé API*), enregistre, et saisis-le dans Trackhop comme mot de passe. Le nom d’utilisateur ne change pas.

**Plex : où va une nouvelle playlist ?** Une sync qui « crée une nouvelle playlist » fait une playlist musicale sur le serveur, comme les apps de Plex ; elle apparaît dans *Playlists* sur Plex.

## Une connexion web n’aboutit pas

Les voies rapides se connectent sur la page du service. Si la page se souvient d’un ancien compte (souvent un compte connecté avec Google) et que le connecteur reste déconnecté, utilise *⋮ → Repartir de zéro* sur le connecteur : il se déconnecte et oublie ce que Trackhop gardait de ce site. Reconnecte-toi ensuite. Ton compte sur le service n’est pas touché. Si rien n’y fait, [signale-le](signaler-un-probleme) depuis *Réglages → Avancé → Journal* : le rapport dit jusqu’où la connexion est allée.

## Les syncs planifiées ne se lancent pas

Certains téléphones (Samsung, Xiaomi, Huawei, Oppo) arrêtent les apps en arrière-plan. Ouvre *Réglages → Synchronisation → Les syncs planifiées ne se lancent pas ? → Ouvrir les réglages de batterie* et exclus Trackhop de l’optimisation de la batterie. Une sync planifiée que le système interrompt reprend toute seule (« paused by the system … will resume » dans le journal est normal).

**La synchronisation en arrière-plan est-elle stable ?** Une sync planifiée se lance même quand l’application est fermée, et reprend après un redémarrage du téléphone. C’est Android qui décide du moment exact : elle peut démarrer avec quelques minutes de retard, et plus tard encore avec l’économiseur de batterie. La page *Syncs* indique quand chaque sync a tourné pour la dernière fois et quand elle tournera de nouveau. Si tu veux des heures fixes, jour et nuit, lance-les sur un ordinateur qui reste allumé, avec [Docker](docker) ou [Trackhop Desktop](desktop).

## Une sync veut retirer beaucoup de titres

Avec *Refléter les retraits* activé, si une sync devait retirer plus de 10 titres et plus d’un quart de la cible, ses retraits sont mis en attente, mais les nouveaux titres sont quand même ajoutés : son état indique *Retraits en attente*. Dans une sync *Bidirectionnelle*, deux suffisent s’ils représentent un quart des titres communs. Touche l’état pour ouvrir l’**aperçu** : si la source a vraiment perdu ces titres, coche *Retirer ces … titres de la destination* (pour les titres likés, *Retirer le like de ces … titres*) et lance-la de là ; sinon, le service a donné une liste incomplète et rien ne doit être retiré. Seule une sync à sens unique où *La source se renouvelle toute seule* est activé en retire autant sans demander. Les doublons de la cible (le même titre deux fois, en deux versions) apparaissent aussi ici. Si le service lui-même compte plus de titres qu’il n’en a donné, la sync peut s’arrêter sans rien changer, et elle le dit.

Une sync réglée sur **Garder chaque titre (archive)** ne retire jamais rien, donc elle n’a jamais de retraits en attente : sa cible ne fait que grandir.

## Un lien collé n’est pas reconnu

Prends le lien de partage de la playlist (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, les liens courts de Spotify aussi). Les liens d’albums et d’artistes ne sont pas des playlists.

## Pause et arrêt n’agissent pas tout de suite

Ils agissent entre deux étapes. Pendant une longue étape (lire une grosse playlist, démarrer un lecteur web), la carte indique que ce sera à la fin de l’étape en cours.

[Premiers pas](premiers-pas) · [Garder ses playlists synchronisées](garder-playlists-synchronisees) · [Toutes les pages du guide](./)
