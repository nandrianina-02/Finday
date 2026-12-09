# Publication de Finday sur Google Play

Ce dossier réunit tout ce que demande la console Google Play. Les textes
sont prêts à copier ; les parties entre crochets sont à compléter par le
propriétaire du compte.

## 1. Étapes, dans l'ordre

1. **Compte développeur** : https://play.google.com/console, frais uniques
   de 25 $, vérification d'identité (pièce d'identité, adresse, téléphone).
2. **Politique de confidentialité en ligne** : publier
   `docs/politique-de-confidentialite.html` avec GitHub Pages (Paramètres du
   dépôt, Pages, branche `main`, dossier `/docs`). Adresse obtenue :
   `https://nandrianina-02.github.io/Finday/politique-de-confidentialite.html`.
   Compléter d'abord l'adresse de contact dans la page.
3. **Créer l'application** dans la console : nom « Finday », langue par
   défaut français, application gratuite.
4. **Play App Signing** (signature par Google) : accepter. Google garde la
   clé de signature définitive ; vous ne gérez qu'une **clé d'importation**.
5. **Clé d'importation** : à créer une seule fois sur un poste de confiance
   (Android Studio, *Build > Generate Signed Bundle*, ou `keytool`), puis
   poser dans les secrets du dépôt GitHub :
   `FINDAY_KEYSTORE_BASE64` (fichier encodé en base64),
   `FINDAY_KEYSTORE_PASSWORD`, `FINDAY_KEY_ALIAS`, `FINDAY_KEY_PASSWORD`.
   Ne jamais la versionner. Sans ces secrets, le paquet AAB de la CI est
   signé avec la clé de test et sera refusé par Google Play.
6. **Paquet AAB** : chaque envoi sur `main` produit l'artefact `finday-aab`
   (onglet Actions). Pour une version signée avec la clé d'importation, lancer
   la tâche « version-publiee » (*Run workflow*).
7. **Test fermé obligatoire** (comptes personnels créés depuis fin 2023) :
   au moins **12 testeurs** inscrits pendant **14 jours d'affilée** avant de
   pouvoir demander la production. Créer une liste de testeurs (adresses
   Gmail), partager le lien d'inscription, garder les 12 inscrits actifs.
8. **Déclaration des autorisations** SMS et journal d'appels (section 4),
   avec une vidéo de démonstration.
9. **Sécurité des données** (section 5), **classification du contenu**
   (questionnaire : application de communication, aucun contenu sensible),
   **public cible** (18 ans et plus, ou 13 ans et plus selon votre choix).
10. **Demande de mise en production** après les 14 jours de test.

## 2. Fiche du Play Store

**Catégorie** : Communication. **Contact** : [adresse e-mail publique].

### Français

- **Titre** (30 caractères max) : Finday – SMS, appels, contacts
- **Description courte** (80 max) : Vos SMS, appels et contacts réunis, sans compte ni serveur. Tout reste local.
- **Description longue** :

> Finday réunit vos SMS et MMS, vos appels et vos contacts dans une seule application, claire et légère.
>
> **Tout reste sur votre téléphone.** Pas de compte, pas de serveur, pas de publicité, pas de traceur. Vos messages ne quittent jamais l'appareil.
>
> **Messages**
> - Tri automatique : personnes, services, codes, promotions
> - Bouton « Copier le code » pour les codes de vérification
> - MMS : photos, vidéos, contacts
> - Envoi programmé, réponses rapides, messages importants
> - Conversations épinglées, archivées, privées
>
> **Appels**
> - Clavier avec recherche des contacts
> - Codes USSD et accès direct à MVola, Orange Money et Airtel Money
> - Écran d'appel complet : attente, haut-parleur, Bluetooth, conférence
> - Opérateur affiché pour les numéros inconnus
> - Blocage des numéros indésirables
>
> **Contacts**
> - Fiche avec tout l'historique d'appels et de SMS
> - Groupes, photos, doublons, rappels d'anniversaire
> - Partage par QR code, import et export VCF
>
> **Pour Madagascar** : double SIM, carnet mobile money calculé sur le téléphone, français, malgache et anglais.
>
> **Sauvegarde locale** chiffrée, dans le dossier de votre choix.

### English

- **Title**: Finday – SMS, calls, contacts
- **Short description**: Your SMS, calls and contacts together, no account, no server. Everything stays local.
- **Full description**:

> Finday brings your SMS and MMS, calls and contacts together in one clear, lightweight app.
>
> **Everything stays on your phone.** No account, no server, no ads, no trackers. Your messages never leave the device.
>
> **Messages**: automatic sorting (people, services, codes, promotions), one-tap copy of verification codes, MMS with photos, videos and contacts, scheduled sending, quick replies, starred, pinned, archived and private conversations.
>
> **Calls**: dialer with contact search, USSD codes and direct access to MVola, Orange Money and Airtel Money, full call screen (hold, speaker, Bluetooth, conference), carrier shown for unknown numbers, number blocking.
>
> **Contacts**: full call and SMS history per contact, groups, photos, duplicates, birthday reminders, QR code sharing, VCF import and export.
>
> **Made for Madagascar**: dual SIM, on-device mobile money ledger, French, Malagasy and English. Encrypted local backup in the folder of your choice.

### Malagasy

- **Lohateny** : Finday – SMS, antso, mpifandray
- **Famaritana fohy** : Ny SMS, antso ary mpifandray miaraka, tsy misy kaonty na mpizara. Eto an-toerana daholo.
- **Famaritana feno** :

> Atambatr'i Finday ao anaty fampiharana iray mazava sy maivana ny SMS sy MMS, ny antso ary ny mpifandray aminao.
>
> **Mijanona ao amin'ny findainao daholo ny zava-drehetra.** Tsy misy kaonty, mpizara, doka na fanaraha-maso. Tsy mivoaka ny finday mihitsy ny hafatrao.
>
> **Hafatra** : fanasokajiana ho azy (olona, sampan-draharaha, kaody, tolotra), fandikana kaody fanamarinana indray tsindry, MMS misy sary, horonantsary ary mpifandray, fandefasana voafandahatra, valiny haingana, hafatra manan-danja, resaka voahombo, voatahiry ary miafina.
>
> **Antso** : fitendry miaraka amin'ny fikarohana mpifandray, kaody USSD sy fidirana mivantana amin'ny MVola, Orange Money ary Airtel Money, efijery antso feno, opérateur aseho ho an'ny laharana tsy fantatra, fanakanana laharana.
>
> **Mpifandray** : tantaran'ny antso sy SMS isaky ny mpifandray, vondrona, sary, tsingerin-taona, fizarana amin'ny QR code, fanafarana sy fanondranana VCF.
>
> **Natao ho an'i Madagasikara** : SIM roa, kahie mobile money kajiana ao amin'ny finday, frantsay, malagasy ary anglisy. Tahiry voaaro ao amin'ny lahatahiry safidinao.

### Captures à fournir

Téléphone, au moins 2 (8 au plus), format 9:16, thème clair puis sombre :

1. Liste des conversations avec les catégories.
2. Discussion avec un code de vérification et le bouton « Copier le code ».
3. Clavier avec les raccourcis mobile money.
4. Écran d'appel en cours.
5. Fiche contact avec l'historique unifié.
6. Carnet mobile money.
7. Paramètres, avec la sauvegarde locale.

Image de présentation 1024 × 500 : logo Finday sur fond bleu, sans texte
promotionnel trompeur. Icône 512 × 512 : celle de l'application.

## 3. Ce qui distingue l'application (pour l'examen)

Finday est un **gestionnaire SMS par défaut** et un **gestionnaire
Téléphone par défaut** : elle demande ces rôles au premier lancement,
fonctionne en mode réduit sans eux, et n'utilise les autorisations
sensibles que pour ces fonctions.

## 4. Déclaration des autorisations (formulaire « Permissions Declaration »)

**Fonction principale** : application SMS par défaut et application
Téléphone par défaut (case « Default SMS handler » et « Default Phone
handler »).

Texte à coller :

> Finday is a complete SMS/MMS, phone and contacts app. When the user sets it
> as the default SMS app, it uses READ_SMS, SEND_SMS, RECEIVE_SMS,
> RECEIVE_MMS and RECEIVE_WAP_PUSH to display conversations, send and
> receive messages and MMS, which is its core function. When the user sets it
> as the default Phone app, it uses READ_CALL_LOG and WRITE_CALL_LOG to
> display, filter and delete the call history, and to show missed calls,
> which is its core function. Finday has no account and no server: no SMS,
> call log or contact data ever leaves the device. Without these default
> roles, Finday asks the user to set it as default and limits itself to what
> Android allows.

Version française, pour mémoire :

> Finday est une application complète de SMS/MMS, de téléphone et de
> contacts. Quand l'utilisateur la définit comme application SMS par défaut,
> elle utilise READ_SMS, SEND_SMS, RECEIVE_SMS, RECEIVE_MMS et
> RECEIVE_WAP_PUSH pour afficher les conversations, envoyer et recevoir
> messages et MMS, sa fonction principale. Quand l'utilisateur la définit
> comme application Téléphone par défaut, elle utilise READ_CALL_LOG et
> WRITE_CALL_LOG pour afficher, filtrer et supprimer l'historique des appels et
> signaler les appels manqués. Finday n'a ni compte ni serveur : aucune donnée
> de SMS, d'appel ou de contact ne quitte l'appareil.

**Vidéo de démonstration** (YouTube non répertoriée, 1 à 2 minutes) :
lancement, demande des rôles SMS et Téléphone, réception et envoi d'un SMS,
affichage du journal d'appels, appel entrant.

Autres autorisations sensibles à justifier si la console les relève :

| Autorisation | Usage |
|---|---|
| `SCHEDULE_EXACT_ALARM` | Envoi programmé d'un SMS à l'heure choisie par l'utilisateur |
| `REQUEST_INSTALL_PACKAGES` | Uniquement pour la version distribuée hors Play Store (mise à jour intégrée). **À retirer de la version Play Store**, que Google met à jour lui-même |
| `USE_FULL_SCREEN_INTENT` | Écran d'appel entrant, fonction d'une application Téléphone |
| `CAMERA` | Lecture d'un QR code de contact, à la demande de l'utilisateur |

## 5. Sécurité des données (formulaire « Data safety »)

Mis à jour pour la messagerie Internet et Finday sur le web (fonctions
facultatives, désactivées par défaut, mais présentes dans l'application :
Google exige de les déclarer).

- **Collecte ou partage de données ?** Oui, collecte (pas de partage) :
  | Type de données (catégories Google) | Collectée | Facultative | Finalité |
  |---|---|---|---|
  | Numéro de téléphone (Infos personnelles) | Oui | Oui (messagerie Internet) | Fonctionnement de l'app, gestion du compte |
  | Nom (Infos personnelles) | Oui | Oui | Fonctionnement de l'app |
  | Adresse e-mail (si connexion Google) | Oui | Oui | Gestion du compte |
  | SMS ou MMS (Messages) | Oui, chiffrés de bout en bout | Oui (Finday sur le web) | Fonctionnement de l'app |
  | Autres messages dans l'app (Messages) | Oui, chiffrés de bout en bout | Oui (messagerie Internet) | Fonctionnement de l'app |
  | Journal d'appels (Contacts / Journal d'appels) | Oui, chiffré de bout en bout | Oui (Finday sur le web) | Fonctionnement de l'app |
  | Contacts (noms) | Oui, chiffrés de bout en bout | Oui (Finday sur le web) | Fonctionnement de l'app |
  | Identifiants de l'appareil (jeton Firebase) | Oui | Oui (notifications Internet) | Fonctionnement de l'app |
  | Journaux de plantage (Infos et performances de l'appli) | Oui, anonymes | Oui (désactivés par défaut, réglage « Envoyer les rapports de plantage ») | Analyses (correction des plantages) |
  | Infos sur l'appareil (Infos et performances de l'appli, Diagnostics) | Oui, avec le rapport de plantage seulement | Oui (même réglage) | Analyses |
  Rapports de plantage : l'envoi est facultatif, désactivé par défaut, et le
  rapport ne contient que le modèle du téléphone, les versions de Finday et
  d'Android, un identifiant aléatoire et des noms de classes et lignes de pile
  (jamais le message d'une exception, ni contenu, numéro ou compte). Il part
  sans session, au lancement suivant, et le fichier est effacé une fois accepté
  ou si le réglage est désactivé. Conservation côté serveur : 30 jours. Ces
  données ne sont pas liées à l'identité de l'utilisateur.
  Les fragments d'empreinte envoyés pour la découverte des contacts ne
  permettent pas d'identifier un numéro : ils ne constituent pas une collecte
  du répertoire, mais le mentionner dans la description reste prudent.
- **Chiffrement en transit** : oui (HTTPS partout, et chiffrement de bout en
  bout du contenu).
- **Suppression des données** : oui, depuis l'application (effacement des
  copies du web) et par la suppression du compte dans UniChat ; indiquer
  l'adresse de la politique de confidentialité.
- **Données traitées de façon éphémère** : non.
- **Publicités** : non.

### Déclaration des autorisations sensibles

Finday demande à être l'application SMS et Téléphone par défaut : c'est le
cas d'usage autorisé pour READ_SMS, SEND_SMS, RECEIVE_SMS, READ_CALL_LOG et
WRITE_CALL_LOG. La vidéo de démonstration exigée doit montrer le choix de
Finday comme application par défaut, la lecture et l'envoi d'un SMS, et le
journal d'appels. Préciser que la copie vers le web est facultative,
désactivée par défaut, chiffrée de bout en bout, et sert l'utilisateur
lui-même (lecture sur son ordinateur).

### Variante Google Play

La construction produit désormais deux variantes : `direct` (APK de GitHub,
mise à jour intégrée) et `play` (sans REQUEST_INSTALL_PACKAGES ni mise à jour
intégrée). Le paquet à déposer est l'artefact `finday-play-aab` du travail
« version-publiee » (lancé à la main, signé par la clé de publication des
secrets du dépôt).

### Enregistrement d'appel

La fonction est présente dans les deux variantes. Points à vérifier avant le
dépôt sur Google Play, dont la politique encadre l'enregistrement d'appel :

- Finday n'utilise ni l'API d'accessibilité ni la source d'appel système : il
  enregistre le micro, à l'initiative de la personne (bouton ou réglage
  automatique désactivé par défaut), avec un voyant visible et un rappel
  de prévenir le correspondant. À confirmer à la lecture de la politique en
  vigueur (« Autorisations et API qui accèdent à des données sensibles »).
- `FOREGROUND_SERVICE_MICROPHONE` : le formulaire des services de premier plan
  (Android 14) demande une description et une vidéo pour le type microphone.
- Sécurité des données : les enregistrements restent sur l'appareil et ne sont
  pas transmis ; à déclarer comme audio traité localement, non collecté.
- Si Google refusait la fonction, la retirer de la variante `play` seulement
  (la page Enregistrements et le bouton sont isolés dans `ui/enregistrements`).

## 6. À vérifier avant l'envoi

- [ ] Adresse de contact remplie dans la politique de confidentialité.
- [ ] Clé d'importation créée et posée dans les secrets du dépôt.
- [x] `REQUEST_INSTALL_PACKAGES` et la mise à jour intégrée retirés de la
      variante Play Store (variante `play`).
- [ ] Politique de confidentialité publiée à jour (messagerie Internet, web).
- [ ] Vidéo de démonstration des autorisations SMS et appels.
- [ ] Nom « Finday » libre (recherche dans le Play Store et à l'OMPIC / INPI
      selon le pays visé).
- [ ] Captures prises sur un vrai téléphone, sans numéro ni message
      personnel visible.
