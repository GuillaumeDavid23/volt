# Alpha 3 : bilan au 17/12/2026, pour contre-expertise

PR #43 (`claude/project-thread-ib40yx` → `integration/alpha-3`), brouillon. Plan et décisions : [`../ALPHA3_PLAN.md`](../ALPHA3_PLAN.md) §10 (un paragraphe par jalon). État par lot : [`../ROADMAP.md`](../ROADMAP.md), section Alpha 3.

**Statut honnête : Alpha 3 EXPÉRIMENTALE.** Les sept jalons sont intégrés à l'application et compilés, mais rien n'a été essayé sur téléphone, en voiture ni dans Android Auto. Les validations faites sont automatiques (tests JVM et Robolectric, captures d'écran Robolectric, compilation de l'APK en CI). Les flows Maestro sur émulateur restent à rejouer sur le PC de Guillaume. L'Alpha 2 stabilisée reste la version de secours.

## 1. Ce qui est dans l'application

| Jalon | Ce que le conducteur voit | Où | Vérifié par |
|---|---|---|---|
| J1 Garage | Réglages > Mes véhicules : plusieurs véhicules, véhicule actif, provenance de chaque valeur ; ligne « véhicule » dans la préparation du trajet (changer = recalcul) ; adaptateur OBD2 lu seulement pour son véhicule | `VoltGarage*`, `garage/` | `GarageTest`, `GarageFileTest`, `VoltGarageTest` |
| J2 Catalogue | Au premier lancement, une offre « Quel véhicule conduisez-vous ? » ; recherche en un champ dans 1 318 véhicules (OpenEV Data, ADEME) ; « Modifier » corrige chaque valeur | `VoltVehiclePicker`, `VoltVehicleWelcome`, `VehicleCatalog` | `VehicleCatalogTest` (fichier livré entier), `VoltCatalogTest`, flow `garage.yaml` (à rejouer) |
| J3 Smart Range | Niveau saisi en un geste (curseur, − / +) ; « Niveau de batterie au départ ? » dans la préparation ; consommation apprise par véhicule, avec ou sans OBD2 | `VoltBatteryPicker`, `ConsumptionLearner` | `ConsumptionLearnerTest`, `VoltGarageTest` |
| J4 Recharge | Écran « Arrêt recharge » : puissance de la borne, niveau visé, durée, niveau estimé ± incertitude ; « Je repars : confirmer le niveau » ; proposé par une barre discrète en arrivant à un arrêt de recharge prévu, ou depuis l'écran véhicule | `VoltChargeActivity`, `VoltChargeOffer`, `ChargeSession` | `ChargeSessionTest`, `VoltChargeStoreTest`, flow `charge.yaml` (à rejouer) |
| J5 Coût | Ligne « ≈ 4,10 € d'énergie · péage sur 85 km, prix inconnu » ; « Prix indicatifs · touchez pour mettre les vôtres » ; prix par véhicule | `VoltRouteCost`, `VoltTariffsDialog`, `RouteCostQuote` | `RouteCostQuoteTest`, `TripCostEngineTest` |
| J6 Comparaison | « Par rapport à l'autre itinéraire : 20 min plus rapide, 0,60 € d'énergie en plus, avec péage » (seulement si l'écart compte) | `VoltRouteCost`, `RouteVariants`, JNI `nativeGetRouteVariants` | `RouteVariantsTest` ; JNI vérifié par la compilation de l'APK |
| J7 Retours | « Comment s'est passé votre trajet ? » après 5 min de guidage ; Réglages > Retours de trajet (relire, partager, effacer) | `VoltTripFeedback`, `TripFeedback` | `TripFeedbackTest`, `SettingsTreeTest` |

Captures (Robolectric, clair, sombre, français) : scènes `40-a3-*` à `45-a3-*` de `VoltScreenshots`, copiées dans le dossier du projet avec le rapport du matin.

## 2. Décisions prises seul (à contre-expertiser)

1. **Prix indicatifs** quand le conducteur n'a rien saisi : électricité 0,2001 €/kWh (Tarif Bleu Base 6 kVA TTC, 1er août 2026, CRE délibération 2026-147), bornes AC 0,30 et DC 0,60 €/kWh (milieu des fourchettes publiées). Toujours marqués « estimation » avec leur source. Alternative écartée : ne rien afficher tant que le conducteur n'a pas saisi ses prix (plus honnête mais la ligne coût serait vide au premier trajet). **Aucun prix de carburant par défaut** : trop variable.
2. **Péage jamais compté zéro ni estimé au kilomètre.** Sans appariement des gares, la ligne dit « péage sur N km, prix inconnu » et aucun total n'est affiché. Alternative écartée : un prix moyen au km (≈ 0,10 €/km) ; refusée car elle serait présentée comme un coût alors qu'elle peut se tromper de 50 %.
3. **Comparaison avec un modèle simple pour les deux routes** (longueur et vitesse moyenne), pour que l'écart soit juste ; la ligne coût de la route affichée utilise le profil détaillé. Les deux chiffres peuvent donc différer de quelques centimes.
4. **Profil d'itinéraire Intelligent pas activé par défaut** (−38 % de petites routes au banc) : le critère A3-8 du plan demande un essai routier avant. À décider par Guillaume après ses essais.
5. **Recharge jamais supposée** : l'écran n'est proposé que par une barre qui disparaît seule (20 s), jamais ouvert automatiquement en roulant.
6. **Retours de trajet** : demandés à la fin du guidage (pas d'arrivée détectée fiable dans cette branche) ; sans position ni adresse ; partage manuel seulement.

## 3. Bloqué ou non fait

- **Péages chiffrés (A3-6)** : les grilles APRR et AREA de février 2026 sont intégrées et vérifiées (17/12, voir §4 quinquies) ; il manque l'extraction, côté C++, des gares de péage que l'itinéraire traverse. Tant qu'elle n'est pas faite, l'application affiche toujours « péage, prix inconnu ».
- **Android Auto** : voir §4 quater.
- ~~Recalcul après une recharge~~ : fait le 17/12, voir §4 ter.
- **Précision ±5 points après 100 km** (critère J3) : non mesurée, faute de trajets enregistrés avec niveaux de référence.
- **Température** absente du modèle de consommation.
- **Signalement d'un itinéraire précis** (A3-12) : non fait.

## 4. Ce que je vérifierais en premier sur le S26 Ultra

1. Premier lancement après installation propre : l'offre véhicule apparaît une fois, « e-208 » trouve le véhicule en deux gestes.
2. Itinéraire Amiens → Arras en voiture : ligne véhicule, batterie (ou « Niveau de batterie au départ ? »), ligne coût lisible et non tronquée, phrase de comparaison si une alternative est affichée ; toucher la bulle de l'alternative met tout à jour.
3. Toucher la ligne coût, mettre son prix maison : la ligne passe à « Vos prix ».
4. Écran véhicule > Recharger : démarrer à 30 %, changer la puissance, « Je repars » préréglé sur l'estimation.
5. Un trajet guidé de plus de 5 minutes, puis arrêt du guidage : le volet de retour apparaît une fois sur la carte.

## 4 bis. OBD2 : correctif du catalogue, puis association générique (17/12)

Régression trouvée en relisant J1 avec J2 : un véhicule choisi dans le catalogue ouvert (`openev:…`) ne correspondait jamais au profil OBD2 du laboratoire, donc l'adaptateur n'était jamais lu. Un premier correctif (4cc1a61c) a été remplacé le jour même, à la demande de Guillaume (la e-208 est le véhicule de référence des essais, pas une cible), par une règle identique pour toutes les marques :

- **Catalogue et profils OBD2 séparés.** `GarageVehicle.catalogId` dit ce qu'est la voiture ; `GarageVehicle.obdProfileId` dit comment lire sa batterie. Chaque véhicule a son profil et son adaptateur.
- **Lecture** (`ObdOwnership.mayRead`) : le véhicule actif est électrique, associé au profil choisi dans le laboratoire, et l'adaptateur est le sien s'il en a un attitré. Plus d'exception « seul véhicule électrique » : elle aurait lu les identifiants d'une marque sur une autre.
- **Couverture** : chaque profil déclare les voitures qu'il couvre (`ObdFitment` : marque, modèle, années, ou même plateforme seulement). `ObdCompatibility` donne l'adéquation (modèle, partielle, aucune) et le niveau de preuve (testé physiquement, simulé, théorique). Le laboratoire affiche les deux. Choisir un profil l'associe au véhicule actif ; un profil qui ne cite pas la voiture est signalé, pas interdit (lecture seule, validation du conducteur toujours exigée).
- **Migration** : un réglage de laboratoire antérieur est associé seulement s'il n'y a pas d'ambiguïté (un seul véhicule électrique que le profil couvre au niveau du modèle).
- **Paramètres réellement disponibles** : `SignalAvailability` classe chaque signal (disponible, absent, incohérent, inconnu) ; le silence d'une voiture endormie ne compte pas. Le laboratoire liste ce que la voiture ne fournit pas.
- **Plus aucun e-208 par défaut** : sans véhicule configuré, un profil générique sans marque (`VehicleProfile.GENERIC_EV`, 50 kWh, 170 Wh/km) ; le simulateur prend le profil du véhicule actif. Seule exception assumée : un utilisateur de l'Alpha 1 ou 2 qui avait déjà saisi un niveau garde le véhicule par défaut de l'époque, qui était la e-208.
- Matrice : [`../OBD2_COMPATIBILITY.md`](../OBD2_COMPATIBILITY.md) (vérifiée par `ObdCompatibilityTest`). Aucun profil n'est « testé physiquement ».

Tests : `ObdCompatibilityTest` (Peugeot, Hyundai, Opel, Renault non pris en charge, thermique, année inconnue, migration, fichier), `SignalAvailabilityTest`, `GarageTest`. Liste blanche `Elm327.isAllowed` inchangée.

## 4 ter. Recalcul après recharge (17/12)

Quand le conducteur confirme son niveau en repartant (curseur préréglé sur la mesure OBD2 fraîche s'il y en a une, sinon sur l'estimation), `ChargeReplanner` recalcule la suite de l'itinéraire en cours :

- les arrêts prévus suffisent : ils sont gardés, avec leurs nouveaux niveaux cibles (« prochaine recharge à X, arrivée vers Y % ») ;
- un arrêt devient inutile (plus chargé que prévu) : « Retirer l'arrêt » ou « Garder mon itinéraire » ;
- les arrêts prévus ne suffisent plus : d'autres bornes **du même itinéraire** sont proposées, et l'itinéraire ne change que si le conducteur accepte ;
- aucune borne connue ne suffit : « Continuer la recharge » relance le suivi.

Modifier les arrêts pendant un guidage ramène à l'aperçu de l'itinéraire (comportement existant de VoltNav pour tout changement d'arrêt) : un message demande d'appuyer sur Démarrer. Tests : `ChargeReplannerTest` (8 cas : plus, moins, autant chargé, impossible, borne quittée, sans arrêt prévu, découpe de l'itinéraire, appariement). Avec ou sans OBD2, seul le préréglage du curseur change. Non essayé sur téléphone.

## 4 quater. Android Auto : blocages précis

Ce qui marche déjà dans Android Auto suit automatiquement le véhicule actif du garage (batterie, autonomie, arrivée estimée, arrêts de recharge marqués) : `VoltCarUi` et `VoltCarTrip` lisent `VoltVehicle.snapshot`. Compilation et tests Robolectric `libs/car` verts.

| Fonction | État AA | Blocage |
|---|---|---|
| Coût du trajet, comparaison | absent | Ajout possible dans le modèle de l'aperçu d'itinéraire, mais non vérifiable sans écran AA (DHU ou voiture) : reporté, pour ne pas livrer à l'aveugle. |
| Recharge accompagnée, recalcul | téléphone seulement | Voulu : à l'arrêt, sur le téléphone. |
| Choix du véhicule | téléphone seulement | Voulu : jamais de changement de véhicule en roulant. |
| Retours de trajet | téléphone seulement | Voulu : après le trajet. |

Le blocage restant est donc l'essai physique (DHU sur le PC ou voiture), pas le code. La livraison téléphone n'en dépend pas.

## 4 quinquies. Péages : grilles tarifaires (17/12)

- `tools/volt/toll_tariffs.py` construit `assets/volt/toll_tariffs.json` (466 Ko) depuis les fichiers APRR et AREA 2026-02 de data.gouv.fr (Licence Ouverte 2.0, extraction des PDF par un particulier). Contrôles : l'extraction APRR avait coupé 9 096 lignes sur 21 505 (« ST » / « AMAND-MONTROND ALLAINES ») ; elles sont recollées seulement quand un seul découpage donne deux gares connues, sinon la construction échoue. Toutes les paires ont leur retour au même prix (les distances diffèrent parfois de quelques centaines de mètres selon le sens), classes ordonnées (5 ≤ 1 ≤ 2 ≤ 3 ≤ 4). Résultat : APRR 176 gares, 21 492 trajets, 13 barrières ouvertes ; AREA 50 gares, 950 trajets, 5 barrières.
- `TollTariffFile` lit le fichier ; `TollMatcher` transforme les gares traversées (noms de la carte) en trajets tarifés, seulement quand le nom désigne une seule gare (« Péage de Beaune » reste inconnu : Beaune Nord ou Sud). Une gare non reconnue rend le total « prix inconnu », jamais gratuit.
- Gares traversées : `volt::GetTollBoothsAlong` (`libs/map`) liste les nœuds `barrier=toll_booth` à moins de 40 m de l'itinéraire, dans l'ordre, par requêtes de 2 km ; JNI `nativeGetTollBoothsAlong`, appelé hors du fil principal par `VoltTolls`. La ligne coût affiche « péage ≈ 13,30 € (grille APRR/AREA) » seulement si toutes les gares sont reconnues et la classe connue ; sinon « péage sur N km, prix inconnu ».
- Classe de péage : choisie dans « Prix » (Mes véhicules > Modifier), ou déduite de la hauteur ; inconnue par défaut, donc péage non chiffré tant que le conducteur ne l'a pas dite.
- Reste : vérifier sur téléphone que les noms des gares de la carte (OpenStreetMap) correspondent aux noms des grilles (aucune vérification possible dans le cloud), puis recouper 20 trajets avec les grilles officielles (critère A3-6). Le reste de l'application ne dépend pas des tarifs.

## 5. Tests lancés cette nuit

- `libs/ev` : 507 tests JVM, 0 échec ; ktlint et detekt sans remarque.
- `app` (`fr.hexoria.volt.*`, Robolectric) : 0 échec ; ktlint et detekt sans remarque ; compilation Kotlin et Java.
- C++ : `volt_stops.cpp` et `routing_session.hpp` vérifiés en syntaxe localement ; le JNI se vérifie par la compilation de l'APK en CI.
- Non lancés : flows Maestro (pas d'émulateur dans le cloud), essais téléphone, voiture, Android Auto.
