---
title: "Trier une playlist par ordre alphabétique, par artiste ou par date d’ajout"
description: "Classez une playlist de A à Z par titre ou par artiste, du plus ancien au plus récent ou l’inverse, ou mélangez-la. Avec l’application sur Spotify, YouTube Music, Apple Music et d’autres, ou depuis un fichier de playlist dans votre navigateur. Gratuit et open source."
lang: fr
i18n: sort-alpha
---

# Trier une playlist par ordre alphabétique

Une playlist garde l’ordre dans lequel ses titres ont été ajoutés. Pour l’avoir de A à Z par titre,
de A à Z par artiste, du plus ancien au plus récent ou l’inverse, ou dans un ordre aléatoire,
Trackhop propose deux voies : dans l’application, sur le service où se trouve la playlist, ou depuis
un fichier de playlist dans votre navigateur. Dans les deux cas, la playlist d’origine reste telle
quelle.

## Comment trier une playlist sur Spotify, YouTube Music ou Apple Music ?

1. **Connectez le service** dans Trackhop (*Comptes → Ajouter un connecteur*) : Spotify, YouTube
   Music, Apple Music, TIDAL, Deezer et les autres.
2. Ouvrez *Outils → Nouvelle playlist à partir de…* et choisissez la playlist.
3. Choisissez comment la créer : **triée** (par artiste, titre, album, année, date d’ajout ou durée,
   ou à l’envers) ou **mélangée**.
4. Trackhop crée une **nouvelle playlist** dans cet ordre. L’ancienne n’est pas touchée ; supprimez-la
   ensuite si vous ne voulez que la playlist triée.

Le même écran permet aussi de
[fusionner, diviser et supprimer les doublons](merge-playlists-remove-duplicates) (en anglais).

## Pas de compte ? Triez un fichier de playlist dans votre navigateur

[Réorganiser une playlist](/fr/reorder) fonctionne avec un fichier, sans service et sans connexion :

1. **Obtenez la playlist sous forme de fichier.** Trackhop exporte n’importe quelle playlist depuis le
   service ([Export a playlist to CSV or M3U](export-playlist-csv), en anglais) ; un CSV d’Exportify,
   un fichier M3U ou XSPF, une bibliothèque iTunes ou Apple Music et un export rekordbox s’ouvrent
   aussi.
2. **Déposez le fichier** sur la page.
3. **Choisissez un ordre** : par titre ou par artiste, de A à Z ou de Z à A, du plus ancien au plus
   récent ou l’inverse, ou mélangé. La page liste les titres dans le nouvel ordre : vous voyez le
   résultat avant d’enregistrer quoi que ce soit.
4. **Téléchargez** la playlist dans le format voulu : CSV, M3U, XSPF, JSPF, WPL, ZPL ou une simple
   liste.

Le fichier est lu sur la page. Rien n’est envoyé.

## Ce que signifie « de A à Z » ici

- Les majuscules et les accents ne comptent pas : « Émilie » se range avec les E.
- Les nombres se trient comme des nombres : « Track 2 » vient avant « Track 10 ».
- Les noms sont triés tels qu’ils sont écrits, donc « The Beatles » est à la lettre T.
- Deux titres à égalité sont départagés par l’autre champ : même artiste, par titre ; même titre, par
  artiste. Ceux qui sont à égalité sur les deux gardent l’ordre qu’ils avaient.
- Un titre sans rien pour le trier, sans artiste par exemple, passe en dernier, de A à Z comme de Z à A.

## Trier par date d’ajout des titres

Du plus ancien au plus récent (ou l’inverse) fonctionne quand le fichier indique quand chaque titre a
été ajouté : c’est le cas d’un CSV d’Exportify, d’une bibliothèque iTunes ou Apple Music, d’un export
rekordbox et de certains fichiers JSON. Un M3U simple ou un CSV issu d’un autre outil ne le fait
généralement pas : la page le signale et désactive ces deux ordres. Les titres sans date passent en
dernier.

## Mélanger

**Mélanger** donne un ordre aléatoire, et **Mélanger à nouveau** un autre. Tous les ordres possibles
sont aussi probables les uns que les autres, et le nouveau fichier est la playlist dans cet ordre, à
conserver.

## Remettre le fichier trié sur un service

Un fichier de playlist peut être la **source** d’une synchronisation : *Outils → Playlists de
fichiers → Importer un fichier*, puis *Envoyer vers un service* en fait une playlist sur n’importe
quel service où Trackhop peut écrire. Pas à pas dans
[Export a playlist to CSV or M3U](export-playlist-csv#and-back-in) (en anglais).
