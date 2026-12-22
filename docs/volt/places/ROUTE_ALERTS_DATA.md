# Alertes intelligentes sur le trajet : la part données (étude, 22/12)

Cette étude couvre le chantier 3 de la demande de Guillaume du 22/12 : stations-service, bornes, aires, restauration et sanitaires. Les chantiers 1 et 2 et le document commun sont chez Maps. Le sens de circulation, l'accès réel et le détour viennent du graphe routier de Maps. Places fournit les lieux, leurs attributs, leurs sources et leurs dates.

Ce document est une étude. Rien n'est développé dans l'app, l'Alpha 5 et q3g ne changent pas, et les cartes ne sont pas régénérées.

## 1. Données disponibles aujourd'hui

| Besoin | Source | Licence | Contenu utile | Limites mesurées |
|---|---|---|---|---|
| Stations-service | Flux prix-carburants (9 846 stations, dont 436 déclarées « autoroute ») | Licence Ouverte 2.0 | Prix par carburant avec leur date de mise à jour, ruptures déclarées, horaires, automate 24/24, services : toilettes (2 619), restauration à emporter (1 934) ou sur place (1 185), boutique, bornes (1 017), douches, espace bébé | 5 891 positions sur 9 846 n'ont que 3 décimales, soit environ 100 m. C'est insuffisant pour savoir de quel côté de l'autoroute se trouve la station. Les services sont déclarés par l'exploitant et ne sont pas vérifiés. |
| Bornes | IRVE statique consolidée (54 360 stations, 182 251 points de charge) | Licence Ouverte 2.0 | Puissance, prises (CCS, T2, CHAdeMO), nombre de points, condition d'accès, horaires, tarification, implantation | La position est celle de la station, pas de son entrée (C6 : 4/15 à moins de 30 m de l'entrée). Champs hétérogènes : horaires, gabarit. Les classes de destination sont dans CHARGER_DESTINATIONS.md. |
| Disponibilité des bornes | IRVE dynamique, jeux publiés par opérateur sur data.gouv.fr ; Belib' à Paris | Selon le jeu | État des points de charge | Données éclatées par opérateur, couverture non mesurée. Sans ce flux, l'app n'affiche aucune disponibilité. Avec lui, elle affiche toujours la date de l'état. |
| Aires de services et de repos, sanitaires | OSM (`highway=services`, `rest_area`, `amenity=toilets`) | ODbL, uniquement dans la couche `places-osm` | Emprise des aires, toilettes, souvent l'enseigne | Couverture inégale, voir §2. |
| Restauration | Packs Places : Overture et SIRENE (`food.*`) | Licences du cœur | Lieux et enseignes | Le lien avec une aire précise n'est pas toujours connu. Restauration rapide « sur l'aire » et « à la sortie » sont à distinguer. |

## 2. Couverture mesurée le long des autoroutes (Hauts-de-France et Île-de-France)

Script : `bench/route_alerts_coverage.py`. Sources : OSM Geofabrik du 21/12, flux carburants du 20/12, IRVE du 16/12. Chaque sens de circulation est reconstitué en enchaînant les chaussées à sens unique. Un lieu est rattaché à la chaussée la plus proche s'il est à moins de 300 m. Résultats complets : `/mnt/project-files/places/alertes-trajet/couverture_autoroutes_nord.json`.

| Axe (km par sens) | Carburant : stations (écart max, km), sens 1 / sens 2 | Bornes CCS ≥ 150 kW (écart max) | Aires de services OSM | Toilettes OSM |
|---|---|---|---|---|
| A1 (210) | 8 (54) / 11 (54) | 20 (52) / 23 (53) | 6 / 8 | 24 / 22 |
| A16 (313) | 2 (206) / 8 (86) | 8 (205) / 11 (86) | 1 / 4 | 10 / 10 |
| A26 (249) | 6 (59) / 4 (32) | 6 (60) / 6 (116) | 5 / 4 | 15 / 15 |
| A4 (115) | 8 (39) / 6 (41) | 10 (40) / 12 (41) | 4 / 3 | 9 / 9 |
| A6 (92) | 5 (28) / 4 (27) | 7 (24) / 8 (27) | 3 / 3 | 6 / 5 |
| A13 (72) | 8 (19) / 5 (21) | 4 (19) / 10 (11) | 2 / 2 | 12 / 13 |
| Périphérique (35) | 9 (6) / 9 (7) | 10 (11) / 5 (15) | 1 / 1 | 28 / 76 |

Le reste (A2, A3, A15, A25, A28, A29, A86) est dans le JSON. Ces tronçons sont trop courts dans la zone mesurée pour qu'on en tire des conclusions.

Ce que ces chiffres montrent :
- **Le côté de la route ne se déduit pas de la géométrie.** Sur l'A16, la mesure attribue 2 stations à un sens et 8 à l'autre, ce qui est faux. Les aires en partie partagées et les coordonnées arrondies à 100 m suffisent à tromper la règle « chaussée la plus proche ». Pour savoir si un lieu est accessible dans un sens donné, il faut l'accès par bretelle, que seul le graphe routier connaît : c'est le travail de Maps (corpus autoroutes v1, côtés et accès). Places ne doit jamais annoncer un côté par la seule géométrie.
- **Des écarts de 50 à 60 km entre deux stations sur l'A1 et l'A26**, ce qui sert de base à l'alerte « dernière station avant ». Ces écarts sont mesurés et non garantis : l'amont de la zone mesurée et le côté réel ne sont pas encore pris en compte.
- **Les bornes rapides sont plus nombreuses que les stations-service sur l'A1**, mais il s'agit souvent de plusieurs stations IRVE sur une même aire. Il faut les regrouper par aire avant d'annoncer quoi que ce soit.
- **La couverture OSM des aires est incomplète** : une seule aire de services cartographiée sur un sens de l'A16. Les services déclarés dans le flux carburants (toilettes, restauration) la complètent, avec leur source affichée.

### 2 bis. Écarts par sens de circulation, avec l'accès calculé par Maps (22/12)

Script : `bench/route_alerts_gaps_by_side.py`. Entrée : l'accès par sens de Maps (`maps-pilot/guidage/acces_par_sens_A16_A1_A26.tsv`, cartes 261218, document commun §7.1). Un arrêt compte pour un sens seulement si Maps l'a classé « direct » (détour d'au plus 2 min) ou « court » (au plus 6 min) depuis une chaussée de ce sens. Résultats : `alertes-trajet/ecarts_par_sens_A16_A1_A26.json`.

| Axe, sens (km) | Carburant : stations (écart max, km) | Dont « direct » | Bornes CCS ≥ 150 kW | Dont « direct » | Toilettes |
|---|---|---|---|---|---|
| A16, sens 1 (313) | 11 (86) | 4 (95) | 12 (86) | 1 | 9 (61) |
| A16, sens 2 (313) | 9 (86) | 3 (37) | 13 (86) | 1 | 8 (62) |
| A1, sens 1 (210) | 14 (75) | 7 (129) | 17 (73) | 6 (94) | 21 (62) |
| A1, sens 2 (210) | 14 (75) | 7 (96) | 23 (73) | 7 (94) | 23 (62) |
| A26, sens 1 (249) | 4 (35) | 4 (35) | 4 (32) | 3 (35) | 7 (35) |
| A26, sens 2 (248) | 4 (35) | 4 (35) | 5 (32) | 4 (35) | 12 (23) |

- **Avec l'accès routier, l'A16 redevient symétrique** : 11 et 9 stations, contre 2 et 8 par la géométrie seule. Les chiffres du §2 sur le côté de la route sont donc à remplacer par ceux-ci.
- **Sur l'A16, presque toutes les bornes rapides sont « courtes » : on y accède par une sortie.** Une seule est « directe » dans chaque sens. Une alerte « dernière borne rapide » doit donc annoncer le détour, et non une aire.
- **L'écart sans arrêt est plus grand que la géométrie ne le laissait croire** : environ 75 km sur l'A1 et 86 km sur l'A16, toutes sorties courtes comprises. Si l'on ne garde que les arrêts « directs », il atteint 95 à 129 km.
- **Limites** : l'A26 n'est couverte qu'en partie, parce que l'Aisne est hors des cartes du cloud et que 104 arrêts n'ont pas été calculés dans un sens. 86 arrêts n'ont aucune chaussée à moins de 800 m du centre de leur groupe. C'est un diagnostic routier sur les cartes 261218, pas une vérification sur le terrain.

## 3. Architecture proposée

1. **Données (Places, hors ligne).** Un index « lieux de trajet » par pays, dérivé des packs, de l'ordre de 2 à 4 Mo compressés pour la France (estimation à mesurer). Chaque objet est un arrêt possible, avec un regroupement par aire. Pour chaque arrêt :
   - type, enseigne, position ;
   - services avec leur source (flux carburants, OSM, IRVE) ;
   - prix et date du prix ;
   - côté de la route : bornes rapides avec puissance, prises, accès et classe de destination ;
   - licence par champ, avec les attributs ODbL dans une couche séparée, comme `places-osm` ;
   - aucune disponibilité stockée.
2. **Accès (Maps, à la génération des cartes ou en direct).** Pour chaque arrêt près d'un grand axe : les sens depuis lesquels on l'atteint, le point d'accès, et le détour aller-retour. Tant que Maps n'a pas établi l'accès dans le sens du trajet, l'arrêt est affiché « accès à confirmer », jamais « accessible », y compris dans l'alerte « dernière borne avant », et il n'est jamais annoncé à la voix.
3. **Sélection (`android/libs/ev`, Kotlin pur, portable sur iOS).** À partir de l'itinéraire, de ses distances cumulées et de la batterie prévue, le module retient les arrêts dont le détour est acceptable. Il les filtre selon le véhicule (prises, puissance utile) et les préférences (enseigne, prix, péage). Il produit :
   - la liste « prochains arrêts » ;
   - au plus une alerte de décision : « dernière borne compatible avant 60 km », « dernière station avant la sortie de l'autoroute » ;
   - une alternative à la recharge prévue, si celle-ci devient douteuse.
4. **Temps réel (Alpha 6, facultatif).** La disponibilité vient d'un flux dynamique quand il existe pour l'opérateur. Elle est affichée avec l'heure de l'état et n'entre jamais seule dans la décision.

## 4. Règles contre la surcharge (proposition)

- Une seule annonce vocale de « lieu de trajet » par tranche de 20 minutes, sauf pour l'alerte de décision (dernière recharge ou dernier carburant avant un manque). Jamais d'annonce dans une séquence de sorties rapprochées, où le chantier 1 a la priorité.
- Pas d'alerte de recharge si la batterie prévue à l'arrêt suivant reste au-dessus de la marge de prudence du planificateur.
- Chaque catégorie s'active séparément : carburant, bornes, aires, restauration, toilettes. Bornes et aires actives par défaut, le reste éteint.
- Les mentions suivantes apparaissent toujours : « prix du … », « services déclarés par l'exploitant », « disponibilité inconnue ».

## 5. Découpage proposé

- **Alpha 5.1 (données existantes, sans voix) :** liste « Prochains arrêts sur l'itinéraire » sur les autoroutes, à partir du flux carburants, de l'IRVE regroupée par aire et des aires OSM. Côtés et accès viennent du corpus autoroutes de Maps, validés d'abord sur l'A16, l'A1 et l'A26. Mesure sur des trajets réels avec le banc de Maps.
- **Alpha 6 :** alertes de décision vocales, disponibilité dynamique là où une source existe, préférences tarifaires, alternative à la recharge prévue, routes nationales.
- **À ne pas faire :** annoncer un côté ou une disponibilité sans source, ou fusionner des données ODbL dans le cœur.

## 6. Prochaines mesures (Places)

1. Regrouper par aire les stations carburant et IRVE et les emprises OSM, sur le corpus autoroutes v1, puis mesurer les doublons et les aires vides.
2. Mesurer la couverture des flux IRVE dynamiques sur les aires des Hauts-de-France : part des points de charge avec un état et fraîcheur de cet état.
3. ~~Recommencer §2 avec les côtés de Maps~~ : fait, voir §2 bis. À étendre aux cartes du PC pour l'A26 et l'Aisne.
