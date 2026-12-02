# Finday

Application Android unifiée : appels, SMS/MMS et contacts, entièrement locale.
Aucun compte, aucun serveur, aucune publicité ni traceur : les données de
communication ne quittent jamais le téléphone.

La spécification de référence est le cahier des charges fonctionnel v2.0
(décembre 2026). Les sections citées dans le code (« CDC 6 ») y renvoient.

## Construire

Finday n'est pas construite sur un poste local : chaque envoi sur GitHub
lance la CI (`.github/workflows/android.yml`), qui exécute les tests
unitaires et produit une version de test.

- **Version de test** : identifiant `com.finday.app.test`, signée avec la clé
  versionnée `app/test.p12`. Elle s'installe par-dessus la précédente sans
  perdre les réglages. Téléchargement : onglet *Actions*, dernière exécution,
  artefact `finday-test-apk`.
- **Version optimisée** : lancée à la main (*Run workflow*), réduite par R8.
  Signée avec la clé de publication si les secrets `FINDAY_KEYSTORE_BASE64`,
  `FINDAY_KEYSTORE_PASSWORD`, `FINDAY_KEY_ALIAS` et `FINDAY_KEY_PASSWORD`
  existent, sinon avec la clé de test.

Pile : Kotlin 2.1, Jetpack Compose (Material 3), Room, DataStore,
WorkManager, Biometric, Coil. Android 8.0 (API 26) minimum, cible API 35.

## Téléchargement

Chaque envoi sur `main` republie la publication « test » du dépôt :

- `finday-test.apk` : version de test (`com.finday.app.test`), environ 14 Mo ;
- `finday.apk` : version optimisée par R8 (`com.finday.app`), environ 3 Mo,
  signée pour l'instant avec la clé de test.

Lien direct : https://github.com/nandrianina-02/Finday/releases/download/test/finday-test.apk

Google Play Protect bloque l'installation hors magasin d'une application qui
demande l'accès aux SMS : désactiver l'analyse le temps d'installer
(Play Store, Play Protect, réglages).

## Fonctions

- **Messages** : catégories automatiques, filtres, épingles, archives, spam,
  codes OTP, liens et codes USSD cliquables, réponses rapides, brouillons
  chiffrés, MMS (réception, téléchargement, envoi de photos, vidéos, fichiers
  et contacts), partage depuis d'autres applications.
- **Appels** : journal groupé et filtré, clavier avec recherche T9, USSD,
  messagerie vocale, écran d'appel (attente, muet, sortie audio, DTMF,
  conférence), blocage de numéros.
- **Contacts** : répertoire alphabétique, fiche avec historique unifié,
  éditeur avec photo, groupes, doublons, import et export VCF.
- **Général** : recherche globale, double SIM, verrouillage biométrique,
  sauvegarde locale chiffrée, thèmes et accents, français, malgache et
  anglais, tablettes et pliables, widget, réception avant déverrouillage.

## Premier essai sur un téléphone

1. Installer l'APK de test (autoriser les sources inconnues).
2. Suivre l'accueil : rôle SMS, rôle Téléphone, autorisations, réglage de la
   batterie. Chaque étape peut être passée ; Finday reste utilisable en mode
   dégradé et le signale.
3. Pour revenir à l'ancienne application : Paramètres de Finday,
   *Autorisations et applications par défaut*.

## Organisation du code

```
app/src/main/java/com/finday/app/
  FindayApp.kt, MainActivity.kt   assemblage des dépendances, intentions entrantes
  core/      thème, réglages, base Room, sécurité (Keystore), journal local,
             outils purs testés (numéros, OTP, catégories, liens, dates, vCard),
             composants communs (avatar, logo animé, chargement, autorisations)
  data/      accès aux fournisseurs Android : contacts, journal d'appels,
             SMS/MMS, SIM, blocage, sauvegarde
  ui/        écrans : messages, appels, contacts, paramètres, recherche,
             accueil, verrouillage, navigation
  sms/       réception, notifications et actions des SMS
  telecom/   service d'appel (InCallService), écran d'appel, notifications
```

Les SMS, appels et contacts restent dans les fournisseurs Android ; la base
Room ne contient que ce qui est propre à Finday (épingles, archives,
brouillons chiffrés, réponses rapides, catégories corrigées, mots anti-spam).

## Décisions à valider (CDC, note de version)

| Sujet | État dans le code |
|---|---|
| Android minimum | API 26, comme proposé |
| Distribution | APK direct par la CI ; Google Play non préparé |
| Langues | Français, malgache et anglais ; le malgache reste à faire relire |
| RCS | Exclu |
| Couleur par défaut | Bleu `#1E6FE8`, cinq palettes au choix |
