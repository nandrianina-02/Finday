# Annonces de l'agent Finday

L'agent « Finday » est un expéditeur officiel auquel on ne peut pas répondre. Il
apparaît dans la liste des messages des personnes dont la messagerie Internet
est connectée. Il relève ce fichier toutes les six heures (avec réseau) et à
chaque ouverture de l'application (au plus toutes les 30 minutes).

Les mises à jour et les nouveautés de la version installée sont annoncées
automatiquement : rien à écrire ici pour elles.

## Publier une annonce

Ajouter un objet dans `messages` de `annonces.json`, puis pousser sur `main` :

```json
{
  "messages": [
    {
      "id": "2026-12-10-maintenance",
      "date": "2026-12-10T08:00:00Z",
      "texte": {
        "fr": "La messagerie Internet sera en maintenance ce soir de 22 h à 23 h.",
        "en": "Internet messaging will be under maintenance tonight from 10 to 11 pm.",
        "mg": "Hisy fikojakojana ny hafatra amin'ny Internet anio alina amin'ny 10 ora ka hatramin'ny 11 ora."
      },
      "lien": "https://github.com/nandrianina-02/Finday",
      "versionMin": 0,
      "versionMax": 999999
    }
  ]
}
```

- `id` : unique et définitif. Un téléphone n'affiche jamais deux fois le même
  identifiant ; modifier le texte d'une annonce déjà reçue ne la change pas.
- `date` : au format ISO 8601, en UTC.
- `texte` : `fr` est obligatoire ; `en` et `mg` sont facultatifs (le français
  sert à défaut).
- `lien` : facultatif, en `https://` seulement ; il ajoute un bouton « Ouvrir ».
- `versionMin` et `versionMax` : facultatifs ; ils limitent l'annonce à
  certaines constructions (numéro de construction de la CI).

Ne jamais y mettre de données personnelles : le fichier est public.
