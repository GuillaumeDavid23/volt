# Revue globale : VoltNav Places Engine (A2-14)

Étude et prototype, rien n'est branché dans l'application. Base : `integration/alpha-2` à `9ee95f40`. Données du 16/12/2026 : Overture Maps Places `2026-11-18.0`, OpenStreetMap du 15/12/2026, base SIRENE du 01/12/2026 (géolocalisation de novembre 2026), Foursquare OS Places `2025-02-06` (dernière version lisible sans compte, voir §2.3). Aucune dépense, aucun compte créé, aucun serveur déployé. Rien n'a été essayé sur téléphone.

Outils et commandes pour tout refaire : `tools/volt/places/README.md`.

## 0. Résumé

1. **Overture confirme sa pertinence comme source principale**, à condition de le filtrer. Sur la Somme et le Pas-de-Calais, ses lieux « utiles à la navigation » sont 2 à 3,5 fois plus nombreux que ceux d'OSM par habitant, avec la même précision de position (médiane 10 m, 90 % sous 54 m des mêmes lieux dans OSM) et une fraîcheur mensuelle. Mais un tiers de ses enregistrements bruts sont hors sujet, et beaucoup viennent d'une seule source (BrightQuery) qui contient des noms de personnes et des établissements fermés.
2. **SIRENE est indispensable en vérification**, pas comme annuaire : il confirme les lieux Overture peu sûrs (dont My Kebab House), il signale les fermetures (8 % des lieux Overture retenus au premier filtre sont fermés selon SIRENE) et il apporte les créations récentes (2 657 établissements créés depuis un an, absents d'OSM).
3. **Foursquare n'apporte presque rien de plus** : la moitié de ses lieux sont déjà dans Overture (Overture intègre Foursquare comme source), 88 % de ses lieux de la zone n'ont pas été rafraîchis depuis 2023, et les versions récentes demandent un compte. À laisser en option, non retenu pour l'Alpha 2.
4. **My Kebab House existe bien** : SIRENE contient l'établissement « MY KEBAB HOUSE » (SIRET 948 167 184 00019, créé le 22/12/2022, restauration rapide, 30 rue du Maréchal Leclerc de Hauteclocque), à 3 m du nœud OSM « Le Royal Kébab » et du lieu Overture « My Kebab House ». Le nom OSM est périmé depuis au moins fin 2022. Le prototype de pack le trouve en première position, y compris avec « mi kebab hause ».
5. **Le prototype tient la route** : un pack SQLite FTS5 par département (Somme 7,7 Mo, 3,6 Mo compressé ; Pas-de-Calais 18,6 Mo, 8,6 Mo compressé), 85 % des 67 requêtes du banc en première position, recherche SQL sous la milliseconde, fautes, accents et surnoms d'enseignes gérés.
6. **Licences** : possible avec du code qui reste sous Apache 2.0, à une condition stricte : **aucune donnée OSM ne doit servir à produire le pack** (règle ODbL des couches horizontales, §4.2). Le prototype a été corrigé en ce sens. Je recommande en plus de publier les packs sous ODbL en plus de leurs licences d'origine, pour neutraliser le risque de partage à l'identique (décision de Guillaume).
7. **Infrastructure** : génération mensuelle de toute la France estimée à 30-60 min sur 4 vCPU / 16 Go, environ 4 Go téléchargés par mois, ~400 Mo de packs compressés à héberger. Ordre de grandeur : quelques euros par mois (§7), mutualisés avec les cartes. Rien à déployer avant validation.

Recommandation : lancer les lots P1 à P3 (§9) pour l'Alpha 2, avec des packs Somme et Pas-de-Calais générés à la main et chargés depuis un fichier, sans serveur. Décision demandée à Guillaume.

## 1. Méthode

- **Zone** : communes des départements 80 et 62 (contours et population légale de `geo.api.gouv.fr`). Zones : *urbain* ≥ 10 000 habitants (27 communes, 651 921 habitants), *intermédiaire* 2 000 à 9 999 (157 communes, 700 114), *rural* < 2 000 (1 474 communes, 671 283).
- **Groupes utiles à la navigation** : restauration, alimentation, auto (garages, stations, concessions), hébergement, santé, services (banque, poste, coiffure, beauté, agences), loisirs (culture, sport, tourisme), commerce. Tout le reste (artisans du bâtiment, bureaux, administrations, fermes…) est classé *autre* et exclu des comparaisons. Correspondances par source dans `places_bench.py`.
- **Appariement** de deux enregistrements comme un même lieu : moins de 100 m (150 m avec SIRENE, géocodé à l'adresse) et noms compatibles après normalisation (minuscules, sans accents ni ponctuation ni mots vides ni formes juridiques ; égalité, Jaro-Winkler ≥ 0,9, inclusion ou mots communs). On garde le meilleur candidat.
- **Référence** : OSM sert de point de comparaison seulement. Ce n'est pas une vérité terrain : OSM rate des lieux et en garde de fermés (1 703 lieux OSM ne correspondent qu'à un établissement SIRENE fermé).
- **Faux positifs** : pas de vérité terrain complète. Trois mesures indirectes (fermé selon SIRENE, non corroboré par une autre source, nom de personne) et une vérification manuelle de tous les lieux de Crécy-en-Ponthieu (§3.6).

## 2. Sources

### 2.1 Ce que chacune apporte (Somme + Pas-de-Calais)

| Source | Enregistrements dans les 2 départements | Utiles à la navigation | Mise à jour | Accès |
|---|---|---|---|---|
| OpenStreetMap (déjà dans les cartes) | 25 926 lieux nommés | 15 196 | continue (cartes OM ≈ mensuelles) | fichiers publics |
| Overture Places brut | 97 993 | 60 169 | mensuelle | bucket public, lecture HTTPS par plages, sans compte |
| Overture filtré v2 (proposé, §5.2) | 28 470 | 28 470 | mensuelle | idem |
| Foursquare OS Places 2025-02 (ouverts) | 70 112 | 42 181 | figée (février 2025) | miroir public ; versions récentes : compte et jeton |
| SIRENE filtré (proposé, §5.3) | 34 744 | 34 744 | mensuelle (quotidienne par API) | data.gouv.fr, sans compte |

Densité de lieux utiles pour 1 000 habitants :

| Zone | OSM | Overture (filtre simple) | Overture v2 | Foursquare 2025 | SIRENE filtré |
|---|---|---|---|---|---|
| urbain | 10,1 | 26,0 | 16,7 | 26,4 | 21,2 |
| intermédiaire | 8,0 | 23,4 | 15,5 | 21,5 | 18,5 |
| rural | 4,5 | 16,1 | 10,0 | 14,7 | 11,8 |

OSM est le plus pauvre en zone rurale, là où un conducteur de VE cherche justement un restaurant ou un commerce pendant une recharge.

### 2.2 Overture Maps Places

Overture agrège plusieurs fournisseurs. Répartition dans la zone (lieux bruts) : BrightQuery 261 243 mentions, Meta 91 834, Foursquare 9 703, AllThePlaces 6 905, Uberall 5 841, PinMeTo 2 442, Microsoft 881, DAC 115. **Overture ne contient aucune donnée OSM dans le thème Places** (aucune source OpenStreetMap dans `sources`), contrairement à ses thèmes Base, Buildings, Divisions et Transportation, sous ODbL.

Qualité par combinaison de fournisseurs, sur les 44 065 lieux du filtre simple (groupes utiles, ouverts, confiance ≥ 0,5, pas un nom de personne) :

| Fournisseurs | Lieux | Corroborés (OSM ou SIRENE) | Fermés selon SIRENE | Confiance médiane |
|---|---|---|---|---|
| BrightQuery seul | 17 600 | 24,2 % | 7,3 % | 0,50 |
| Meta seul | 14 828 | 42,7 % | 7,2 % | 0,87 |
| BrightQuery + Meta | 5 913 | 47,3 % | 10,3 % | 0,95 |
| Foursquare seul | 2 299 | 29,1 % | **17,8 %** | 0,77 |
| AllThePlaces seul | 2 137 | 48,3 % | 6,4 % | 0,80 |
| Uberall seul | 818 | 41,9 % | 3,2 % | 0,98 |
| Uberall + Meta | 325 | 75,7 % | 3,1 % | 1,00 |

BrightQuery provient de registres d'entreprises : beaucoup de professionnels de santé ou d'artisans désignés par leur nom de personne, une confiance par défaut de 0,5 et une date de mise à jour qui est celle du traitement (11/11/2026), pas une vérification. Les lieux venant de Foursquare seul sont les plus souvent fermés.

### 2.3 Foursquare OS Places

- Licence Apache 2.0 avec fichier NOTICE à conserver. Depuis octobre 2025, les nouvelles versions ne sont plus sur le bucket public : portail avec compte et jeton (Iceberg), Hugging Face après approbation, ou Snowflake ([annonce](https://foursquare.com/resources/blog/data/evolving-fsq-open-source-places/)). Le bucket public `fsq-os-places-us-east-1` ne contient plus que `LICENSE.txt` et `NOTICE.txt` (vérifié le 16/12). J'ai donc mesuré avec la version 2025-02-06 du miroir public [source.coop/fused/fsq-os-places](https://source.coop/fused/fsq-os-places), ce qui pénalise sa fraîcheur.
- **Recouvrement avec Overture** (point d'attention de Guillaume) : sur 42 181 lieux Foursquare ouverts et utiles, 20 394 (48 %) sont déjà dans Overture, 1 756 seulement dans OSM, 1 430 nouveaux mais confirmés par SIRENE, 18 601 nouveaux sans aucune confirmation. 37 035 (88 %) n'ont pas été rafraîchis depuis le 01/01/2023. Overture contient déjà 4 285 lieux sourcés Foursquare dans la zone.
- Conclusion : apport propre faible et peu fiable ; créer un compte ne vaut pas la peine pour l'Alpha 2. L'architecture garde une place pour cette source (même format d'entrée qu'Overture).

### 2.4 SIRENE

Entonnoir sur les deux départements : 331 058 établissements actifs → 287 959 diffusibles (43 099 en diffusion partielle exclus) → 45 755 dont l'activité est ouverte au public (liste NAF dans `extract_sirene.py`, boulangeries 10.71C/D comprises) → **34 744 retenus** avec un nom d'enseigne utilisable.

Règles d'exclusion appliquées, conformes à la demande de Guillaume :

- établissements fermés (état F) et non diffusibles ou partiellement diffusibles (statut ≠ O, unité légale comprise) ;
- entrepreneurs individuels sans enseigne ni nom d'usage (leur adresse est le plus souvent un domicile, leur nom celui d'une personne) ;
- adresses dans un appartement ou un étage (APPT, ETAGE, BAT…), activités « à domicile », mobiles ou ambulantes ;
- activités non pertinentes : bâtiment, conseil, holdings, vente à distance, marchés, etc. ;
- santé et coiffure : enseigne obligatoire.

Ce que SIRENE apporte : 27 719 établissements absents d'OSM, dont 7 872 également dans Overture ; 2 915 établissements créés depuis le 01/12/2025, dont 2 657 absents d'OSM. Limites : noms juridiques en majuscules (« SELARL PHARMACIE DE LA MAYE »), position à l'adresse (médiane 13 m, 90 % sous 76 m), pas de catégorie fine ni d'horaires, et une fermeture administrative peut cacher une simple reprise.

## 3. Résultats du banc

### 3.1 Couverture : part des lieux OSM retrouvés

| Zone | Lieux OSM utiles | dans Overture brut | dans Foursquare 2025 | dans SIRENE filtré | dans Overture v2 | dans Overture v2 ou SIRENE |
|---|---|---|---|---|---|---|
| urbain | 6 581 | 66,8 % | 56,1 % | 45,7 % | 48,6 % | 60,2 % |
| intermédiaire | 5 605 | 63,8 % | 52,1 % | 42,7 % | 47,3 % | 59,4 % |
| rural | 3 010 | 56,5 % | 48,2 % | 41,0 % | 40,8 % | 53,3 % |

Aucune source ne remplace OSM, et ce n'est pas le but : les cartes gardent OSM, le pack est un complément. Le taux de 100 % n'est pas atteignable non plus parce que les noms diffèrent souvent (« Le Cyrano » / « Cinéma Le Cyrano » passe, « Mairie » / « Hôtel de ville » non).

### 3.2 Apport : lieux absents d'OSM

- Overture v2 : 28 470 lieux, dont 8 403 déjà dans OSM et **20 067 absents d'OSM**, parmi lesquels 10 655 confirmés par SIRENE ou Foursquare.
- SIRENE filtré : 27 719 absents d'OSM.
- Pack prototype (Overture v2 + SIRENE, fusionnés) : 51 866 lieux pour les deux départements, contre 15 196 lieux OSM utiles.

### 3.3 Précision géographique (lieux appariés, distance au même lieu dans OSM)

| Source | Paires | Médiane | 90e centile |
|---|---|---|---|
| Overture | 10 660 | 10 m | 54 m |
| Foursquare 2025 | 9 032 | 10 m | 58 m |
| SIRENE | 7 025 | 13 m | 76 m |

### 3.4 Fraîcheur (date de dernière mise à jour de l'enregistrement)

| Source | Médiane | Mis à jour depuis un an |
|---|---|---|
| OSM (lieux utiles) | 29/07/2025 | 34,3 % |
| Overture filtre simple | 11/11/2026 | 96,3 % (date de traitement du fournisseur, pas une vérification sur place) |
| Foursquare 2025 | 15/09/2015 | 0 % |
| SIRENE | 05/12/2025 | 17,3 % (date de dernier traitement INSEE) |

Fraîcheur du flux Overture entre `2026-10-21` et `2026-11-18` sur la zone : 224 207 → 232 063 lieux, 2 145 supprimés, 10 001 ajoutés, 19 256 modifiés (nom, catégorie, position ou statut), 79 986 dont seule la confiance a changé. SIRENE : environ 245 créations et 199 fermetures retenues par mois en 2026 sur les deux départements.

### 3.5 Doublons à l'intérieur de chaque source (même nom à moins de 50 m)

| Source | Part des lieux en doublon |
|---|---|
| OSM | 1,95 % |
| Overture filtre simple | 0,65 % |
| Foursquare 2025 | 1,72 % |
| SIRENE filtré | 2,78 % (souvent légitime : hôtel et restaurant d'une même maison) |

Entre fournisseurs, les doublons sont la règle et sont traités par l'appariement (§5.4). Doublons restant dans le pack prototype : exemples à Crécy (« Happy Park » ×2, « Cinéma Le Cyrano » ×2, « Contact Crécy En Ponthieu » et « Carrefour Contact »), et des paires Overture/SIRENE non appariées quand les positions divergent (« Longpré Kebab » 230 m d'écart). Amélioration prévue : apparier aussi sur l'adresse normalisée (numéro + voie).

### 3.6 Faux positifs

Filtres sur les 97 993 lieux Overture bruts : 37 824 hors sujet, 4 873 fermés selon Overture, 9 290 de confiance < 0,5, 13 283 noms de personne (heuristique), 47 898 issus de BrightQuery seul.

- **Fermés selon SIRENE** : 3 554 des 44 065 lieux du filtre simple (8,1 %), exclus du filtre v2. Exemples à Crécy, tous « ouverts » dans Overture : « Le 13-46 » (fromagerie, SIRENE fermé le 30/01/2026, confiance Overture 0,98), « Chez Maya » (fermé le 31/12/2025, encore dans OSM), « Ambiance Vap » (fermé le 31/12/2025).
- **Non corroborés** : 21 062 des 44 065 (48 %) n'apparaissent ni dans OSM, ni dans SIRENE, ni dans Foursquare. Ce n'est pas un taux de faux positifs (un commerce peut être absent des trois), mais c'est la part qu'on ne peut pas confirmer automatiquement.
- **Noms de personne** : heuristique sur les prénoms les plus fréquents de SIRENE. Échantillon de 30 lieux signalés hors santé : 21 vrais noms de personne, 9 commerces écartés à tort (« Yves Rocher », « LCL Albert », « Charles Quint »…), soit environ 70 % de précision. À améliorer (liste d'enseignes, prénoms ambigus, corroboration SIRENE).
- **Vérification manuelle, Crécy-en-Ponthieu** (1 376 habitants) : OSM 21 lieux utiles, Overture brut 99, filtre simple 47, **v2 34**, Foursquare 40, SIRENE 41. Sur les 34 lieux v2 : 22 confirmés par SIRENE actif ou OSM ; 5 doublons d'un autre lieu de la liste ; 1 douteux signalé par le fil recherche (« Le Casino ») ; 6 plausibles mais invérifiables ici (« Du Vrac Dans Le Bocal », « Speed Wash », « Forest'Art Crécy », « Amand & Lys », la paroisse, le champ de bataille). Le filtre v2 a écarté à raison 3 fermés et une vingtaine de professionnels de santé nommés par leur nom, mais aussi à tort quelques lieux réels non corroborés (gîtes, « Baie de Somme Modélisme », « Maison Médicale de Crécy »). Classement fait à partir des sources du banc, sans visite ni appel : à confirmer sur place par Guillaume pour quelques lieux.

### 3.7 My Kebab House (FB-010)

| Source | Nom | Position | Date |
|---|---|---|---|
| OSM nœud 13362302046 | Le Royal Kébab | 50,25233 / 1,88252 | modifié le 02/12/2026 |
| Overture (Meta, confiance 0,27) | My Kebab House | 50,25233 / 1,88252 | 02/11/2026 |
| SIRENE (actif, 56.10C) | MY KEBAB HOUSE (dénomination « MY KEKBAB HOUSE ») | 50,25234 / 1,88255, 30 rue du Maréchal Leclerc de Hauteclocque | créé le 22/12/2022 |

Les trois sources désignent le même endroit. La confiance d'Overture est faible (0,27) : un filtre « confiance ≥ 0,5 » seul l'aurait perdu. C'est SIRENE qui le confirme, ce qui justifie la règle de corroboration du filtre v2 (894 lieux de faible confiance repêchés ainsi). Pour corriger OSM (décision de Guillaume du 16/12 : uniquement à partir d'informations vérifiées et de sources autorisées) : Overture ne peut pas servir de source pour éditer OSM (licences et provenance non compatibles avec les règles de contribution OSM) ; SIRENE est sous Licence Ouverte 2.0, mais sa compatibilité avec les contributions OSM n'a pas été vérifiée ici. Une constatation sur place (devanture) reste la source la plus sûre pour un nom d'enseigne. La modification OSM n'est pas faite par ce fil.

## 4. Licences

### 4.1 Obligations par source

| Source | Licence | Obligations pour VoltNav | Usage commercial |
|---|---|---|---|
| OSM (cartes `.mwm`) | ODbL 1.0 | Mention « © les contributeurs d'OpenStreetMap » ; partage à l'identique de toute base dérivée utilisée publiquement | oui |
| Overture Places : Meta, Microsoft, BrightQuery, Uberall, PinMeTo, DAC, OpenTravel… | CDLA-Permissive-2.0 | Fournir le texte de l'accord avec les données partagées ; aucune obligation sur les « résultats » ; pas de partage à l'identique | oui |
| Overture Places : Foursquare | Apache 2.0 | Copie de la licence, conserver le NOTICE de Foursquare, signaler les modifications | oui |
| Overture Places : AllThePlaces | CC0 1.0 | Aucune | oui |
| Foursquare OS Places | Apache 2.0 | Idem, NOTICE complet ([texte](https://fsq-os-places-us-east-1.s3.amazonaws.com/NOTICE.txt)) | oui |
| SIRENE et géolocalisation (INSEE) | Licence Ouverte 2.0 | Mentionner la source et la date de mise à jour ; ne pas diffuser les établissements non diffusibles ; règles de protection des données personnelles des entrepreneurs individuels (droit d'opposition, [INSEE](https://www.insee.fr/fr/information/6043016)) | oui |

Sources : [Overture, attribution par source](https://docs.overturemaps.org/attribution), [CDLA-Permissive-2.0](https://cdla.dev/permissive-2-0/), jeu SIRENE géolocalisé sur [data.gouv.fr](https://www.data.gouv.fr/fr/datasets/61d5e2d372a52d9f9411ff88/). Le champ `sources[].license` de chaque lieu Overture donne sa licence exacte, conservée dans le pack.

### 4.2 Séparation des bases OSM sous ODbL (point clé)

Le [guide des couches horizontales de l'OSMF](https://osmfoundation.org/wiki/Community_Guidelines/Horizontal_Map_Layers_-_Guideline) raisonne par type d'objet. Ajouter une couche de restaurants non OSM ne déclenche pas le partage à l'identique **sauf si les couches interagissent** : ajouter « seulement les restaurants absents d'OSM », ou choisir ses données par comparaison avec OSM, rend la couche ajoutée soumise à l'ODbL.

Conséquences appliquées :

1. **La génération des packs n'utilise jamais OSM** : ni pour filtrer, ni pour corroborer, ni pour dédoublonner. Le premier jet du filtre v2 utilisait « présent dans OSM » comme preuve : retiré. OSM ne sert qu'à mesurer, dans le banc, qui n'est pas publié.
2. **Aucun champ dérivé d'OSM dans le pack** (pas d'indicateur « présent dans OSM », pas de nom repris d'OSM).
3. **Le dédoublonnage OSM / pack se fait sur le téléphone**, au moment d'afficher les résultats, pour l'utilisateur seul.
4. Risque résiduel : ce dédoublonnage local est une « interaction » au sens du guide. L'interprétation courante est qu'une base dérivée qui n'est pas utilisée publiquement n'impose rien, mais ce n'est pas tranché. **Parade simple, recommandée** : publier en plus les packs Places sous ODbL 1.0 (en plus des licences d'origine, que CDLA, Apache, CC0 et Licence Ouverte permettent). Les packs ne contiennent que des données ouvertes ; les publier ne retire rien au modèle payant, dont la valeur est dans l'application. Décision de Guillaume.

### 4.3 Code sous Apache 2.0

Les licences de données s'appliquent aux packs, pas au code. Le générateur et le moteur de recherche restent sous Apache 2.0. Dépendances envisagées : SQLite (domaine public), DuckDB (MIT, outil de génération seulement), pyosmium (BSD, banc seulement), `androidx.sqlite:sqlite-bundled` (Apache 2.0) si la recherche est écrite en Kotlin. Aucune dépendance GPL ni NC.

### 4.4 Affichage dans l'application

Dans À propos > Données et sur chaque fiche d'un lieu issu du pack : « Lieux : Overture Maps Foundation (CDLA-Permissive-2.0, Apache 2.0, CC0) ; INSEE, base Sirene, mise à jour du JJ/MM/AAAA (Licence Ouverte 2.0) », avec le NOTICE Foursquare et le texte CDLA accessibles. Les packs embarquent ces textes dans leur table `meta`.

## 5. Architecture proposée

### 5.1 Vue d'ensemble

```
Génération (bureau ou serveur, mensuelle)                    Téléphone
Overture Places ─┐                                           cartes .mwm (OSM, inchangées)
SIRENE (+ fermés)─┼─► normaliser ─► filtrer ─► apparier ─►   pack places-<région>.sqlite
(Foursquare, opt.)┘    (schéma        (§5.2,     (§5.4)          │
                        commun)        §5.3)                      ▼
                    jamais OSM ici                        recherche pack (FTS5) + moteur OM
                                                          ─► fusion et dédoublonnage locaux ─► résultats
```

Rattachement aux autres chantiers, sans double développement :

- **Smart Offline Maps (A2-5, #19/#26)** : même découpage (identifiants de régions OM, `France_Picardy_Somme`…), même manifeste versionné (taille, SHA-256, date des données), même écran « Cartes autour de vous » qui propose aussi le pack Places de chaque région, mêmes plafonds de taille, même serveur et même stockage. Chiffres partagés avec ce fil le 16/12.
- **Search Engine 2.0 (A2-2, A2-11, #21/#28)** : le pack est interrogé en parallèle du moteur OM ; ses résultats arrivent dans la même liste (section « Autres sources, à vérifier » ou fusion dédoublonnée). « Lieu introuvable ? » interroge aussi le pack. Les synonymes d'enseignes passent par le pack (`brand_synonyms.tsv`) : le fil recherche a mesuré que `data/categories_brands.txt` n'agit qu'à la génération des cartes. Le banc `volt_search_bench` mesurera le moteur OM, `search_pack.py --bench` le pack ; une mesure combinée viendra avec P2.

### 5.2 Filtre Overture v2

Garder un lieu si : groupe utile à la navigation ; pas fermé selon Overture ; pas fermé selon SIRENE (appariement avec un établissement fermé et aucun actif) ; pas un nom de personne ; et soit confiance ≥ 0,5 hors BrightQuery seul, soit confirmé par un établissement SIRENE actif. Résultat : 28 470 lieux sur les deux départements.

### 5.3 SIRENE

Le filtre de §2.4, plus l'appariement avec les fermés pour invalider des lieux Overture. Les anciens noms commerciaux peuvent venir du fichier `StockEtablissementHistorique` (changements d'enseigne) : non exploité dans le prototype, lot P4.

### 5.4 Appariement et provenance

Un lieu du pack peut réunir plusieurs enregistrements. Table `source` : fournisseur, identifiant (Overture GERS id, SIRET), licence, date. Table `name` : nom principal, noms alternatifs, nom juridique, ancien nom. Le nom affiché vient d'Overture si possible (casse correcte), sinon le nom SIRENE remis en casse normale sans forme juridique. Les identifiants Overture sont stables d'une version à l'autre, ce qui permet les mises à jour différentielles.

### 5.5 Format du pack (schéma 1)

| Table | Contenu |
|---|---|
| `meta` | schéma, région, date de génération, nombre de lieux, sources avec version, licence et mention |
| `place` | id, identifiant stable, nom affiché, groupe, catégorie, lat, lon, cellule (~550 × 360 m), adresse, commune, confiance, drapeaux (2 = confirmé SIRENE, 4 = confiance < 0,5 repêché, 8 = SIRENE seul), date |
| `source`, `name` | provenance et noms (§5.4) |
| `fts` | FTS5 `unicode61 remove_diacritics 2`, préfixes 2 et 3 lettres : noms, commune, mots de catégorie en français |
| `tri` | FTS5 `trigram` sur les noms, pour les fautes |

Format SQLite simple et documenté, lisible sur Android, iOS et bureau : contrainte de portabilité iOS respectée (aucun format propre à Android).

### 5.6 Recherche hors ligne

1. Pliage de la requête (minuscules, sans accents, ponctuation en espaces, œ → oe) et expansion des surnoms d'enseigne (« macdo » → « mcdonald s »).
2. FTS5 avec tous les mots, le dernier en préfixe ; puis en « OU » si rien ne sort.
3. Si moins de 10 candidats : recherche de secours sur les trigrammes des mots de 4 lettres et plus (fautes de frappe, lettres manquantes ou en trop).
4. Reclassement : similarité mot à mot (exact, préfixe, Jaro-Winkler ≥ 0,84) sur noms, commune et catégorie, divisée par `1 + distance/25 km`.

« St » / « Saint » et « Ste » / « Sainte » : à ajouter au pliage (même table que la normalisation décidée pour le moteur OM par le fil recherche), pour que les deux moteurs se comportent pareil.

### 5.7 Mises à jour différentielles

Mesuré : 13 % des lieux Overture de la zone changent en un mois (hors variations de confiance seule). Un différentiel ne pèserait donc qu'environ 15 à 20 % du pack, mais demande une version de base sur le téléphone, des identifiants stables (c'est le cas) et un mécanisme de repli. Proposition : paquets complets mensuels pour l'Alpha 2 (3,6 et 8,6 Mo compressés) ; différentiels plus tard, par changesets SQL rejoués dans une transaction (extension session de SQLite) ou par `bsdiff` (déjà dans `3party/bsdiff-courgette`).

### 5.8 Extension à d'autres pays

Overture couvre le monde avec le même schéma ; SIRENE est propre à la France. Le générateur prend un « vérificateur national » optionnel par pays (registres d'entreprises ouverts équivalents à SIRENE, à étudier pays par pays). Sans vérificateur, on garde le filtre Overture avec un seuil de confiance plus haut et sans repêchage.

### 5.9 Portabilité iOS

Le pack (SQLite + schéma documenté) et l'algorithme (§5.6) sont indépendants d'Android. Deux options pour le code de recherche :

- **C++ dans le cœur** (nouvelle bibliothèque `libs/volt_places` avec l'amalgamation SQLite dans `3party`, FTS5 activé), exposée par JNI à Android et utilisable telle quelle sur iOS. Cohérent avec le moteur OM et la contrainte « préserver la compatibilité iOS du C++ ». Plus long à écrire, build natif.
- **Kotlin** dans `android/libs/ev` avec `androidx.sqlite:sqlite-bundled` (le SQLite d'Android n'a pas FTS5). Plus rapide à livrer, mais à réécrire en Swift pour iOS (environ 300 lignes).

Recommandation : C++ pour le moteur de recherche du pack et la fusion avec les résultats OM, la couche Android restant mince. À trancher avec la décision P1.

## 6. Prototype : packs et recherche

| Pack | Lieux | Taille | Compressé (gzip -9) | Génération |
|---|---|---|---|---|
| `places-FR-80.sqlite` (Somme) | 15 145 | 7,7 Mo | 3,6 Mo | 1,0 s |
| `places-FR-62.sqlite` (Pas-de-Calais) | 36 721 | 18,6 Mo | 8,6 Mo | 2,3 s |

À comparer à la carte `France_Picardy_Somme.mwm` : 42,2 Mo. Pistes de réduction non appliquées : identifiants binaires au lieu de texte, table `source` allégée (gain estimé 20 à 30 %).

Banc de recherche (`scenarios_places.tsv`, 67 requêtes : 55 requêtes du banc du fil recherche sur commerces, enseignes, catégories, tourisme, fautes et mots en trop, plus 12 requêtes propres au pack). Un résultat est juste s'il tombe dans le rayon attendu, quel que soit son nom (le pack peut porter le nom actuel).

| Mesure | Résultat |
|---|---|
| 1re position | 57 / 67 (85 %) |
| 5 premières | 59 / 67 (88 %) |
| Temps SQL FTS5 (préfixe) | médiane 0,06 ms, 95e centile 0,45 ms |
| Temps SQL FTS5 (trigrammes) | médiane 1,3 ms, 95e centile 6,6 ms |
| Temps total avec reclassement en Python | médiane 30 ms, 95e centile 79 ms, max 127 ms |

Mesures sur Xeon 2,1 GHz. Sur téléphone, le SQL restera de l'ordre de la milliseconde ; le reclassement écrit en C++ ou Kotlin sera plus rapide que le Python. Non mesuré sur le S26 Ultra.

Réussites notables : « My Kebab House », « mi kebab hause », « kebab crecy » depuis Abbeville, « My Kekbab House », « grignotine », « Crecy Pizza » (créé en novembre 2026), « macdo », « mac donald », « kébabe », « pharmasie », « boulengerie », « carefour », « intermarcher » ; « Le 13-46 » et « Chez Maya », fermés selon SIRENE, ne sont pas proposés.

Échecs : « Chez Maya » attendu par l'ancien banc (fermé : comportement voulu, OSM le garde) ; « Manhattan », « Izmir », « Marmaris » (Hesdin et Auxi-le-Château) et « Picanordie » absents du pack ; « Leclerc » depuis Hesdin (un autre Leclerc sort premier) ; « hôpital » et « banque » (catégories sans le bon lieu proche) ; « cathédrale Amiens » 3e ; « macdo abbeville » 2e (doublon Overture). Ces requêtes restent servies par le moteur OM.

Le banc du pack ne se compare pas directement au moteur OM (81 % en 1re position sur 77 requêtes en Alpha 1) : ce sont deux moteurs complémentaires, la mesure utile sera celle de la liste fusionnée (P2).

## 7. Infrastructure de génération

Mesuré sur la zone (4 vCPU, 15 Go) puis extrapolé à la France (68 M habitants, environ 34 fois la zone).

| Poste | Zone mesurée | France estimée |
|---|---|---|
| Téléchargement mensuel | SIRENE 3,8 Go (fichiers nationaux) ; Overture 23 Mo lus en 6 s | SIRENE 3,8 Go ; Overture France ≈ 1 à 2 Go lus par plages |
| Calcul | banc complet 4 min, packs 4 s | génération seule (sans les mesures OSM) : 30 à 60 min sur 4 vCPU |
| Mémoire | 0,8 Go au plus | 8 à 16 Go confortables (DuckDB déborde sur disque au besoin) |
| Stockage de travail | ~5 Go | 20 à 30 Go |
| Packs produits | 26 Mo (12 Mo compressés) | ≈ 1,7 M lieux, ≈ 850 Mo bruts, ≈ 400 Mo compressés ; 3 versions gardées ≈ 1,2 Go |
| Diffusion | — | par utilisateur : 2 à 4 départements, 5 à 20 Mo par mois ; 1 000 utilisateurs ≈ 10 à 20 Go/mois |

Coûts indicatifs relevés le 16/12/2026, à revérifier avant toute décision : serveur Hetzner Cloud [CX43](https://www.hetzner.com/cloud/cost-optimized) 8 vCPU / 16 Go à 16,49 € HT par mois (CX33 4 vCPU / 8 Go à 8,99 €), facturé à l'heure, donc un lot mensuel de deux heures coûte quelques centimes ; stockage [Cloudflare R2](https://developers.cloudflare.com/r2/pricing) 0,015 $/Go-mois (0,0185 $ pour les abonnements souscrits à partir du 01/01/2027), 10 Go gratuits, sortie gratuite. Autre voie sans serveur : lancer la génération par GitHub Actions et publier les packs en pièces jointes de release (limites de taille et de minutes à vérifier pour un dépôt privé). Hypothèses partagées avec le fil cartes, qui chiffre la génération des `.mwm` (bien plus lourde : planète OSM) ; l'infrastructure Places s'y ajoute pour une part marginale.

## 8. Limites

- Pas de vérité terrain complète : les faux positifs sont estimés indirectement ; la vérification de Crécy repose sur les sources, pas sur une visite.
- Foursquare mesuré sur une version de février 2025.
- Appariement par nom et distance : faux appariements possibles (« Distributeur à pizzas Big Foods » apparié à tort au supermarché « Ponthieu Market » à 50 m) et doublons restants quand les positions divergent.
- L'heuristique des noms de personne écarte environ 30 % de commerces à tort.
- Catégories : correspondances faites à la main, incomplètes (« hôpital », « banque » ratés au banc).
- Une fermeture SIRENE peut être une reprise sous un autre SIRET : un lieu réel peut être écarté.
- Rien n'a été essayé sur téléphone ni dans Android Auto.

## 9. Lots proposés et décisions

| Lot | Contenu | Effort | Pour l'Alpha 2 ? |
|---|---|---|---|
| P1 | Générateur Python versionné (ce prototype durci : adresse dans l'appariement, catégories, noms de personne, métadonnées de licences, manifeste SHA-256), packs Somme et Pas-de-Calais produits à la main | 2 à 3 j | oui |
| P2 | Moteur de recherche du pack (C++ recommandé, §5.9) + fusion et dédoublonnage avec les résultats OM dans la liste de recherche, mention « autre source, à vérifier », tests et banc combiné | 4 à 6 j | oui |
| P3 | Chargement d'un pack depuis un fichier, puis via l'écran « Cartes autour de vous » (#26), crédits dans À propos | 2 j | oui (sans serveur) |
| P4 | Anciens noms (historique SIRENE), « St/Saint » commun aux deux moteurs, synonymes enrichis | 1 à 2 j | si le temps le permet |
| P5 | Génération mensuelle automatique et hébergement | 1 à 2 j + coûts | non, après validation des coûts (commun avec les cartes) |
| P6 | Différentiels, autres pays, Foursquare | — | plus tard |

Décisions de Guillaume (16/12) : P1 à P3 lancés pour l'Alpha 2, moteur en C++, packs sous ODbL en principe (sous réserve de compatibilité des licences des sources), intégration dans la recherche native et non dans un moteur secondaire.

## 10. Réalisation P1 à P3 (16/12/2026)

**Ce qui est livré dans la PR #34.**

- **P1, générateur.** `build_pack.py` écrit le schéma 1 décrit dans [PLACES_PACK_FORMAT.md](../PLACES_PACK_FORMAT.md) : libellé de catégorie en français, provenance affichable, table des synonymes d'enseignes, licences et attribution dans `meta`, et la règle « St/Saint » commune aux deux moteurs.
  - Packs générés : `places-FR-80.sqlite` (15 145 lieux, 8,1 Mo) et `places-FR-62.sqlite` (36 721 lieux, 19,6 Mo).
  - Ils ne sont pas dans le dépôt : ce sont des fichiers de données, déposés dans les fichiers du projet avec leurs SHA-256.
- **P2, moteur C++ et fusion native.** Le code est dans `libs/search/volt/` et utilise SQLite 3.55.0 avec FTS5, compilé depuis `3party/sqlite`.
  - Les résultats des packs entrent dans la même liste que les résultats Organic Maps, en mode « partout ». Ils sont insérés selon leur score texte et distance, sans réordonner les résultats natifs.
  - Un lieu de pack est retiré quand la carte a déjà un lieu de nom proche à moins de 100 m. Ce dédoublonnage se fait sur le téléphone seulement, ce qui respecte la règle ODbL du §4.2.
  - Le sous-titre affiche « catégorie • provenance », suivi de « à vérifier » sans confirmation SIRENE. La fiche du lieu reprend nom, catégorie et adresse.
- **P3, accès depuis l'application.** Le chemin est Réglages > Hors ligne > « Commerces hors ligne ».
  - L'écran permet de montrer ou non les packs dans la recherche, de les lister (région, nombre de lieux, date, attribution) et d'en importer un depuis un fichier du téléphone (.sqlite ou .sqlite.gz, contrôle du schéma). Un appui sur un pack le supprime après confirmation.
  - Les packs sont chargés au démarrage, une fois le cœur prêt, et les sources sont créditées dans À propos.
  - **Il n'y a aucun serveur** : l'import est local, à partir des fichiers fournis.

**Mesures, sur ordinateur seulement (build Debug, 4 vCPU).**

- 6 tests unitaires C++ (`search_tests`, `VoltPlaces_*`) couvrent la normalisation, les scores, une recherche exacte, avec faute, par synonyme et par abréviation, le remplacement d'un pack, la fusion et le dédoublonnage. Les suites `search_tests` et `search_integration_tests` sont entièrement vertes.
- Le banc des 67 scénarios a été rejoué par le moteur C++ sur les deux packs (`VoltPlaces_RealPacksBench`, variables `VOLT_PLACES_DIR` et `VOLT_PLACES_SCENARIOS`). Résultat : 57 en tête (85 %) et 59 dans les 5 premiers (88 %), comme le prototype Python. Latence en Debug : médiane 34 ms, maximum 114 ms.

**Non fait ou non vérifié.**

- Rien n'a été essayé sur téléphone ni dans Android Auto.
- Le résultat combiné « OM + pack » n'a pas été mesuré sur le banc de recherche complet (`tools/volt/search_bench`).
- iOS : le moteur est portable et listé dans le projet Xcode, mais `sqlite3` n'y est pas encore ajouté.
- Aucun manifeste serveur ni téléchargement depuis l'application : à décider avec le fil cartes.
- Les catégories « hôpital » et « banque » restent faibles (§8).
