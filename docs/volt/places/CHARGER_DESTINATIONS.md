# Bornes de recharge : type de destination et accès (étude, 21/12/2026)

Arbitrages de Guillaume du 21/12 (§5) : donner la priorité aux destinations de recharge, étudier séparément les
bornes de centres commerciaux, de parkings souterrains, de stations-service, d'hôtels et d'établissements privés,
d'autoroute, sous conditions et derrière une barrière. Une borne n'est pas « facile d'accès » parce qu'elle est
proche de l'itinéraire. Ne rien afficher comme certain sans donnée suffisante.

Statut : **étude, rien d'activé**, rien dans un pack, q3g et l'Alpha 5 inchangés. Script :
`tools/volt/places/bench/charger_classes.py` (et `bench/osm_barriers.py` pour les barrières, aires et bornes OSM).

## 1. Règles (déterministes, explicables, une borne peut avoir plusieurs classes)

| Classe | Preuve | Source, licence |
|---|---|---|
| `autoroute` | station dans une aire OSM `highway=services/rest_area` ou à moins de 150 m de son centre | OSM, ODbL |
| `station_service` | lieu Places `mobility.fuel` à moins de 80 m | Places cœur |
| `centre_commercial` | `shop.mall` ou `food.hypermarket` à moins de 200 m | Places cœur |
| `supermarche` | `food.supermarket` à moins de 100 m (hors centre commercial) | Places cœur |
| `hotel_prive` | hébergement à moins de 60 m, ou IRVE « Parking privé réservé à la clientèle » | Places, IRVE (LO 2.0) |
| `souterrain` | parking OSM `underground`/`multi-storey` qui contient la station, borne OSM `level<0`, ou texte IRVE (« sous-sol », « niveau -1 »…) | OSM, IRVE |
| `sous_conditions` | IRVE « Accès réservé », horaires autres que 24/7, ou hauteur maximale chiffrée | IRVE |
| `derriere_barriere` | barrière OSM (`gate`, `lift_gate`, `swing_gate`, `sliding_gate`, `toll_booth`, `chain`…) dans le parking OSM qui contient la station ou sur son contour | OSM |

Le champ IRVE `restriction_gabarit` est surtout du texte libre (« inconnu », « xx », « Aucune restriction connue ») :
seule une hauteur chiffrée est retenue. Les horaires « Mo-Su 00:00-23:57 » (5 292 stations) comptent comme 24/7.

Libellés candidats pour l'application (proposition, non branchés) : « Parking souterrain », « Accès réservé aux
clients », « Accès à confirmer », « Arrivée approximative » (par défaut). « Entrée du parking identifiée » est réservé
à un accès au-dessus du seuil de l'étude : aucun aujourd'hui (q3h, ACCESS_SOURCES §6). Un libellé n'est présenté
comme sûr que si **deux sources indépendantes** concordent.

## 2. Mesure sur les 12 départements de développement (80, 62 et les 10 de la base de tirage)

4 973 stations IRVE (fichier consolidé du 20/12) :

| Classe | Stations |
|---|---|
| supermarché | 807 |
| sous conditions | 691 (accès réservé 404, horaires 279, hauteur 28) |
| station-service | 394 |
| hôtel ou privé | 388 |
| centre commercial | 378 |
| derrière une barrière | 173 (gate 110, lift_gate 55) |
| autoroute | 84 (dont 49 « station dédiée ») |
| souterrain | 31 |
| aucune classe | 2 643 (dont 1 832 déclarées « Voirie ») |

Libellé candidat : « Accès réservé aux clients » 750, « Accès à confirmer » 421, « Parking souterrain » 31 ; 260 libellés
seulement sont confirmés par deux sources indépendantes.

Incohérences entre sources (signaux de doute, pas des erreurs prouvées) : 110 stations « Voirie » d'après IRVE sont
dans un parking OSM fermé par une barrière ; 161 « Accès libre » sont derrière une barrière ; 14 « Voirie » sont dans
un parking souterrain.

## 3. Contrôle sur la vérité terrain disponible (petit, indicatif)

Les 8 bornes privées du corpus 6 situées dans ces départements :

- hôtel/privé retrouvé 2 fois, et une borne de magasin classée centre commercial, station-service ou supermarché
  3 fois ;
- 3 bornes sans classe, dont deux où le relevé voit une barrière ou un portail (gîte, parking entre bâtiments) :
  **OSM ne les porte pas**. Barrières détectées : 0 sur 2 ;
- un hôtel (Camiers) sans lieu d'hébergement Places à moins de 60 m.

Conclusion : les classes « commerce » et « hôtel » sont exploitables comme indices ; la détection des barrières et
du souterrain est très incomplète (OSM ne les cartographie pas partout) et ne doit **jamais** conclure à un accès
facile quand elle ne trouve rien : l'absence de barrière connue n'est pas une preuve d'accès libre.

## 4. Pour le planificateur (à terme)

Proposition à affiner avec le fil Application : chaque station reçoit `access_class` et `access_label` ; le
planificateur pénalise une station `sous_conditions`, `derriere_barriere` ou `hotel_prive` quand une station
équivalente sans ces classes existe, et propose une alternative quand l'accès est incertain. Rien n'est branché.
Les classes viendraient d'un champ du pack (cœur pour IRVE et Places, couche ODbL pour les preuves OSM).

## 5. Limites

- Pas de vérité terrain suffisante : les effectifs ci-dessus sont des comptes, pas des taux de réussite.
- Les seuils de distance (60, 80, 100, 150, 200 m) sont posés a priori, pas réglés ; à évaluer dans q3i sur les
  bornes des corpus de développement (C1-C7 après clôture du corpus 7), jamais sur un corpus de test.
- Les bornes du corpus 7 ne sont pas classées ici, pour ne rien régler sur le test.
