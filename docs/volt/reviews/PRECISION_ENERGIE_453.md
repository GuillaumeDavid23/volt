# Précision énergétique : contre-expertise et Alpha 4.5.3

Rédigé dans la nuit du 19 au 20/12/2026 (campagne de nuit demandée par Guillaume le 20/12 à 0 h 21, heure de Paris). Branche `claude/project-thread-gm7j0x`. Rapport lisible seul, destiné aussi à la contre-expertise par ChatGPT.

**Statut honnête.** Trois trajets réels, un seul véhicule (e-208 2020), un seul téléphone. Aucune conclusion statistique n'est possible : les objectifs (médiane < 2 points, 90 % < 4 points) ne sont **ni atteints ni mesurables** à ce jour. Tout ce qui est dit « vérifié » l'est par des tests JVM ou par le rejeu décrit au §3, jamais en voiture avec la 4.5.3.

Coordonnées et traces des trajets : volontairement absentes de ce dépôt public.

## 1. Résumé

| | 4.5.2 (4510f5c6, retour arrière) | 4.5.3 |
|---|---|---|
| Moteur | `energy-2.0` | `energy-2.1` : pertes de transmission à faible charge calées sur le WLTP officiel, rendement 0,89, chauffage e-208 « inconnu » |
| Écart au WLTP officiel (e-208 / Kona) | −15 % / −8 % | ±2 % (par construction, c'est le calage) |
| Trajet Quick Abbeville → Boufflers (19/12) | −3,8 points (optimiste) | −2,4 points (optimiste) |
| Boufflers → Lidl Hesdin (17/12, reconstitué) | −2,4 points | −1,4 point |
| Trajet court du 19/12 (partiel, reconstitué) | +0,1 point | +0,5 point (prudent) |
| Mesure U × I | toutes les 20 s, bruit inconnu | toutes les 2 s, incertitude calculée |
| Preuve en roulant | compteur U × I prioritaire | niveau OBD2 fin prioritaire (la capacité s'annule presque) |
| Apprentissage | facteur + bandes multipliées | version du moteur, confiance, réinitialisation, bandes ajustées l'une après l'autre |
| Arrivée affichée en guidage | pouvait alterner entre deux chiffres | stable (bande morte 0,6 point) |

Le moteur reste **optimiste** sur les deux trajets complets. L'écart restant (environ 1,4 à 2,4 points) a des causes identifiées mais non mesurées (§4) ; il n'est pas compensé artificiellement.

## 2. Contre-expertise du moteur, facteur par facteur

Légende : **sourcé** (donnée publiée citée), **ordre de grandeur** (valeur typique non spécifique au modèle), **calé** (ajusté sur une donnée officielle), **choix** (décision de VoltNav).

| Facteur | Ce que fait le moteur | Statut | Verdict de la contre-expertise | Action 4.5.3 |
|---|---|---|---|---|
| Capacité brute / utile | 50 kWh brut, 46,3 kWh utile catalogue | sourcé | Correct. La « confirmation à 45,8 kWh » du 19/12 était **fausse** : U × I à 20 s a un bruit de ±0,6-0,75 kWh (1 σ) sur ce trajet. 45,8 est compatible avec 46,3, sans la confirmer | Correction écrite dans `TERRAIN_ENERGIE_19DEC.md` ; U × I à 2 s ; σ calculé |
| Capacité réellement disponible | énergie restante OBD2 (D865) | bloquée | 26,66 → 22,73 kWh pour 10,19 points = 38,6 kWh/100 points : ce n'est pas l'énergie utile | Blocage validé par Guillaume le 20/12, maintenu |
| Vieillissement (SOH) | non appliqué (SOH 90,6 % lu, source unique) | choix | Correct : 46,3 × 0,906 = 41,9 kWh contredirait toutes les mesures ; le SOH se rapporte vraisemblablement au brut | Inchangé |
| Résistance au roulement | Crr 0,009, +0,6 %/°C sous 20 °C, ×1,15 pluie, ×1,3 neige | ordre de grandeur | Plausible, non spécifique (pneus 195/55R16, pression inconnue) | Inchangé |
| Aérodynamique | Cd·A 0,74 m², ρ(T) | sourcé (evkx) | Correct ; contrôlé à 110 km/h contre ev-database | Inchangé |
| **Pertes de transmission à faible charge** | **absentes en 2.0** | — | **Facteur oublié** : la 2.0 était juste sur autoroute mais −15 % sur le WLTP et −10 à −20 % en ville douce. Un écart qui grandit quand la vitesse baisse = une perte proportionnelle au temps | `driveLossKw` (e-208 1,17 kW, Kona 0,75 kW), seul paramètre calé, sur le WLTP officiel côté batterie (ev-database 136/139 Wh/km), jamais sur les trajets de Guillaume |
| Rendement de traction | 0,85 | ordre de grandeur | 0,85 de bout en bout double partiellement les pertes à faible charge une fois celles-ci modélisées | 0,89 = 0,97 onduleur × 0,95 moteur × 0,97 réducteur |
| Vitesses estimées / réelles | vitesse du routeur par tronçon | donnée | 19/12 : routeur 54 km/h de moyenne, réel 67 km/h. Effet +0,3 point sur ce trajet | **Non corrigé** (pas de source de vitesse réelle généralisable ; l'apprentissage par bande de vitesse s'en charge) |
| Accélérations, ralentissements urbains | motif par type de route (nombre/km, vitesses haute et basse) | ordre de grandeur | Plausible, non calibré | Inchangé ; à calibrer avec les fenêtres à 2 s |
| Relief | altitudes du routeur | donnée | **Bug 4.5.2** : les altitudes n'étaient jamais chargées dans la voiture (`loadAltitudes`) ; corrigé dans 4510f5c6. Sur Quick→Boufflers (descente nette) l'effet est −0,2 point | Correctif gardé |
| Récupération | η_r 0,70, 75 % du freinage récupéré, 50 kW max | ordre de grandeur | 19/12 : 1,33 kWh crédités contre 0,56 kWh de courant négatif mesuré. Les deux ne mesurent pas exactement la même chose (le modèle compte aussi la descente évitée), mais la récupération semble surcréditée | **Non modifié** : une seule mesure à 20 s, risque de surajustement. À revoir avec les mesures à 2 s |
| Température extérieure | voiture si fiable, sinon prévision MET Norway, sinon saison | donnée | Correct. 19/12 : prévision 10,2 °C, station d'Abbeville 11,5-11,8 °C | Inchangé |
| Température batterie | air + 5 °C (D877 non validé) | choix | Hypothèse ; aucun double comptage avec l'air froid | Inchangé |
| Chauffage, clim, auxiliaires | base 0,25 kW, chauffage 0,08 kW/°C sous 16 °C ÷ COP | ordre de grandeur | La e-208 était modélisée avec pompe à chaleur ; ev-database la dit de série, fiches-auto « en option » : **les sources se contredisent** | Chauffage « inconnu » = moyenne électrique résistif / pompe, jusqu'à ce que Guillaume le dise |
| Démarrage à froid | mise en température habitacle 0,025 kWh/°C, pertes batterie 0,5 %/°C | ordre de grandeur | Effet +0,4 point sur le 19/12 ; correct dans son principe | Inchangé |
| Vent | 0,7 × vent à 10 m projeté sur le cap | donnée + choix | 19/12 : prévision 7,7 m/s, station 3 m/s (rafales 8) ; le vent arrière prévu créditait 0,58 point. Erreur de **prévision** (prévision fraîche de 78 s), pas de cache | Non corrigé (la prévision est la meilleure information au départ) |
| Pluie | ×1,15 roulement au-delà de 0,2 mm/h | ordre de grandeur | 19/12 : 2 mm vers 10 h UTC non prévus ; effet +0,4 point si compté | Non corrigé ; désembuage non modélisé (facteur oublié possible) |
| Masse et charge | 1 530 kg conducteur compris | sourcé | **Facteur oublié** : aucun passager ni bagage saisissable | Proposé pour la 4.6 (réglage simple « passagers / chargé ») |
| Unités | Wh, kWh, km, km/h, °C | — | Aucune erreur d'unité trouvée ; contributions sommées exactement (test) | — |
| Doubles comptages | — | — | Deux trouvés : (1) facteur appris sur la 2.0 réappliqué sur un modèle qui comble ce que la 2.0 oubliait ; (2) bandes d'apprentissage corrélées (froid = ville) multipliées | (1) version `energy-2.1`, ancien facteur gardé mais non appliqué ; (2) bandes ajustées l'une après l'autre |
| Valeurs arbitraires | parts d'incertitude 10/18/4/6/12 % | choix | Restent des choix de VoltNav, non calibrés | Pas de fourchette affichée tant qu'elles ne sont pas calibrées |

## 3. Trajets réels

### 3.1 Inventaire (télémétrie au 19/12 soir : 17 sessions, 5 trajets, 1 appareil)

| Trajet | Date | Données | Utilisable |
|---|---|---|---|
| Quick Abbeville → Boufflers (`5ce6851c`) | 19/12 | OBD2 (niveau au 1/512 de point, U × I à 20 s), 29,4 km, 72,35 → 62,16 % | **oui, fiable** |
| Boufflers → Lidl Hesdin | 17/12 | absent de la télémétrie ; 37 % au départ, 34 % annoncé, 30 % à l'arrivée | **approximation** (trajet reconstitué sur un tracé synthétique) |
| Trajet court (`5620f04e`) | 19/12 | ≈ 4,9 km roulés, 58,56 → 56,91 % ; voiture garée à 370 m de l'arrivée, trajet jamais clos | **approximation, partiel** |
| `811ee13a` | 18/12 | aucun niveau | non comparable |
| `769f097f` | 19/12 | 80 m, annulé | non comparable |

**Doublon** : « Quick Abbeville → Boufflers 72/66/62 » de la demande et `5ce6851c` sont **le même trajet**, compté une seule fois.

### 3.2 Rejeu avec l'information disponible au départ

Méthode : itinéraire recalculé par le vrai routeur C++ (`volt_routing_bench`, cartes 261110) quand c'était possible (Quick : 26,9 km, 54,4 km/h, +164/−208 m), météo de la prévision réellement reçue au départ, niveau de départ réel, 0,463 kWh par point (46,3 kWh). Hesdin et le trajet court : tracés synthétiques (le banc de routage ne trouve pas d'itinéraire depuis le centre de Boufflers ni dans le Pas-de-Calais ; non résolu).

Points de batterie consommés (prévu − réel ; négatif = optimiste) :

| Trajet | Réel | Ancien moteur (Alpha 1-3) | 4.5.2 sans relief | 4510f5c6 (relief) | **4.5.3** |
|---|---|---|---|---|---|
| Quick → Boufflers | 10,14 | 6,05 (plat) / 6,84 (tronçons) | 6,50 (−3,65) | 6,33 (−3,81) | **7,73 (−2,41)** |
| Boufflers → Hesdin (approx.) | 7 ± 1 | 3,7 (affiché à l'époque) | 4,63 (−2,37) | 4,71 | **5,58 (−1,42)** |
| Trajet court (approx., partiel) | 1,65 | — | 1,72 (+0,07) | — | **2,16 (+0,51)** |

Dans les conditions du test `BoufflersHesdinScenarioTest` (3 °C, capacité avec SOH) : 6,0 → 7,0 points pour 7 observés. Ce test n'a pas servi au calage.

### 3.3 Effet isolé de chaque facteur sur Quick → Boufflers (4.5.3)

| Variante | Points | Effet |
|---|---|---|
| 4.5.3 telle quelle | 7,73 | — |
| sans relief | 7,91 | relief −0,18 (descente nette) |
| habitacle déjà chaud | 7,33 | mise en température +0,40 |
| vent observé (3 m/s) au lieu du prévu | 8,08 | erreur de prévision du vent +0,35 |
| + chaussée mouillée | 8,44 | pluie +0,36 |
| + vitesses réelles (×1,23) | 8,71 | vitesses +0,27 |
| sans aucun vent | 8,70 | — |

Même avec la météo observée et les vitesses réelles (information **indisponible** au départ), il reste ≈ 1,4 point (14 %). Causes possibles, non mesurées : usage du chauffage ou du désembuage, capacité par point (une seule mesure bruitée), récupération surcréditée, pression des pneus. **Aucune n'est compensée** : la correction viendra de l'apprentissage par véhicule, sur plusieurs trajets.

### 3.4 Effet de chaque correction (Quick → Boufflers)

| Étape | Points | Gain |
|---|---|---|
| 4.5.2 sans relief | 6,50 | — |
| + relief chargé (4510f5c6) | 6,33 | −0,17 (descente nette ; gain attendu sur les trajets qui montent) |
| + moteur 2.1 (pertes à faible charge, η 0,89, chauffage « inconnu » au lieu de pompe à chaleur) | 7,73 | +1,40 (part de chaque élément non isolée sur ce trajet ; sur Hesdin à 3 °C, pompe → inconnu vaut ≈ +0,5 à +1 point) |

### 3.5 Non-régression sur des données distinctes

Le seul calage (P₀) utilise le WLTP officiel. Les trajets de Guillaume n'ont servi à aucun réglage. Restent dans leurs tolérances, sans modification : les mesures publiées de `ReferenceConsumptionTest` (Bjørn Nyland e-208 à 90 et 120 km/h, fdrive.cz e-208 et Kona 65 kWh, ev-database autoroute doux et froid), le contrôle e-208 à 110 km/h, le Kona à 110 km/h, et tous les tests du planificateur (Amiens, Royan, Annecy, Hesdin).

## 4. Apprentissage par véhicule (4.5.3)

- **Local, par véhicule, réversible** : fenêtres entre deux niveaux fiables (≥ 20 km, ≥ 8 points), stockées avec le véhicule du Garage ; rien ne quitte le téléphone ; réinitialisation dans Garage > Modifier.
- **Robuste** : niveau simulé, estimé ou non vérifié exclu ; recharge, trou GPS > 5 min ou > 10 % du temps exclus ; rapport hors [0,6 ; 1,6] ignoré ; aberrants à 3 écarts absolus médians dès 4 fenêtres ; médiane pondérée rétrécie vers la physique ; ±0,15 par fenêtre au plus ; facteur borné [0,75 ; 1,6]. Tests ajoutés : un mauvais niveau saisi parmi des trajets cohérents déplace le facteur de moins de 0,03 et ne laisse pas de trace ; une mauvaise première fenêtre est oubliée après 6 bons trajets.
- **Confiance** : aucune, faible, moyenne, élevée (§6 d'`ENERGY_MODEL.md`) ; des fenêtres dispersées n'atteignent jamais « élevée ».
- **Ville / route / voie rapide / autoroute, température, pluie** : bandes ajustées l'une après l'autre.
- **Capacité utile** : apprise implicitement (énergie par point de niveau), ce que l'arrivée en points utilise. Pas d'apprentissage séparé de la capacité tant que plusieurs fenêtres U × I à 2 s ne concordent pas.
- **Valeurs constructeur** : restent la base ; l'apprentissage n'agit qu'après 2 fenêtres et 40 km.
- **Comportement du conducteur** : capturé par les bandes de vitesse et le facteur global ; pas de modèle de style de conduite distinct (pas de donnée pour le valider).

## 5. Prévision dynamique en navigation

- Preuve choisie selon son bruit : niveau OBD2 fin (e-208) > compteur U × I à faible incertitude > niveau entier ou saisi.
- Arrivée affichée stable (bande morte 0,6 point), état « arrivée basse » sans clignotement.
- Niveau en demi-points lu souvent (Kona) : la baisse est comptée entre deux changements de niveau, pas depuis le début de la fenêtre (qui tombe n'importe où dans une marche). Défaut trouvé par la campagne émulateur de la nuit (arrivée Kona sautant jusqu'à 7 points au simulateur) ; test `InTripQuantizedTest` : écart < 0,6 point au lieu de 2.
- **Distance restante précise** (défaut trouvé par la campagne émulateur, cause identifiée dans le code par la session du PC) : la distance passée au calcul d'énergie était celle de l'affichage, arrondie au km dès 10 km. L'énergie prévue restait figée pendant 1 km pendant que la batterie baissait : le rapport observé/prévu montait, l'arrivée baissait, puis remontait d'un coup au km suivant (e-208 au simulateur : remontées de 4 à 6 points toutes les 40 s). Ce défaut touchait aussi une vraie voiture et donc les trajets du 19/12. Correction : longueur de l'itinéraire × (1 − progression non arrondie du routeur), l'affichage restant inchangé ; téléphone, alertes et Android Auto (`RemainingDistance`).
- **Arrivée comptée depuis le dernier changement du niveau** (deux défauts de la campagne émulateur) : un niveau saisi est gardé tel quel jusqu'à l'équivalent de 5 % consommés, et le niveau OBD2 de la e-208 n'est lu que toutes les 10 s. Compté depuis la lecture courante, l'arrivée montait pendant que le niveau ne bougeait pas (niveau saisi : 18 → 26 % en 4 min) ou oscillait d'un point entre deux lectures. Elle est maintenant comptée depuis le dernier changement du niveau, avec l'énergie qui restait à rouler à cet instant (tests `InTripQuantizedTest`).
- Alertes de recharge : réarmement et écart minimal existants (5 min, 60 s) ; aucun arrêt modifié automatiquement en roulant.
- **Fourchette** : non affichée. Une plage « 23 % (20-26 %) » laisserait croire à une incertitude calibrée ; les parts actuelles sont des choix. À réexaminer après une dizaine de trajets mesurés.

## 6. OBD2 et Android Auto

- Aucune désassociation automatique (aucun `removeBond` dans le code) ; `Elm327.isAllowed` inchangé ; seule lecture ajoutée : la même tension et le même courant, plus souvent (2 s).
- Matrice de robustesse existante (tests JVM `ObdLinkLifecycleTest`, `ObdRobustnessTest`, `ObdProviderTest`) : 20 cycles d'allumage, 20 redémarrages rapides, voiture endormie en navigation, adaptateur absent, lien coupé, réponses tardives, données périmées. Essai S26 de la reconnexion : `docs/volt/OBD2_RECONNECT_TEST_S26.md`.
- Nouveau : un trajet de télémétrie se clôt quand la voiture reste garée 5 min à moins de 1 km de l'arrivée, navigation ouverte (`ended_by = parked`).
- Android Auto : aucun changement de code dans cette campagne ; transitions à revoir sur la voiture.

## 7. Limites

1. Trois trajets, un véhicule : aucun chiffre de précision n'est représentatif.
2. Le moteur reste optimiste de 1,4 à 2,4 points sur les deux trajets complets.
3. Type de chauffage de la e-208 de Guillaume inconnu (écart d'environ 1 point en hiver).
4. Récupération, Crr, motifs urbains : ordres de grandeur, à calibrer avec des fenêtres à 2 s.
5. Charge (passagers, bagages) non saisissable.
6. Le banc de routage cloud ne trouve pas les itinéraires du Pas-de-Calais ni depuis Boufflers centre : Hesdin rejoué sur tracé synthétique.
7. Rien n'est validé en voiture avec la 4.5.3.
8. Relief : sur 115 trajets identiques, les cartes générées par VoltNav (relief IGN 25 m) donnent +15 % de dénivelé et +2,0 % d'énergie prévue par rapport aux cartes Organic Maps (SRTM), mesure du fil Maps du 20/12. Laquelle est juste reste à trancher avec des trajets OBD2 réels.
