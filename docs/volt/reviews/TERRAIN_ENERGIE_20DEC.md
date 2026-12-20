# Trajets réels du 20/12 (Alpha 4.5.3 f13b164d, e-208)

Source : télémétrie de test (sessions `11fbc926`, `7d0208c8`), version 30508868, moteur `energy-2.1`. Aucune coordonnée ici.
Analyse faite dans le cloud le 20/12 ; mêmes méthodes que [TERRAIN_ENERGIE_19DEC.md](TERRAIN_ENERGIE_19DEC.md).

## 1. Ce qui s'est passé (heures de Paris)

| Heure | Événement |
|---|---|
| 13:38:01 | Trajet 1, route 9,42 km, départ 56,54 % (OBD2), prévu 53,19 % à l'arrivée |
| 13:43:40 | **Plantage natif** (`CRASH_NATIVE`, tombstone complet reçu dans `/v1/crash-reports`), en roulant ~75 km/h, Android Auto et guidage actifs |
| 13:43:43 | Relance automatique, guidage repris : nouveau trajet `ddaea65b` (départ 54,06 %) ; l'ancien `ef10a99d` reste ouvert |
| ~13:48:40 | Garé à ~1,1 km (distance de route) de la destination, 52,86 % lu ; guidage laissé actif |
| 13:49:47 | Voiture endormie, plus de niveau OBD2 |
| 14:12:55 | Nouveau guidage : `ddaea65b` se termine avec un niveau **estimé** (52,26 %) |
| 14:13:00 | Trajet 2 (`9ca5c5a0`), OBD2 revenu 2 s plus tard : départ **estimé** 52,26 % (réel 52,56 %) |
| 14:25:49 | Arrivée, 47,88 % mesuré |
| 14:25:59 | Faux trajet `df5bf7d3` de 24 m (guidage encore actif à destination), clos « garé » 5 min après |

## 2. Prévu contre mesuré

| | Trajet 1 (8,5 km roulés) | Trajet 2 (10,2 km) |
|---|---|---|
| Vitesse moyenne | ~65 km/h | 47,9 km/h, +59 m |
| Prévision initiale | 3,35 pts sur 9,42 km | 2,95 pts, puis 3,17 au recalcul (1 467 Wh) |
| Baisse mesurée (niveau OBD2) | 3,68 pts sur 8,5 km | 4,69 pts |
| Écart à l'arrivée | ≈ −0,8 pt (extrapolé : garé 1 km avant) | **−1,5 à −1,8 pt** |
| Énergie U × I (2 s) | 1,46 kWh | 1,74 kWh (prévu 1,47 : −15 %) |
| kWh pour 100 % (U × I ÷ baisse) | ≈ 40 | ≈ 37 |
| Batterie (OBD2) | 9-10 °C | 9 °C |

Prévision en roulant (trajet 2) : arrivée annoncée 49,7 % au départ, 48,2 % à la 4ᵉ minute, puis à ±0,4 pt de l'arrivée réelle jusqu'au bout (rapport observé/prévu ≈ 1,34). Le recalcul en roulant fonctionne.

## 3. Causes probables

1. **Énergie sous-estimée d'environ 15 %** sur le trajet 2 (1,47 prévu contre 1,74 kWh mesurés toutes les 2 s). Batterie à 9 °C (18-19 °C le 19/12), trajet court et périurbain. Part de chaque cause non isolée.
2. **Conversion kWh → % :** 1 % a valu ≈ 0,37-0,40 kWh, pas 0,463. Le 19/12 (batterie 18 °C), U × I à 20 s donnait 45,9 kWh pour 100 %, avec ±15 % d'incertitude ; la mesure du 20/12 à 2 s est plus précise. Deux lectures possibles : capacité utile plus basse que 46,3 kWh, ou énergie disponible par point plus faible batterie froide. **Non tranché** sur deux trajets courts : aucune correction appliquée (pas de compensation artificielle). L'énergie restante BMS (`AVAILABLE_ENERGY`) reste inutilisable comme référence : elle suit U × I le 20/12 (3,17 contre 3,20 kWh) mais pas le 19/12 (3,94 contre 4,66).
3. Stationnement : −0,3 pt en 24 min voiture endormie (52,86 → 52,56) ; l'estimation affichée pendant l'arrêt a baissé de 0,6 pt.

Pour trancher : un trajet plus long (≥ 30 km) batterie tiède, et un autre batterie froide, avec OBD2 du début à la fin.

## 4. Défauts de télémétrie (corrigés, commit 7b328b73)

| Défaut constaté | Correction |
|---|---|
| Trajet laissé ouvert par le plantage | `trip_start.resumed_from` nomme le trajet resté ouvert (id gardé dans les préférences) |
| Garé à 1,1 km, trajet ouvert 23 min | Arrêt ≥ 15 min à moins de 3 km de la destination = fin `parked` (au-delà : recharge ou pause, le trajet continue) |
| Niveau de fin estimé alors qu'il avait été lu à l'arrivée | Fin = dernier niveau **mesuré** si la voiture n'a pas bougé depuis |
| Départ estimé 2 s avant le retour de l'OBD2 | `trip_start` attend jusqu'à 20 s un niveau mesuré |
| Faux trajet de 24 m après l'arrivée | Route < 100 m au départ : aucun trajet |
| Chauffage du modèle inconnu dans les données | `trip_start.heater` |

## 5. Plantage natif

Correction du 20/12 au soir : la trace n'était pas perdue. Le rapport complet (tombstone, journal natif) est arrivé sur `/v1/crash-reports` ; `trace` d'`app_exit` ne porte que les ANR. Analyse et correctif : [CRASH_NATIF_20DEC.md](CRASH_NATIF_20DEC.md). L'adb n'est plus nécessaire.
