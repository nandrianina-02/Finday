# Appels voix par Internet dans Finday : étude de faisabilité

Date de l'étude : 8 décembre 2026. Aucun code d'application n'a été écrit ; ce document ne modifie rien d'autre dans les dépôts.

Convention de lecture : chaque affirmation sourcée porte un lien et la date de consultation (8 décembre 2026 pour toutes les pages ci-dessous). Ce qui vient de l'état du code est marqué « code ». Ce qui relève d'une estimation ou d'une connaissance non revérifiée est marqué **[à vérifier]** ou **[estimation]**.

## 1. Conclusion

**Faisable à coût nul, avec une condition principale et trois réserves.**

- Les appels voix 1-à-1 entre utilisateurs de Finday sont réalisables avec WebRTC, en réutilisant le WebSocket et les Durable Objects d'UniChat pour la signalisation et FCM pour la sonnerie.
- Le seul poste qui coûte en théorie est le relais TURN. Cloudflare Realtime TURN offre 1 000 Go par mois gratuits (puis 0,05 USD/Go). Une voix Opus relayée consomme environ 0,6 Mo par minute d'appel : 1 000 utilisateurs actifs à 60 minutes par mois, entièrement relayés, représentent environ 18 Go, soit moins de 2 % du quota gratuit.
- **Condition principale** : accepter la dépendance à Cloudflare pour le TURN (déjà le fournisseur du serveur UniChat), avec un plan B auto-hébergé (coturn sur Oracle Cloud Free Tier) à ne bâtir que si Cloudflare change ses conditions.
- **Réserve 1, la plus lourde en effort** : l'intégration au Téléphone. Les appels « self-managed » ne sont pas montrés à l'`InCallService` par défaut ; il faut un chemin dédié (section 3).
- **Réserve 2, la plus risquée en qualité de service** : la fiabilité du réveil par FCM sur les téléphones à gestion d'énergie agressive, très présents sur le marché visé. Une sonnerie qui n'arrive pas est le défaut le plus visible d'un appel Internet.
- **Réserve 3** : le poids de l'APK (de l'ordre de 4 à 8 Mo ajoutés, **[estimation]**, à mesurer) et l'effort de maintenance d'une dépendance native.

Recommandation : lancer un prototype voix 1-à-1 en deux à trois semaines de travail, mesurer sur de vrais réseaux malgaches (taux de relais TURN, qualité, taux de sonnerie réussie) avant de décider de l'intégration complète. La vidéo vient après, et ses coûts de données sont dix fois plus élevés.

## 2. Pile WebRTC sur Android

### Options de bibliothèque

| Option | Statut | Licence | Remarques |
|---|---|---|---|
| `io.getstream:stream-webrtc-android` | Version 1.3.9 indiquée par le README, avec un instantané 1.3.11-SNAPSHOT ; 439 commits ; minSdk 21 ; ABI arm64-v8a, armeabi-v7a, x86, x86_64 | Apache-2.0 (WebRTC lui-même est sous BSD) | Paquet précompilé et maintenu par une entreprise qui en dépend commercialement. Aucune date de dernière version lisible sur la page : à vérifier sur Maven Central avant de s'engager. Choix recommandé. |
| `org.webrtc:google-webrtc` (ancien paquet Google) | Abandonné (dernière publication connue en 2020) **[à vérifier]** | BSD | À écarter : trop ancien, failles non corrigées. |
| Compilation de libwebrtc soi-même | Officiel, mais source de plusieurs dizaines de Go et build de plusieurs heures **[estimation]** | BSD | Hors budget de maintenance d'un projet à une personne ; à n'envisager que si Stream arrête. |
| `io.livekit:livekit-android` | Maintenu, mais conçu pour un SFU LiveKit | Apache-2.0 **[à vérifier]** | Inutile pour du 1-à-1 en pair à pair ; utile seulement si les appels de groupe deviennent un objectif. |

Sources :
- Dépôt Stream, version, licence, ABI, minSdk : https://github.com/GetStream/webrtc-android (consulté le 08/12/2026).
- Compilation locale : le dépôt de Stream décrit le build de l'AAR, qui illustre la lourdeur de la chaîne ; voir le même lien.

### Poids dans l'APK

Aucune source publique ne donne le poids exact. Ordre de grandeur **[estimation]** : la bibliothèque native fait environ 3 à 5 Mo compressés par ABI ; Finday ne produit que `arm64-v8a` et `armeabi-v7a` (code : `abiFilters` dans `app/build.gradle.kts`), soit +4 à 8 Mo dans un APK universel, environ +3 à 4 Mo pour l'utilisateur d'un AAB distribué par le Play Store. Action : mesurer en ajoutant la dépendance dans une branche, avant toute décision. R8 ne réduira presque rien de la partie native.

### Intégration avec Telecom : ce qui existe

État du code (`app/src/main/java/com/finday/app/telecom`) :
- `FindayInCallService` est l'`InCallService` de l'application Téléphone par défaut : il reçoit des objets `android.telecom.Call`, gère la sonnerie, le blocage, les notifications.
- `CallManager` expose `CallInfo`, une photographie qui **contient l'objet `Call` système**. L'écran d'appel (`InCallScreen`, `InCallActivity`) en dépend.
- Il n'y a pas de `ConnectionService`, c'est-à-dire aucun compte d'appel propre à Finday.

### Intégration avec Telecom : ce qu'impose Android

- La bibliothèque Jetpack **Core-Telecom** (`androidx.core:core-telecom`, version 1.0.0 dans la documentation) est la voie recommandée pour les applications VoIP : `CallsManager.registerAppWithTelecom`, `addCall` avec `CallAttributesCompat`, réponse/refus/mise en attente, routage audio. Elle s'appuie sur `ConnectionService` jusqu'à Android 13 et sur des services de premier plan de type `phoneCall` à partir d'Android 14 ; la notification `CallStyle` doit être publiée dans les 5 secondes. Permission `MANAGE_OWN_CALLS`. Source : https://developer.android.com/develop/connectivity/telecom/voip-app/telecom (08/12/2026).
- La même documentation précise de ne pas piloter soi-même `setCommunicationDevice` ou `startBluetoothSco` pendant un appel Telecom, et de lire le flux audio sur `STREAM_VOICE_CALL`.
- **Point décisif pour Finday** : un compte d'appel `CAPABILITY_SELF_MANAGED` signifie que « les connexions ne sont pas présentées aux implémentations d'`InCallService` » ; l'application doit fournir sa propre interface. La constante est marquée obsolète à l'API 37 au profit de Core-Telecom. Il existe cependant une option : l'extra `EXTRA_ADD_SELF_MANAGED_CALLS_TO_INCALLSERVICE` du compte, combinée à la métadonnée `METADATA_INCLUDE_SELF_MANAGED_CALLS` déclarée sur l'`InCallService`, expose ces appels à un `InCallService`. Source : https://developer.android.com/reference/android/telecom/PhoneAccount (08/12/2026). Le comportement exact avec Core-Telecom reste **[à vérifier]** en prototype.
- Journal d'appels système : documentation « Unified call history » (https://developer.android.com/develop/connectivity/telecom/call-log-integration) ; les appels Internet pourraient apparaître dans le journal de Finday sans passer par le journal GSM.

### Deux architectures possibles

| | A. Core-Telecom + interface d'appel propre | B. Appel Internet exposé à l'`InCallService` existant |
|---|---|---|
| Principe | Un compte VoIP séparé ; l'écran d'appel dédié affiche la communication | Même écran d'appel que le GSM grâce à l'extra et à la métadonnée ci-dessus |
| Avantages | Chemin recommandé et documenté ; gestion automatique des conflits avec un appel GSM, du Bluetooth, de la montre | Un seul écran, un seul historique, cohérence visuelle |
| Inconvénients | Deux interfaces d'appel à maintenir | `CallInfo` dépend de `Call` ; il faut un modèle commun ; comportement moins documenté |
| Effort | Moyen | Moyen à élevé |

Recommandation : **A pour le prototype**, avec une interface minimale réutilisant les composants de `InCallScreen` ; **B seulement si le prototype confirme que l'extra fonctionne** de façon stable sur Android 8 à 15. Dans tous les cas, découpler `CallInfo` de `android.telecom.Call` (interface de modèle commun) est un préalable propre.

### Appel entrant plein écran

- `USE_FULL_SCREEN_INTENT` est déjà déclarée dans le manifeste de Finday (code). Pour les applications ciblant Android 14 et plus, seules celles dont la fonction principale est l'appel ou l'alarme gardent la permission par défaut ; les autres doivent obtenir l'accord de l'utilisateur. Une déclaration dans la Play Console est nécessaire. Sources : https://source.android.com/docs/core/permissions/fsi-limits et https://support.google.com/googleplay/android-developer/answer/13392821 (08/12/2026). Finday, application Téléphone, est dans le cas favorable ; le type de service `phoneCall` doit aussi être déclaré dans la Play Console **[à vérifier]**.
- Un message FCM à priorité haute figure parmi les exemptions qui autorisent le démarrage d'un service de premier plan depuis l'arrière-plan : https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start (08/12/2026). Les conditions exactes sont à relire sur la page complète.

## 3. Signalisation : réutiliser UniChat

### Ce que le serveur fait déjà (code : `apps/server/src/temps-reel/boite.ts`)

- Une `Boite` (Durable Object) par utilisateur, avec les WebSocket de tous ses appareils en mode hibernation, et un maintien `ping`/`pong` qui ne réveille pas l'objet.
- Des frames éphémères déjà traitées sans passer par le journal : `ecrit` appelle `boite(id).signalerEcriture(...)` sur la boîte du destinataire, qui diffuse aux WebSocket ouvertes. C'est le modèle exact à suivre pour l'appel.
- La vérification des droits : existence du destinataire, blocage dans un sens ou dans l'autre (`blocage()`, `bloqueDansUnSens()`), suspendu ou non.
- Un réveil FCM (`reveillerFinday`) : un message de données sans contenu, envoyé à chaque jeton de session valable, avec nettoyage des jetons morts. `lib/fcm.ts` envoie en priorité `HIGH`, mais avec un `ttl` de 86 400 s (code).
- Un envoi chiffré par appareil (`envoyerChiffre`) : la clé du contenu part vers chaque appareil du destinataire, le serveur vérifie la liste d'appareils mais ne lit rien.

### Proposition de conception (sans implémentation)

1. **Nouvelles trames client/serveur** `appel_offre`, `appel_reponse`, `appel_ice`, `appel_fin`, ajoutées au schéma partagé (`packages/shared/src/temps-reel.ts`, `schemaClient` / `MessageServeur`). Chacune porte un identifiant d'appel, la cible, et un corps chiffré de bout en bout par appareil (même mécanisme que `cles` des enveloppes). Le serveur relaie sans lire.
2. **Relais éphémère comme `ecrit`** : pas d'entrée au journal, donc pas d'écriture SQLite, pas de conservation 30 jours. Un appel manqué est une notification, pas un état à rejouer. Cela évite aussi la limite de 20 envois par 10 secondes (`ENVOIS_MAX`) du chemin des messages ; une limite propre aux appels est à prévoir (par exemple 3 nouveaux appels par minute et par utilisateur) pour empêcher le harcèlement.
3. **Réveil** : si la boîte du destinataire n'a aucune WebSocket ouverte (`presence().enLigne` faux), envoi FCM `{type: "appel", id}` en priorité `HIGH` avec **`ttl` court (30 à 45 s)** : un appel n'a pas de sens après sa sonnerie. Il faut donc rendre le `ttl` paramétrable dans `envoyerFcm`. Dans `FindayMessagingService.onMessageReceived`, ajouter la branche `appel` qui ouvre la session Core-Telecom et affiche l'écran entrant. Le message FCM ne contient ni l'appelant ni le texte, comme pour les messages actuels ; l'application récupère l'offre par WebSocket.
4. **Plusieurs appareils** : l'offre est envoyée à tous les appareils du compte ; le premier qui répond envoie `appel_reponse`, les autres reçoivent `appel_fin` « répondu ailleurs ». Délai de sonnerie de 45 s, puis fin automatique et enregistrement d'un appel manqué.
5. **Occupé et blocage** : mêmes contrôles que pour un message (blocage = appel refusé silencieusement, sans révéler le blocage ; ligne occupée = trame `appel_fin` avec motif `occupe`).
6. **Identifiants TURN** : un point d'accès authentifié du Worker (`/appel/turn`) obtient des identifiants courts (30 minutes à 2 heures) auprès de Cloudflare. Le jeton d'API Cloudflare reste dans un secret du Worker et n'est jamais sur le téléphone.

Limites de la base existante à garder en tête **[à vérifier]** sur la page de tarification Durable Objects : le plan gratuit de Workers et des Durable Objects plafonne les requêtes quotidiennes ; un appel utilise de l'ordre de 10 à 30 messages de signalisation (offre, réponse, candidats ICE, fin), négligeable devant un message de discussion, mais à compter dans le budget quotidien. Chaque message d'une WebSocket hibernante est facturé comme une fraction de requête.

## 4. Traversée de NAT

### Pourquoi TURN est nécessaire ici

Les opérateurs mobiles mettent les abonnés derrière un NAT d'opérateur (CGNAT), qui se comporte en général comme un NAT symétrique : le port externe change selon la destination, et le trou ouvert vers le serveur STUN n'est pas utilisable par l'autre pair. Résultat : la connexion directe échoue souvent, surtout entre deux abonnés mobiles. Aucun chiffre mesuré fiable n'existe pour Madagascar ; la règle empirique de l'industrie est de 10 à 20 % des utilisateurs relayés, avec une proportion bien plus forte sur mobile. Sources : https://bloggeek.me/webrtcglossary/turn/ et https://www.expressturn.com/blog/webrtc-calls-fail-on-mobile-networks (08/12/2026). **Hypothèse de calcul prudente : 100 % des appels sont relayés.**

### STUN

- `stun.cloudflare.com` : gratuit et illimité d'après la FAQ de Cloudflare (https://developers.cloudflare.com/realtime/turn/faq/, 08/12/2026) ; `turn.cloudflare.com` répond aussi aux requêtes STUN.
- `stun.l.google.com:19302` : serveur STUN public de Google, d'usage courant **[à vérifier]** : service non contractuel, ne pas en dépendre seul.

### Options TURN

| Option | Gratuit | Au-delà / prix | Conditions importantes | Avis |
|---|---|---|---|---|
| **Cloudflare Realtime TURN** | 1 000 Go/mois | 0,05 USD/Go sortant du bord Cloudflare vers le client TURN | Identifiants jusqu'à 48 h ; pas de relais TCP (RFC 6062) ; relais IPv4 seulement ; TURN sur TLS accepté ; liste blanche de 2 adresses IPv4 et 2 IPv6, et obligation de surveiller le DNS de `turn.cloudflare.com` et de mettre à jour les adresses codées en dur sous 14 jours (hors contrat entreprise) ; débit > 50-100 Mb/s ou > 5-10 kpps par client peut être perdu | **Recommandé** : même fournisseur que le serveur, intégration par un Worker, aucune machine à entretenir |
| **Metered Open Relay** | 20 Go/mois | Offre commerciale distincte (non chiffrée ici) | Compte gratuit et clé d'API ; conditions d'usage à lire | Bon plan B ou palier d'essai ; 20 Go couvrent 100 utilisateurs ; limite atteinte vers 1 000 utilisateurs à 60 min/mois |
| **Metered (offres payantes)** | Offre gratuite annoncée avec 100 connexions et 100 000 messages de signalisation ; la part TURN est ambiguë (anciens articles : 50 Go/mois) **[à vérifier]** | Environ 0,40 USD/Go en Europe/Amérique du Nord ; palier Growth à 99 USD/mois pour 150 Go (comparatif 2025) | | Inutile si Cloudflare tient |
| **Twilio Network Traversal** | Pas d'offre gratuite identifiée | 0,40 USD/Go (Europe, Californie), 0,60 USD/Go (Singapour, Mumbai, Tokyo), 0,80 USD/Go (Sydney, São Paulo) ; la facturation compte les octets envoyés et reçus par le serveur | | À écarter : 8 fois plus cher que Cloudflare |
| **coturn auto-hébergé sur Oracle Cloud Always Free** | VM Ampere A1 (4 OCPU, 24 Go) toujours gratuite ; 10 To/mois de sortie | 0 | Création de compte avec carte bancaire de vérification ; capacité ARM parfois indisponible ; l'allocation excédentaire est supprimée après 30 jours ; il faut administrer la machine (mises à jour, certificat TLS, pare-feu, surveillance) ; régions Oracle éloignées de Madagascar (latence **[à vérifier]**) | Plan B de dernier recours ; plus de travail que d'intérêt tant que Cloudflare suffit |

Sources :
- Cloudflare Realtime TURN, tarif, gratuité, protocoles, identifiants, conditions : https://developers.cloudflare.com/realtime/turn/faq/ (08/12/2026). Tarifs SFU/TURN : https://developers.cloudflare.com/realtime/pricing/ . Les pages indiquent aussi que le TURN est gratuit lorsqu'il est utilisé avec le SFU de Cloudflare et que le quota de 1 000 Go est partagé ; les formulations varient d'une page à l'autre, donc **confirmer le quota applicable au TURN seul dans le tableau de bord avant le lancement**. Le fait de devoir fournir ou non une carte bancaire est **[à vérifier]**.
- Metered Open Relay : https://www.metered.ca/tools/openrelay/ (20 Go/mois gratuits, clé d'API requise, 08/12/2026) ; tarifs Metered : https://metered.ca/pricing .
- Twilio : https://www.twilio.com/en-us/stun-turn/pricing et https://www.twilio.com/docs/stun-turn/faq (08/12/2026).
- Oracle Always Free : https://docs.oracle.com/en-us/iaas/Content/FreeTier/resourceref.htm et https://www.oracle.com/cloud/free/ (08/12/2026) ; 10 To/mois de transfert sortant, 4 OCPU et 24 Go pour Ampere A1.

### Débit d'un appel et volume TURN

Hypothèses **[estimations]**, calculées à partir des règles de base de RTP :
- Voix Opus à 24 kb/s de charge utile, paquets de 20 ms (50 paquets/s), en-têtes IPv4 + UDP + RTP environ 40 octets, plus l'étiquette SRTP : environ 40 à 50 kb/s sur le fil par sens. Avec 16 kb/s et des paquets de 40 ms, environ 26 kb/s par sens. Les en-têtes pèsent autant que la voix ; c'est pourquoi allonger la durée des paquets compte autant que baisser le débit du codec.
- Un appel relayé fait recevoir 2 flux par le serveur de relais (un par sens) : environ **0,6 Mo par minute d'appel** à 40 kb/s, 0,4 Mo à 26 kb/s. Cloudflare facture le volume émis vers les clients TURN, soit les deux sens.

Volume TURN mensuel, voix, 100 % des appels relayés (hypothèse la plus défavorable) :

| Scénario | Minutes d'appel par utilisateur et par mois | Minutes d'appel totales | Volume TURN (0,6 Mo/min) | Coût Cloudflare |
|---|---|---|---|---|
| 100 utilisateurs actifs | 60 | 3 000 | 1,8 Go | 0 |
| 100 utilisateurs actifs, usage fort | 300 | 15 000 | 9 Go | 0 |
| 1 000 utilisateurs actifs | 60 | 30 000 | 18 Go | 0 |
| 1 000 utilisateurs actifs, usage fort | 300 | 150 000 | 90 Go | 0 |
| 10 000 utilisateurs actifs, usage fort | 300 | 1 500 000 | 900 Go | 0 (juste sous le quota) |

(Minutes d'appel totales = minutes par utilisateur × utilisateurs ÷ 2, une minute d'appel mobilisant deux personnes.) À titre de comparaison, le même volume de 18 Go facturé par Twilio coûterait environ 7,20 USD par mois. Avec la vidéo (environ 300 à 600 kb/s par sens en 360p **[estimation]**), le volume est multiplié par 10 à 15 : 1 000 utilisateurs à 60 minutes mensuelles de vidéo relayée représentent 200 à 300 Go, encore dans le quota Cloudflare.

## 5. Chiffrement

- WebRTC chiffre déjà tout le média par **DTLS-SRTP** (poignée de main DTLS entre les deux pairs, clés SRTP dérivées de cette poignée). Le serveur TURN ne voit que des paquets chiffrés. Références : RFC 5763 et RFC 5764 (https://www.rfc-editor.org/rfc/rfc5764), architecture de sécurité WebRTC RFC 8827 (https://www.rfc-editor.org/rfc/rfc8827) ; connaissances générales non revérifiées dans cette étude.
- **Le risque restant est la substitution de l'empreinte du certificat DTLS** : l'empreinte (`a=fingerprint`) est transportée dans le SDP. Si le serveur de signalisation peut modifier le SDP, il peut se placer entre les deux pairs. Comme Finday dispose déjà d'un canal chiffré de bout en bout authentifié par appareil, la protection est simple et sans nouveau protocole : **l'offre et la réponse SDP complètes ne circulent que dans des enveloppes chiffrées de bout en bout** par la même machinerie que les messages. Le serveur relaie des octets qu'il ne peut ni lire ni modifier sans que le déchiffrement échoue ; libwebrtc refuse ensuite toute poignée DTLS dont le certificat ne correspond pas à l'empreinte du SDP reçu.
- Les candidats ICE ne sont pas critiques pour l'authenticité (une substitution ferait seulement échouer la connexion) mais ils révèlent des adresses IP ; ils passent aussi par l'enveloppe chiffrée. Option de confidentialité à proposer plus tard : mode « relais seul » (`iceTransportPolicy = relay`), qui cache l'adresse IP de l'appelé à l'appelant, au prix de tout le trafic sur TURN.
- Vérification visuelle facultative : afficher un court code dérivé des deux empreintes (quatre chiffres) comparable à voix haute, comme le fait WhatsApp ou Signal pour leurs numéros de sécurité. Pas de pictogramme-emoji (règle du projet).
- Comme pour les messages, la sécurité de l'ensemble dépend de l'authenticité des clés d'appareil : un serveur malveillant qui ajouterait un appareil fantôme au compte du destinataire pourrait recevoir l'offre. Le contrôle de la liste d'appareils fait déjà partie de `envoyerChiffre` ; un appel doit imposer la même vérification et signaler le changement d'appareils à l'utilisateur.

## 6. Qualité sur réseau faible

- **Opus** couvre 6 à 510 kb/s ; pour la voix le guide Xiph recommande 10 à 24 kb/s (bande étroite vers 10 kb/s, pleine bande vers 24 kb/s), et la RFC 7587 indique 16 à 20 kb/s comme bon compromis en large bande avec des trames de 20 ms. Sources : https://wiki.xiph.org/Opus_Recommended_Settings et https://www.rfc-editor.org/rfc/rfc7587 (08/12/2026).
- Réglages proposés **[à valider en essai]**, passés dans le SDP ou le codec : `maxaveragebitrate` entre 16 000 et 24 000, `useinbandfec=1` (correction d'erreurs dans le flux), `usedtx=1` (silence presque sans trafic, gain de 30 à 50 % de données dans une conversation), `ptime`/`minptime` à 40 ms (moitié moins d'en-têtes), mono. Le contrôle de congestion de libwebrtc abaisse déjà le débit audio quand la bande disponible diminue.
- Consommation de données pour l'utilisateur **[estimation]** : environ 0,2 à 0,4 Mo par minute dans chaque sens (0,4 à 0,75 Mo au total), soit de l'ordre de 25 à 45 Mo pour une heure de conversation, voix seule. Le DTX réduit encore ce chiffre. À afficher dans l'application (compteur de données de l'appel).
- Réseau 3G ou instable : la latence mobile de 100 à 300 ms et les pertes de paquets sont tolérées par Opus + FEC ; les coupures totales de quelques secondes (changement de cellule) imposent un redémarrage ICE (`iceRestart`) automatique côté application, sinon l'appel tombe. À inclure dès le prototype.
- Le Wi-Fi/données mobiles : possibilité d'un réglage « appels Internet sur Wi-Fi seulement » pour les utilisateurs soucieux de leur forfait.

## 7. Plan de réalisation

### Étape 0 : mesures préalables (2 à 3 jours)

- Ajouter la dépendance Stream dans une branche jetable et mesurer l'APK/AAB (Finday : arm64-v8a et armeabi-v7a).
- Créer l'application Realtime TURN sur Cloudflare, vérifier le quota applicable, la nécessité d'une carte bancaire, la liste des ports TURN/TLS, et l'obtention d'identifiants par un Worker de test.
- Vérifier par un banc d'essai sur 2 ou 3 téléphones et SIM de réseaux différents (Telma/Yas, Orange, Airtel) le taux de connexions directes contre relayées.

### Étape 1 : prototype voix 1-à-1, application au premier plan (2 semaines)

- Serveur : trames `appel_*`, relais éphémère dans `Boite`, point d'accès d'identifiants TURN, tests unitaires.
- Client : `PeerConnection` audio, enveloppes SDP/ICE chiffrées, redémarrage ICE, écran d'appel minimal, réglages Opus.
- Critère de sortie : appel de bout en bout entre deux téléphones, mesure du taux de relais, de la qualité perçue et des données consommées par minute.

### Étape 2 : appel entrant avec l'application fermée et intégration Telecom (2 à 3 semaines)

- `FindayMessagingService` : branche `appel`, FCM priorité haute avec `ttl` court.
- Core-Telecom : `CallsManager.addCall`, service de premier plan `phoneCall`, notification `CallStyle`, intention plein écran, routage audio (haut-parleur, Bluetooth, casque) via Telecom uniquement.
- Découpler `CallInfo` de `android.telecom.Call` pour réutiliser `InCallScreen` ; décision A ou B (section 3).
- Plusieurs appareils, délai de sonnerie, appel manqué, blocage, ne pas déranger (réutiliser les règles de `FindayInCallService.startRinging`).
- Critère de sortie : taux de sonnerie réussie mesuré sur des téléphones représentatifs, dont des marques à gestion d'énergie agressive.

### Étape 3 : consolidation (1 à 2 semaines)

- Journal des appels Internet, compteur de données, « Wi-Fi seulement », code de vérification des empreintes, pas de contact appelable par Internet s'il n'est pas utilisateur Finday (affichage d'un bouton d'appel Internet dans la fiche contact seulement si une liaison UniChat existe).
- Déclaration Play Console : service de premier plan `phoneCall`, intention plein écran, sécurité des données (l'appel ne transmet aucune donnée personnelle au serveur au-delà des métadonnées d'établissement).
- Politique de confidentialité (`docs/politique-de-confidentialite.html`) à mettre à jour : Cloudflare relaie des paquets chiffrés ; le serveur voit qui appelle qui et quand, pas le contenu.

### Étape 4 (option) : vidéo

- Capture caméra (Camera2 via la bibliothèque), rendu par `SurfaceViewRenderer`, choix du codec (VP8 en logiciel partout, H.264 matériel quand disponible), commutation caméra, adaptation du débit, bouton « voix seule » quand le réseau se dégrade.
- Interface en Compose avec un `AndroidView` pour le rendu vidéo.
- Coût en données multiplié par 10 à 15 : afficher clairement l'avertissement et rendre la vidéo désactivée sur données mobiles par défaut.

### Calendrier indicatif

De 6 à 9 semaines de travail pour la voix complète (étapes 0 à 3) d'une personne, **[estimation]**. La vidéo ajoute 2 à 3 semaines.

## 8. Coûts

| Poste | Coût | Remarque |
|---|---|---|
| WebRTC (Stream, Apache-2.0) | 0 | |
| STUN | 0 | Cloudflare ou Google |
| TURN Cloudflare, jusqu'à ~1 000 Go/mois | 0 | Quota à confirmer dans le tableau de bord |
| TURN au-delà du quota gratuit | 0,05 USD/Go | Ex. 1 200 Go : 10 USD/mois |
| Signalisation (Workers, Durable Objects) | 0 sous les plafonds du plan gratuit | **[à vérifier]** : requêtes quotidiennes ; le volume d'appels est faible devant celui des messages |
| FCM | 0 | |
| Surcoût de poids d'APK | 0 monétaire | +4 à 8 Mo estimés, à mesurer |
| Plan B coturn sur Oracle | 0 | Temps d'administration, carte bancaire de vérification |
| Frais d'exploitation pour l'utilisateur final | Données mobiles consommées | ~0,4 à 0,75 Mo/min voix seule **[estimation]** |

Aucune dépense n'est prévue dans ce plan. Les seules dépenses possibles : dépassement de 1 000 Go/mois chez Cloudflare (peu probable, voir section 4) ou une bascule vers un fournisseur payant si Cloudflare retire son offre gratuite (Twilio : 0,40 à 0,80 USD/Go, soit environ 7 USD pour 18 Go).

## 9. Risques

| Risque | Gravité | Mitigation |
|---|---|---|
| Réveil FCM retardé ou perdu sur téléphones à gestion d'énergie agressive (marques courantes à Madagascar) ; téléphones sans services Google | Élevée | Mesurer dès l'étape 2 ; guider l'utilisateur vers l'exemption de l'économie de batterie ; Finday étant l'application Téléphone par défaut, elle est mieux placée qu'une application ordinaire, mais cela n'est pas garanti **[à vérifier]** ; pas de solution sans Google à coût nul |
| Conditions de l'offre Cloudflare modifiées | Moyenne | Journaliser le volume TURN ; plan B Open Relay puis coturn ; fournisseur abstrait derrière l'endpoint du Worker |
| Adresses IP de Cloudflare TURN changeantes | Moyenne | Résoudre le DNS à chaque obtention d'identifiants, ne pas coder d'IP ; l'endpoint du Worker renvoie les URL |
| Réseaux malgaches bloquant ou dégradant l'UDP | Moyenne | TURN sur TLS 443 en secours ; à tester sur chaque opérateur |
| Complexité de Telecom (Android 8 à 15, constructeurs) | Élevée | Prototype d'abord sur 3 à 4 modèles ; garder l'architecture A, la mieux documentée |
| Écho et qualité audio variable selon les téléphones | Moyenne | Annulation d'écho et suppression de bruit de libwebrtc activées ; essais haut-parleur et Bluetooth |
| Poids et maintenance de la bibliothèque native | Moyenne | Version figée, mise à jour semestrielle ; surveillance du dépôt Stream |
| Abus (harcèlement, appels non sollicités) | Moyenne | Limite d'appels par minute, blocage respecté, appels réservés aux contacts reliés ou aux conversations existantes |
| Appel d'urgence confondu avec un appel Internet | Faible, grave | Ne jamais proposer l'appel Internet pour un numéro d'urgence ; le filtre `estUrgence` existe déjà dans `FindayInCallService` |
| Consommation de batterie pendant un appel long | Faible | Opus bas débit, DTX, pas de vidéo par défaut |

## 10. Recommandation

1. **Oui, c'est faisable à coût nul** pour la voix, à l'échelle de plusieurs milliers d'utilisateurs actifs, avec Cloudflare Realtime TURN et l'infrastructure UniChat actuelle.
2. **Commencer par l'étape 0 puis l'étape 1** (environ 2 semaines et demie) : ces étapes lèvent les trois inconnues qui décident du projet, à savoir le poids de l'APK, la nécessité d'une carte bancaire chez Cloudflare et le taux de relais sur les réseaux malgaches.
3. **L'étape 2 est celle qui fait ou défait le produit** : tant que la sonnerie n'arrive pas de façon fiable avec l'application fermée sur les téléphones courants du marché, ne pas livrer la fonction au public.
4. Ne pas construire de plan B (coturn, etc.) tant que Cloudflare tient ses conditions ; garder seulement la possibilité de changer de fournisseur dans l'endpoint de signalisation.
5. La vidéo ne vient qu'après la stabilisation de la voix.

## Annexe : points à vérifier avant l'engagement

- Poids réel de l'AAR de Stream sur les deux ABI de Finday et date de la dernière version publiée sur Maven Central.
- Quota gratuit applicable au TURN seul chez Cloudflare (la documentation parle du TURN gratuit avec le SFU et d'un quota commun de 1 000 Go), carte bancaire exigée ou non, ports TURN et TLS exacts.
- Comportement de l'extra `EXTRA_ADD_SELF_MANAGED_CALLS_TO_INCALLSERVICE` avec Core-Telecom sur Android 8 à 15.
- Plafonds du plan gratuit Workers et Durable Objects (https://developers.cloudflare.com/durable-objects/platform/pricing/) au regard de la signalisation d'appel.
- Exigences de la Play Console pour `phoneCall` et l'intention plein écran.
- Taux réel de relais TURN sur chacun des opérateurs malgaches.

## Annexe : réalisation du lot 3 (consolidation)

- **Reconnexion** : `ConnectivityManager.NetworkCallback` (perte, changement de réseau) et ICE `DISCONNECTED` ou `FAILED` pendant un appel établi font afficher « Reconnexion… » et envoient une `offre` du même identifiant d'appel avec `relance: true` et un redémarrage ICE, sans l'indice `urgence` (le téléphone du correspondant ne se réveille pas, il ne sonne pas : la relance sans appel correspondant est ignorée). Une tentative toutes les 5 s, abandon à 20 s. Deux offres croisées : l'appelant d'origine garde la sienne, l'appelé la retire (retour en arrière) et répond. Un lecteur des lots 1 et 2 prend la relance pour une offre déjà vue et l'ignore.
- **Sorties audio** : Core-Telecom (points de terminaison) si l'appel est déclaré, sinon `AudioManager` (appareil de communication depuis Android 12, haut-parleur et Bluetooth SCO avant). Choix automatique du Bluetooth puis du casque filaire à leur branchement ; le choix manuel reste tant qu'il est possible.
- **Journal** : table Room `appel_internet` (base version 4), mêlée par date au journal GSM de l'onglet Appels ; pastille de l'onglet = manqués GSM + manqués Internet. Une offre de plus de 45 s lue après coup, une ligne occupée et un refus par le réglage Wi-Fi seulement sont enregistrés comme manqués.
- **Plusieurs appareils** : nouvelle phase `pris`, envoyée par l'appareil qui répond ou refuse. Elle voyage dans la conversation à deux ; le serveur la remet aussi aux autres appareils de l'expéditeur (`ajouter(enveloppe(moi))`), qui sont les seuls à la traiter. Aucun changement serveur.
- **Collision** : l'identifiant de compte le plus petit garde son appel sortant ; l'autre abandonne le sien en silence et accepte l'appel entrant sans sonner.
- **Attente** : un appel GSM met l'appel Internet en attente (micro coupé, phases `attente` puis `reprise`, `setInactive` Core-Telecom).
- **Code de vérification** : six chiffres, SHA-256 des deux empreintes DTLS triées, affiché pendant l'appel pour comparaison à voix haute.
- **Limites connues** : le réglage Wi-Fi seulement s'applique au début de l'appel, pas si le téléphone passe ensuite en données mobiles ; les appels Internet du journal ne se suppriment pas par sélection ; la voix ne se reconnecte pas si les deux téléphones changent de réseau en même temps et que TURN est injoignable.
