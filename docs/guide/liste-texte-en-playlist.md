---
title: "Créer une playlist Spotify à partir d’une liste de titres"
description: "Collez des lignes du type Artiste - Titre depuis une note, un chat ou une page web et obtenez un fichier de playlist (CSV, M3U ou XSPF), ou une playlist sur Spotify, YouTube Music, Apple Music et d’autres avec l’application. Gratuit et open source."
lang: fr
i18n: text-list
---

# Créer une playlist Spotify à partir d’une liste de titres

Une liste de titres dans une note, un chat, un e-mail, un message de forum ou une page web n’est que
du texte. Collez-la dans la page de Trackhop et elle devient un fichier de playlist à garder ou à
importer ; l’application transforme la même liste en playlist sur le service que vous utilisez.

## Comment faire une playlist à partir d’une liste de titres ?

1. Ouvrez [Texte en playlist](/fr/text-to-playlist) et **collez votre liste**, un titre par ligne.
2. Regardez **comment chaque ligne a été lue** : l’artiste et le titre de chaque rangée, prêts à être
   modifiés.
3. Corrigez ce qui doit l’être (ci-dessous), donnez un nom à la playlist et **téléchargez**-la en CSV,
   M3U ou XSPF (JSPF, WPL, ZPL et une simple liste aussi).

Le texte est lu sur la page et n’est pas envoyé.

## Quelles lignes comprend-il ?

- **Artiste - Titre**, avec un trait d’union, un tiret demi-cadratin (–) ou un tiret cadratin (—). Si
  votre liste est de la forme « Titre - Artiste », choisissez *Le titre vient en premier* sous la zone
  de texte et le même texte est lu dans l’autre sens.
- **Titre by Artiste** (avec le mot anglais *by*), y compris quand le titre contient un « by » :
  « Stand by Me by Ben E. King » est lu comme ce titre.
- **Deux colonnes** collées depuis un tableur : artiste, titre et, si vous l’avez, l’album.
- **Listes numérotées et à puces** : les numéros (1. 2) #3), les puces, les guillemets et les marques
  de gras autour d’une ligne sont retirés. Les intertitres comme « # Road trip » et les lignes faites
  de tirets sont ignorés.
- **Plusieurs artistes** : écrivez *feat.* ou mettez un point-virgule entre eux. Un nom qui contient un
  « & », une virgule ou une barre oblique, comme Simon & Garfunkel, AC/DC ou Earth, Wind & Fire,
  reste tel que vous l’avez saisi.

## Ce que signifient les repères sur une ligne

- **Semble correct** : un artiste et un titre ont été trouvés.
- **À vérifier** : la ligne a été lue comme « Titre by Artiste », ce qui peut être faux quand le titre
  contient un « by ». Jetez-y un œil ; si vous modifiez la ligne, le repère disparaît.
- **Ajouter un artiste** : la ligne contenait un titre et rien d’autre. Saisissez l’artiste dans la
  ligne, ou supprimez la ligne avec la croix.

*Afficher seulement les lignes à vérifier* masque les autres, ce qui permet de parcourir vite une
longue liste.

## Dans l’application, sur un service

L’application fait la dernière étape pour vous. Partagez le texte avec Trackhop, ou ouvrez *Comptes ›
File › Coller une liste* : les lignes « Artiste - Titre » deviennent une **playlist de fichier**, et
*Envoyer vers un service* en fait une playlist sur un service que vous avez connecté (Spotify, YouTube
Music, Apple Music, TIDAL, Deezer et les autres), chaque titre étant cherché comme le fait une
synchronisation. Plus de détails sur les fichiers et les listes dans
[Export a playlist to CSV or M3U](export-playlist-csv#and-back-in) (en anglais).

## Vous avez déjà un fichier ?

Pas besoin de retaper un CSV, un M3U ou une playlist exportée d’ailleurs :
[Convertir un fichier de playlist](/convert) en change le format, et
[Réorganiser une playlist](/fr/reorder) en change l’ordre ([comment](trier-playlist-ordre-alphabetique)).
