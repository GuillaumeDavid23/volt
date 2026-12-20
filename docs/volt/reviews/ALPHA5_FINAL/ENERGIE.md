# Moteur d'énergie : état et réexamen de deux trajets (Alpha 5, nuit du 20/12)

Demande de Guillaume (20/12 21h55) : vérifier chaque facteur du moteur d'énergie et réexaminer
Boufflers → Lidl Hesdin (37 % au départ, 34 % prévu, 30 % réel) et Abbeville → Boufflers (72 → 66 → 62) **sans
correction arbitraire de 4 points**. Rien n'a été corrigé cette nuit : ce document explique l'écart facteur par
facteur et dit ce qu'il faut mesurer pour trancher.

Moteur : `energy-2.1` (Alpha 4.5.3, `libs/ev/.../energy/PhysicsEnergyModel.kt`). Rejeu : test JVM local hors dépôt
(`/mnt/project-files/alpha5/energie/`, les tracés GPS ne vont pas dans Git), mêmes segments que le guidage.

## 1. Les facteurs, un par un

| Facteur | Dans le moteur | Preuve | Limite connue |
|---|---|---|---|
| Capacité utile | Catalogue 46,3 kWh (e-208 2020) ; OBD2 seulement si elle recoupe U × I (4.5.2) | D T ; 19/12 batterie tiède : 46,0 kWh/100 % mesurés | 20/12 batterie à 9 °C : 36,6 à 39,6 kWh/100 %. Capacité ou froid : **non tranché** |
| Température extérieure | Météo MET Norway par segment et par heure, sinon saisonnier | D T ; rejoué | Prévision, pas mesure |
| Chauffage | Résistif / pompe à chaleur / inconnu (moyenne) ; e-208 de Guillaume = résistif (choix Garage) | D T | À régler sur le S26 (« Sans pompe à chaleur ») |
| Dénivelé et récupération | Altitudes des cartes, rendement de récupération, plafond de puissance, perte batterie froide | D T ; rejoué | Altitudes absentes = trajet « plat » signalé |
| Vitesse réelle et profil de route | Vitesses du routeur par tronçon, ralentissements, pertes de transmission à faible charge (WLTP) | D T | Vitesse réelle plus haute que le routeur : effet mesuré ci-dessous |
| Auxiliaires | Charge de base 12 V + chauffage ou clim sur la durée | D T | Pas de saisie passagers/bagages (4.6) |
| Données OBD2 fiables | Niveau OBD2 fin, U × I toutes les 2 s, énergie restante OBD2 bloquée comme capacité si incohérente | D T ; voiture 19-20/12 (A partiel) | Le niveau affiché rattrape par paliers (−0,7 pt en 34 s) |
| Sans OBD2 | Niveau saisi, arrivée stable depuis le dernier changement | D T E (4.5.3) | Moins précis, attendu |
| Apprentissage | Facteur par véhicule, versionné, confiance, réinitialisation ; actif après 2 trajets et 40 km | D T | Aucun apprentissage de la conversion kWh → % (voir §3) |

## 2. Réexamen des deux trajets

### Abbeville (Quick) → Boufflers, 19/12

Mesures (télémétrie, trajet `5ce6851c`) : U × I 4,66 kWh, niveau 72,35 → 62,22 % (10,1 pts), soit 46,0 kWh pour
100 % (batterie 18-19 °C : la conversion du catalogue est juste ce jour-là). Écart à expliquer = l'énergie.

| Hypothèse de rejeu (même tracé) | Écart prévu − réel |
|---|---|
| Prévision faite dans la voiture (energy-2.0, 2,98 kWh) | −3,7 pts |
| energy-2.1, chauffage inconnu (catalogue) | −2,36 |
| Chauffage résistif (la vraie voiture) | −1,88 |
| Résistif, vent observé 3 m/s au lieu de 7,7 m/s prévus | −1,59 |
| Résistif, sans vent | −0,91 |
| Résistif, route plate | −1,70 |
| Résistif, vitesse réelle ×1,23 | −1,87 |

Lecture : la prévision de la voiture n'avait pas d'altitudes et comptait un fort **vent arrière prévu** (−503 Wh) et
−626 Wh de récupération. Le plus gros reste est le crédit de vent : la direction prévue est incertaine et le moteur
le prend entier (avec le facteur 0,7 de hauteur de voiture). Piste : réduire le terme de vent selon l'incertitude de
direction. **Non codé** : 1 trajet ne suffit pas, et ce serait caler le moteur sur ce cas.

### Boufflers → Lidl Hesdin, 17/12

Pas de télémétrie complète ce jour-là : tracé reconstitué, donc approximation.

| Hypothèse | Écart |
|---|---|
| energy-2.1, chauffage inconnu | −1,42 pt |
| Chauffage résistif | −0,98 |
| Résistif + conversion « batterie froide » 37 kWh/100 % (comme le 20/12) | +0,53 |

Lecture : avec le bon chauffage, l'énergie est à 1 point près. Le reste ressemble à l'effet du 20/12 : batterie
froide, chaque point affiché vaut moins de kWh. Le 37 % → 30 % du conducteur inclut aussi le niveau affiché qui
rattrape par paliers.

## 3. Ce qui reste et comment trancher

1. **Conversion kWh → % selon la température batterie** : 46 kWh/100 % à 18-19 °C, 37-40 à 9 °C. C'est la cause
   principale probable des écarts d'hiver. Proposition (non codée) : apprendre cette conversion à part, par plage de
   température batterie, seulement sur des trajets complets d'au moins 3 points. Il faut d'abord le protocole : un
   trajet ≥ 30 km batterie tiède et un batterie froide, OBD2 de bout en bout.
2. **Vent** : réduire le crédit de vent prévu quand la direction est incertaine. À mesurer sur plusieurs trajets.
3. **Chauffage** : régler « Sans pompe à chaleur » sur le S26 (la moitié de l'écart d'Abbeville).

Objectifs de précision (médiane < 2 pts, 90 % < 4) : **non mesurables** sur 3 trajets. Il faut une dizaine de
trajets mesurés (protocole [PROTOCOLE_S26_E208.md](PROTOCOLE_S26_E208.md) §4).

## 4. Contre-expertise du 20/12 au soir (P4)

Relu, rien recalibré. Le moteur ne peut pas se caler sur deux trajets, par construction :

| Point demandé | Ce que fait le code | Conclusion |
|---|---|---|
| Capacité utile | Catalogue 46,3 kWh ; l'énergie restante OBD2 n'est prise comme capacité que si elle recoupe U × I (4.5.2) | Juste à 18-19 °C (46,0 mesurés) ; l'écart d'hiver est dans la conversion kWh → %, pas dans la capacité (§3) |
| Température batterie | Perte batterie froide sur la récupération seulement ; la conversion kWh → % ne dépend pas de la température | Manque connu (§3.1), pas codé sans le protocole froid/tiède |
| Chauffage | Résistif / pompe à chaleur / inconnu, réglé dans le Garage | Réglage du S26 à vérifier (« Sans pompe à chaleur ») |
| Trajets courts | L'apprentissage ne prend un échantillon qu'à partir de 20 km **et** 8 points de batterie (`ConsumptionLearner.MIN_WINDOW_KM`, `MIN_DROP_POINTS`), échantillon écarté hors 0,6-1,6, facteur borné 0,75-1,6 et changé de 0,15 au plus par échantillon, actif après 2 trajets et 40 km | Les trajets courts du 20/12 (≈ 10 km, 3-4 points) **ne nourrissent pas** l'apprentissage. Un trajet comme Abbeville → Boufflers (10 points) ne donne qu'un échantillon, rétréci vers 1 (médiane robuste) et limité à 0,15 : pas de calage sur deux trajets |
| Fiabilité OBD2 | Niveau fin + U × I toutes les 2 s ; niveau affiché qui rattrape par paliers (−0,7 pt en 34 s) ; énergie restante OBD2 bloquée si incohérente | Les écarts de moins d'1 point sur un trajet court sont du bruit de mesure, pas un défaut du modèle |

Prochaine mesure utile : le protocole ≥ 30 km tiède puis froid, OBD2 de bout en bout
([PROTOCOLE_S26_E208.md](PROTOCOLE_S26_E208.md) §4). Objectifs de précision toujours **non mesurables** avant une
dizaine de trajets.
