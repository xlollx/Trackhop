---
title: "Premiers pas avec Trackhop : installation et première synchronisation"
description: "Trackhop synchronise les playlists entre services de musique. Installe l’APK Android (GitHub, F-Droid), l’application de bureau ou Docker, puis configure une première synchronisation."
lang: fr
i18n: start
---

# Premiers pas

**Songport s’appelle désormais Trackhop** : c’est la même application avec un nouveau nom (un service sans lien appelé « SongPort » évolue dans le même domaine) ; elle se met à jour normalement, conserve toutes ses données et les anciens liens continuent de fonctionner.

## Installation

| Où | Remarques |
|---|---|
| [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Compilé par F-Droid à partir du code source, signé avec la même clé que l’APK GitHub (compilation reproductible) : on peut donc passer de l’une à l’autre lors des mises à jour. Elle peut avoir plusieurs versions de retard sur GitHub. |
| [Obtainium](https://github.com/ImranR98/Obtainium) | Ajoute `https://github.com/xlollx/Trackhop` : chaque version publiée sur GitHub arrive toute seule sur le téléphone. |
| [GitHub Releases](https://github.com/xlollx/Trackhop/releases/latest) | L’APK signé de chaque version. |
| [Huawei AppGallery](https://appgallery.huawei.com/app/C119677919) | La version du magasin : API officielles uniquement. Le plugin gratuit [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) ajoute les voies rapides ([Quel Trackhop choisir ?](versions)). |

Android 8.0 ou version ultérieure.

## Connecter un service

*Comptes → Ajouter un connecteur.* De nombreux services sont accessibles de deux façons :

- **Voie rapide** (Spotify, Apple Music, YouTube Music, Amazon Music, Deezer, SoundCloud et d’autres) : tu te connectes sur la page du service elle-même, affichée dans l’application, comme dans un navigateur. Rien à créer. Ce n’est pas une interface officielle : elle peut donc cesser de fonctionner quand le site change (l’application te prévient avant la première connexion).
  Sur YouTube Music, si tes playlists se trouvent sur un compte de marque (une chaîne à part entière), sélectionne-le dans *Chaîne YouTube Music*, dans le menu du connecteur de la page Comptes, une fois connecté.
  Avec un abonnement Deezer **Family**, l’application te demande quel profil utiliser juste après la connexion ; tu pourras le changer plus tard dans *Profil Deezer*, dans le même menu.
- **Voie officielle** (Spotify, YouTube Music, TIDAL, Apple Music) : tu crées une clé de développeur gratuite à ton nom (Spotify ne la donne qu’aux comptes Premium ; pour Apple Music, il faut le programme développeur d’Apple, payant) ; l’application te guide pas à pas, en quelques minutes (pour YouTube, [ce guide](youtube-google-key) détaille aussi chaque clic et chaque erreur de Google). Si tu crées une clé Google par la méthode longue, ajoute ta propre adresse Gmail dans *Google Auth Platform › Audience › Utilisateurs test*, sinon Google répond « Accès bloqué : la vérification Google n’est pas terminée » ; le mode Personnel de Google ne demande aucun utilisateur test).
  Trackhop n’a pas d’application Deezer à lui et Deezer n’accepte plus d’en créer : la voie officielle est réservée à celles et ceux qui possèdent déjà leur propre identifiant d’application (*Why is there no Deezer?* dans l’application donne les explications).

Les serveurs personnels (Navidrome/Subsonic, Jellyfin, Emby, Plex) ne demandent que l’adresse du serveur et tes identifiants.
Sur **Jellyfin**, tu peux aussi te connecter avec **Quick Connect** : saisis l’adresse du serveur, puis confirme le code depuis un appareil où tu es déjà connecté (pas de mot de passe : cela fonctionne donc avec l’authentification unique).
Avec **Ampache**, utilisé comme serveur Subsonic, le mot de passe n’est pas celui de ton compte : consulte
[Dépannage](depannage#personal-servers).
Aucune configuration n’est nécessaire pour les fichiers.

Après avoir connecté un compte, *⋮ → Tester la connexion* y vérifie en une seule fois la connexion, les playlists et la recherche.

**Repartir de zéro** : une connexion web peut retenir un compte précédent (par exemple un compte connecté avec Google) et t’y ramener directement. *⋮ → Repartir de zéro* sur le connecteur le déconnecte et oublie ce que Trackhop conservait de ce site, même si le connecteur apparaît comme non connecté ; reconnecte-toi ensuite. Ton compte sur le service n’est pas touché.

**Last.fm** : depuis décembre 2026, une clé API Last.fm ne fonctionne que tant que le compte qui l’a créée a **Last.fm Pro**. Les versions GitHub et F-Droid, Desktop et Docker lisent un profil public sans clé, avec le seul nom d’utilisateur. Les versions Google Play, AppGallery et Microsoft Store ont besoin de la clé API (et du shared secret) d’un compte Pro. Avec cette clé, ajoute aussi ton mot de passe et *Titres favoris* devient une destination (le mot de passe sert une seule fois à obtenir une session et n’est pas conservé). Sans clé, les versions GitHub et F-Droid, Desktop et Docker permettent la même chose en te connectant au site last.fm (méthode non officielle ; sur Desktop et Docker, tu colles les cookies de ton navigateur).

**Plusieurs comptes pour un même service** : ajoute de nouveau le même service (*Comptes → Ajouter un connecteur*), par exemple deux comptes Spotify ou deux serveurs Jellyfin, et donne un nom à chacun. Une synchronisation entre deux comptes du même service de streaming copie les titres tels quels, sans recherche ; entre deux de tes propres serveurs, les titres sont associés comme d’habitude. Sur Desktop et Docker, la même fonction se trouve sur la page *Services* (*Ajouter un autre compte*).

## La première synchronisation

*Syncs → Nouvelle sync* : choisis la source (une playlist, tes titres likés, une section de bibliothèque ou un lien), la cible (une playlist existante ou « Créer une nouvelle playlist » ; laisse le nom vide pour reprendre celui de la source) et une planification : toutes les quelques heures, chaque jour, **chaque semaine le jour de ton choix** (« Chaque samedi à 09:00 »), ou des jours choisis. Quelques options à connaître :

- **Refléter les retraits** : les titres retirés de la source sont aussi retirés de la cible. Une exécution qui retirerait une grande partie de la cible s’arrête et attend ta confirmation dans l’aperçu.
- **Garder chaque titre (archive)** : rien n’est jamais retiré de la cible ; seuls les nouveaux titres sont ajoutés, à la fin. Pensé pour les playlists qui changent toutes seules (Discover Weekly, Release Radar, une daylist, un classement) : la cible conserve tous les titres qu’elles ont contenus. Quand la source est l’une d’elles, l’éditeur te demande juste en dessous : *Copier la dernière version (remplacer)* (retraits reflétés, même en cas de fort renouvellement) ou *Garder chaque titre (archive)*. Le mode archive masque les options de retrait et d’ordre.
- **Garder l’ordre de la source** : après les ajouts, la cible est remise dans l’ordre de la source (Spotify, YouTube Music, TIDAL, Deezer, Jellyfin, Navidrome/Subsonic).
- **Wi‑Fi uniquement**, **Activée** et les règles d’appariement.

L’enregistrement ouvre l’**Aperçu** : en haut, d’où viennent les titres et où ils vont, avec les étapes du calcul ; puis les chiffres (à ajouter, à retirer, déjà présents, introuvables) et les listes elles-mêmes. *Lancer maintenant* reste en bas de l’écran. Les titres introuvables vont dans **Vérifier**, où tu cherches toi-même sur la cible ou choisis une suggestion ; l’application retient ton choix.

**Les versions d’un titre se mélangent-elles ?** Trackhop cherche la même version. Si la cible n’a ton titre qu’en live, en remix, en acoustique ou en karaoké, il ne l’ajoute pas de lui-même : il te le montre comme suggestion et c’est toi qui choisis. S’il a un léger doute (une édition qu’il ne connaît pas, ou ton titre live qui n’existe là-bas qu’en studio), il l’ajoute et le marque *À vérifier* : *C’est bon* le garde, *Changer* le remplace. Une version remasterisée compte comme le même titre. Une limite : si un service ne dit pas qu’un titre est une autre version, Trackhop ne peut pas le savoir.

**Versions live** : une chanson dont le sous-titre nomme un concert compte comme un live, même sans le mot « live » : iTunes Festival, BBC Session, Live Lounge, MTV, On Tour et, dans d’autres langues, en vivo, ao vivo, dal vivo, en directo, en concert ou Konzert. Un titre issu d’un album live (Live at…, Unplugged, iTunes Festival…) proposé à la place de l’album studio de la source est pénalisé : la version studio l’emporte. Les titres comme « Live Forever », les collections comme Greatest Hits et le même album des deux côtés ne sont pas concernés. Avec **Versions studio uniquement**, une version live n’est jamais utilisée. Si une correspondance précédente a choisi une version live alors que la source n’est pas un live, elle apparaît maintenant dans la vérification : *Changer* la remplace, *C’est bon* la conserve et tu n’auras plus à la confirmer. Rien n’est retiré automatiquement.

## Avec un seul service

Trackhop est aussi utile avec un seul service. Lorsqu’un seul est connecté, l’onglet *Syncs* vide (et le message après la première connexion) propose des idées toutes prêtes ; chacune ouvre sa page préremplie, à vérifier et à enregistrer :

- **Sauvegarde ta playlist hebdomadaire chaque semaine** : Discover Weekly sur Spotify (voie rapide), Discover Mix sur YouTube Music (voie rapide), New Music Mix sur Apple Music (après l’avoir ajouté à ta bibliothèque), conservés sous forme d’archive dans une playlist à toi sur le même compte.
- **Sauvegarde toutes tes playlists**, selon un planning (page Sauvegarde).
- **Tes titres likés en playlist à partager**, sur le même service, tenue à jour.
- **Le classement de ton pays dans ta bibliothèque** : le Top 100 Apple Music de ton pays (ou le classement mondial de Deezer) sous forme de playlist sur ton service, avec la dernière version chaque jour.
- **Nettoyer les doublons** (Outils) et [**Hopback**](hopback-bilan-musical) (Découvrir).

Une synchronisation entre deux playlists d’un même compte copie directement les titres de la source, sans recherche. Une petite carte *Idées* reste sur l’onglet Syncs tant que tu n’as qu’un service et quelques synchronisations ; ferme-la avec ×.

Spotify ne permet pas à la connexion officielle (ta propre clé de développeur) de lire les playlists qu’il crée lui-même (Discover Weekly, Release Radar, daylist) : elles semblent vides ou absentes. C’est une règle de Spotify, pas une erreur ; la voie rapide, elle, les lit. Voir [Dépannage](depannage#spotify).

[Toutes les pages du guide](./)

## Apparence

Réglages › Apparence propose le thème (suivre le système, clair ou sombre) et le **Style** : Vinyle par défaut, ou Classic, Aluminium satiné et Noyer. **Accents du fond d’écran** (Android 12 et versions ultérieures, désactivé par défaut) donne aux boutons, aux sélections et aux liens les couleurs de ton fond d’écran (Material You) ; le reste suit le style. L’application suit la taille de police définie par le système et, au-delà de 130 %, la barre inférieure n’affiche le nom que de l’onglet sélectionné. **Style des cartes** regroupe l’apparence des cartes de synchronisation : couleurs, état, exécutions passées, **Taille des cartes** (Grande, Moyenne, Petite) et **Vue minimale** (petites tuiles dans une grille), pour afficher davantage de synchronisations à l’écran. Sur une tablette ou un téléphone à l’horizontale, les onglets se déplacent dans une barre latérale et les cartes s’organisent en colonnes.

## Ordre et couleurs

Tout synchroniser et les widgets suivent l’ordre de la liste. Appuie longuement sur une carte et fais-la glisser à sa place, ou utilise *⋮ → Déplacer à la position…* et saisis le numéro. *⋮ → Style* permet d’attribuer à une carte l’une des couleurs proposées ou n’importe quelle couleur de ton choix (le dernier cercle) ; donner un nom à cette couleur en fait une étiquette. *⋮ → Ajouter aux favoris* met une étoile à la synchronisation, et le groupe **Tags** de l’éditeur permet de regrouper les synchronisations à ta façon. La recherche au-dessus de la liste est disponible dès la première synchronisation, et les filtres à partir de cinq : ils n’affichent que les cartes que tu veux. Pour en savoir plus, consulte [Favoris, étiquettes et tags](organise-syncs). Sur Desktop et Docker : utilise les flèches de chaque carte ou le champ de position sur la page de la synchronisation.
