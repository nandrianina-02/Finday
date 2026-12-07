# Annonces de l'agent Finday

L'agent « Finday » est un expéditeur officiel auquel on ne peut pas répondre. Il
apparaît dans la liste des messages des personnes dont la messagerie Internet
est connectée. Il relève les annonces toutes les six heures (avec réseau), à
chaque ouverture de l'application (au plus toutes les 30 minutes) et quand le
serveur le réveille par Firebase (sujet `finday-annonces`).

Les mises à jour et les nouveautés de la version installée sont annoncées
automatiquement : rien à écrire pour elles. Une version minimale exigée
(réglage « versionMin » de l'administration) fait aussi apparaître un message
« Mise à jour requise ».

## Publier une annonce

Les annonces se publient désormais depuis l'administration d'UniChat, onglet
**Finday** : texte en français (obligatoire), en anglais et en malgache
(facultatifs, le français sert à défaut), lien `https://` facultatif, compte
visé facultatif, versions concernées facultatives, et choix de notifier ou non.
Le fichier `annonces.json` de ce dépôt n'est plus lu.

- L'identifiant d'une annonce est définitif : un téléphone n'affiche jamais deux
  fois la même annonce (`annonce-<id>`), et modifier un texte déjà reçu ne le
  change pas.
- `versionMin` et `versionMax` limitent l'annonce à certaines constructions
  (numéro de construction de la CI).
- Une annonce retirée dans l'administration n'est plus servie, mais celles déjà
  reçues restent dans la conversation de l'agent.
