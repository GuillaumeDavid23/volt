# Audit fonctionnel pour le site VoltNav

Date : 18/12/2026. Code de référence : candidate Alpha 4.5, branche `origin/claude/project-thread-gm7j0x` (commit `89449aa6`). Lecture seule de la branche (`git show`, `git grep`), aucun checkout.

## 1. Méthode

1. **Documents du dépôt** lus sur la branche : `docs/volt/ROADMAP.md`, `CHANGELOG_ALPHA3.md`, `CHANGELOG_ALPHA4.md`, `CHANGELOG.md` (racine), `releases/RELEASES.json`, `releases/*.md`, `ENERGY_MODEL.md`, `OBD2.md`, `OBD2_COMPATIBILITY.md`, `ANDROID_AUTO.md`, `TEST_TELEMETRY.md`, `VEHICLE_CATALOG.md`, `PLAY_INTERNAL_TEST_PREP.md`, `USER_FEEDBACK.md`, `ROAD_TEST_17DEC.md`, `reviews/ALPHA2_FIELD_FEEDBACK.md`, `reviews/ALPHA4_ANDROID_AUTO.md`, `reviews/ALPHA4_OBD2_EXPORTS_16-18.md`, `reviews/ALPHA45_ENERGY_COLORING.md`, et l'audit Play `/mnt/project-files/audit-play/AUDIT_CONFIDENTIALITE_PLAY.md`.
2. **Contrôle dans le code** des affirmations reprises sur le site : valeurs par défaut des réglages (`getBoolean(…, défaut)` et classes de préférences), permissions du manifeste, règles de sauvegarde Android, catalogue embarqué (comptage du JSON), facteurs du moteur énergétique (`PhysicsEnergyModel.kt`, `VehicleEnergyParams.kt`), niveaux OBD2 (`ObdCompatibility.kt`, `ObdVehicleProfile.kt`), drapeau de télémétrie (`app/build.gradle`).
3. **Règle de statut** :
   - `teste-reel` seulement si un document écrit atteste un usage sur le téléphone de test ou dans la voiture. Le détail dit ce qui a été vu, y compris les défauts ;
   - `test-prive` : présent et actif dans l'APK de test, validé par tests automatiques, pas en conditions réelles ;
   - `experimental` : éteint par défaut ou marqué expérimental ;
   - `developpement` : partiellement écrit, inutilisable ;
   - `envisage` : idée ou étude.
4. Rien n'a été compilé ni lancé : cet audit ne remplace pas un essai.

## 2. Tableau

Source détaillée et preuves : `website/src/content/data/features.json` (champ `evidence`).

### Essayé en conditions réelles (`teste-reel`)

| Fonction | Ce qui a été vu | Preuve |
|---|---|---|
| Guidage voiture | Utilisé sur le S26 Ultra lors des premiers essais ; défauts relevés (zoom saccadé, annonces de rond-point, fin à l'arrivée), corrigés dans le code, non revérifiés | `USER_FEEDBACK.md` FB-025, FB-026, FB-029 |
| Cartes hors ligne | Utilisées sur le téléphone (retour FB-006 sur les zones frontières) | `USER_FEEDBACK.md` FB-006 |
| Recherche | Utilisée ; défauts FB-009, FB-010, FB-024 ; corrections non revérifiées | `USER_FEEDBACK.md` |
| Base des bornes et sa mise à jour | 9 essais réussis sur le S26 Ultra le 15/12 | `ROADMAP.md` Phase 3, `IRVE_REVIEW_REPORT.md` |
| Consignes vocales (voix système) | Utilisées en essai ; annonces de rond-point en trop | `ALPHA2_FIELD_FEEDBACK.md` FB-026 |
| Lecture OBD2 sur e-208 2020 | Session réelle, Vgate iCar Pro en Bluetooth classique, 684 échanges, niveau comparé une fois au tableau de bord ; validation à 3 niveaux non faite ; décodeur v2 jamais connecté à la voiture | `reviews/ALPHA4_OBD2_EXPORTS_16-18.md` |

### Présent dans la version de test, non validé en réel (`test-prive`)

Mes véhicules (catalogue 1 318), niveau au départ, estimation d'arrivée `energy-2.0`, autonomie en fourchette, apprentissage, météo MET Norway, planificateur de recharges, choix des bornes, état QualiCharge sur demande, accompagnement à la borne, coût et péages APRR/AREA, comparaison d'itinéraires, panneau de guidage A3, reprise de trajet, notification, zones de danger France, assistant OBD2, contrôle d'énergie OBD2, BLE, Android Auto (y compris Domicile/Travail), retours de trajet, rapports de plantage locaux, télémétrie de test (debug seulement), recherche vocale.

Cas particuliers à ne pas surévaluer :

- **Android Auto** : un guidage a bien été lancé dans la e-208 lors d'un essai, puis carte noire et plantage (`reviews/ALPHA4_ANDROID_AUTO.md`). Classé `test-prive`, pas `teste-reel`, parce que l'essai a échoué et que les corrections n'ont pas été revues en voiture.
- **Estimation d'arrivée** : un premier essai réel (ancien moteur) prévoyait 34 % pour environ 30 % constatés. Le nouveau moteur n'est validé que sur scénarios synthétiques (`ENERGY_MODEL.md`, « Statut honnête »).
- **Autonomie** : après correction, ≈ 96 km calculés contre 80 km au tableau de bord sur le même relevé (`CHANGELOG_ALPHA4.md`). Écart non résolu.

### Expérimental, éteint par défaut (`experimental`)

| Fonction | Défaut vérifié dans le code |
|---|---|
| Alertes de conduite | `AlertPreferences.enabled = false` |
| Couleur énergétique du tracé | `VoltEnergyColoring.isEnabled` → `false` |
| Moteur d'itinéraire expérimental, zones à éviter | interrupteur expérimental, zones actives seulement avec lui (`VoltAvoidAreasActivity`) |
| Infos trafic Bison Futé | `TrafficCenter` → `false` |
| Voix VoltNav Natural | `NaturalVoice` → `false` |
| Commerces hors ligne | moteur présent, packs d'essai importés à la main, aucun distribué |

### En développement et envisagé

- `developpement` : gabarit du véhicule (saisie possible, aucune restriction dans les cartes).
- `envisage` : trafic prévisionnel, stratégies de recharge Rapide/Équilibré/Confort, iOS/CarPlay.
- Non faits et à ne pas annoncer : vue d'ensemble et itinéraires dans Android Auto, recalcul des arrêts pendant la navigation, influence du trafic sur l'itinéraire, polygones/villes/routes à éviter, couloir de cartes de 10 km.

### Ce qui marche sans réseau

Hors ligne : cartes téléchargées, recherche, calcul et guidage, base des bornes, planification, coût, OBD2, apprentissage. Partiel : météo (cache 2 h, puis normale de saison signalée), cartes (téléchargement), voix (moteur du téléphone ou modèle téléchargé). Réseau obligatoire : état temps réel des bornes, trafic, téléchargements.

### Moteur énergétique

`website/src/content/data/energy-factors.json`. Pris en compte : vitesse, relief, température extérieure (prévision ou normale de saison), vent, pluie et neige, chauffage (pompe à chaleur ou résistif), climatisation, récupération, relances urbaines, capacité et SOH validé, historique de consommation, incertitude. **Partiel** : masse (pas de passagers ni de bagages, `payloadKg = 0`), température batterie (air + 5 °C), style de conduite (via l'apprentissage seulement). **Absent** : trafic. Aucune température lue sur la voiture n'alimente encore le calcul (`ENERGY_MODEL.md` §8 point 8).

## 3. Ce que le site NE DOIT PAS affirmer

1. Qu'une fonction « fonctionne dans Android Auto » ou « en voiture » : le seul essai Android Auto documenté s'est terminé par un plantage.
2. Une précision chiffrée des estimations (« à 1 ou 2 % près ») : c'est un objectif non atteint ; aucune validation sur route du moteur actuel.
3. Que la disponibilité d'une borne est connue ou garantie (« borne libre », « recharge assurée »).
4. Une compatibilité OBD2 large (« compatible avec tous les véhicules électriques », « tout adaptateur ELM327 ») ou « validé sur e-208 » : un seul essai, profil encore « simulé » dans l'app, aucun adaptateur BLE essayé.
5. Que VoltNav est disponible au téléchargement, sur Google Play, sur iPhone ou CarPlay.
6. « Aucune donnée ne quitte votre téléphone » ou « 100 % hors ligne » : la météo envoie des zones approximatives à MET Norway, les cartes viennent des serveurs d'Organic Maps.
7. « Tout est chiffré » ou « HTTPS obligatoire » avant la décision P2 (le HTTP est encore techniquement autorisé, même si aucun service ne l'utilise).
8. Que les cartes sont « VoltNav » ou indépendantes : elles viennent d'Organic Maps, sous leur licence, avec la mention « © OpenStreetMap and Organic Maps ».
9. Un prix exact de trajet, de recharge ou de péage, ou « péages compris » hors APRR/AREA.
10. Tout chiffre d'utilisateurs, de trajets, d'économies, de kilomètres, tout témoignage ou toute note : il n'en existe pas.
11. Un prix, un abonnement ou une date de sortie : la version payante ou l'essai ne sont pas décidés.
12. Que le trafic influence l'itinéraire, ou que le trafic prévisionnel existe.
13. Que l'éditeur OpenStreetMap, la télémétrie de test ou la voix Natural font partie de l'offre publique.
