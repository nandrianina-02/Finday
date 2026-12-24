# Finday

Application Android native (Kotlin, Jetpack Compose) : téléphone, SMS/MMS,
contacts, fonctionnement entièrement local. Voir `README.md`.

Après une modification fonctionnelle, commiter et pousser sur
https://github.com/nandrianina-02/Finday.git sans demander.

## Construction

Jamais sur le poste local : la CI GitHub Actions compile, teste et produit
l'APK. Vérifier que la construction est verte après chaque envoi
(API publique `actions/runs`, annotations des `check-runs` en cas d'échec).

## Règles de rendu

- Aucun emoji, nulle part : interface, code, commits.
- Design naturel d'application native, pas « design IA » : listes pleine
  largeur à filets, icônes nues (Material Symbols arrondis), en-têtes de
  section en petit texte d'accent en casse normale, cartes seulement quand
  elles groupent réellement, textes courts. Pas de carrés d'icône teintés,
  pas de surtitres en majuscules, pas de grande icône ronde centrée.
- Identité propre (CDC 14.3) : ne copier ni la forme des bulles, ni les
  couleurs, ni les icônes de WhatsApp ou Google Messages. Jamais de coches de
  lecture, « en ligne », réactions ou « en train d'écrire » en SMS.
- Couleurs uniquement par `MaterialTheme.colorScheme` et `FindayTheme.colors`
  (`core/theme/Theme.kt`).
- Animations : 150 à 400 ms, discrètes, sans rebond ni rotation ; elles
  accompagnent un changement d'état. Chargement : `FindayLoader`, pas la roue
  générique. Durées et courbes : `core/ui/Mouvement.kt`. Exceptions voulues par le
  propriétaire, à ne pas « corriger » : le double saut du bouton Répondre
  (`sautAppel`), le geste des icônes d'onglet (`IconeOnglet` : combiné qui sonne,
  roue qui tourne) et les animations des émojis seuls dans un message.

## Conventions

- Interface, commentaires et messages en français. Commentaires « pourquoi »,
  avec la section du cahier des charges (« CDC 7 »).
- Historique des versions : à chaque modification visible par l'utilisateur, ajouter une
  entrée en tête de `core/update/Changelog.kt` et ses textes dans
  `strings_changelog.xml` (français, anglais, malgache), un changement par ligne.
- Textes de l'interface dans `res/values/strings*.xml` (un fichier par
  domaine, clés préfixées) pour permettre le malgache et l'anglais (CDC 15).
- Ne jamais journaliser le contenu d'un message, un numéro, un code OTP ou
  une réponse USSD (CDC 17). `Journal` n'enregistre que des événements.
- Une fonction indisponible est signalée, jamais simulée (CDC 22).
- Les écritures dans les SMS exigent le rôle SMS par défaut ; vérifier
  `Roles` et proposer le rôle plutôt qu'échouer en silence.

## Pièges connus

- Kotlin imbrique les commentaires : un « /* » dans un commentaire (chemin
  `content://mms/*`) casse tout le fichier.
- Plusieurs enfants dans un `Box` ou un item de `LazyColumn` se superposent :
  les envelopper dans une `Column`.
- La version de test n'est pas débogable exprès (défilement fluide sur les
  téléphones d'entrée de gamme).
