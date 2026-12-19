# Audit du cycle de vie Bluetooth et OBD2 (19/12/2026)

Problème terrain : avec l'adaptateur **Android-Vlink** (Vgate iCar Pro, Bluetooth classique SPP) sur **Samsung S26 Ultra** et **Peugeot e-208**, Guillaume doit régulièrement désappairer puis réappairer le boîtier pour retrouver la connexion.

Base auditée : `8f9910dc` (4.5.1 consolidée). Corrections sur la branche `claude/project-thread-vv12bs`.

**Rien de ce document n'a été vérifié sur le téléphone ni dans la voiture.** Les défauts « démontrés » le sont par lecture du code et par des tests JVM qui les reproduisent avec de faux transports ; leur lien avec le symptôme réel reste à confirmer avec le protocole `docs/volt/OBD2_RECONNECT_TEST_S26.md`.

## 1. Défauts démontrés (code + test qui les reproduit)

| # | Défaut | Conséquence probable | Correction | Test |
|---|---|---|---|---|
| D1 | `BluetoothSocket.connect()` bloque et ignore les interruptions. Pendant qu'il attend, `BluetoothSppTransport.close()` ne fermait que la socket **déjà connectée** (champ encore vide) : la tentative en cours n'était jamais annulée et, si elle aboutissait après l'arrêt, la socket était enregistrée puis **jamais fermée**. | Une socket RFCOMM orpheline garde le canal unique de l'ELM327 : toutes les connexions suivantes échouent jusqu'à ce que la liaison Bluetooth soit coupée (désappairage, Bluetooth éteint, boîtier débranché). C'est l'explication la plus cohérente du symptôme. | La socket en cours est gardée (`pending`) et fermée par `close()` ; une connexion qui aboutit après un `close()` est refermée aussitôt (numéro d'époque). | `stopAbortsAHungConnectionAndLeavesNoWorker` |
| D2 | `stop()` puis `start()` du même fournisseur (arrière-plan / premier plan, Android Auto, navigation) lançait un **second fil** alors que le premier pouvait encore être bloqué dans `connect()`. Le premier reprenait ensuite la boucle (`running` redevenu vrai) : deux fils sur le même transport. | Deux connexions concurrentes au même boîtier, échanges entremêlés, socket écrasée sans fermeture. | Génération par démarrage : un fil d'une génération périmée s'arrête et ne ferme que ce qu'il a ouvert ; le nouveau fil attend la sortie de l'ancien (15 s max, journalisé). | `twentyQuickRestartsLeaveOneWorkerAndNoSocket` |
| D3 | `VoltSetup.start()` remplace le fournisseur à chaque changement de réglage (l'assistant en fait deux de suite : profil puis adaptateur). L'ancien et le nouveau avaient chacun leur transport vers le **même** boîtier, sans exclusion. | Le nouveau se connecte pendant que l'ancien tient ou ouvre encore le canal : refus, puis boîtier bloqué (D1). | Verrou unique par adresse de boîtier pour tout le processus (`ObdLinks`) : ouverture et interrogation se font sous ce verrou. | `twoSourcesOfOneAdapterNeverConnectTogether` |
| D4 | Pas de délai maximal sur une tentative de connexion. | Une tentative bloquée (pile Bluetooth qui ne rend pas la main) figeait la boucle sans fin. | Chien de garde à 12 s qui ferme la socket ; cause « délai dépassé ». | `watchdogCutsAHungAttemptAndReportsATimeout` |
| D5 | Veille « voiture éteinte » pendant une navigation : la reprise ne se faisait qu'au **front montant** de `active` (navigation OU roulage). Navigation laissée active pendant une recharge ou un arrêt contact coupé : `active` reste vrai, donc aucune reprise au redémarrage. | Lecture OBD2 arrêtée jusqu'à la fin de la navigation. | Reprise sur le front montant du roulage GPS même si la navigation était déjà active. | `aSleepingCarDuringNavigationResumesWhenDrivingStartsAgain` |
| D6 | Après 5 échecs sans navigation ni roulage, la lecture s'arrêtait (`LINK_UNAVAILABLE`) et **seuls** la navigation, le roulage, le Bluetooth rallumé ou le labo la relançaient. Ouvrir l'application, Android Auto ou relancer le processus ne la relançaient pas. | Voiture démarrée à l'arrêt, application ouverte : aucune nouvelle tentative. Le désappairage/réappairage relançait tout par effet de bord (nouveau fournisseur), ce qui a pu laisser croire qu'il était nécessaire. | Tout démarrage du fournisseur (application visible, Android Auto, navigation) relance les tentatives ; appairage/ACL du boîtier aussi. | `anUnreachableAdapterStopsTryingThenStartingTheSourceTriesAgain` |
| D7 | Après une reconnexion, les échéances de lecture précédentes étaient conservées. | Lien rétabli mais aucune valeur avant l'échéance suivante (jusqu'à plusieurs minutes pour les signaux rares). | Lecture complète immédiate à chaque nouvelle liaison. | trouvé par `twentyQuickRestarts…` |
| D8 | Une coupure signalée par le système (ACL) n'était vue qu'à la lecture suivante, sur une socket morte. | Détection tardive, délai de reconnexion allongé. | Récepteur `ACTION_ACL_DISCONNECTED` filtré sur l'adresse du boîtier : fermeture et nouvelle tentative immédiates. | `aDroppedLinkIsReportedAndReopened` |

Vérifié **sans défaut** : la veille après 60 s de silence ne bloque pas définitivement les tentatives (elle est levée par roulage, navigation, labo, et désormais démarrage) ; aucune commande n'est envoyée pendant la veille (`twentyIgnitionCycles…` : rien en une heure contact coupé) ; aucun composant de VoltNav autre que `ObdVehicleDataProvider` n'ouvre de socket (labo, assistant, tableau de bord passent tous par `VoltSetup.obdProvider`) ; aucun code ne désappaire (`removeBond` absent).

## 2. Hypothèses (non démontrées)

| # | Hypothèse | Pour | Comment la vérifier |
|---|---|---|---|
| H1 | Le Vgate refuse une nouvelle connexion tant qu'un canal RFCOMM précédent n'est pas fermé côté téléphone (D1/D3) | Comportement courant des ELM327 (un seul canal SPP) ; le désappairage coupe la liaison ACL et donc la socket orpheline | Journal : `connection attempt #n failed … cause=UNREACHABLE/REFUSED` répétés **alors que** `links open` ≥ 1 avant le correctif ; disparition après |
| H2 | Pile Bluetooth Samsung : `connect()` peut rester bloqué bien au-delà des ~5 s habituelles d'Android sur un périphérique endormi | Rapports communautaires sur Samsung, sans source officielle | Journal : durées `failed after … ms` ; déclenchements du chien de garde |
| H3 | Certains clones ELM327 acceptent mieux une socket RFCOMM non sécurisée (ou l'inverse) après une coupure d'alimentation | Pratique répandue dans les applications OBD ; aucun test sur le Vgate | Le transport alterne sécurisé / non sécurisé après chaque échec ; le journal indique le mode de chaque tentative et celui qui réussit |
| H4 | Le boîtier a besoin d'un court délai après l'ouverture du canal avant la première commande | Observé avec un autre clone ELM327 ([AndrOBD #233](https://github.com/fr3ts0n/AndrOBD/issues/233)), sans conclusion | Pause de 300 ms puis vidage avant `ATWS` ; comparer les erreurs du premier `ATWS` |
| H5 | Mise en veille propre du Vgate (contact coupé) : l'adaptateur ne répond plus du tout au lieu de répondre NO DATA | Fiche Car Scanner : boîtier « endormi ou bloqué », solution débrancher/rebrancher ([carscanner.info](https://www.carscanner.info/2023/02/)) | Distinguer dans le journal `VEHICLE_SILENT` (boîtier répond) et `UNREACHABLE` (boîtier muet) contact coupé |

Spécifique au boîtier ou à Samsung ? **Indécidable sans essai.** Les défauts D1 à D3 suffisent à produire le symptôme quel que soit le téléphone ; si le symptôme persiste après correctif, le journal départagera H2 (durées anormales côté téléphone) et H1/H5 (refus ou silence côté boîtier). Un essai croisé avec un autre téléphone Android ou une autre application OBD (Car Scanner) sur le même boîtier est proposé dans le protocole.

## 3. Nouveau comportement

- **Un seul responsable** : `ObdVehicleDataProvider`, un fil à la fois par fournisseur, un verrou par boîtier pour le processus (`ObdLinks`, compteur des liaisons ouvertes dans le journal).
- **Relances** : 2, 5, 10, 20 puis 30 s (`ObdLinkTiming`, à ajuster après mesures). Sans navigation ni roulage : arrêt après 5 échecs, reprise au prochain déclencheur.
- **Déclencheurs** : ouverture de l'application, Android Auto, navigation, roulage détecté au GPS (même navigation en cours), Bluetooth rallumé, liaison ACL du boîtier, réappairage, « Reconnecter le boîtier ».
- **12 V** : inchangé, aucune interrogation après 60 s de voiture muette, rien envoyé en veille.
- **Jamais** de désappairage ni d'appairage automatique : un boîtier non appairé est signalé (« Boîtier plus associé au téléphone ») au lieu de déclencher la fenêtre d'appairage d'Android.
- **États affichés** (écran Véhicule, ligne discrète sous le niveau à l'accueil, sans fenêtre ni notification) : connecté, connexion, voiture éteinte, boîtier connecté mais voiture muette, boîtier endormi ou hors de portée, nouvel essai dans N s, Bluetooth désactivé, autorisation manquante, boîtier non associé, délai dépassé, connexion refusée, boîtier muet. Chacun avec une phrase d'aide ; aucune ne demande de désappairer.
- **Actions** (écran Véhicule) : Reconnecter le boîtier ; Options du boîtier → Changer de boîtier, Désactiver/Activer la connexion automatique, Oublier ce boîtier (sans toucher à l'appairage Android).
- **Journal anonymisé** (`files/obd/*.tsv`, export depuis le labo) : génération du fil, numéro et durée de chaque tentative, mode RFCOMM, cause classée, nombre de liaisons ouvertes, délai d'attente de l'ancien fil, événements système (ACL, appairage, état Bluetooth), prochaine tentative. Adresses masquées comme avant.

Commandes OBD de lecture et initialisation AT : **inchangées** ; `Elm327.isAllowed` inchangé.

## 4. Tests ajoutés (`ObdLinkLifecycleTest`, JVM)

13 tests : 20 cycles contact (marche → silence → veille → reprise), 20 redémarrages rapides du fournisseur, deux fournisseurs sur le même boîtier, tentative bloquée annulée par l'arrêt, chien de garde, coupure ACL, relances 2/5/10/20/30 s, veille pendant navigation, reprise au démarrage, connexion automatique désactivée, reconnexion manuelle mesurée, classement des causes. Vérifications : aucune socket restante, jamais deux liaisons ni deux tentatives simultanées, un seul fil vivant.

Limite : les délais mesurés en test (reconnexion < 5 s) le sont avec un simulateur sans latence radio ; seul l'essai sur le S26 donnera les vrais délais.
