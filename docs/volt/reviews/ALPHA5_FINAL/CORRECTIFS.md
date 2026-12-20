# Correctifs de l'Alpha 5

Défauts corrigés depuis la 4.5.3 (`f13b164d`), du plus grave au moins grave. « Preuve » = ce qui montre que le
défaut est corrigé ; aucun n'a encore été revu sur le S26 ni en voiture.

| # | Défaut | Origine | Correctif | Preuve |
|---|---|---|---|---|
| 1 | Plantage natif en roulant (guidage + Android Auto, 20/12 13h43) : écran de caméra NaN → abandon Debug dans `ScaleInto` | Télémétrie, tombstone symbolisé | 882af5cf : écran non fini refusé, zoom automatique sans NaN | `drape_frontend_tests` bureau (218 tests non GPU) ; déclencheur non reproduit |
| 2 | Rapport de plantage sans lien avec la trace, état de la trace inconnu | Analyse du 20/12 | e35d24b4, 05d40e14 | Tests |
| 3 | Télémétrie des trajets : reprise mal comptée, trajet ouvert si garé avant l'arrivée, niveau de fin manquant | Trajets du 20/12 | 7b328b73 | Tests ; pas encore dans une APK |
| 4 | Niveau batterie affiché « Ancien » alors qu'il venait d'être lu | Retour Guillaume | 60624f87 : heure de la lecture source | Tests |
| 5 | Planificateur : trajet abandonné quand une borne est injoignable (5 `ROUTE_FAILED`) | Audit PLANNER_AUDIT D4 | 6997a51d | Tests ; cas réels à rejouer au PC |
| 6 | Planificateur : marges relevées sur le mauvais itinéraire (Annecy 6 arrêts, arrivée 35-42 %) | D7 | 49ee7ed8 | Banc moteur réel Annecy : relèvements 15 → 1, arrivées > 20 % avec recharge 6 → 0 |
| 7 | Planificateur : bornes de l'autre côté d'une voie rapide | D1 | a631033c puis accès réels 70b75a04 | Tests ; mesure au PC |
| 8 | Planificateur : toutes les marges relevées au lieu de celle en défaut | D3 | fc12b449 | Tests |
| 9 | Planificateur : petite recharge finale retirée loin de l'arrivée | D5 | ca4239b1 | Tests |
| 10 | Variantes d'itinéraire d'une demande déjà remplacée encore calculées | Chronologie de calcul | a23370d1 | Tests |
| 11 | Bouton Arrêter du guidage : arrêt immédiat sans choix (téléphone) | Cahier Alpha 5 §6 | 7f238cd4 | Tests |
| 12 | Bouton Arrêter d'Android Auto : arrêt immédiat | Revue de cette nuit | 1f10c620 | Tests `libs/car` |
| 13 | Recherche : l'adresse exacte n'était en tête que 25 % du temps (cartes seules) | Banc 300 adresses jamais vues | Packs BAN + 93cd59b2 (commune après la virgule, bis/ter) | 98,3 % en tête |
| 14 | Recherche : un pack OSM prenait l'identifiant et le fichier du pack lieux | Revue afccf496 | afccf496 (`PlacesPackInfo.kind`) | Tests |
| 15 | Recherche : « Eu » donnait « European Netherlands », « Ham » Hambourg, « BK » aucun Burger King | Contrôles de cette nuit | 3ff869f2 | Banc 12 départements |
| 16 | Recherche : 2 lettres = ~500 ms, la moitié à reconstruire les automates de fautes | Profilage | 220da194 | Banc, résultats identiques |
| 17 | Recherche : la fenêtre passait avant la liste sur le fil unique du moteur (+280 ms au p95) | Mesure | f6f28586 | Banc de frappe |
| 18 | Recherche : doublons entre résultats en ligne et locaux | Revue | eab8fd1e | Tests |
| 19 | **L'écran de recherche plantait à l'ouverture** (barre « carte manquante » : couleur Material 3 absente du thème) | Captures Robolectric de cette nuit | c0d14e08 | Test qui gonfle l'écran jour et nuit |
| 20 | Menu Plus : mots coupés en 2 colonnes à 320-390 dp ; les captures montraient d'anciens items | Revue des écrans | f87557b0 (2 colonnes dès 400 dp, captures avec les vrais items) | Captures 320/360/390/412 |
| 21 | Page Recherche hors ligne : « jamais d'OpenStreetMap » faux depuis la couche horaires OSM | Revue des écrans | 2537ec38 | Relu |
| 22 | Index national : les départements passaient pour des communes (« Nord », « Somme ») | Corpus de diagnostic | 531a4fe1 | Tests C++, bancs |
| 23 | Banc : « catégorie » et « autour » exigeaient le nom attendu, pas le moteur Python (faux écart de 10 points) | Comparaison ligne à ligne | d4634e6c (`--category_only`) | dev jugé pareil : 87 % contre 83,9 % |
| 24 | Recherche annulée encore fusionnée avec les packs (retardait la frappe suivante) | Revue du code | 511bfc56 | Banc de frappe |
| 25 | Commune exacte noyée sous les communes plus peuplées qui commencent pareil (« Y ») | Contrôles ciblés | 511bfc56 | Banc |
| 26 | Import des packs fichier par fichier (5 fichiers pour 80/62) | Revue P5 | 8645255f | ktlint, detekt |

Essai non retenu (toujours) : distances comptées depuis la commune nommée dans la requête (« Carrefour Roye »). Il améliore
les cas visés mais fait perdre 5 premiers rangs sur le corpus `osm` ([BANCS.md](BANCS.md) §2).
