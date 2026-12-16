# Revue globale : recherche (chantier 2)

Base auditée : `main` à `ad48bc9f` (alpha privée). Retours traités : FB-009, FB-010, FB-011 du registre `docs/volt/USER_FEEDBACK.md`. Rien de ce rapport n'a été vérifié sur téléphone.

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
