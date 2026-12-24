# Retours d'essais réels de l'Alpha 2 : diagnostic et répartition

Retours FB-021 à FB-029 du Mainteneur (16/12/2026), registre `../USER_FEEDBACK.md`, chantier 7. Ce document donne, pour chaque retour, la cause trouvée dans le code, la correction proposée et sa place : **stabilisation de l'Alpha 2** (dysfonctionnements constatés, corrections ciblées) ou **Alpha 3** (nouvelles fonctions). Rien n'est développé avant validation de cette répartition.

Méthode : lecture du code d'`integration/alpha-2` (`8fbce668`). Les causes marquées « probable » restent à reproduire sur émulateur avec simulation GPS (fil des tests Android : carte de la Somme en cache, flows E2E). Aucune n'a encore été observée sur le téléphone en dehors du retour lui-même.

Contraintes : logique dans le C++ commun ou `android/libs/ev` (portabilité iOS) ; hors ligne et confidentialité préservés ; aucune estimation présentée comme une mesure ou un prix garanti ; aucun fournisseur payant sans validation.

## 1. Dysfonctionnements constatés (stabilisation de l'Alpha 2)

### FB-027 · Recherche vocale (P0)

- **Cause probable, vérifiée dans le code** : le bouton micro de la recherche n'apparaît que si `InputUtils.isVoiceInputSupported()` trouve une activité pour `RecognizerIntent.ACTION_RECOGNIZE_SPEECH`. Depuis Android 11, cette recherche (`PackageManager.resolveActivity`) ne voit les autres applications que si le manifeste les déclare dans `<queries>`. Le manifeste de VoltNav déclare `TTS_SERVICE`, `OPEN_DOCUMENT_TREE` et `VIEW https`, mais pas `android.speech.action.RECOGNIZE_SPEECH`. Le micro est donc probablement masqué, ou l'appel échoue en silence (`ActivityNotFoundException` ignorée dans `SearchToolbarController.onVoiceInputClick`).
- **Après la reconnaissance** : le texte reconnu passe par `setQuery()`, qui déclenche la recherche normale. Ce chemin semble correct.
- **Android Auto** : l'écran de recherche utilise `SearchTemplate`. Il prend la dictée de la voiture, et l'intention `NAVIGATE` (« Navigue vers… » de l'assistant) est gérée par `IntentUtils`. Rien n'a été vérifié en voiture.
- **Correction proposée** : déclarer `RECOGNIZE_SPEECH` dans `<queries>` ; afficher un message clair quand aucun moteur n'est installé au lieu d'ignorer l'erreur ; test instrumenté sur émulateur. Il s'agit de quelques lignes de manifeste et de Java, sans permission micro : c'est l'application de reconnaissance qui écoute.

### FB-024 · Recherche lente, résultats seulement après validation (P0)

- **Constat dans le code** : la recherche pendant la saisie existe déjà. `SearchFragment.onTextChanged` lance une recherche après 200 ms sans frappe (anti-rebond), et annule la précédente (`SearchEngine.cancel()`). Le symptôme ne vient donc pas d'une recherche absente.
- **Pistes à mesurer** :
  1. **Affichage pendant la saisie** : avec le volet 2.1 (#20) et le correctif FB-009 (#21), les résultats arrivent peut-être pendant la saisie sans être visibles (volet replié ou caché par le clavier) jusqu'à la validation.
  2. **Latence** : `searchInteractive` lance deux recherches (carte et liste). Depuis #34, la première émission de résultats attend la requête Places (FTS5) lancée dans le même fil (`Processor::Search`, fusion dans l'émetteur), à chaque frappe.
  3. **Classement** : les résultats intermédiaires sont peut-être instables, ce qui donne une impression de lenteur.
- **Mesure demandée au fil des tests** : sur émulateur, avec et sans packs Places, temps entre la dernière frappe et le premier résultat affiché, et captures pendant la saisie.
- **Correction proposée** (selon la mesure) : volet ouvert à mi-hauteur dès la première frappe ; requête Places hors du chemin de la première émission (résultats natifs d'abord, Places fusionnés ensuite) ; pas de rafraîchissement de la liste si l'ordre des premiers résultats n'a pas changé. Le banc de recherche et les tests FB-009, « St Riquier » et « my kebab house » restent les garde-fous.

### FB-029 · Arrivée à destination (P1)

- **Constat dans le code** : à l'arrivée, `NavigationService` appelle `routingController.cancel()` dès que `nativeIsRouteFinished()` est vrai. Le guidage s'arrête, mais l'itinéraire et le drapeau de destination disparaissent.
- **Cause probable** : l'état `RouteFinished` n'est atteint que si la position est associée à l'itinéraire jusqu'au dernier point de passage (`RoutingSession::OnLocationPositionChanged`, `PassCheckpoints`). Dans plusieurs cas, la position ne suit plus l'itinéraire, et le moteur recalcule un trajet vers la destination au lieu de conclure à l'arrivée :
  - destination dépassée ;
  - stationnement dans une rue voisine ;
  - destination de l'autre côté de la chaussée ;
  - route parallèle.
- **Correction proposée** :
  - détecter l'arrivée en C++ commun : à moins d'environ 50 à 80 m de la destination à vol d'oiseau, avec un éloignement confirmé ou une vitesse faible, et pour le dernier point seulement ;
  - puis arrêter le guidage, les annonces et les recalculs ;
  - conserver un marqueur de destination ;
  - revenir en exploration avec une action « Reprendre le guidage ».
- **Validation** : traces GPS simulées sur émulateur (arrêt à 50 m, destination dépassée, route parallèle, étape intermédiaire).

### FB-026 · Annonces superflues (P1)

- **Cause vérifiée dans le code** : le générateur d'annonces d'Organic Maps (`libs/routing/turns_tts_text.cpp`, `GetRoundaboutTextId`) produit deux annonces pour un rond-point :
  - « Prenez la n-ième sortie » à l'approche ;
  - puis « Sortez du rond-point », juste avant la sortie, même quand le numéro de sortie vient d'être annoncé.
- Les deux voix (système et VoltNav Natural) lisent les mêmes textes, issus de `Framework.nativeGenerateNotifications`. Une correction dans le C++ s'applique donc aux deux.
- **Correction proposée (Alpha 2)** : ne plus dire « Sortez du rond-point » quand le numéro de sortie a déjà été annoncé dans ce rond-point. L'annonce reste quand le numéro est inconnu ou au-delà de 11. La correction se fait en C++ (`turns_sound`), avec un test unitaire.
- **Audit** : liste des annonces produites sur un parcours simulé de référence, avant et après la correction.
- **Niveaux essentiel / normal / détaillé** : étude en Alpha 3. Le niveau « normal » de l'Alpha 2 correspond au comportement corrigé.

### FB-025 · Zoom automatique saccadé (P1)

- **Cause vérifiée dans le code** : `MyPositionController::OnLocationUpdate` (`libs/drape_frontend`) recalcule l'échelle cible à chaque position GPS, à partir de la vitesse instantanée, par interpolation entre six paliers (20 à 95 km/h).
  - Il n'y a ni lissage de la vitesse ni hystérésis : une vitesse qui fluctue fait osciller le zoom, et chaque position (environ une par seconde) relance une animation.
  - La distance à la prochaine manœuvre n'est pas prise en compte.
- **Correction proposée** :
  - lissage exponentiel de l'échelle cible, sur environ 3 à 5 s ;
  - zone morte d'environ 10 % avant de changer de zoom ;
  - limitation de la vitesse de variation ;
  - zoom avant progressif dans les 300 à 500 derniers mètres avant une manœuvre.
- Ces changements se font en C++ commun, donc valables aussi pour iOS. Ils sont testés sur des traces GPS simulées à vitesse fluctuante.

## 1 bis. Reproductions sur émulateur et correctifs (16/12)

Reproductions du fil des tests Android (émulateur API 37, APK `707b321f`, carte de la Somme, GPS simulé à 1 Hz) : `ALPHA2_FB_REPRODUCTIONS.md` et captures `fb0xx-*.png` dans les fichiers du projet. Correctifs sur la branche `claude/alpha2-field-fixes`, tous derrière des tests (C++ `routing_tests`, `drape_frontend_tests`, JVM `libs/ev`).

| Retour | Mesure sur émulateur | Correctif | Tests |
|---|---|---|---|
| FB-024 | aucun résultat pendant la saisie d'une requête longue (squelette gris 4 à 6 s), résultats 1 à 2 s après la dernière lettre ; Places n'ajoute pas de délai mesurable (< 0,2 s) | chaque frappe annulait la recherche en cours avant sa première émission : une recherche vit désormais au moins 800 ms avant d'être remplacée (`SearchThrottle`), les résultats du texte déjà tapé s'affichent pendant la saisie | `SearchThrottleTest` |
| FB-025 | zoom et dézoom presque chaque seconde entre 30 et 70 km/h | échelle lissée en log sur environ 3 s, zone morte de 8 % (`SmoothAutoScale`) ; adaptation aux manœuvres reportée (la distance à la manœuvre n'arrive pas jusqu'au rendu) | `SmoothAutoScale_*` |
| FB-026 | trois annonces par rond-point, « Exit the roundabout » 7 à 11 s après « Take the … exit » | « Sortez du rond-point » omis quand le numéro de sortie a été annoncé ; gardé sinon | `TurnsSound_RoundaboutTurnTest` (modifié), `TurnsSound_LeaveRoundaboutWithoutAnnouncedExitTest` |
| FB-027 | micro visible sur l'émulateur (la seule app de reconnaissance y est Google TTS, déjà visible par la déclaration `TTS_SERVICE`) : non reproductible ici | `<queries>` `RECOGNIZE_SPEECH` ; message si aucune reconnaissance n'est installée | à vérifier sur le S26 Ultra : `adb shell cmd package query-activities -a android.speech.action.RECOGNIZE_SPEECH` |
| FB-029 | arrêt à 51 m : « arrived » dit mais guidage ouvert ; rue voisine à 84 m : bloqué sur « 0 m » ; destination dépassée : guidage fermé, drapeau disparu ; aucune boucle de recalcul | arrivée à moins de 40 m, ou 120 m à l'arrêt, de la destination finale même hors du trajet (`volt_arrival`) ; à l'arrivée, la destination revient sur la carte avec sa fiche (`VoltArrival`) | `VoltArrival_*`, `TestVoltArrivalOffRouteNearDestination`, `ArrivalMarkTest` |
| Audit | la carte de manœuvre masque la moitié du panneau de vitesse (1080 px, portrait) | la carte s'arrête avant le panneau, texte tronqué | à revoir sur captures |

Aussi corrigé : `RouteSpeedCameras_InterpolatesAlongItsSegment` (#27) avortait en Debug (heure 0 passée à `GetSpeedLimit`).

Reste à faire avant l'APK : rejouer les mêmes traces sur l'émulateur avec l'APK de la branche (listes d'annonces avant / après, captures du zoom et de l'arrivée).

## 1 ter. Contre-expertise de la PR 44 (16/12, soir)

Deux points P1 relevés par la contre-expertise ChatGPT, traités avant toute fusion.

### Arrivée (FB-029) : détection trop permissive

Première réponse (52572911) : arrêt prolongé près de la destination = arrivée. Guillaume l'a refusée le 16/12 à 22h51 : une immobilisation à proximité ne doit jamais terminer le guidage à elle seule, et en cas de doute on garde le guidage. Version actuelle : `volt::ArrivalDetector` (`libs/routing/volt_arrival.*`, C++ commun, réutilisable sur iOS), appelé seulement pendant le guidage et sur le dernier tronçon, distingue trois cas. <!-- trip-privacy: ok, date d'une décision -->

| Cas | Règle | Effet |
| --- | --- | --- |
| Arrivée confirmée | sur l'itinéraire : fin d'itinéraire atteinte (routeur d'origine, inchangé) ; hors itinéraire : destination approchée à 35 m au plus, puis éloignée de 40 m de plus en roulant entre 7 et 50 km/h (on cherche une place) | le guidage se termine, la destination reste sur la carte avec sa fiche |
| Arrivée probable | immobile depuis 20 s, à 150 m au plus, hors de l'itinéraire ou avec 150 m au plus d'itinéraire restant | le guidage CONTINUE ; une ligne discrète « Arrivé ? Vous pouvez terminer la navigation. [Terminer] » apparaît dans le volet de navigation, et disparaît dès que la voiture repart |
| Simple arrêt | tout le reste (feu rouge, bouchon, arrêt loin de la fin) | rien |

Conditions communes, sans lesquelles rien n'est jamais ni probable ni confirmé : itinéraire presque terminé (300 m au plus restants depuis la dernière position calée dessus, ce qui écarte autoroute, route parallèle, pont ou tunnel passant près de la destination plus tôt), position précise (30 m, sinon le point est ignoré sans changer l'état), voiture vraiment partie (au moins 11 km/h depuis le choix de la destination). La confirmation hors itinéraire exige une vitesse mesurée : le bruit GPS autour d'une voiture garée ne peut pas la simuler.

Les étapes intermédiaires et les arrêts de recharge ne passent jamais par ce détecteur. Le repère de destination remis sur la carte (arrivée confirmée ou « Terminer ») est retiré dès que l'itinéraire suivant est calculé.

Tests (`routing_tests`, tous verts) : 15 tests du détecteur et 4 tests de session, dont :
- feu rouge de 90 s à 50 m et à 100 m de la destination, puis reprise du trajet : jamais confirmé, l'offre disparaît à la reprise, le guidage continue (test demandé par Guillaume, détecteur et session) ;
- arrêt de 5 min à 51 m : seulement probable ;
- autoroute à 20 m puis bouchon de 10 min dessus, route parallèle loin de la fin, rue parallèle à 60 m près de la fin, pont, tunnel et précision inconnue, bouchon avant la fin, guidage lancé sans rouler, route traversante à 60 km/h, bruit GPS autour d'une voiture garée, étape intermédiaire : ni confirmé ni probable ;
- destination dépassée hors itinéraire pour chercher une place : confirmé.

Conséquence assumée : un arrêt juste avant la destination sans la dépasser (cas de l'émulateur à 51 m) ne ferme plus le guidage tout seul. Le conducteur le ferme d'un geste avec « Terminer » ou le bouton d'arrêt habituel. Android Auto n'affiche pas encore cette offre (non développé, non testé).

### Recherche dynamique (FB-024) : résultats obsolètes

Avant : le `SearchThrottle` (800 ms) laissait une recherche vivre assez longtemps pour afficher des résultats, mais le volet affichait tout ce qui arrivait. Après :
- les résultats d'une recherche remplacée sont ignorés (horodatage de la requête comparé, comme le prévoit `SearchEngine`) ;
- les résultats restent affichés seulement si le texte actuel les prolonge (« boul » pendant qu'on tape « boulangerie ») ; après une suppression de caractères ou une autre requête, ils sont retirés et le squelette de chargement revient jusqu'aux nouveaux ;
- l'effacement complet arrête tout, comme avant ;
- la validation au clavier lance aussitôt le texte validé, sans attendre la fin des 800 ms ;
- à la fermeture du volet, le texte est effacé et la recherche en attente annulée ; une recherche en cours au moment de la réouverture est reprise.
- La dernière requête est toujours lancée : le délai ne fait que la décaler, au plus 800 ms après le début de la précédente.

Tests unitaires : `SearchThrottleTest` (délai et correspondance des résultats au texte). La contre-expertise a raison : ils ne valident pas l'expérience. Les mesures sur émulateur (saisie rapide et lente, suppression, effacement, changement brutal, validation pendant une recherche, fermeture et réouverture, avec et sans pack Places, émulateur bridé pour simuler un appareil moins puissant) sont demandées au fil des tests Android. Elles doivent donner le délai avant les premiers résultats pertinents et le délai après la dernière frappe.

### Validations encore à faire

| Point | Où | État |
| --- | --- | --- |
| Zoom sur traces GPS simulées | émulateur | rejeu en cours sur 6e7d6589, à refaire sur la nouvelle tête |
| Ronds-points successifs et après recalcul | émulateur (trace-dury : 2 annonces au lieu de 3 sur 6e7d6589) | recalcul à rejouer |
| Arrivée (trois cas + feu rouge proche) | émulateur | à rejouer sur la nouvelle tête |
| Recherche vocale avec un vrai moteur de reconnaissance | S26 Ultra | à faire par Guillaume |
| Voix Natural | Android (`NaturalTextOnAndroidTest`, PR 41/42) puis téléphone | test instrumenté en CI, écoute réelle à faire |
| Android Auto | voiture | non testé |

## 2. Nouvelles fonctions (Alpha 3, étude d'abord)

| Retour | Ce qui existe | Proposition |
|---|---|---|
| FB-021 garage VoltNav | profils e-208 et Kona (OBD2), niveau saisi, gabarit (#38), estimation de batterie | modèle de véhicule commun électrique, thermique, hybride dans `libs/ev`, avec la provenance de chaque valeur (constructeur, estimée, personnalisée, OBD2). Catalogues ouverts à étudier avec leur licence (compatibles avec une version payante : pas de GPL ni de NC). Immatriculation : aucune source ouverte connue en France à ce jour (non vérifié) ; pas de fournisseur payant sans validation |
| FB-022 premier lancement | puce de cartes au premier démarrage (#26) | étape facultative « Votre véhicule » dans le premier démarrage, ignorable, app pleinement utilisable sans véhicule |
| FB-023 coût du trajet | énergie estimée à l'arrivée (électrique) | coût estimé par motorisation (tarifs domicile et public, carburant, péages quand les données existent), libellé « estimation », mis en avant au-delà d'une heure de trajet, tarifs personnalisables |
| FB-028 sorties d'autoroute | le moteur lit déjà `junction:ref`, `destination`, `destination:ref` et les voies `turn:lanes` d'OpenStreetMap | audit de couverture des données sur la Somme et le Pas-de-Calais pendant la stabilisation (sans code) ; vue des embranchements téléphone et Android Auto en Alpha 3, voies affichées seulement si elles sont dans les données |
| FB-026 niveaux de verbosité | — | réglage essentiel / normal / détaillé, appliqué au générateur C++ commun |

## 3. Ordre proposé pour la stabilisation de l'Alpha 2

1. FB-027 recherche vocale : correctif court.
2. FB-024 recherche pendant la saisie : mesure d'abord, puis correctif.
3. FB-029 arrivée.
4. FB-026 « Sortez du rond-point ».
5. FB-025 zoom automatique.

Le correctif VoltNav Natural (expression régulière refusée par ICU sur Android, branche `claude/natural-regex-android`) est déjà validé par le Mainteneur. Il sera intégré après sa CI et ses tests sur Android.

Tous ces correctifs seront regroupés dans un seul nouvel APK, après validation de la CI et des tests sur émulateur.
