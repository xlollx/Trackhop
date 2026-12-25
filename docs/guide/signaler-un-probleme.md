---
title: "Signaler un problème de Trackhop"
description: "Comment signaler un problème de Trackhop avec son journal : quoi indiquer, comment exporter le journal sans GitHub, et ce qui rend un signalement utile."
lang: fr
i18n: reporting-a-problem
---

# Signaler un problème

1. Si tu peux, reproduis-le une fois, pour que le journal soit frais.
2. *Réglages → Avancé → Journal → Signaler sur GitHub* ouvre une nouvelle issue GitHub avec le rapport déjà rempli. Les issues sont publiques : relis-la, retire ce que tu ne veux pas montrer, ajoute une ou deux phrases sur ce que tu faisais, et envoie-la.
3. Pas de compte GitHub ? *Exporter le journal*, sur la même page, enregistre le rapport et tout le journal dans un fichier texte à joindre ou à envoyer. Si *Réglages → Avancé → Afficher les outils développeur* est activé, *Partager les détails techniques* donne le rapport sous forme de texte. Du journal de Trackhop Bridge, si tu l’utilises, seules les 600 dernières lignes y figurent.

Le rapport contient la version de l’app et d’Android, les connecteurs connectés, les syncs avec leurs services source et cible, les dernières exécutions avec leurs chiffres, et les dernières lignes du journal. Trackhop retire ce qu’il reconnaît comme privé : jetons et mots de passe, adresses de tes serveurs, e-mails, noms de compte et noms dans les chemins de dossiers. Il ne reconnaît pas tout, et les noms de playlists, de titres et d’artistes restent dans le rapport de l’app : lis-le avant de le publier. (Le rapport d’un serveur Trackhop retire aussi ces noms, sauf si tu demandes à les inclure. Un nom d’une ou deux lettres peut quand même rester : relis aussi ce rapport.)

Ce qui rend un signalement utile :

- ce que tu attendais, et ce qui s’est passé à la place ;
- la sync concernée et l’heure où elle a tourné (le journal est dans l’ordre chronologique) ;
- pour une mauvaise correspondance : le titre source, le titre choisi et, si tu le connais, le bon.

Problèmes de sécurité : voir [SECURITY.md](https://github.com/xlollx/Trackhop/blob/main/SECURITY.md) (en anglais), pas une issue publique.

[Premiers pas](premiers-pas) · [Dépannage](depannage) · [Toutes les pages du guide](./)
