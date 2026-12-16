# Revue globale : recherche (chantier 2)

Base auditée : `main` à `ad48bc9f` (alpha privée), cible `integration/alpha-2`. Retours traités : FB-009, FB-010, FB-011 du registre `docs/volt/USER_FEEDBACK.md`. Rien de ce rapport n'a été vérifié sur téléphone.

Mise à jour du 16/12, après la décision de Guillaume de poursuivre la modernisation : sections 4 (mesure P1), 5 (écran P2) et 6 (pertinence, causes et propositions).

## 1. FB-009 : la touche Rechercher du clavier « ferme » le volet

### Cause

Chemin du code, identique à Organic Maps (aucune modification VoltNav sur ce trajet) :

1. `SearchToolbarController` : `IME_ACTION_SEARCH` ou `KEYCODE_SEARCH` appelle `onStartSearchClick()`.
2. `SearchFragment.onStartSearchClick()` : ajout à l'historique, `deactivate()` (masque le clavier), puis `SearchFragmentController.onQuerySubmitted()`, puis `SearchEngine.updateViewportWithLastResults()`.
3. `SearchFragmentController.onQuerySubmitted()` mettait le volet en `STATE_COLLAPSED`.

En `STATE_COLLAPSED`, la hauteur visible du volet est sa hauteur de repli (`setPeekHeight`), c'est-à-dire la hauteur de la barre de recherche plus la barre de navigation système. La liste des résultats disparaît : seule la barre reste, et les résultats ne sont visibles que sous forme de marques sur la carte. C'est un choix d'Organic Maps (« montrer les résultats sur la carte »), mais pour l'utilisateur le volet s'est fermé.

Ce n'est donc ni un plantage ni un problème du moteur : c'est l'état choisi pour le volet après validation.

### Correctif (PR brouillon)

`onQuerySubmitted()` met désormais le volet à mi-hauteur (`STATE_HALF_EXPANDED`, ratio 0,5 déjà configuré). Le clavier se ferme, la liste des résultats reste dans la moitié basse, la carte recadrée sur les résultats occupe la moitié haute. Faire glisser la carte replie toujours le volet comme avant ; le bouton de fermeture et le retour arrière ne changent pas.

Test de non-régression : `app/src/test/java/app/organicmaps/search/SearchFragmentControllerSubmitTest.java` (Robolectric) vérifie que la validation demande `STATE_HALF_EXPANDED`, jamais `STATE_COLLAPSED` ni `STATE_HIDDEN`, et que `setHideable(false)` vient après `setState()`. Le test échoue (2 sur 2) si l'on remet `STATE_COLLAPSED` et passe avec le correctif.

À vérifier sur le S26 Ultra : taper « Amiens », appuyer sur Rechercher ; la liste doit rester visible, en clair et en sombre, en portrait et en paysage, et pendant une navigation (la carte ne doit alors pas être recadrée).

## 2. FB-010 : « My Kebab House » à Crécy-en-Ponthieu introuvable

### Preuves

| Étape | Vérification (16/12/2026) | Résultat |
|---|---|---|
| OSM actuel | API OSM `map` sur le centre de Crécy (bbox 1,86–1,90 / 50,24–50,26), tous les commerces et restaurants nommés | Aucun « My Kebab House ». Un seul kebab : nœud [13362302046](https://www.openstreetmap.org/node/13362302046) « Le Royal Kébab », `amenity=restaurant`, place Jean de Luxembourg |
| Historique de ce nœud | `/node/13362302046/history` | Créé le 08/12/2025 depuis DATAtourisme 05/2020 (`source=data.gouv.fr:DATAtourisme - 05/2020`), nom posé le 09/12/2025, `cuisine=kebab` ajouté le 02/12/2026 |
| OSM, toute la France | Nominatim « My Kebab House » (France) | 0 résultat. « kebab Crécy-en-Ponthieu » renvoie uniquement Le Royal Kébab |
| Web | Recherche « My Kebab House » Crécy-en-Ponthieu | Aucune source publique trouvée |
| Carte utilisée par l'app | `data/countries.json` : version 261110 (données OSM du 10/11/2026). Fichier `France_Picardy_Somme.mwm` téléchargé depuis les serveurs Organic Maps (42 205 343 octets, taille identique à `countries.json`) | Contient « Le Royal Kebab » (forme normalisée de l'index) ; aucune chaîne « My Kebab » |

### Conclusion

Cause : **donnée OpenStreetMap absente**. Le nom « My Kebab House » n'existe nulle part dans OSM ; la carte locale reflète fidèlement OSM. Ce n'est ni une carte obsolète, ni un défaut d'indexation, ni une recherche trop stricte : il n'y a rien à trouver.

Hypothèse probable, à confirmer par Guillaume : « Le Royal Kébab », importé d'un jeu de données touristique de 2020, est le même établissement sous un ancien nom. Si l'adresse correspond (place Jean de Luxembourg, téléphone 09 52 08 76 09 dans OSM), il suffit de renommer le nœud dans OSM ; la correction arrivera dans VoltNav à la prochaine génération de cartes Organic Maps (environ mensuelle).

Points secondaires constatés :

- La carte 261110 précède l'ajout de `cuisine=kebab` (02/12/2026) : dans la carte actuelle, ce restaurant n'est trouvé par « kebab » que grâce au mot « Kébab » de son nom, pas par la catégorie.
- Même si l'établissement existait sous ce nom, la requête « My Kebab House » contre « Le Royal Kebab » ne partage que « kebab » ; « my » (2 lettres) n'admet aucune faute et « house » ne correspond à rien. Le résultat serait au mieux mal classé. Déduction tirée du code (`GetMaxErrorsForTokenLength`, `m_allTokensUsed`), non mesurée sur le moteur.

Action possible sans code : corriger OSM (compte OSM de Guillaume, éditeur intégré à l'app ou site openstreetmap.org). C'est une contribution publique : décision de Guillaume.

## 3. FB-011 : modernisation de la recherche (propositions, rien de codé)

### Ce que le moteur hors ligne fait déjà

Le moteur est celui d'Organic Maps (`libs/search`), entièrement hors ligne, par fichier de carte.

| Besoin | État actuel | Où |
|---|---|---|
| Fautes de frappe | Automate de Levenshtein : 0 faute sous 4 lettres, 1 de 4 à 7, 2 à partir de 8. Première lettre exacte, sauf groupes de confusion (c/k/q, e/y/j/i/u, g/h, p/f, v/w…) | `indexer/search_string_utils.*` |
| Accents, casse | Normalisés à l'indexation et à la requête (« Kébab » = « kebab ») | `NormalizeAndSimplifyString` |
| Suggestions instantanées | Le dernier mot est traité comme préfixe ; recherche relancée à chaque frappe (anti-rebond côté Android) | `SearchFragment.runSearchDebounced` |
| Nom commercial | Noms OSM, `brand` et 153 marques avec synonymes | `data/categories_brands.txt` |
| Catégories | Catégories et cuisines traduites, synonymes | `data/categories*.txt` |
| Adresses | Géocodeur ville → rue → numéro, interpolation | `geocoder.*`, `house_numbers_matcher.*` |
| Classement géographique | Distance à la position ou à la zone affichée, rang du lieu, mots tous utilisés ou non, correspondance exacte | `ranking_info.*`, `ranker.*` |

Les vrais manques sont donc ailleurs : **fraîcheur et complétude des données** (carte mensuelle, OSM incomplet sur les petits commerces ruraux), mots courts sans tolérance, mots en trop dans la requête qui pénalisent, pas de phonétique (« kébabe »), et aucun recours quand rien n'est trouvé.

### Propositions, par ordre de rapport coût/bénéfice

**P1. Jeu de requêtes de référence (Somme / Pas-de-Calais).** Une cinquantaine de requêtes réelles (communes, commerces, adresses, catégories, fautes volontaires) avec le résultat attendu, rejouées par les outils `search_quality` existants sur une compilation de bureau. Une seule compilation native, pas à chaque modification. Sans ce banc d'essai, toute retouche du classement est à l'aveugle. Coût : 1 à 2 jours. Aucun service externe.

**P2. Recours quand rien n'est trouvé (Android uniquement).** Sur une liste vide : « Lieu introuvable ? » avec (a) relancer sans les mots courts ou génériques, (b) ajouter ou corriger le lieu dans OSM via l'éditeur existant, (c) vérifier que les cartes voisines sont téléchargées (lien avec le chantier 1, cartes hors ligne). Coût : 1 jour. Hors ligne.

**P3. Ajustements du moteur C++ (à valider sur P1 d'abord).** Tolérance d'une faute dès 3 lettres pour les noms de commerces, pénalité réduite pour les mots outils (« my », « le », « chez »), variantes phonétiques françaises simples. Ce code est partagé avec Organic Maps : à proposer en amont plutôt qu'à garder en écart local, sinon chaque fusion upstream devient coûteuse. Coût : plusieurs jours, recompilation native, risque de régression sur le classement.

**P4. Complément en ligne, facultatif et désactivé par défaut.** Interrogé seulement à la demande (« Chercher en ligne »), jamais en saisie continue, la recherche hors ligne restant toujours la première.

| Service | Contenu | Coût | Licence / règles | Verdict |
|---|---|---|---|---|
| Géocodage Géoplateforme IGN (ex-API Adresse BAN) | Adresses France | Gratuit | Données ouvertes ; conditions d'usage à relire | Meilleur candidat pour les adresses françaises |
| Nominatim public (OSMF) | OSM monde | Gratuit | 1 requête/s pour toute l'app, autocomplétion interdite, coupure possible sans préavis | Inadapté à une app |
| Photon public (komoot) | OSM, autocomplétion | Gratuit | Usage raisonnable, sans garantie | Inadapté en production |
| Photon ou Nominatim auto-hébergé | OSM, frais du jour | Serveur à payer | Apache 2.0 / GPL côté serveur uniquement (pas dans l'APK) | Possible plus tard, demande une dépense |
| Google, HERE, Mapbox | POI commerciaux | Payant | Licences incompatibles avec un stockage hors ligne, données personnelles envoyées | Exclu |

Un service OSM en ligne n'aurait de toute façon **pas** trouvé My Kebab House : il est absent d'OSM. Le gain réel d'un service en ligne est la fraîcheur (jours au lieu d'un mois) et les adresses françaises officielles. Envoyer les requêtes et la position à un tiers touche à la confidentialité : à annoncer dans l'app et à valider avant tout branchement.

### Recommandation

Faire P1 puis P2, mesurer, et seulement ensuite décider de P3 et P4. P4 avec la Géoplateforme est la seule option gratuite et sérieuse ; elle demande la validation de Guillaume (nouveau service externe).

Sources consultées : [politique d'usage Nominatim](https://operations.osmfoundation.org/policies/nominatim/), [transfert de l'API Adresse à l'IGN](https://www.data.gouv.fr/posts/lapi-adresse-de-la-base-adresse-nationale-est-transferee-a-lign-10), [Photon](https://github.com/komoot/photon), API OpenStreetMap 0.6.

## 4. P1 fait : banc d'essai de 77 recherches réelles

Outil `volt_search_bench` (`libs/search/search_quality/volt_search_bench/`, outil de bureau, rien dans l'APK) et jeu `tools/volt/search_bench/scenarios.tsv` : 15 communes, 19 commerces par leur nom, 10 enseignes, 10 catégories, 7 adresses, 6 lieux touristiques, 10 requêtes avec fautes ou mots en trop. Positions relevées dans OpenStreetMap, utilisateur placé à Crécy, Abbeville, Hesdin, Amiens, Auxi-le-Château, Saint-Riquier ou Rue. Cartes 261110.

Résultat de référence (Alpha 1, `tools/volt/search_bench/results-261110-baseline.txt`) :

| Mesure | Valeur |
|---|---|
| Lieu attendu en 1re position | 62 / 77 (81 %) |
| Dans les 5 premiers | 68 / 77 (88 %) |
| Présent dans les 30 résultats | 69 / 77 (90 %) |
| Temps de réponse | 7 à 370 ms, adresses jusqu'à 3,1 s |

Le moteur est donc bon sur l'essentiel : communes, enseignes, fautes de frappe (« Abeville », « Hesdain », « pharmasie », « boulengerie », « carefour », « intermarcher », « kébabe » trouvés), accents (« Auxi le chateau »), mots omis (« pharmacie maye »), adresses avec numéro.

Les 8 échecs, avec leur cause vérifiée :

| Requête | Cause | Catégorie |
|---|---|---|
| « Antalya » (Abbeville) | Nom ajouté dans OSM le 22/11/2026, après la carte du 10/11 | Carte trop ancienne |
| « La Craquante » (Abbeville) | Nom ajouté dans OSM le 18/11/2026 | Carte trop ancienne |
| « kebab » (Crécy) | Le mot correspond à une cuisine : le moteur ne cherche alors que les lieux étiquetés `cuisine=kebab` et ignore les noms. Le Royal Kébab n'a cette étiquette que depuis le 02/12 | Moteur (requête de cuisine) |
| « My Kebab House » | Nom absent d'OSM (section 2) ; en plus, « my » et « house » ne correspondent à rien | Donnée OSM + mots en trop |
| « Kebab House Crécy » | Même cause que « kebab » combinée au mot « house » | Moteur + mots en trop |
| « Mac Donald » (Amiens) | « McDo » marche (synonyme de marque) mais pas cette orthographe courante | Synonymes |
| « hôpital » (Hesdin) | Le Centre hospitalier d'Hesdin n'est pas renvoyé par la catégorie, alors que « Centre Hospitalier » le trouve en 1er ; cliniques et maisons de santé passent devant | Moteur (catégorie), à creuser |
| « 3 rue Prévost Hesdin » | Le numéro est porté par le nœud de l'hôpital, pas par un bâtiment ou une adresse : la rue est trouvée, pas le numéro | Donnée OSM |

Classements perfectibles sans échec : « St Riquier » (10e, les rues « de Saint-Riquier » passent devant la commune), « gare » à Abbeville (4e, derrière La Garenne-Colombes par préfixe), « cathédrale Amiens » (4e), « Montreuil » (2e derrière Montreuil en Seine-Saint-Denis, à 160 km).

Bilan des « commerces introuvables » : sur 9 échecs ou quasi-échecs liés à un commerce, 3 viennent de la fraîcheur ou de l'absence des données, 2 de la règle des cuisines, 1 des synonymes. La recherche textuelle n'est pas « trop stricte » : la tolérance aux fautes marche.

## 5. P2 fait : écran « Lieu introuvable ? »

Quand une recherche ne renvoie rien, l'ancien message « Rien trouvé » est remplacé par :

- une explication honnête : la recherche se fait hors ligne sur les cartes OpenStreetMap du <date des cartes> ; un commerce ouvert ou renommé depuis, ou jamais ajouté à OSM, n'y figure pas ;
- « Chercher « Kebab » » : relance sans les mots qui ne font presque jamais partie du nom stocké (articles, « my », « house », « chez »…, mots de moins de 3 lettres ; les nombres sont gardés). Logique pure dans `fr.hexoria.volt.ev.search.SearchQueryRelaxer` (7 tests JVM) ;
- « Télécharger d'autres cartes » : ouvre l'écran de téléchargement existant (le fil cartes #19 pourra le remplacer par sa proposition de cartes voisines) ;
- « Ajouter ce lieu dans OpenStreetMap » : ouvre l'éditeur de lieu existant ; masqué pendant la navigation.

Fichiers : `VoltSearchNotFoundView.kt` + `volt_search_not_found.xml` (jetons et styles VoltNav : `Volt.TextAppearance.Title/RowSummary`, `Volt.Button.Tonal`), chaînes `volt_search_strings.xml` (anglais, français). Points d'accroche upstream : `SearchFragment.java` (type du champ, liaison, écouteur) et `fragment_search.xml` (vue remplacée). Tests Robolectric `VoltSearchNotFoundViewTest` (5). Aucun bouton ajouté au volet ni à la carte (arbitrage §3.4 du plan Alpha 2). Pas encore vu sur téléphone, en clair ni en sombre.

## 6. Pertinence : propositions suivantes (non codées)

**R1. Requêtes de cuisine qui ignorent les noms (« kebab », « pizza », « burger », « sushi »…).** Cause dans `Processor::SetQuery` : une requête qui ne correspond qu'à une cuisine devient une recherche par catégorie pure (`m_isCategorialRequest`), qui ne lit pas les noms. Un correctif naïf (traiter la cuisine comme un mot ordinaire) a été essayé et mesuré : Le Royal Kébab remonte en 1er à Crécy, mais les kebabs étiquetés `cuisine=kebab` sans le mot dans leur nom (Romina, Restaurant Izmir à Hesdin) disparaissent, car les cuisines ne sont pas indexées comme mots. Le bon correctif fusionne les deux recherches (par cuisine, et par nom restreint aux lieux de restauration). C'est une modification du moteur C++ partagé avec Organic Maps (le code porte déjà un `@todo` sur ce cas) : environ 1 à 2 jours, mesurée sur le banc, à proposer aussi en amont.

**R2. Synonymes d'enseignes.** Ajouter « Mac Donald », « MacDo », « Mc Do » et équivalents courants dans `data/categories_brands.txt`. Fichier de données, pas de code ; mais il est régénéré avec les données Organic Maps : à porter en amont.

**R3. Catégorie « hôpital ».** Comprendre pourquoi un `amenity=hospital` nommé n'est pas renvoyé par la catégorie alors que les cliniques le sont. Diagnostic d'une demi-journée avant toute décision.

**R4. Commune avant ses rues homonymes.** « St Riquier » donne 9 rues « de Saint-Riquier » avant la commune. Réglage de classement dans `ranking_info.cpp`, à valider sur tout le banc pour éviter les régressions.

**R5. Fraîcheur des cartes.** 2 échecs sur 8 viennent d'un nom ajouté dans OSM 1 à 2 semaines après la carte. C'est le sujet du fil cartes (#19, serveurs et génération de cartes), pas du moteur.

R1 à R4 touchent du C++ ou des données partagées avec Organic Maps : je recommande R1 en premier (c'est exactement le cas « kebab à Crécy »), puis R2. Chaque changement sera mesuré sur les 77 requêtes, sans régression acceptée.

## 7. Avoir une liste de commerces à jour

Étude confiée au chantier VoltNav Places Engine (décision de Guillaume du 16/12). Constat transmis : Overture Places 2026-11-18 contient « My Kebab House » à Crécy (source Meta, confiance 0,27) mais aussi des doublons, des lieux inexistants et des noms de personnes. La recherche se branchera sur la source retenue par Places Engine.

## 8. R1 fait : les requêtes de cuisine lisent aussi les noms

Correctif dans le moteur C++ (`libs/search/geocoder.cpp`, `geocoder_context.hpp`, environ 30 lignes marquées « VoltNav ») : une requête de cuisine reste une recherche par catégorie limitée aux lieux de restauration, mais un lieu de restauration dont le nom contient tous les mots de la requête passe le filtre de cuisine même sans étiquette `cuisine`. Les lieux étiquetés restent trouvés (c'était le défaut du correctif naïf de la section 6).

- Test d'intégration `ProcessorTest.CuisineNameWithoutTag` : « kebab » trouve « Le Royal Kébab » (restaurant sans cuisine) et « Romina » (`cuisine=kebab`), pas une quincaillerie « Kebab Supplies ». `search_tests` et `search_integration_tests` passent entièrement.
- Banc, 79 requêtes (2 ajoutées : « pizza » à Rue, « burger » à Amiens), deux passages identiques :

| | Avant (Alpha 1) | Après R1 |
|---|---|---|
| 1re position | 62 (78 %) | 64 (81 %) |
| 5 premiers | 68 (86 %) | 70 (89 %) |
| Trouvé | 69 (87 %) | 72 (91 %) |

Gagnés : « kebab » à Crécy (absent → 1er), « pizza » à Rue (absent → 1er, Pizza Crousty), « burger » à Amiens (absent → 8e, Speed Burger). Recul : « cathédrale Amiens » 4e → 5e (une deuxième cathédrale s'intercale ; pas de lien direct avec les cuisines, l'ordre des résultats de même score varie). Résultats bruts : `tools/volt/search_bench/results-261110-baseline.txt` et `results-261110-r1-cuisine.txt`.

Changement du moteur partagé avec Organic Maps : à proposer aussi en amont (le code portait un `@todo` sur ce cas). Pas encore essayé sur téléphone : demande un APK, donc une compilation native par la CI.

## 9. R2 et R4 étudiés : pas de correctif simple

**R2, synonymes d'enseignes.** Ajouter « Mac Donald », « MacDo » à `data/categories_brands.txt` a été essayé : sans effet. Les synonymes de marques sont écrits dans l'index de recherche **au moment où la carte est générée** (`generator/search_index_builder.cpp`), pas lus par l'app. Ils n'arriveront donc qu'avec des cartes régénérées : contribution en amont à Organic Maps ou cartes produites par VoltNav (chantier cartes #19). Rien n'est changé dans la PR.

**R4, commune après ses rues homonymes (« St Riquier »).** Premier essai abandonné, puis résolu le 16/12 à la demande de Guillaume : voir §10. (consigne : ne garder qu'un correctif sans recul). Diagnostic avec `volt_search_bench --ranking`, qui affiche le score de classement de chaque résultat : avec « Saint-Riquier », le village sort 1er (score 0,541 contre 0,513 pour la meilleure rue). Avec « St Riquier », le village **n'est pas récupéré du tout** dans les 30 résultats : seules les rues et lieux « Saint-Riquier » le sont, via le synonyme « st » → « saint ». Même effet pour « St Valery » (Saint-Valery-sur-Somme absent, son canal et son port présents). Ce n'est donc pas un problème de classement mais de récupération des communes avec une abréviation. Deux essais sans effet sur le banc : ne plus traiter « st » comme mot de rue courant (`query_params.cpp`), et ajouter « ste » → « sainte » (« Ste Catherine » 9e → 8e seulement). La cause est plus profonde dans l'appariement des localités (`locality_scorer.cpp`, `geocoder.cpp`) : non engagé, à reprendre seulement si Guillaume le juge prioritaire. En attendant, « Saint-Riquier » écrit en entier fonctionne.

## 10. Abréviations St/Saint et fautes de frappe : fait (16/12)

Demande de Guillaume (11h17) : St/Saint, Ste/Sainte, accents, traits d'union, variantes orthographiques ; « St Riquier » en test de non-régression. Tout est dans le moteur C++ (`libs/search`, `libs/indexer`), donc commun à Android, Android Auto et à un futur iOS ; aucun code Android.

**Ce qui marchait déjà**, vérifié sur le banc : accents (« Crecy en Ponthieu » → Crécy-en-Ponthieu 1er), traits d'union ou non (« Mers les Bains », « St Valery s/ Somme »), faute de frappe sur un mot seul (« Abbevile », « Riquir »).

**Cause de l'échec de « St Riquier ».** La présélection des communes (`locality_scorer.cpp`) compare les mots tapés au nom de la commune **sans** les synonymes : « st » ne ressemble pas à « saint », le village obtient un score de 0,15 au lieu de 0,51 et passe derrière les autres « Saint-… » (5 villages gardés au plus). Même chose pour un mot mal tapé : « riquir » ≠ « riquier ».

**Correctifs.**
1. Abréviations : en saisie française, « st », « ste », « sts », « stes » suivis d'un autre mot deviennent « saint », « sainte », « saints », « saintes » avant la recherche (`search::ExpandSaintAbbreviation`, `indexer/search_string_utils`, appelée par `Processor::SetQuery`). Un « St » final reste une rue (« Main St »). « st » reste un synonyme de « saint » pour trouver les noms abrégés dans OSM (« Boulangerie St Michel »). Fonction publique, réutilisable par Places Engine.
2. Fautes de frappe : la présélection des communes accepte, mot par mot, les mêmes fautes que la recherche elle-même (0 sous 4 lettres, 1 de 4 à 7, 2 dès 8 ; `doc_vec.cpp`).

**Mesures** (banc passé à 83 requêtes : V20 « Saint Riquir », V21 « St-Riquier », V22 « Crecy-en-Pontieu », V23 « St Valery ») :

| | Top 1 | Top 5 | Trouvés |
|---|---|---|---|
| Avant (R1, 79 requêtes) | 64 (81 %) | 70 (89 %) | 72 (91 %) |
| Après (83 requêtes) | 70 (84 %) | 75 (90 %) | 76 (92 %) |

Gagnés : « St Riquier » 10e (rue, pas le village) → 1er, « Saint Riquir » 1er, « St-Riquier » 1er, « Crecy-en-Pontieu » 1er, « St Valery » 1er (Saint-Valery-sur-Somme), « gare » 4e → 1er, « cathédrale Amiens » 5e → 4e. Aucune requête n'a reculé. Résultats bruts : `tools/volt/search_bench/results-261110-st-saint.txt`.

**Tests.** Nouveau test moteur `ProcessorTest.SaintAbbreviationAndMisprints` : « St Riquier », « st riquier », « St-Riquier » doivent donner au village le même score que « Saint-Riquier », et « Saint Riquir » / « St Riquir » doivent le trouver ; « Main St » trouve toujours Main Street. Sans les correctifs, il échoue (0,146 contre 0,508). `search_tests` et `search_integration_tests` passent en entier.

**Limites.** Expansion seulement si la langue de saisie du téléphone est le français. Mots collés (« Lecrotoy ») non gérés. Rien d'essayé sur téléphone.

