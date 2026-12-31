---
bridge: false
title: "Spotify et plus dans la version Google Play, en 3 étapes"
description: "Trackhop de Google Play ne se connecte pas à Spotify, YouTube Music ou Amazon Music ? Ajoute l’app gratuite Trackhop Bridge, ou prends la version GitHub."
lang: fr
i18n: google-play-version
---

# Spotify et les autres dans la version Google Play, en trois étapes

Trackhop de Google Play n’utilise que les interfaces officielles des services. Certaines demandent des choses qu’on n’a pas d’habitude : Spotify veut une app de développeur à ton nom, YouTube Music une clé Google Cloud, et Amazon Music n’a aucune interface ouverte. L’app gratuite **Trackhop Bridge** ajoute la connexion rapide pour tous : tu te connectes sur la page du service, comme dans un navigateur, et rien d’autre.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Télécharger Trackhop Bridge</a></p>

## Avant de commencer

La connexion rapide passe par les mêmes interfaces web que les lecteurs des services, pas par leurs API officielles. C’est contraire aux conditions d’utilisation de ces services, ça peut cesser de marcher quand un service change quelque chose et, dans le pire des cas, un service pourrait restreindre le compte avec lequel tu te connectes. Ton mot de passe n’est saisi que sur la page du service et n’est jamais conservé. En détail : [Connector plugins](/plugin-interface) (en anglais).

## 1. Télécharge

Ouvre cette page sur ton téléphone et touche **Télécharger Trackhop Bridge**. Sur la page qui s’ouvre, touche le fichier dont le nom finit par `.apk` (sous *Assets*). Ton navigateur peut dire que le fichier est peut-être dangereux : c’est l’avertissement affiché pour toute app hors de Google Play. Bridge est open source : son code est sur [GitHub](https://github.com/xlollx/Trackhop-Bridge).

## 2. Autorise l’installation, une seule fois

Ouvre le fichier téléchargé. Android demande si ton navigateur peut installer des apps : touche **Paramètres**, autorise les installations depuis cette source, reviens en arrière et touche **Installer**. Ça ne se fait qu’une fois ; tu peux ensuite couper l’interrupteur.

## 3. Ouvre-la et connecte-toi

Ouvre **Trackhop Bridge** et touche le service, par exemple **Spotify**. Lis l’avertissement, connecte-toi sur la page de Spotify, et c’est fini : de retour dans Trackhop, *Comptes › Ajouter un connecteur* affiche maintenant Spotify avec la connexion rapide. Bridge te prévient quand une nouvelle version sort.

## Ou bien : une seule app avec tout dedans

L’[APK de Trackhop sur GitHub](https://github.com/xlollx/Trackhop/releases/latest) (et la version de [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)) contient déjà ces connexions, donc pas besoin de Bridge, et la version GitHub installe ses mises à jour en un geste. Avant de désinstaller la version Google Play, enregistre une sauvegarde (*Réglages › Sauvegarde et restauration*) et garde le fichier hors de l’app : la désinstallation efface ses données. Ensuite, désinstalle, installe cette version et restaure la sauvegarde, étape par étape dans [Switching between builds](versions#switching-between-builds) (en anglais).

[Premiers pas](premiers-pas) · [Dépannage](depannage) · [Toutes les pages du guide](./)
