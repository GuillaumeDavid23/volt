# Compatibilité OBD2 de VoltNav

Mise à jour : 17/12/2026 (Alpha 3). VoltNav ne lit l'OBD2 que des véhicules couverts par un profil listé ici. La compatibilité n'est jamais universelle : un adaptateur ELM327 sait parler à presque toutes les voitures, mais les identifiants de la batterie de traction changent selon la plateforme, et seule une comparaison avec le tableau de bord les valide.

La Peugeot e-208 de 2020 est le **véhicule de référence des essais**, pas une cible exclusive. Aucun moteur ni écran ne contient de logique propre à une marque. Tout passe par les profils (`ObdProfiles.ALL`), leurs véhicules couverts (`ObdFitment`) et le niveau de preuve de leurs signaux.

## Niveaux de la matrice

| Niveau | Signification | Usage par VoltNav |
|---|---|---|
| **Testé physiquement** | Niveau de batterie comparé au tableau de bord d'une vraie voiture, relevés dans `OBD2.md` (`VEHICLE_VALIDATED`). | Utilisé en navigation. |
| **Simulé** | Requêtes et formules tirées de sources publiques, chaîne complète exercée contre le simulateur (`SimulatedElm327`, `ObdProviderTest`). Jamais essayé sur la voiture. | Lu ; utilisé en navigation seulement après la validation du conducteur dans le laboratoire OBD2. |
| **Théorique** | Requêtes empruntées à une génération ou une plateforme voisine, sans source pour ce véhicule. | Comme « simulé », avec un avertissement plus fort. Le premier essai tranche. |
| **Non pris en charge** | Aucun profil. | L'adaptateur n'est pas interrogé. Niveau saisi, estimations, planification et coûts fonctionnent normalement. |

## Matrice au 17/12/2026

| Profil | Véhicules couverts (modèle) | Même plateforme (partiel) | Niveau |
|---|---|---|---|
| `peugeot-e208-2020` | Peugeot e-208 2019-2023 | Peugeot e-2008, Opel/Vauxhall Corsa-e, Mokka-e, DS 3 E-Tense, mêmes années | Simulé. Essai physique de référence prévu le 17/12 (Vgate iCar Pro BLE). |
| `peugeot-e208-2023` | Peugeot e-208 2023 et après | e-2008, Corsa Electric, Mokka Electric, DS 3 E-Tense, 2023 et après | Théorique |
| `hyundai-kona-ev-gen1` | Hyundai Kona Electric 2018-2023 | aucun | Simulé (pas de modèle énergétique VoltNav : l'énergie vient du garage) |
| `hyundai-kona-ev-gen2-48` | Hyundai Kona Electric 2023 et après | aucun | Théorique |
| tout autre véhicule | | | Non pris en charge |

Aucun profil n'est « testé physiquement » à ce jour. Le test `ObdCompatibilityTest` échoue si un profil manque ici.

## Association véhicule, profil, adaptateur

- Le catalogue (OpenEV, ADEME, profils VoltNav) dit **ce qu'est** la voiture. Le profil OBD2 dit **comment lire** sa batterie. Les deux sont séparés : `GarageVehicle.catalogId` d'un côté, `GarageVehicle.obdProfileId` de l'autre.
- Chaque véhicule du garage a son propre profil OBD2 et son propre adaptateur (`obdAdapter`). L'adaptateur n'est lu que si le véhicule actif est électrique, associé au profil choisi dans le laboratoire, et, s'il a un adaptateur attitré, que c'est bien celui-là (`ObdOwnership.mayRead`).
- Choisir un profil dans le laboratoire l'associe au véhicule actif. Si le profil ne couvre pas ce véhicule, VoltNav le dit et l'association reste possible : la lecture est sans risque (lecture seule) et la validation du conducteur reste exigée avant tout usage en navigation.
- Migration : un réglage de laboratoire antérieur au garage est associé seulement quand c'est sans ambiguïté (un seul véhicule électrique que le profil couvre au niveau du modèle). Sinon rien n'est lu tant que le conducteur n'a pas choisi.

## Paramètres réellement disponibles

Chaque signal d'un profil est classé pendant la lecture : disponible (au moins une valeur plausible), absent (pas de réponse ou refus du calculateur alors que la voiture répond à d'autres requêtes), incohérent (réponses hors plage), inconnu (pas encore interrogé). Un véhicule partiellement compatible fonctionne avec ce qu'il fournit : seul le niveau de batterie sert à la navigation aujourd'hui.

## Ajouter un véhicule

1. Citer chaque requête et formule dans `OBD2.md` (règle du dépôt).
2. Ajouter un `ObdVehicleProfile` à `ObdProfiles.ALL` avec ses `fits` et ses niveaux de confiance.
3. L'ajouter à la matrice ci-dessus. Aucun autre code à toucher.

## Ce qui ne change jamais

Lecture seule (`Elm327.isAllowed` : services 01, 09, 22 et commandes AT de l'adaptateur), arrêt des interrogations quand la voiture ne répond plus, aucun réveil volontaire des calculateurs, fonctionnement complet sans OBD2, relevés stockés sur le téléphone seulement.
