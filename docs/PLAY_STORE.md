# Publication de Finday sur Google Play

Ce dossier réunit ce que demande la console Google Play. Les textes sont
prêts à copier. Éditeur : Todisoa Nandrianina. Contact public :
todisoa.nandrianina.r@gmail.com.

Adresses publiques (GitHub Pages, dossier `docs/` de la branche `main`) :

- Politique de confidentialité :
  https://nandrianina-02.github.io/Finday/politique-de-confidentialite.html
- Suppression du compte et des données :
  https://nandrianina-02.github.io/Finday/suppression-compte.html

## 1. Étapes, dans l'ordre

1. **Compte développeur** : https://play.google.com/console, frais uniques
   de 25 $, vérification d'identité.
2. **Pages publiques** : activer GitHub Pages (Paramètres du dépôt, Pages,
   branche `main`, dossier `/docs`) et vérifier que les deux adresses
   ci-dessus s'ouvrent.
3. **Créer l'application** : nom « Finday », langue par défaut français,
   application gratuite, catégorie Communication.
4. **Play App Signing** : accepter. La clé de publication des secrets
   `FINDAY_KEYSTORE_*` du dépôt sert de clé d'importation.
5. **Paquet** : artefact `finday-play-aab` du travail « version-publiee »
   (variante `play` : sans REQUEST_INSTALL_PACKAGES, sans mise à jour
   intégrée, sans demande d'exclusion de l'optimisation de batterie).
6. **Test fermé obligatoire** (comptes personnels) : au moins **12 testeurs**
   inscrits pendant **14 jours d'affilée** avant de pouvoir demander la
   production. Créer une liste de testeurs (adresses Gmail), partager le
   lien d'inscription, garder les 12 inscrits actifs pendant les 14 jours.
7. Remplir, dans « Contenu de l'application » : politique de
   confidentialité, accès aux applications (section 6), annonces (aucune),
   classification du contenu (application de communication), public cible
   (13 ans et plus au minimum), sécurité des données et suppression du
   compte (section 5), déclarations d'autorisations et de services de
   premier plan (section 4).
8. **Demande de mise en production** après les 14 jours de test.

## 2. Fiche du Play Store

**Catégorie** : Communication. **E-mail de contact** :
todisoa.nandrianina.r@gmail.com.

### Français

- **Titre** (30 caractères max) : Finday – SMS, appels, contacts
- **Description courte** (80 max) : SMS, appels et contacts réunis, en local. Messagerie Internet en option.
- **Description longue** :

> Finday réunit vos SMS et MMS, vos appels et vos contacts dans une seule application, claire et légère.
>
> **Local par défaut.** Vos messages, appels et contacts restent sur votre téléphone. Pas de publicité, pas de traceur. Les fonctions Internet sont facultatives : vous les activez si vous le voulez, et vous pouvez supprimer votre compte à tout moment depuis l'application.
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
> - Recharge par lecture de la carte à gratter
> - Écran d'appel complet : attente, haut-parleur, Bluetooth, conférence
> - Blocage des numéros indésirables
>
> **Contacts**
> - Fiche avec tout l'historique d'appels et de SMS
> - Groupes, photos, doublons, rappels d'anniversaire
> - Partage par QR code, import et export VCF
>
> **En option, par Internet**
> - Messages et appels gratuits entre utilisateurs de Finday, chiffrés de bout en bout
> - Finday sur le web : vos SMS sur l'ordinateur, chiffrés sur le téléphone
> - Sauvegarde chiffrée de vos discussions Internet dans votre Google Drive
>
> **Pour Madagascar** : double SIM, carnet mobile money calculé sur le téléphone, français, malgache et anglais.

### English

- **Title**: Finday – SMS, calls, contacts
- **Short description**: SMS, calls and contacts together, on your phone. Optional Internet messaging.
- **Full description**:

> Finday brings your SMS and MMS, calls and contacts together in one clear, lightweight app.
>
> **Local by default.** Your messages, calls and contacts stay on your phone. No ads, no trackers. Internet features are optional: you turn them on if you want, and you can delete your account at any time from the app.
>
> **Messages**: automatic sorting (people, services, codes, promotions), one-tap copy of verification codes, MMS with photos, videos and contacts, scheduled sending, quick replies, starred, pinned, archived and private conversations.
>
> **Calls**: dialer with contact search, USSD codes and direct access to MVola, Orange Money and Airtel Money, top-up by reading the scratch card, full call screen (hold, speaker, Bluetooth, conference), number blocking.
>
> **Contacts**: full call and SMS history per contact, groups, photos, duplicates, birthday reminders, QR code sharing, VCF import and export.
>
> **Optional, over the Internet**: free end-to-end encrypted messages and calls between Finday users; Finday on the web to read your SMS on a computer, encrypted on the phone; encrypted backup of your Internet chats in your Google Drive.
>
> **Made for Madagascar**: dual SIM, on-device mobile money ledger, French, Malagasy and English.

### Malagasy

- **Lohateny** : Finday – SMS, antso, mpifandray
- **Famaritana fohy** : SMS, antso ary mpifandray miaraka, ao amin'ny finday. Hafatra Internet raha tianao.
- **Famaritana feno** :

> Atambatr'i Finday ao anaty fampiharana iray mazava sy maivana ny SMS sy MMS, ny antso ary ny mpifandray aminao.
>
> **Eto an-toerana raha tsy ovaina.** Mijanona ao amin'ny findainao ny hafatra, ny antso ary ny mpifandray. Tsy misy doka na fanaraha-maso. Tsy voatery ny asa Internet : alefanao raha tianao, ary azonao fafana amin'ny fotoana rehetra ao amin'ny fampiharana ny kaontinao.
>
> **Hafatra** : fanasokajiana ho azy (olona, sampan-draharaha, kaody, tolotra), fandikana kaody fanamarinana indray tsindry, MMS misy sary, horonantsary ary mpifandray, fandefasana voafandahatra, valiny haingana, hafatra manan-danja, resaka voahombo, voatahiry ary miafina.
>
> **Antso** : fitendry miaraka amin'ny fikarohana mpifandray, kaody USSD sy fidirana mivantana amin'ny MVola, Orange Money ary Airtel Money, fampidiram-bola amin'ny famakiana ny karatra, efijery antso feno, fanakanana laharana.
>
> **Mpifandray** : tantaran'ny antso sy SMS isaky ny mpifandray, vondrona, sary, tsingerin-taona, fizarana amin'ny QR code, fanafarana sy fanondranana VCF.
>
> **Raha tianao, amin'ny Internet** : hafatra sy antso maimaim-poana voaaro hatramin'ny farany eo amin'ny mpampiasa Finday ; Finday amin'ny tranonkala hamakiana ny SMS amin'ny solosaina ; tahiry voaaro ao amin'ny Google Drive-nao.
>
> **Natao ho an'i Madagasikara** : SIM roa, kahie mobile money kajiana ao amin'ny finday, frantsay, malagasy ary anglisy.

### Captures à fournir

Téléphone, au moins 2 (8 au plus), format 9:16, sans numéro ni message
personnel visible :

1. Liste des conversations avec les catégories.
2. Discussion avec un code de vérification et le bouton « Copier le code ».
3. Clavier avec les raccourcis mobile money.
4. Écran d'appel en cours.
5. Fiche contact avec l'historique unifié.
6. Carnet mobile money.
7. Paramètres, Messagerie Internet (fonction facultative, désactivée).

Image de présentation 1024 × 500 : logo Finday sur fond bleu, sans texte
promotionnel trompeur. Icône 512 × 512 : celle de l'application.

## 3. Ce qu'il faut savoir pour l'examen

Finday est un **gestionnaire SMS par défaut** et un **gestionnaire
Téléphone par défaut**. Elle demande ces rôles à l'accueil, fonctionne en
mode réduit sans eux, et ne demande READ_SMS, RECEIVE_SMS, SEND_SMS,
READ_CALL_LOG et WRITE_CALL_LOG que lorsqu'elle tient le rôle
correspondant : sans lui, les écrans concernés proposent le rôle
(`core/ui/AccesParRole.kt`). Hors rôle SMS, le code de vérification de la
messagerie Internet est lu par l'API SMS User Consent des services Google
Play, qui ne transmet que le SMS accepté par la personne
(`unichat/ConsentementSms.kt`).

## 4. Déclarations à remplir

### 4.1 Autorisations SMS et journal d'appels

Formulaire « Sensitive app permissions » : cocher **Default SMS handler** et
**Default Phone handler**.

Texte à coller :

> Finday is a complete SMS/MMS, phone and contacts app. Its core function is
> to be the user's default SMS handler and default Phone handler; it asks for
> these roles at first launch and works in a reduced mode without them.
> As the default SMS handler it uses READ_SMS, SEND_SMS, RECEIVE_SMS,
> RECEIVE_MMS and RECEIVE_WAP_PUSH to display conversations and send and
> receive SMS and MMS. As the default Phone handler it uses READ_CALL_LOG and
> WRITE_CALL_LOG to display, filter and delete the call history and show
> missed calls. These permissions are only requested once the corresponding
> role is held. SMS, call log and contacts stay on the device by default.
> An optional feature, "Finday on the web", off by default and turned on only
> after an explicit consent screen, lets the user read their own SMS, call
> log and contacts on their own computer and send SMS from it: the data is
> end-to-end encrypted on the phone with a key held only by the user's linked
> devices, the server cannot read it, and turning the feature off deletes the
> server copies. When Finday is not the default SMS app, the verification
> code of the optional Internet messaging is read with the SMS User Consent
> API, not with READ_SMS.

Version française, pour mémoire :

> Finday est une application complète de SMS/MMS, de téléphone et de
> contacts. Sa fonction principale est d'être l'application SMS et
> l'application Téléphone par défaut ; elle demande ces rôles au premier
> lancement et fonctionne en mode réduit sans eux. Application SMS par
> défaut, elle utilise READ_SMS, SEND_SMS, RECEIVE_SMS, RECEIVE_MMS et
> RECEIVE_WAP_PUSH pour afficher les conversations, envoyer et recevoir SMS
> et MMS. Application Téléphone par défaut, elle utilise READ_CALL_LOG et
> WRITE_CALL_LOG pour afficher, filtrer et supprimer l'historique des appels
> et signaler les appels manqués. Ces autorisations ne sont demandées
> qu'une fois le rôle tenu. SMS, journal d'appels et contacts restent sur
> l'appareil par défaut. Une fonction facultative, « Finday sur le web »,
> désactivée par défaut et activée seulement après un écran de
> consentement, permet de lire ses propres SMS, appels et contacts sur son
> ordinateur et d'en envoyer des SMS : les données sont chiffrées de bout en
> bout sur le téléphone, le serveur ne peut pas les lire, et la
> désactivation efface les copies. Hors rôle SMS, le code de vérification de
> la messagerie Internet facultative est lu par l'API SMS User Consent, sans
> READ_SMS.

**Vidéo de démonstration** (YouTube non répertoriée, 1 à 2 minutes) :
lancement, demande des rôles SMS et Téléphone, réception et envoi d'un SMS,
journal d'appels, appel entrant, puis l'écran de consentement de Finday sur
le web.

### 4.2 Intention plein écran (USE_FULL_SCREEN_INTENT, Android 14)

Déclaration « Full-screen intent » : cas d'usage **appels** (« Calling »).
Texte : « Finday is the default Phone app and also receives Internet voice
calls. The full-screen intent shows the incoming call screen (phone calls
through InCallService, Internet calls declared as self-managed calls) when
the phone is locked. It is not used for any other notification. »

### 4.3 Services de premier plan (Android 14)

Formulaire « Foreground service permissions » : une description et un lien
vidéo par type.

| Service | Type | Description à coller |
|---|---|---|
| `appels.ServiceAppel` | `phoneCall` | Keeps an ongoing Internet voice call between Finday users alive while the screen is off or the app is in the background. The call is declared to Android as a self-managed call (MANAGE_OWN_CALLS, Core-Telecom). Started when the user places or answers a call, stopped when it ends. |
| `appels.ServiceAppel` | `microphone` | Captures the user's voice during that Internet call. The audio is end-to-end encrypted and sent only to the other participant; it is never stored by Finday's server. |
| `core.enregistrement.ServiceEnregistrement` | `microphone` | Records a phone call through the microphone when the user taps "Record" or has turned on automatic recording (off by default). A notification shows the recording in progress; the file stays on the device. |

Vidéo : un appel Internet passé écran éteint (notification d'appel en
cours), puis un enregistrement d'appel lancé par le bouton « Enregistrer ».

### 4.4 Autres autorisations à justifier si la console les relève

| Autorisation | Usage |
|---|---|
| `CAMERA` | Lecture d'un QR code (contact, liaison d'un appareil) et du code d'une carte à gratter, à la demande de la personne. Images non enregistrées, non envoyées. |
| `RECORD_AUDIO` | Voix des appels Internet ; enregistrement d'appel à l'initiative de la personne (fichier gardé sur le téléphone). |
| `MANAGE_OWN_CALLS` | Déclarer les appels Internet à Android (appel autogéré) : sonnerie application fermée, priorité face aux appels téléphoniques. |
| `READ_PHONE_NUMBERS` | Lire le numéro de la carte SIM pour proposer l'activation de la messagerie Internet sans saisie, et associer les SMS aux SIM. |
| `ANSWER_PHONE_CALLS` | Application Téléphone par défaut : répondre et raccrocher depuis l'écran d'appel et ses notifications. |
| `SCHEDULE_EXACT_ALARM` | Envoi programmé d'un SMS à l'heure choisie ; autorisation accordée par la personne dans les réglages d'Android. |
| `USE_FULL_SCREEN_INTENT` | Voir 4.2. |
| `REQUEST_INSTALL_PACKAGES`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Absentes de la variante `play`. |

### 4.5 Enregistrement d'appel

Finday n'utilise ni l'API d'accessibilité ni la source audio d'appel du
système : elle enregistre le micro, à l'initiative de la personne (bouton,
ou réglage automatique désactivé par défaut), avec un voyant et un rappel
de prévenir le correspondant. Les fichiers restent sur l'appareil. Si
Google refusait la fonction, la retirer de la variante `play` seulement
(page et bouton isolés dans `ui/enregistrements`).

## 5. Sécurité des données et suppression du compte

### 5.1 Questions générales

- **Collecte ou partage de données ?** Oui, collecte. Pas de partage au
  sens de Google : Cloudflare, Google (Firebase, connexion, Drive, ML Kit)
  et Mess agissent comme prestataires pour le compte de l'éditeur.
- **Chiffrement en transit** : oui (HTTPS partout ; contenus en plus
  chiffrés de bout en bout).
- **Comptes** : création possible et facultative, par numéro de téléphone
  ou compte Google.
- **Suppression des données** : oui. Dans l'application (Paramètres,
  Messagerie Internet, « Supprimer mon compte Internet ») et en ligne :
  https://nandrianina-02.github.io/Finday/suppression-compte.html
- **Publicité** : non.

Les règles de Google permettent de ne pas déclarer certaines données
chiffrées de bout en bout. Par prudence, et pour rester cohérent avec la
politique de confidentialité, elles sont déclarées ci-dessous.

### 5.2 Catégorie par catégorie

Toutes les données ci-dessous sont chiffrées en transit et aucune n'est
partagée.

| Catégorie Google | Type | Collectée | Facultative | Finalités | Origine |
|---|---|---|---|---|---|
| Position | Position approximative | Oui | Oui | Gestion du compte ; sécurité et prévention de la fraude | Ville et pays déduits de l'adresse IP à chaque connexion (liste des appareils, journal de sécurité 180 jours) |
| Infos personnelles | Nom | Oui | Oui | Fonctionnalités de l'appli ; gestion du compte | Nom affiché du compte Internet, nom du compte Google |
| Infos personnelles | Adresse e-mail | Oui | Oui | Gestion du compte | Connexion avec Google |
| Infos personnelles | ID utilisateur | Oui | Oui | Fonctionnalités de l'appli ; gestion du compte | Nom d'utilisateur, identifiant Google |
| Infos personnelles | Numéro de téléphone | Oui | Oui | Fonctionnalités de l'appli ; gestion du compte | Numéro vérifié par SMS |
| Messages | SMS ou MMS | Oui | Oui | Fonctionnalités de l'appli | Finday sur le web, chiffré de bout en bout |
| Messages | Autres messages dans l'appli | Oui | Oui | Fonctionnalités de l'appli | Messagerie Internet, chiffrée de bout en bout, effacée après remise (30 jours au plus) |
| Photos et vidéos | Photos | Oui | Oui | Fonctionnalités de l'appli | Vignettes des photos de contacts (Finday sur le web, chiffrées) ; photo de profil si ajoutée |
| Fichiers audio | Enregistrements vocaux | Non | – | – | Enregistrements d'appel gardés sur l'appareil ; voix des appels Internet chiffrée de bout en bout entre participants, jamais conservée |
| Contacts | Contacts | Oui | Oui | Fonctionnalités de l'appli | Finday sur le web (noms, numéros, chiffrés) ; fragments d'empreinte des numéros pour la découverte ; comptes ajoutés |
| Contacts | Journal d'appels (si la console le range ici) | Oui | Oui | Fonctionnalités de l'appli | Finday sur le web, chiffré de bout en bout |
| Infos et performances de l'appli | Journaux de plantage | Oui | Oui (désactivés par défaut) | Analyses | Rapports de plantage, sans lien avec un compte, 30 jours |
| Infos et performances de l'appli | Diagnostics | Oui | Oui | Analyses | Statistiques techniques de ML Kit lors de la lecture d'une carte à gratter ; modèle et versions dans les rapports de plantage |
| Identifiants de l'appareil ou autres | Identifiants de l'appareil ou autres | Oui | Oui | Fonctionnalités de l'appli | Jeton Firebase Cloud Messaging ; fabricant et modèle de l'appareil des sessions |
| Infos financières, santé, agenda, navigation, activité dans l'appli, fichiers | – | Non | – | – | Le carnet mobile money est calculé sur l'appareil, rien n'est envoyé |

**Découverte des contacts** : les fragments (6 caractères hexadécimaux du
SHA-256 sans sel de chaque numéro du répertoire et des correspondants SMS)
sont pseudonymisés, pas anonymes : un fragment correspond à environ trois
numéros malgaches. Ils partent automatiquement à la connexion à la
messagerie Internet, puis régulièrement, et ne sont pas conservés par le
serveur. Ils sont déclarés sous Contacts ; l'écran d'activation (réglages
et accueil) l'annonce avant le geste « Activer ».

**Animations d'émojis** (fonts.gstatic.com) et **fonds en ligne**
(picsum.photos) : seuls le code de l'émoji ou l'identifiant de la photo et
l'adresse IP partent, à la demande de la personne ; les émojis ne sont
animés par Google que si le réglage, désactivé par défaut, est activé.

## 6. Accès aux applications (pour les examinateurs)

Les fonctions locales s'utilisent sans compte. Texte à coller :

> No login is needed for SMS, calls and contacts: set Finday as the default
> SMS and Phone app when asked. The optional Internet messaging needs an
> account. Reviewers can create one with any Google account: Settings,
> "Messagerie Internet" (Internet messaging), "Continuer avec Google"
> (Continue with Google), then "Continuer sans numéro" (Continue without a
> number). Signing in with a phone number requires a Malagasy mobile number
> (032, 033, 034, 037, 038 or 039) receiving a verification SMS, which
> reviewers cannot test. Finday on the web is in the same screen. Account
> deletion: same screen, "Supprimer mon compte Internet" (Delete my Internet
> account).

Sur un téléphone en anglais, les libellés sont ceux entre parenthèses
(relevés dans `values-en`).

## 7. À vérifier avant l'envoi

- [x] Adresse de contact dans la politique de confidentialité.
- [x] Page de suppression du compte, liée depuis la politique.
- [x] `REQUEST_INSTALL_PACKAGES` et la mise à jour intégrée absents de la
      variante `play` ; liens d'invitation vers la fiche du Play Store.
- [x] READ_SMS et READ_CALL_LOG demandés seulement avec le rôle par défaut.
- [x] Lien vers la politique de confidentialité dans l'application (À
      propos).
- [ ] Dépendance `play-services-auth-api-phone` déclarée explicitement
      (voir le compte rendu du lot conformité).
- [ ] GitHub Pages actif, les deux adresses s'ouvrent.
- [ ] Vidéos : rôles SMS et Téléphone, services de premier plan.
- [ ] Portée Google `drive.appdata` : écran de consentement OAuth publié
      (et validé si Google le demande).
- [ ] Captures prises sur un vrai téléphone, sans donnée personnelle.
- [ ] Test fermé : 12 testeurs inscrits, 14 jours d'affilée.
