# Étude : signalisation et guidage par voie, alternatives d'itinéraires, alertes sur le trajet

Demande de Guillaume du 22/12, à la suite du retour d'une conductrice. Elle a relevé trois difficultés :

- des sorties complexes, en particulier sur le périphérique parisien ;
- le besoin d'alternatives avec ou sans péage ;
- l'utilité des alertes pour les stations et les bornes.

Elle apprécie aussi le GPS de sa Golf, qui reproduit les panneaux réels.

Document commun aux trois fils :

| Fil | Part de l'étude |
|---|---|
| Maps | Pilote ; chantier 1 (§1 à §5) et chantier 2 (§6) |
| Places | Chantier 3 (§7), détaillé dans `docs/volt/places/ROUTE_ALERTS_DATA.md` (branche o5i3ww) |
| Application | Maquettes téléphone et Android Auto, après la livraison de l'Alpha 5 |

**Cadre.** Tout est fait dans le cloud, sur la branche `claude/nav-guidance-study`. L'Alpha 5 candidate reste inchangée, aucune carte n'est régénérée et rien ne touche la production ni le PC.

**Données utilisées.**

- Cartes VoltNav 261218 du cloud : Île-de-France, Nord-Pas-de-Calais, Picardie, Normandie et Bretagne. Leur format et leur traitement des métadonnées sont identiques à ceux de 261220.
- Extraits OSM du 17/12 : Île-de-France et Nord-Pas-de-Calais (openstreetmap.fr).
- Extrait OSM du 18/12 : Somme et Pas-de-Calais.

## 1. Chemin des données, d'OSM à l'écran

| Étape | Ce qui passe | Ce qui se perd |
|---|---|---|
| Générateur (`generator/osm2meta.cpp`, `indexer/feature_meta.cpp`) | `destination` (liste normalisée « a; b; c » dans l'ordre OSM), `destination:ref`, `junction:ref` (sur la voie), `turn:lanes`, `turn:lanes:forward` et `:backward` | `destination:lanes`, `destination:ref:lanes`, `destination:colour`, `destination:symbol`, `destination:forward` et `:backward`, `destination:street`. Le `ref` des nœuds `highway=motorway_junction` (numéro de sortie en France) devient un objet de carte, sans lien avec le routage. |
| Moteur (`routing/directions_engine.cpp`, `car_directions.cpp`, `lanes/`) | Par tronçon : voies (`ParseLanes`), voie recommandée (`SelectRecommendedLanes`), `RoadNameInfo` (`junction_ref`, `destination_ref`, `destination`, `ref`, `name`). Si la bretelle n'a pas de `destination:ref`, elle le reprend de la route suivante (`Route::GetClosestStreetNameAfterIdx`). | Numéro de sortie : seulement `junction:ref` porté par la voie. |
| Session (`routing_session.cpp` `GetFullRoadName`) | Une chaîne « [sortie] : [cartouches] > destinations », plus les positions des cartouches (`RoadShieldInfo`). Données de la manœuvre suivante et de celle d'après. | Destinations rendues en texte, plus en liste. Voies seulement pour la prochaine manœuvre. |
| JNI (`RoutingJni.cpp` → `RoutingInfo.java`) | `nextStreet`, cartouches, `lanes`, `nextNextStreet`, `carDirection`, `exitNum` (giratoires) | — |
| Téléphone (`NavigationController`) | Flèche, distance, texte avec cartouches, `LanesView`, manœuvre suivante | Pas de panneau, pas de couleur de fond |
| Android Auto (`RoutingUtils`) | `Step` avec `cue` et cartouches, `Lane` + `LanesImage`, deuxième `Step` | Le modèle Android Auto n'a pas de panneau libre : seulement cue, manœuvre, voies et image de voies |

## 2. Couverture mesurée

### 2.1 Dans OSM (part des voies OSM qui portent le tag)

| Type de voie | Région | Voies | destination | destination:ref | junction:ref | destination:lanes | turn:lanes | destination:colour |
|---|---|---|---|---|---|---|---|---|
| motorway | Île-de-France | 3 128 | 10 % | 6 % | 0 % | 9 % | 13 % | 2 % |
| motorway_link | Île-de-France | 2 682 | 39 % | 24 % | 12 % | 2 % | 3 % | 6 % |
| trunk (dont périphérique) | Île-de-France | 2 667 | 9 % | 5 % | 0 % | 6 % | 13 % | 1 % |
| trunk_link | Île-de-France | 2 192 | 48 % | 28 % | 9 % | 1 % | 3 % | 5 % |
| motorway | Nord-Pas-de-Calais | 2 586 | 10 % | 1 % | 0 % | 4 % | 14 % | 1 % |
| motorway_link | Nord-Pas-de-Calais | 2 130 | 47 % | 16 % | 12 % | 2 % | 3 % | 1 % |
| motorway | Somme + Pas-de-Calais | 3 078 | 9 % | 1 % | 0 % | 4 % | 14 % | 0 % |
| motorway_link | Somme + Pas-de-Calais | 2 558 | 43 % | 16 % | 12 % | 2 % | 3 % | 1 % |

- Ces chiffres comptent des voies OSM, pas des kilomètres. Une bretelle est souvent coupée en plusieurs voies, et seule la première porte `destination`.
- Le §2.2, mesuré par décision, est donc plus représentatif.
- Nœuds `motorway_junction` avec un numéro : 567 sur 5 417 en Île-de-France et 475 sur 2 340 dans le Nord-Pas-de-Calais.

Outil : `tools/volt/maps_pipeline/regression/guidance_osm_coverage.py`.

### 2.2 Sur des trajets calculés par le moteur

- Les 19 trajets sont dans `regression/guidance_routes.tsv`. Ils couvrent le périphérique (3 parcours), l'A1, l'A3, l'A6, l'A13, l'A15, l'A16 (3 parcours), l'A86, Lille (3 parcours), Amiens et Abbeville (2 parcours).
- L'A4 Bercy → Marne-la-Vallée ne trouve pas d'itinéraire : le point d'arrivée est mal placé. Ce trajet est à refaire.
- La nouvelle option du banc `volt_routing_bench --turns_out` écrit chaque manœuvre annoncée avec ce que le guidage affiche.
- Données : `/mnt/project-files/maps-pilot/guidage/`.

Sur ces trajets, 60 décisions ont lieu sur le réseau rapide (sortie, bifurcation, enchaînement de bretelles) :

| Donnée disponible pour la décision | Décisions |
|---|---|
| Destination (ville ou pôle) | 54 sur 60 |
| Numéro de route de destination (`destination:ref`, ou celui de la route suivante) | 36 sur 60 |
| Ni destination ni numéro de route | 3 sur 60 |
| Voies | 17 sur 60 |
| Numéro de sortie affiché par le moteur | 8 sur 60 |

Zoom sur les **26 sorties d'autoroute ou de voie rapide** de ces trajets :

- **Numéro de sortie présent dans OSM : 12 sorties.** Le moteur en affiche 8. Les 4 autres (A1 sortie 2, Lille sortie 2, A25 sortie 58, A23 sortie 11) ne sont que sur le nœud `motorway_junction`, que le moteur ignore.
- **Les sorties du périphérique (portes) n'ont pas de numéro.** Elles sont désignées par leur nom, et ce nom est bien porté par `destination`.

Les manœuvres rapprochées sont fréquentes. Sur 49 paires de manœuvres successives sur le réseau rapide :

| Écart entre les deux manœuvres | Paires |
|---|---|
| moins de 300 m | 8 |
| moins de 600 m | 15 |
| moins de 1 km | 18 |

Exemples : Porte Maillot (sortie puis serrer à droite, 67 m), A13 → La Défense (118 m), A15 Cergy (186 m), A25 Dunkerque (193 m, puis 210 m).

### 2.3 Coût

- Calculer et écrire les manœuvres des 19 trajets (avec et sans péage) a pris 1 min 47 s au total.
- Le pic mémoire, 808 Mo, vient des 23 cartes chargées par le banc. Ce n'est pas une mesure sur téléphone.
- Le guidage lui-même ne coûte presque rien : il lit des métadonnées déjà chargées pour le texte actuel.
- Stockage de `destination:lanes` et `destination:ref:lanes` : environ 9 % des voies d'autoroute d'Île-de-France en portent. Le poids serait de quelques dizaines de Ko par région.

## 3. Ce qui manque, et où le corriger

| # | Manque | Correction | Où | Coût | Dépend de |
|---|---|---|---|---|---|
| M1 | Numéro de sortie présent seulement sur le nœud `motorway_junction` (4 sorties sur 12) | Au point de sortie, lire le `ref` du nœud `motorway_junction` qui se trouve sur le tronçon quitté. Ne s'applique que si la bretelle n'a pas de `junction:ref`. Jamais de numéro sans nœud. | Moteur : `directions_engine.cpp`, lecture de l'objet de carte au même point | Faible, sans régénération | Rien |
| M2 | `destination:lanes` et `destination:ref:lanes` perdus | Garder ces tags dans le générateur (nouvelles métadonnées). Les relier aux voies dans `LanesInfo`. | Générateur, indexer, moteur | Moyen | Régénération des cartes (Alpha 6) |
| M3 | Couleur et symboles des panneaux (`destination:colour`, `:symbol`) | Garder ces tags. Sinon, déduire la couleur de la règle française (§4) **seulement** quand le numéro de route la fixe sans ambiguïté. | Générateur ; libs/ev pour la règle | Faible | Régénération pour les tags ; la règle peut venir avant |
| M4 | Destinations envoyées en texte au téléphone | Exposer une structure : numéro de sortie, cartouches, destinations dans l'ordre, voies avec la voie recommandée. Le texte actuel reste le repli. | `FollowingInfo`, JNI, `RoutingInfo` | Faible | Rien |
| M5 | Pas d'annonce anticipée des manœuvres enchaînées | Quand la manœuvre suivante est à moins de D (§5), afficher les deux et dire « puis… » dans la même annonce. | libs/ev pour la règle, app pour l'affichage | Faible | M4 |
| M6 | Voies de la prochaine manœuvre seulement | Garder l'affichage des voies tant que la manœuvre d'après est proche. Exemple : serrer à droite puis sortir. | Moteur et app | Moyen | M4 |

Pistes écartées :

- **Deviner une destination ou un numéro absent.** Interdit par la consigne : on ne complète jamais avec un nom de commune proche.
- **Reprendre le panneau d'une autre sortie.**
- **Inventer des voies quand `turn:lanes` manque.** Le moteur ne le fait pas aujourd'hui, et c'est la bonne règle.

### 3.1 Essai M1 (fait le 22/12, éteint par défaut)

- **Mise en œuvre.** `routing::SetExitNumbersFromJunctionNodes` (`directions_engine.cpp`, option du banc `--exit_numbers_from_nodes`). Quand une bretelle n'a pas de `junction:ref`, on lit l'étiquette du nœud `motorway_junction` situé à son premier point (rayon de 3 m).
- **Filtre.** L'étiquette n'est retenue que si elle a la forme d'un numéro de sortie (`IsExitNumberLabel` : « 12 », « 8.1 », « 2a »).
  - Raison : le générateur range le `ref` du nœud dans son nom par défaut, et certains nœuds portent un numéro de route (« A 1 » : 58 nœuds en Île-de-France et Nord-Pas-de-Calais) ou un nom.
  - Aucun nœud sans `ref` n'a de nom en forme de numéro, sur 7 757 nœuds dans OSM. Le filtre ne peut donc pas prendre un nom pour un numéro.
- **Résultat sur les 19 trajets.** 5 manœuvres changent, toutes des sorties d'autoroute.
  - Les sorties attendues : A25 sortie 2 (Lille-Moulins), A22 sortie 2 (Villeneuve-d'Ascq, trajet Lesquin → Roubaix), A16 sortie 58, A23 sortie 11, et la sortie 34 de la rocade d'Amiens (Longueau, trajet sans péage). Les routes sont corrigées d'après les voies OSM du nœud ; elles étaient mal nommées dans la première version de ce paragraphe.
  - Plus A13 sortie 22 (Oissel), que les extraits OSM disponibles ici ne couvrent pas. Recoupée depuis, voir § 3.2.
  - Les 26 sorties ont maintenant 13 numéros, contre 8 avant. Aucune autre manœuvre ne change.
- **Test.** Unitaire : `IsExitNumberLabel` dans `routing_tests`. Coût : une recherche dans un rectangle de 3 m par bretelle de l'itinéraire.

### 3.2 Vérification indépendante des numéros de M1 (contre-expertise du 22/12)

On compare les 6 numéros ajoutés par M1 à une source qui n'est pas OSM : tableaux de sorties de Wikipédia et d'AARoads, et une carte DDE de la Somme. Ces sources servent à vérifier, aucune donnée n'en est reprise.

| Sortie ajoutée par M1 | Voie OSM du nœud | Source indépendante | Verdict |
|---|---|---|---|
| A13 sortie 22, Oissel | A13 | Wikipédia : « 22 : Oissel », vers Oissel, Saint-Étienne-du-Rouvray, Rouen-Est | confirmée |
| A16 sortie 58, Saint-Pol-sur-Mer, Petite-Synthe | A16 | AARoads : « 58 : RD2020V Petite-Synthe, Saint-Pol-sur-Mer » | confirmée |
| A23 sortie 11, Anzin, Saint-Waast | A23 | Wikipédia : « 11 : Valenciennes-Nord », vers Saint-Waast, Anzin | confirmée |
| A25 sortie 2, Lille-Moulins | A25 (périphérique sud) | aucun tableau trouvé (Wikipédia A25 n'a pas de liste) | non confirmée |
| Sortie 2 vers Villeneuve-d'Ascq | A22 près de l'échangeur de Ronchin | Wikipédia A22 numérote à partir de 8 ; les sorties 2a et 2b voisines sont dans OSM | non confirmée, numérotation à éclaircir |
| Rocade d'Amiens sortie 34, Longueau | rocade | carte DDE de 1998 : « Longueau » à côté de « 32 », mise en page peu lisible | non confirmée, doute |

- **Bilan.** 3 sur 6 sont confirmées, aucune n'est démentie de façon certaine, et Longueau est douteuse.
- **Pour l'Alpha 5.1.** Le numéro de M1 a la même origine que le `junction:ref` déjà affiché : une valeur OSM. Il n'est pas plus sûr. On ne fait pas de liste d'exceptions par sortie (règle de Guillaume : corriger la cause générale).
- **Recommandation.**
  - Garder M1 éteint par défaut.
  - Avant de l'allumer, tirer au sort 30 sorties sur toute la France, préenregistrées, et les comparer aux sources des exploitants (Sanef, APRR, Vinci, DIR).
  - L'allumer seulement si au moins 28 concordent et qu'aucune ne désigne une autre sortie.
  - Les erreurs trouvées sont signalées, sans modifier OSM sans preuve terrain.
- Sources : [Wikipédia A13](https://en.wikipedia.org/wiki/A13_autoroute), [Wikipédia A23](https://en.wikipedia.org/wiki/A23_autoroute), [AARoads A16](https://wiki.aaroads.com/wiki/A16_(France)), [Wikiwand A22](https://wikiwand.com/en/A22_autoroute), [Wikiwand A25](https://wikiwand.com/EN/A25_autoroute), [DDE Somme, accès aux rocades](https://www.hauts-de-france.developpement-durable.gouv.fr/IMG/pdf/picardie_Acces_rocades_cle035d97.pdf).

## 4. Représentation proposée (inspirée de la signalisation française, dessin original)

### 4.1 Règles de couleur

| Élément | Règle |
|---|---|
| Fond du panneau | Bleu si la destination est atteinte par autoroute. Vert pour un itinéraire principal. Blanc pour un itinéraire local. |
| Cartouche A et N | Rouge, texte blanc |
| Cartouche D | Jaune, texte noir |
| Cartouche E | Vert, texte blanc |
| Cartouche M (routes métropolitaines : Lyon, Lille…) | Cyan, texte blanc |
| Numéro de sortie | Pastille séparée |

Les règles sont dans l'IISR, à vérifier sur le texte en vigueur avant tout dessin définitif : [panneaux IISR (Cerema)](https://equipementsdelaroute.cerema.fr/IMG/pdf/01-panneaux_iisr_juin2022_cle26b686.pdf). Pour les cartouches, voir les [cartouches de signalisation](https://codedelaroute.io/blog/cartouches-de-signalisation/) et le [cartouche M](https://www.connexionfrance.com/practical/what-are-the-cyan-blue-m-signs-appearing-on-french-roads/429646).

Le fond n'est affiché que s'il est connu : par `destination:colour`, ou parce que le `destination:ref` de la bretelle désigne une autoroute. Sinon le panneau reste neutre.

### 4.2 Trois niveaux d'affichage, choisis par les données présentes

1. **Complet.** Il faut une destination, un numéro de route et des voies. On affiche la pastille de sortie, les cartouches, de 1 à 3 destinations dans l'ordre OSM et les voies sous le panneau, avec la voie recommandée en clair. Au-delà de 3 destinations, la liste est coupée sans être réordonnée.
2. **Partiel.** Il faut une destination ou un numéro de route. On affiche le même panneau sans les éléments absents.
3. **Simple.** Ni destination ni numéro (3 décisions sur 60). On affiche la flèche, la distance et le nom de la route ou de la rue, comme aujourd'hui.

### 4.3 Contraintes par plateforme

- **Téléphone en portrait.** Le panneau remplace le bandeau de manœuvre, avec la manœuvre suivante en petit dessous.
- **Paysage.** Le panneau va en colonne à gauche, la carte à droite.
- **Thème nuit.** Les fonds sont assombris mais les couleurs de famille gardées. Les cartouches gardent leurs couleurs, puisque ce sont des codes.
- **Android Auto.** Pas de dessin libre : le `cue` porte la sortie, les cartouches et les destinations ; l'image des voies est générée (déjà le cas). Le contraste et le nombre de caractères sont limités par Android Auto. Le panneau complet n'y est donc pas possible.

Les maquettes sont faites par le fil Application après l'Alpha 5, à partir de ces règles.

### 4.4 Voix

- Le texte vient de la même structure.
- Exemple : « Dans 800 mètres, sortie 31, Amiens-Sud, Dury. Restez sur la voie de droite. »
- Si une autre manœuvre suit de près, la même annonce l'enchaîne : « … puis serrez à gauche vers La Défense ».

## 5. Distances d'anticipation

Elles dépendent aujourd'hui de la vitesse seule : un temps fixe avant la manœuvre, borné en mètres (`turns_sound_settings`). Proposition à mesurer, rien n'est codé :

- **Première annonce.** Le plus grand de deux temps, en fonction de la vitesse :
  - 2 000 m sur autoroute (environ 55 s à 130 km/h) ;
  - le temps de changer de voie, compté à environ 6 s par voie à traverser (nombre de voies tiré de `turn:lanes`).
- **Annonce enchaînée.** Elle a lieu si la manœuvre suivante est à moins de 25 s ou de 600 m.

## 6. Alternatives d'itinéraires (chantier 2)

### 6.1 Ce que fait le moteur aujourd'hui

- **Une seule alternative par calcul.** `IndexRouter` calcule une deuxième route avec une stratégie qui favorise la distance. Elle est refusée si sa durée dépasse 1,5 fois celle de la première (`kMaxAltEtaRatio`).
- **Le calcul sans péage est séparé.** VoltNav lance un calcul avec péages et un sans péage, ce qui donne jusqu'à 4 routes.
- **Le choix se fait dans `volt_route_choice`.** L'ordre affiché est le suivant :
  1. la meilleure sans péage ;
  2. une autre route sans péage, si elle est assez différente ;
  3. la route à péage, si elle est plus rapide.

Sur les 18 trajets calculés :

| Constat | Trajets |
|---|---|
| Une seule route proposée | 8 (2 parcours du périphérique, A6, les 3 trajets de Lille, Abbeville-Rouen, rocade d'Abbeville) |
| Route sans péage proposée | 18 sur 18 |
| Deuxième route sans péage | 8 |
| Route à péage plus rapide | 6 (de 14 à 94 min de moins : A1, A13, A16 ×3, A29) |

Écarts à corriger :

- **Alternatives trop semblables.**
  - Lille-Dunkerque : recouvrement de 0,80 entre les deux routes, 2 min d'écart. L'alternative est écartée par le choix, à juste titre.
  - A1 sans péage : 0,07 seulement, mais +30 min.
  - Le choix ne montre pas une alternative « à quelques centaines de mètres près ». En revanche, le moteur passe du temps à la calculer.
- **Pas de « plus court » ou « économique » explicite.** Le choix ne vise pas la distance la plus courte ni la consommation la plus faible. La deuxième route du moteur est souvent plus courte mais plus lente. Exemples :
  - A86 : 28 km en 44 min contre 42 km en 37 min ;
  - A6 : 24 km en 31 min contre 30 km en 23 min.
- **Les critères de comparaison demandés existent en partie.**
  - Déjà calculés par trajet : durée, distance, kWh du modèle, kilomètres à péage, petites routes (`minor_m`), virages serrés.
  - À relier au planificateur : la recharge (durée totale, nombre d'arrêts, batterie à l'arrivée).
  - Pas de source à ce jour : le coût du péage.

### 6.2 Proposition

- **Quatre rôles nommés au plus.** Recommandé (par défaut), le plus rapide, sans péage et économique (le moins de kWh, ou plus court si l'écart d'énergie est faible). Un rôle n'est montré que s'il désigne une route **vraiment différente** : recouvrement inférieur à 0,7, et un gain d'au moins 5 min ou 10 % sur son propre critère. Sinon il est fusionné avec une autre route, qui affiche alors deux étiquettes.
- **Deuxième route sans péage.** Elle existe déjà. Elle n'est montrée que si elle répond au même critère de différence.
- **Préférences gardées.** Éviter les péages et les zones à éviter (`volt_avoid`, dont « éviter Paris ») existe déjà. Éviter les petites routes passe par le profil intelligent, borné. Ces réglages filtrent les rôles avant le choix.
- **Comparaison sur la carte.** Chaque route porte une étiquette avec durée, durée avec recharge, kWh, batterie à l'arrivée, péage (« oui », ou montant si une source existe) et part de petites routes. Les maquettes reviennent au fil Application.

### 6.3 Mesure du critère de différence (18 trajets, sans rien changer à l'app)

- **Règles actuelles du choix.** Le choix (`volt_route_choice`) exige déjà un recouvrement d'au plus 0,75 et une durée d'au plus 1,25 fois la meilleure. Pour la route à péage, il demande aussi un gain d'au moins 5 min et 5 %.
- **Ce qui manque.** La deuxième route sans péage n'a pas à gagner quoi que ce soit sur son propre critère. Cas des 8 routes montrées comme « autre route sans péage » :

| Trajet | Distance | kWh (modèle e-208, pas une mesure) | Avec la règle proposée |
|---|---|---|---|
| Périphérique La Chapelle → Bercy | −2 % | −5 % | masquée (+1 min pour 200 m de moins : alternative artificielle) |
| A16 Abbeville → Boulogne | −2 % | −7 % | masquée |
| A13 Paris → Rouen | −3 % | −10 % | « Économique » (−2,1 kWh, +10 min) |
| A16 Amiens → Abbeville | −5 % | −13 % | « Économique » |
| A1 Paris → Lille | −16 % | −32 % | « Économique » (+30 min) |
| A3 Bagnolet → Aulnay | −16 % | −42 % | « Économique » |
| A15 La Défense → Cergy | −24 % | −46 % | « Économique » |
| A86 Créteil → Nanterre | −33 % | −52 % | « Économique » |

- **Règle proposée.** La route est montrée comme « Économique » si elle gagne au moins 10 % de kWh, ou comme « Plus courte » si elle gagne au moins 10 % de distance. Sinon elle est masquée.
- **Effet.** 6 routes sur 8 sont gardées avec une étiquette explicite, et les 2 alternatives artificielles disparaissent.
- **Réserve.** Les seuils ont été posés avant la mesure. Ils restent à confirmer sur le banc des 244 trajets longs.

### 6.4 Règle révisée : le seuil de 10 % ne sert qu'aux deux étiquettes (contre-expertise du 22/12)

Une alternative assez différente (recouvrement ≤ 0,75, durée ≤ 1,25 fois la meilleure) est montrée dès qu'elle a **au moins un avantage**. Chaque avantage devient son étiquette :

| Avantage | Condition | Donnée disponible |
|---|---|---|
| Sans péage | la route recommandée a du péage, celle-ci n'en a pas | oui (`toll_m`) |
| Évite une zone | elle évite une zone de `volt_avoid` (« éviter Paris ») que la recommandée traverse | oui |
| Une recharge de moins | le planificateur lui donne moins d'arrêts | planificateur par route (Alpha 6, § 8) |
| Plus de marge | batterie à l'arrivée plus haute d'au moins 5 points, ou la recommandée passe sous la réserve | planificateur par route |
| Meilleur accès | elle arrive par un accès « direct » ou « court » là où la recommandée exige un accès « long » ou « à confirmer » (§ 7.1) | oui sur les axes mesurés |
| Plus confortable | au moins 30 % de petites routes et de manœuvres en moins | oui (`minor_m`, manœuvres) |
| Économique | au moins 10 % de kWh en moins | oui |
| Plus courte | au moins 10 % de distance en moins | oui |

- Sans aucun avantage, elle est masquée. Le seuil de 10 % ne masque donc plus une route qui a un avantage fonctionnel.
- **Rejeu sur les 2 routes que la règle du § 6.3 masquait.** Toutes deux restent masquées :
  - Périphérique La Chapelle → Bercy : aucune des deux routes n'a de péage, les petites routes sont identiques (496 m), elle a 2 manœuvres de plus et 3 min de plus pour 283 m de moins.
  - A16 Abbeville → Boulogne : la recommandée et l'alternative sont toutes deux sans péage. L'alternative a 9,6 km de petites routes contre 0,8 km, 65 manœuvres contre 47, et 0,8 kWh de moins (modèle e-208), soit moins de 2 points de batterie : sous le seuil de « plus de marge ».
- Les 6 autres routes gardent leur étiquette « Économique ». Aucune ne gagne d'avantage fonctionnel en plus.
- Les avantages « recharge » et « marge » attendent la durée avec recharge par route (planificateur, Alpha 6). En 5.1, ils ne sont pas évalués et ne masquent rien.
- **Réserve.** Ces seuils (5 points, 30 %) sont posés avant toute mesure. Ils sont à confirmer sur le banc des 244 trajets longs, sans les régler sur ces 8 trajets.

Le coût d'un rôle de plus est d'environ 0,5 à 1 fois le calcul principal (commentaire de `IndexRouter`). Le rôle « économique » doit donc réutiliser les routes déjà calculées avant d'en lancer une autre.

## 7. Alertes sur le trajet (chantier 3, Places)

Le détail est dans `docs/volt/places/ROUTE_ALERTS_DATA.md`. Ce que Maps doit fournir :

- **Pour chaque arrêt près d'un grand axe :** les sens de circulation qui y donnent accès, le point d'accès, et le détour aller-retour.
- **Bases déjà disponibles :**
  - `ComputeAccess` (accès réel depuis l'itinéraire) ;
  - le corpus autoroutes v1 (35 aires, côtés et accès remplis le 21/12).
- **À faire ensuite :** l'A16, l'A1 et l'A26 dans les régions du cloud, comme Places le demande.
- **Point de conflit à trancher :** l'alerte « dernière borne avant N km » dépend de l'accès dans le bon sens. Tant que ce sens n'est pas établi, l'arrêt est annoncé « accès à confirmer ». Il n'est jamais donné comme accessible.

### 7.1 Accès par sens sur l'A16, l'A1 et l'A26 (mesure du 22/12)

**Méthode.**

- Entrée : les 601 arrêts de Places (`arrets_A16_A1_A26.tsv`).
- Pour chaque groupe d'arrêts, on prend les deux chaussées d'autoroute à moins de 800 m. Sur chacune, on place un point 2,5 km en amont et un point 2,5 km en aval.
- Détour aller-retour = L(amont → arrêt) + L(arrêt → aval) − L(amont → aval).
- Classes de détour : direct (2 min au plus), court (6 min au plus), long (plus de 6 min, souvent l'autre sens ou une sortie éloignée).
- Calcul : 2 717 trajets sur les cartes 261218.
- Fichier : `/mnt/project-files/maps-pilot/guidage/acces_par_sens_A16_A1_A26.tsv`, une ligne par arrêt et par chaussée, avec le cap, le détour en m et en s, et le point d'arrivée.

**Résultats par arrêt** (601 arrêts). Version 2 : l'extrait d'autoroutes couvre maintenant l'Aisne et l'Oise. La v1 n'avait pas leurs chaussées, d'où ses 86 arrêts sans chaussée. Une autoroute qui finit (A1 à Lille) garde un point de départ d'au moins 1 km.

| Situation | Arrêts |
|---|---|
| Direct dans un sens, long dans l'autre (aire unilatérale) | 227 |
| Court dans les deux sens (souvent hors autoroute, par une sortie) | 156 |
| Court dans un sens, long dans l'autre | 89 |
| Long dans les deux sens | 76 |
| Direct ou court dans les deux sens | 39 |
| Non calculé, au moins une chaussée (accroche trop loin ou inatteignable) | 14 |

**Écarts entre arrêts, dans le sens du trajet.** Recalcul de Places sur la v2 : ROUTE_ALERTS_DATA §2 bis (a4fd8646) et `alertes-trajet/ecarts_par_sens_A16_A1_A26.json`. Un arrêt compte s'il est direct ou court dans le sens du trajet. Chaque case donne le nombre d'arrêts et, entre parenthèses, le plus grand écart en km, pour le sens 1 puis le sens 2.

| Axe (longueur) | Carburant | dont directs | CCS ≥ 150 kW | dont directes | Toilettes |
|---|---|---|---|---|---|
| A16 (313 km) | 13 (86) / 10 (86) | 4 (95) / 3 (37) | 13 (86) / 14 (86) | 1 / 2 (263) | 13 (61) / 10 (62) |
| A1 (210 km) | 15 (54) / 17 (54) | 8 (75) / 10 (77) | 26 (52) / 30 (52) | 7 (94) / 8 (94) | 26 (35) / 30 (28) |
| A26 (249 km) | 7 (59) / 6 (59) | 6 (117) / 5 (116) | 6 (60) / 8 (59) | 4 (117) / 5 (116) | 16 (35) / 21 (23) |

À retenir :

- Avec l'accès routier, l'A16 devient symétrique. La géométrie seule donnait 2 stations dans un sens et 8 dans l'autre.
- Les bornes rapides de l'A16 sont presque toutes à une sortie.
- En ne comptant que les arrêts directs, les écarts doublent presque. L'alerte « dernière borne avant » doit donc compter les arrêts courts et annoncer leur détour.

**Limites.** C'est un diagnostic routier, pas une vérification sur le terrain. Les positions du flux carburants sont arrondies à environ 100 m. Places rattache les arrêts à une aire à 400 m, et ce rattachement est provisoire. Les seuils de 2 et 6 min ont été posés avant la mesure.

## 8. Découpage proposé

| Lot | Alpha 5.1 (sans régénération) | Alpha 6 |
|---|---|---|
| Signalisation | M1 (numéro de sortie depuis le nœud), M4 (structure JNI), panneau en 3 niveaux sur téléphone, cue enrichi sur Android Auto, M5 (manœuvres enchaînées) | M2 et M3 (voies par destination, couleurs, symboles : cartes régénérées), M6, anticipation selon le nombre de voies |
| Alternatives | Rôles nommés et critère de différence dans `volt_route_choice`, étiquettes de comparaison | Durée avec recharge par route (planificateur), coût des péages si une source libre existe, deuxième alternative du moteur avec une autre stratégie |
| Alertes | Liste « prochains arrêts » sans voix (Places) et accès par sens sur les axes mesurés (Maps) | Alertes vocales de décision, disponibilité seulement avec une source |

## 9. Suites immédiates (cloud, branche d'étude)

1. Coder M1 derrière un réglage éteint par défaut. Mesurer sur les 26 sorties : on attend 12 numéros sur 12, et aucun numéro faux là où OSM n'en a pas.
2. Refaire l'A4 avec un point d'arrivée correct. Ajouter des trajets sur l'A6b, l'A4/A86 et l'A1/A3.
3. Mesurer le critère de différence des alternatives sur les 18 trajets et sur les 244 trajets longs du banc existant.
4. Accès par sens pour l'A16, l'A1 et l'A26, à transmettre à Places.
