# Choix multicritère des bornes : audit et sources de données

Étude du 17/12/2026 (demande de Guillaume, 10h54). Préalable à toute modification du planificateur ; aucun moteur
concurrent : tout passe par `EVRoutePlanner` et `PlannerPreferences`.

## 1. Audit de l'existant

| Élément | Constat |
|---|---|
| `PlannerPreferences.preferredNetworks` | Jamais renseigné par l'app (`VoltTripPrep` passe `PlannerPreferences()`). Ensemble vide = toutes les bornes « préférées » : la préférence est **inopérante** aujourd'hui. |
| Comparaison des réseaux | Égalité exacte de chaînes sur le champ `network` IRVE (« IZIVIA FAST », « Izivia », « IZIVIA » sont trois réseaux différents). Il faut une clé normalisée. |
| `nonPreferredPenaltyS` (10 min) | Pénalité fixe par arrêt hors réseau préféré, dans le coût de recherche seulement. Correct dans l'esprit (préférence, pas obligation), mais fixe : elle ne dépend ni du prix ni de l'énergie chargée. |
| Élagage par fenêtre de 2 km | Trie par réseau préféré, puis puissance utile, puis détour : une borne bon marché mais un peu plus lente peut être éliminée avant la recherche. À revoir si le prix entre dans le coût. |
| Coût monétaire | Absent de l'objectif. Le prix n'apparaît qu'après coup (`VoltRouteCost`, prix indicatifs AC 0,30 / DC 0,60 €/kWh). |
| Détour | Déjà compté en temps et en énergie (aller-retour à 50 km/h, à vol d'oiseau × facteur) ; pas de détour routier réel ni de péage de sortie. |
| Disponibilité | `ChargingStation.availability` existe (UNKNOWN par défaut) ; jamais renseignée en planification. |
| Pénalité d'arrêt | `extraStopPenaltyS` 20 min (perçue, non comptée dans la durée) : déjà le bon mécanisme pour « nombre d'arrêts ». |

Conclusion : le mécanisme « coût perçu en secondes » est le bon socle. Il suffit d'y convertir l'argent en temps
avec une **valeur du temps** dépendant de la stratégie, au lieu d'ajouter un second moteur.

## 2. Sources de données (mesurées le 17/12 sur les fichiers du jour)

Comparaison avec notre pack IRVE embarqué : 44 480 stations, dont 10 718 rapides (≥ 50 kW).

| Source | Contenu | Licence | Fraîcheur | Couverture des stations rapides du pack |
|---|---|---|---|---|
| **QualiCharge, IRVE statique** (DGEC, data.gouv.fr) | Schéma IRVE statique, 21 617 stations, 92 873 points | Licence Ouverte 2.0 | quotidienne | 7 962 / 10 718 (74 %), mêmes `id_station_itinerance` : correspondance directe |
| **QualiCharge, IRVE dynamique** | `etat_pdc`, `occupation_pdc`, horodatage, par `id_pdc_itinerance` | Licence Ouverte 2.0 | fichier toutes les ~heures ; 22 % des points < 1 h, 18 % > 7 jours | 7 866 avec un statut, **4 088 (38 %) avec un statut de moins d'une heure** |
| **QualiCharge, tarifs** (format OCPI Tariff) | 17 165 tarifs « à l'acte » seulement (pas d'abonnement) ; ENERGY 63 %, ENERGY + PARKING_TIME 31 %, FLAT, TIME, CONGESTION_TIME ; 12 495 éléments avec restrictions (heure, durée, puissance) | Licence Ouverte 2.0 | quotidienne | **3 653 / 10 718 (34 %)** |
| Eco-Movement sur data.gouv.fr | Statique + dynamique de quelques opérateurs, annoncé comme migrant vers QualiCharge | non précisée | variable | non retenu (licence) |
| Belib' (Paris) et jeux d'opérateurs isolés | Disponibilité temps réel locale | variable | variable | marginal, déjà inclus dans QualiCharge pour la plupart |
| Open Charge Map | Statique communautaire | CC BY 4.0 | variable | redondant avec IRVE |
| Chargeprice, Plugsurfing, agrégateurs | Prix complets avec abonnements | **API payantes** | — | exclu sans validation |

Couverture par réseau (stations rapides du pack / avec tarif / avec statut frais < 1 h) :
Ionity 120 / 0 / 0 ; TotalEnergies 372 / 0 / 262 ; Izivia 95 / 0 / 20 ; Allego 444 / 0 / 334 ; Atlante 203 / 0 / 143 ;
Tesla 290 / 276 / 283 ; Fastned 67 / 67 / 64 ; Power Dot 1 168 / 1 150 / 604 ; Lidl 880 / 812 / 457 ; Engie Vianeo
217 / 213 / 161.

Lecture critique :
- Les grands réseaux autoroutiers (Ionity, TotalEnergies, Izivia, Allego, Atlante) **n'ont aucun tarif** publié dans
  QualiCharge à ce jour. Sur un trajet type Royan, le prix restera souvent « inconnu » : l'optimisation par le prix ne
  peut être qu'un départage, jamais la base du plan.
- Un statut « libre » vieux de plusieurs jours ne dit rien : seul un statut récent (< 15-30 min au moment du passage,
  donc surtout utile pour le prochain arrêt) peut compter ; au-delà la borne reste « disponibilité inconnue ».
- « Disponible maintenant » ne veut pas dire « disponible à l'arrivée dans 2 h ». Pas de temps d'attente prédit sans
  historique fiable (hors Alpha 3).
- Les tarifs sont « à l'acte » : abonnements et tarifs préférentiels ne peuvent venir que de l'utilisateur.
- Les tarifs OCPI ont des composantes temps (PARKING_TIME, CONGESTION_TIME) : le coût réel dépend de la durée de
  charge, que le planificateur connaît déjà.

## 3. Conception proposée (dans le planificateur existant)

1. **Coût perçu unique** : `coût = durée + arrêts × pénalité + euros × secondes acceptées par euro économisé`.
   Valeurs initiales validées par Guillaume le 17/12 : Rapide 30 s/€, Équilibrée 2 min/€ (défaut), Économique
   4 min/€, réglables en avancé (`ChargeChoicePrefs.secondsPerEuro`) et à affiner par simulation. Un détour de
   20 min pour quelques centimes est impossible par construction.
2. **Prix d'une recharge** = énergie chargée × prix ENERGY + FLAT + composantes temps sur la durée calculée ;
   abonnement de l'utilisateur prioritaire ; prix inconnu = prix indicatif du type de borne, marqué « estimé », et
   jamais présenté comme un prix réel.
3. **Préférences par véhicule** dans le Garage : réseaux préférés (pénalité réduite), réseaux à éviter (pénalité
   forte, jamais une interdiction si aucune alternative n'est faisable), abonnements (prix €/kWh par réseau), tarif
   maximal (pénalité au-delà, explication si aucune borne ne le respecte), détour acceptable, stratégie. Rien à
   configurer pour le mode Équilibré.
4. **Disponibilité** : seulement un statut récent ; hors service récent = borne écartée ; inconnu = neutre et affiché
   comme tel.
5. **Explications** : comparer le plan retenu au meilleur plan « Rapide » ; phrases du type « économise 4,50 € pour
   2 min de plus ». Détails dans les réglages avancés.
6. **Pack** : ajouter au pack IRVE (même identifiants) une table de tarifs compacte issue de QualiCharge
   (`tools/volt/irve_pack.py` et son portage Kotlin), datée, avec attribution Licence Ouverte. Statut dynamique :
   téléchargement à la demande du fichier QualiCharge (7 Mo) avant le départ, jamais en arrière-plan sans réglage.

## 4. Ce qui n'est pas faisable proprement aujourd'hui

- Prix réels Ionity, TotalEnergies, Izivia, Allego, Atlante : aucune source ouverte.
- Temps d'attente prédit : pas d'historique.
- Détour routier exact pour chaque borne candidate : trop coûteux pour 300 candidates ; le détour à vol d'oiseau
  reste l'estimation, la vérification routière (`PlanCheck`) contrôle le plan final.

Sources : [QualiCharge sur data.gouv.fr](https://www.data.gouv.fr/datasets/infrastructures-de-recharge-pour-vehicules-electriques-donnees-ouvertes),
[jeu Eco-Movement](https://www.data.gouv.fr/datasets/public-charging-stations-for-electric-cars-from-several-cpos),
[IRVE dynamique (schéma)](https://www.data.gouv.fr/datasets/irve-dynamique).

## 5. Décisions du 17/12 (Guillaume, 10h59) et état

- QualiCharge et l'intégration au planificateur existant : validés.
- Réseaux normalisés (`Networks.key`) ; tarifs personnalisés par réseau en plus des tarifs publics et abonnements ;
  tarif de secours par véhicule ; un tarif inconnu n'est jamais gratuit (`ChargePlan.chargeCost` reste inconnu).
- Limite de détour par arrêt, distincte du temps total supplémentaire (détour + recharge).
- Les préférences de prix et de réseau ne rendent jamais un trajet irréalisable (pénalités, pas d'exclusion).
- Disponibilité : fraîcheur stricte ; une borne libre maintenant n'est jamais garantie libre à l'arrivée.
- Fait :
  - `charge/ChargeChoice.kt`, `EVRoutePlanner` : coût perçu, stratégies, prix par réseau (abonnement ou tarif
    personnalisé), réseaux préférés et évités, tarif maximal, détour maximal par arrêt, prix inconnu neutre.
  - `tools/volt/charge_tariffs.py` → `assets/volt/charge_tariffs.tsv.gz` (6 202 stations, tarif en vigueur du point
    le plus puissant, plages horaires, restrictions de puissance résolues, frais fixes et d'occupation ; frais horaires
    limités à certaines heures non modélisés, station marquée « + frais éventuels ») et `charge_points.tsv.gz`
    (point → station). `ChargeTariffPack` : prix à l'heure de passage estimée.
  - Garage › Prix › Recharge (`VoltChargeChoiceDialog`) ; explications (`ChargeChoiceExplainer`) : économie face au
    plan le plus rapide, coût du réseau préféré, portions sans borne sous le tarif souhaité.
  - Disponibilité (`ChargeAvailability`, `AvailabilityPolicy`) : téléchargement sur demande seulement (~7 Mo) ;
    « hors service » sur tous les points depuis moins de 2 h → borne écartée, sauf si le trajet devient impossible ;
    « libre » affiché seulement comme « signalée libre il y a N min », rapport de moins de 15 min et arrêt à moins de
    ~30 min ; sinon « disponibilité inconnue ».
- Limites : congestion (frais au-delà de 80 % sur borne chargée) non modélisée ; mise à jour des tarifs seulement
  avec l'APK (pas encore depuis l'app) ; détour à vol d'oiseau ; heure de passage estimée sans les arrêts précédents.
