# Alpha 3 : bilan de la nuit du 16 au 17/12/2026, pour contre-expertise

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

- **Péages chiffrés (A3-6)** : appariement des barrières et sorties de l'itinéraire avec les grilles APRR/AREA (C++, sens, système fermé) et vérification des grilles extraites par un particulier. Non fait.
- **Android Auto** : ni coût, ni comparaison, ni recharge accompagnée. Le téléphone seulement.
- **Recalcul après une recharge** plus courte ou plus longue que prévu : le niveau confirmé alimente l'estimation d'arrivée, pas un nouveau plan.
- **Précision ±5 points après 100 km** (critère J3) : non mesurée, faute de trajets enregistrés avec niveaux de référence.
- **Température** absente du modèle de consommation.
- **Signalement d'un itinéraire précis** (A3-12) : non fait.

## 4. Ce que je vérifierais en premier sur le S26 Ultra

1. Premier lancement après installation propre : l'offre véhicule apparaît une fois, « e-208 » trouve le véhicule en deux gestes.
2. Itinéraire Amiens → Arras en voiture : ligne véhicule, batterie (ou « Niveau de batterie au départ ? »), ligne coût lisible et non tronquée, phrase de comparaison si une alternative est affichée ; toucher la bulle de l'alternative met tout à jour.
3. Toucher la ligne coût, mettre son prix maison : la ligne passe à « Vos prix ».
4. Écran véhicule > Recharger : démarrer à 30 %, changer la puissance, « Je repars » préréglé sur l'estimation.
5. Un trajet guidé de plus de 5 minutes, puis arrêt du guidage : le volet de retour apparaît une fois sur la carte.

## 4 bis. Correctif du 17/12 (relecture avant livraison)

Régression OBD2 trouvée en relisant J1 avec J2 : un véhicule choisi dans le catalogue ouvert (identifiant `openev:…`) ne correspondait jamais à l'identifiant du profil OBD2 du laboratoire (`peugeot-e208-2020`), donc l'adaptateur n'était jamais lu, même après l'avoir associé. Nouvelle règle (`ObdOwnership.mayRead`) : un adaptateur associé à un véhicule est lu pour ce véhicule ; un véhicule issu d'un profil VoltNav doit utiliser ce profil dans le laboratoire ; un véhicule du catalogue ouvert ou saisi à la main est lu une fois l'adaptateur associé, ou sans association s'il est le seul véhicule électrique du garage. Test `anOpenCatalogueCarIsReadOncePairedOrWhenItIsTheOnlyElectricOne`.

## 5. Tests lancés cette nuit

- `libs/ev` : 507 tests JVM, 0 échec ; ktlint et detekt sans remarque.
- `app` (`fr.hexoria.volt.*`, Robolectric) : 0 échec ; ktlint et detekt sans remarque ; compilation Kotlin et Java.
- C++ : `volt_stops.cpp` et `routing_session.hpp` vérifiés en syntaxe localement ; le JNI se vérifie par la compilation de l'APK en CI.
- Non lancés : flows Maestro (pas d'émulateur dans le cloud), essais téléphone, voiture, Android Auto.
