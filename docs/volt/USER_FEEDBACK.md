# Retours utilisateurs

Registre unique des retours sur VoltNav. Chaque retour a un identifiant `FB-xxx`, un type, une priorité, un chantier de rattachement, ses doublons avec le travail existant, des critères d'acceptation et des tests de non-régression.

Les testeurs sont désignés par un pseudonyme (Testeur A, Testeur B, Mainteneur). Les retours originaux et leur provenance sont conservés hors du dépôt, dans un document privé du projet.

## Règles de la phase d'amélioration

- **L'alpha reste la référence stable.** `main` à `ad48bc9f` (PR #15) et la pré-release `v0.1.0-alpha.1` ne bougent pas pendant les études. Chaque correction passe par une PR dédiée, en brouillon, sans fusion automatique.
- **Priorité aux bugs de recherche et de téléchargement des cartes** (P0 ci-dessous).
- **Chantiers gelés** : Routing Engine 2.0 (PR #13) et Traffic Engine (PR #11) restent en pause. Les retours FB-015 à FB-017 y sont rattachés comme exigences pour la reprise, sans relancer de développement avant validation du Mainteneur. UI 2.0 (PR #8) est clôturée : ses suites vont dans le chantier UX 2.1.
- **Pas de compilation native pour une modification mineure** : une PR de documentation pure porte `[skip ci]` dans son dernier commit ; une modification Kotlin/XML se vérifie d'abord avec les contrôles rapides (`:libs:ev:testDebugUnitTest`, ktlint, detekt) avant de demander un APK.
- **Aucune dépense ni nouveau service externe** (API de recherche, géocodeur, serveur de cartes, relais) sans validation du Mainteneur. Toute dépendance ajoutée à l'APK doit être compatible avec une version payante (pas de GPL ni de licence non commerciale).
- **Honnêteté des statuts** : un retour n'est « résolu » qu'après vérification sur le téléphone du Mainteneur ; « corrigé en JVM » ou « compilé » ne suffit pas.

## Légende

| Champ | Valeurs |
|---|---|
| Type | **Bug** (comportement contraire à l'attendu), **Ergonomie** (fonction existante difficile à utiliser ou à lire), **Fonctionnalité** (absente aujourd'hui), **Positif** (à préserver : sert de test de non-régression) |
| Priorité | **P0** à traiter d'abord · **P1** prochaine version · **P2** étude, puis décision · **—** rien à faire hormis préserver |
| Statut | ⬜ nouveau · 🔎 cause en cours d'analyse · 📐 proposition à valider · 🛠️ en cours · 🟡 codé et testé sur ordinateur · 🧪 vu sur émulateur, pas sur téléphone · ✅ vérifié · ⏸️ rattaché à un chantier gelé |

## Chantiers

| N° | Chantier | Retours | Rattachement |
|---|---|---|---|
| 1 | Cartes hors ligne intelligentes | FB-006, FB-007, FB-008 | Nouveau chantier (P0) |
| 2 | Recherche | FB-009, FB-010, FB-011 | Nouveau chantier (P0 pour les bugs) |
| 3 | UX/UI 2.1 | FB-001, FB-012, FB-013, FB-014 | Suite de l'UI 2.0 (PR #8, clôturée) ; propositions présentées avant toute refonte |
| 4 | Évitement personnalisé, gabarit du véhicule, étapes | FB-003, FB-015, FB-018, FB-019 | Routing Engine 2.0, PR #13 (lots A2-7 / A2-8 de l'Alpha 2) |
| 5 | Informations routières | FB-002, FB-005, FB-016, FB-017 | Traffic Engine, PR #11 (gelé) ; alertes de conduite PR #10 |
| 6 | Trafic prédictif selon l'heure de passage | FB-020 | Futur chantier « VoltNav Predictive Traffic », section Alpha 3 de `ROADMAP.md`, rattaché au Routing Engine 2.0 (PR #13, #38) et au Traffic Engine (PR #11, #27) ; aucune implémentation avant décision du Mainteneur |
| 7 | Retours d'essais de l'Alpha 2 (16/12, version `bc0ad2c6` corrigée par #39) | FB-021 à FB-029 | Fil de stabilisation de l'Alpha 2 ; diagnostic dans `reviews/ALPHA2_FIELD_FEEDBACK.md` ; bugs d'abord (stabilisation Alpha 2), nouvelles fonctions ensuite (Alpha 3) ; reproduction sur émulateur avec le fil des tests Android |

## Tableau récapitulatif

| ID | Résumé | Type | Prio | Chantier | Source | Statut |
|---|---|---|---|---|---|---|
| FB-009 | La touche Rechercher du clavier replie le volet de recherche | Bug | P0 | 2 | Mainteneur | 🟡 PR #21, `SearchFragmentControllerSubmitTest` |
| FB-010 | « My Kebab House » (Crécy-en-Ponthieu) introuvable | Bug (à qualifier) | P0 | 2 | Mainteneur | ✅ cause confirmée : nom OSM périmé |
| FB-006 | Une seule carte (celle de la position) ne suffit pas en zone frontière | Fonctionnalité | P0 | 1 | Mainteneur | 🟡 « Cartes autour de vous » (`NearbyMapsTest`) ; cartes des pays voisins non publiées |
| FB-007 | Télécharger les cartes manquantes le long d'un itinéraire | Ergonomie | P0 | 1 | Mainteneur | 🟡 cartes manquantes proposées pendant la préparation du trajet (`RoutingDownloadSizeTest`) |
| FB-008 | Espace estimé, Wi-Fi / données mobiles, aucun téléchargement massif silencieux | Fonctionnalité (contrainte) | P0 | 1 | Mainteneur | 🟡 taille annoncée, rien sans appui, pas de données mobiles sans accord (`NearbyMapsTest`, commit c3213bc17) |
| FB-013 | Barre de navigation inférieure peu pratique ; bouton logo → À propos mal placé | Ergonomie | P1 | 3 | Mainteneur | 🧪 barre retirée, menu « Plus » en grille ; avis du Mainteneur attendu sur la 6.2 |
| FB-012 | Signets et parcours trop génériques (bleu « Bootstrap ») | Ergonomie | P1 | 3 | Mainteneur | 🧪 « Mes lieux » et « Mes trajets » ; avis du Mainteneur attendu sur la 6.2 |
| FB-014 | Refonte ergonomique globale (carte, volets, une main, conduite) | Ergonomie | P1 | 3 | Mainteneur | 🧪 refaite depuis l'Alpha 4.5, revue écran par écran dans la 6.2 ; avis du Mainteneur attendu |
| FB-001 | Routes moins lisibles que dans Waze | Ergonomie | P1 | 3 | Testeur A | 🛠️ ouvert : palettes et rendu repris (PR #80, #141), aucune comparaison en conduite |
| FB-011 | Moderniser la recherche (fautes, accents, suggestions, classement) | Fonctionnalité | P2 | 2 | Mainteneur | 🧪 fautes, accents, classement, résultats pendant la frappe ; mesuré au banc |
| FB-003 | Éviter une ville entière (ex. Paris en départ de vacances) | Fonctionnalité | P2 | 4 | Testeur A | 🧪 « Éviter Paris », « Éviter les grandes villes » ; évitées si le détour reste raisonnable, jamais interdites |
| FB-015 | Évitement personnalisé (zone, route, segment, temporaire/permanent) | Fonctionnalité | P2 | 4 | Mainteneur | 🟡 partiel : zones, permanentes ou pour un temps (`AvoidAreasFileTest`, `VoltAvoidAreasTest`) ; ni route ni segment |
| FB-002 | Signalements des autres conducteurs, travaux, accidents | Fonctionnalité | P2 | 5 | Testeur A | ⏸️ aucun signalement entre conducteurs |
| FB-016 | Accidents, travaux, ralentissements, fermetures, dangers | Fonctionnalité | P2 | 5 | Mainteneur | 🟡 partiel : fermetures et événements publiés par l'État (`ClosureAvoidanceTest`, `TrafficAlongRouteTest`) ; état inconnu ailleurs |
| FB-017 | Alertes radars conformes aux règles locales | Fonctionnalité | P2 | 5 | Mainteneur | 🧪 zones de danger, réglables ; à voir avec les cartes 261226 (cahier 6.1) |
| FB-005 | Apprécie les alertes radars, travaux et ralentissements | Positif | — | 5 | Testeur B | à préserver |
| FB-004 | Apprécie les propositions de plusieurs itinéraires | Positif | — | 4 | Testeur B | à préserver |
| FB-018 | Renseigner le gabarit du véhicule (hauteur, largeur, longueur, poids, remorque, utilitaire, camping-car) | Fonctionnalité | P2 | 4 | Retour relayé par le Mainteneur | 🟡 partiel : gabarit saisi, avertissement seulement (`VehicleSizeCheckTest`) ; l'itinéraire n'en tient pas compte |
| FB-019 | Ajouter une étape ne doit pas changer tout l'itinéraire choisi | Ergonomie | P1 | 4 | Retour relayé par le Mainteneur | 🛠️ ouvert, confié au fil Guidage pour la 6.2 |
| FB-020 | Prévisions de trafic selon l'heure réelle de passage sur chaque portion du trajet | Fonctionnalité | P2 | 6 | Mainteneur | ⬜ ouvert : aucune prévision selon l'heure de passage |
| FB-021 | Garage VoltNav : véhicule par immatriculation ou marque, modèle, année, motorisation (électrique, thermique, hybride), données importées avec leur provenance | Fonctionnalité | P2 | 7 | Mainteneur | 🧪 garage par marque et modèle, électrique, thermique et hybride ; pas d'immatriculation (aucune source gratuite) |
| FB-022 | Proposer la configuration du véhicule au premier lancement, rapide et facultative | Ergonomie | P2 | 7 | Mainteneur | 🧪 proposée au premier lancement, facultative (`FirstRunTest`) |
| FB-023 | Estimation du coût du trajet selon la motorisation (énergie, carburant, péages), tarifs personnalisables | Fonctionnalité | P2 | 7 | Mainteneur | 🧪 énergie, carburant et péages (PR #319), prix réglables ; un prix inconnu reste « inconnu » |
| FB-024 | Recherche lente, qui ne semble démarrer qu'après validation du clavier | Bug | P0 | 7 | Mainteneur | 🧪 PR #44, résultats pendant la frappe |
| FB-025 | Dézoom automatique selon la vitesse : transitions saccadées | Bug | P1 | 7 | Mainteneur | 🟡 PR #44, retouché depuis ; fluidité à juger sur téléphone |
| FB-026 | Annonces vocales superflues (« Sortez du rond-point »), répétitions, niveaux de verbosité | Ergonomie | P1 | 7 | Mainteneur | 🟡 PR #44 ; à écouter en voiture |
| FB-027 | La recherche vocale de destination n'a pas fonctionné | Bug | P0 | 7 | Mainteneur | 🟡 réécrite (`CarSearchInputTest`) ; jamais prouvée sur téléphone ni en voiture |
| FB-028 | Assistance aux sorties d'autoroute (numéro, destinations, voies recommandées) | Fonctionnalité | P2 | 7 | Mainteneur | 🟡 voies, destinations et vue de la sortie quand la carte les donne ; à voir en voiture |
| FB-029 | Arrivée à destination : arrêter le guidage, garder le drapeau, revenir en exploration | Bug | P1 | 7 | Mainteneur | 🧪 PR #44, puis fin de trajet reprise dans la 6.1.1 (`VoltArrivalTest`) ; à revoir en conduite |

## Détail des retours

### Chantier 2 : Recherche

#### FB-009 · Bug · P0 · La touche Rechercher du clavier replie le volet

- **Constat** : saisir « Amiens », appuyer sur la touche Rechercher du clavier Android : le volet de recherche se replie au lieu de montrer la liste des résultats.
- **Cause identifiée (lecture du code, non reproduite sur téléphone)** : ce n'est pas une régression VoltNav, c'est le comportement hérité d'Organic Maps. `SearchToolbarController` transmet `IME_ACTION_SEARCH` à `SearchFragment.onStartSearchClick()`, qui appelle `deactivate()` puis `onQuerySubmitted()` ; `SearchFragmentController.onQuerySubmitted()` met le volet en `STATE_COLLAPSED`, et `SearchEngine.updateViewportWithLastResults()` cadre la carte sur les résultats. Upstream, la touche signifie « afficher les résultats sur la carte » ; la liste n'est accessible qu'en rouvrant le volet, ce qui n'est pas découvrable.
- **Doublons** : aucun. L'UI 2.0 lot 2 a restylé la recherche sans toucher ce comportement.
- **Correction** : PR #21 (brouillon) : le volet passe en `STATE_HALF_EXPANDED` au lieu de `STATE_COLLAPSED` ; test Robolectric qui échoue sans le correctif. Reste à vérifier sur le téléphone.
- **Critères d'acceptation**
  - Après la touche Rechercher, le volet reste ouvert (au moins à mi-hauteur) et montre la liste des résultats ; le clavier se ferme.
  - Les résultats restent dessinés sur la carte ; un bouton explicite « Voir sur la carte » garde l'ancien comportement.
  - Pendant la navigation, la carte continue de suivre la position (règle actuelle conservée).
  - Sans résultat, le volet montre l'état vide et non une carte vide.
- **Tests de non-régression** : test Robolectric (ou instrumenté) sur l'action `IME_ACTION_SEARCH` : état du volet ≠ `STATE_COLLAPSED`, liste visible ; touche physique `KEYCODE_SEARCH` ; recherche vocale ; sélection d'un résultat qui ouvre bien la fiche ; historique de recherche toujours alimenté ; bouton retour qui ferme le volet.

#### FB-010 · Bug à qualifier · P0 · « My Kebab House » introuvable à Crécy-en-Ponthieu

- **Constat** : le commerce existe depuis longtemps mais la recherche ne le trouve pas.
- **Cause** : non établie. Ne pas modifier le moteur avant d'avoir conclu. Diagnostic à suivre dans l'ordre, chaque étape éliminant une hypothèse :
  1. **Données OpenStreetMap** : le point existe-t-il dans OSM aujourd'hui (nom exact, `amenity=fast_food`, coordonnées) ? Depuis quand ? Si absent : la cause est la donnée, la correction est une contribution OSM (éditeur intégré ou site OSM), pas du code.
  2. **Carte locale** : version de la carte Somme installée sur le téléphone (Réglages > Cartes hors ligne) comparée à la date d'ajout du point dans OSM. Les cartes Organic Maps sont générées à partir d'un extrait daté : un point ajouté après est absent tant que la carte n'est pas mise à jour.
  3. **Indexation** : le point est-il dans le `.mwm` (outil de génération ou test `search_tests` sur la carte téléchargée) ? Un type OSM non classé par le classificateur n'est pas indexé.
  4. **Correspondance du texte** : rechercher « My Kebab House », « kebab house », « Kebab Crécy », avec et sans accents. Vérifier la normalisation et les mots vides.
  5. **Classement / filtrage** : le résultat existe-t-il mais hors de la fenêtre visible ou au-delà du nombre de résultats affichés ? Essayer avec la carte centrée sur Crécy-en-Ponthieu puis depuis Amiens.
- **Résultat du diagnostic (16/12/2026, fil recherche)** : la cause est la **donnée OpenStreetMap** (étape 1), pas le moteur. Aucun « My Kebab House » n'existe dans OSM (API OSM, Nominatim France). Le seul kebab de Crécy-en-Ponthieu dans OSM est le nœud 13362302046 « Le Royal Kébab » (import DATAtourisme 2020), bien présent et indexé dans `France_Picardy_Somme.mwm` 261110. **Confirmé le 16/12/2026** : même établissement, même numéro de téléphone (`contact:phone` du nœud OSM = numéro affiché par le commerce, 30 rue du Maréchal Leclerc de Hauteclocque). Le commerce a changé de nom, OSM garde l'ancien. La correction est une modification du nom dans OSM (avec l'adresse et les horaires constatés sur place ou affichés par le commerce, jamais recopiés d'un service tiers comme Google), visible dans VoltNav à la carte suivante. Aucun changement du moteur de recherche n'est justifié par ce cas.
- **Doublons** : FB-011 si la cause est l'étape 4 ou 5.
- **Critères d'acceptation** : la cause est documentée avec la preuve de chaque étape (capture, extrait OSM, version de carte). Si elle relève du code VoltNav : correction et test. Si elle relève de la donnée : procédure de signalement ou contribution expliquée, et le cas reste un test manuel de référence.
- **Tests de non-régression** : ajouter ce cas (ou un cas équivalent construit en test) à une liste de requêtes de référence rejouée à chaque changement de recherche : « Amiens », « Abbeville », une adresse de Crécy-en-Ponthieu, une borne IRVE, un nom commercial, une requête sans accent.

#### FB-011 · Fonctionnalité · P2 · Moderniser la recherche

- **Demande** : recherche approximative, tolérance aux fautes, noms commerciaux, accents et variantes, classement géographique pertinent, suggestions instantanées, adresses et catégories, éventuel fournisseur en ligne complémentaire.
- **Existant à mesurer avant toute proposition** : le moteur Organic Maps gère déjà en partie les fautes de frappe, les accents, les catégories, les adresses et les suggestions au fil de la frappe. L'étude doit chiffrer ce qui manque réellement sur la liste de requêtes de référence (FB-010), avant de proposer un changement.
- **Propositions** : `docs/volt/reviews/GLOBAL_REVIEW_SEARCH.md` (PR #21), rien de codé, en attente de décision.
- **Suite décidée (16/12/2026)** : chantier **VoltNav Places Engine** pour l'Alpha 2 (fil dédié) : packs de points d'intérêt régionaux hors ligne, multi-sources (OpenStreetMap, Overture Maps Places en priorité, Foursquare Open Source Places, SIRENE géolocalisé en complément et vérification seulement), provenance, licences et fraîcheur conservées, séparation des bases ODbL. Rattaché à la recherche (PR #21) et aux cartes hors ligne (PR #19). Étude et benchmark Somme / Pas-de-Calais d'abord (dont FB-010), aucune dépense ni déploiement sans validation.
- **Contraintes** : la recherche hors ligne reste disponible et reste le mode par défaut ; un fournisseur en ligne serait optionnel, désactivable, sans envoi de position précise sans consentement, avec licence compatible et coût nul ou validé. Aucun branchement sans validation du Mainteneur.
- **Critères d'acceptation** : rapport d'étude (gains mesurés, options, licences, coût, confidentialité), validé avant développement.
- **Tests de non-régression** : liste de requêtes de référence ; recherche en mode avion ; temps de réponse sur le S26 Ultra.

### Chantier 1 : Cartes hors ligne intelligentes

Contrainte commune : les cartes viennent aujourd'hui des serveurs d'Organic Maps (limite connue, à régler avant diffusion publique). Avant toute automatisation, vérifier leurs conditions d'usage et leur capacité ; une option de miroir ou d'hébergement propre serait un nouveau service, donc soumise à validation.

**Point bloquant (16/12/2026)** : la licence des données Organic Maps (`DATA_LICENSE.txt`) interdit l'usage des `.mwm` sous une autre marque sans accord écrit et impose une mention précise. Aucune automatisation des téléchargements tant que ce point n'est pas tranché par le Mainteneur (§2 de `docs/volt/reviews/GLOBAL_REVIEW_MAPS.md`, PR #19).

**Étude** : PR #19 (`2a482b3f`), rapport `GLOBAL_REVIEW_MAPS.md` : §6.1 régions voisines (FB-006), §6.2 itinéraire (FB-007), §6.3 à 6.5 espace, réseau, téléchargement automatique désactivé par défaut (FB-008). Propositions en attente de validation, rien d'implémenté.

#### FB-006 · Fonctionnalité · P0 · Cartes des régions voisines

- **Constat** : à la frontière Somme / Pas-de-Calais, la carte de la seule position actuelle ne suffit pas.
- **Existant** : Organic Maps propose le téléchargement de la carte sous la vue (bandeau sur la carte, réglage de téléchargement automatique `Config.isAutodownloadEnabled`). Rien ne propose les régions voisines.
- **Critères d'acceptation**
  - Depuis la position (ou un point choisi), VoltNav liste les régions dont la surface croise un rayon donné, avec la taille de chacune et ce qui est déjà installé.
  - Rayon proposé par défaut (valeur à définir par l'étude) et réglable si l'étude le juge utile.
  - Rien n'est téléchargé sans confirmation explicite.
- **Tests de non-régression** : calcul des régions voisines en test JVM sur des polygones connus (Somme, Pas-de-Calais, Nord, Seine-Maritime, Oise) ; mise à jour d'une carte existante ; suppression d'une carte ; bandeau de téléchargement upstream toujours fonctionnel.

#### FB-007 · Ergonomie · P0 · Cartes manquantes le long d'un itinéraire

- **Existant** : quand le routage échoue faute de cartes, `RoutingErrorDialogFragment` et `RoutingMapsDownloadFragment` proposent déjà de télécharger les cartes manquantes, calculées côté C++ par `AbsentRegionsFinder`. Le besoin est de l'anticiper (dès la préparation de l'itinéraire, et avant de partir) et de le rendre clair.
- **Doublons** : Routing Engine 2.0 (PR #13) pour la préparation d'itinéraire ; Android Auto (PR #7) si la navigation est lancée depuis la voiture.
- **Critères d'acceptation** : à la préparation d'un itinéraire, les cartes manquantes ou périmées sur le trajet sont listées avec la taille totale ; un seul geste pour les télécharger ; le comportement actuel en cas d'échec de routage reste en place.
- **Tests de non-régression** : itinéraire entre deux régions dont une absente ; itinéraire sur régions toutes installées (aucune proposition) ; lancement depuis Android Auto sans carte.

#### FB-008 · Contrainte · P0 · Espace, réseau, pas de téléchargement silencieux

- **Critères d'acceptation**
  - Toute proposition affiche la taille à télécharger et l'espace libre ; refus clair si l'espace manque.
  - Respect d'un réglage « Wi-Fi seulement » ; en données mobiles, confirmation explicite avec la taille.
  - Aucun téléchargement de plusieurs cartes lancé sans action de l'utilisateur, même si le téléchargement automatique est activé.
- **Tests de non-régression** : test JVM de la décision (taille, réseau, réglage, confirmation) ; essai en mode avion, en Wi-Fi, en 4G/5G sur le téléphone.

### Chantier 3 : UX/UI 2.1

L'UI 2.0 (PR #8) est clôturée pour cette version : ces retours ouvrent un nouveau chantier, qui commence par des propositions présentées au Mainteneur (maquettes et parcours), pas par du code.

**Propositions** : PR #20 (brouillon, doc seule), `docs/design/UI_2_1_PROPOSALS.md`, couvre FB-001, FB-012, FB-013 et FB-014. En attente de validation du Mainteneur. Pour FB-013, l'entrée de `DECISIONS.md` qui remplace la décision « logo → À propos » sera ajoutée par la PR du lot 2.1-A si l'option A ou C est retenue.

#### FB-013 · Ergonomie · P1 · Barre de navigation inférieure et bouton À propos

- **Constat** : la barre inférieure n'est pas pratique ; le bouton au logo VoltNav ouvre « À propos », ce qui n'a pas sa place dans la navigation principale.
- **Doublon / conflit** : décision du 16/12/2026 dans `DECISIONS.md` (« bouton logo de la carte vers À propos de VoltNav », UI 2.0). Ce retour la remet en cause : à réviser explicitement dans `DECISIONS.md` lors de la proposition. L'écran À propos existe déjà dans le hub de réglages (UI 2.0 lot 1) : il suffit de le retirer de la barre.
- **Critères d'acceptation** : la navigation principale ne contient que des fonctions de conduite et de recherche ; À propos est atteignable depuis les réglages uniquement ; les attributions (Organic Maps, OpenStreetMap, licences) restent accessibles.

#### FB-012 · Ergonomie · P1 · Signets et parcours trop génériques

- **Doublon** : favoris restylés en deuxième passe de l'UI 2.0 (cartes `BookmarkListRow*`). Le retour montre que ce restylage ne suffit pas : le chantier doit revoir la structure de l'écran, pas seulement ses couleurs.
- **Critères d'acceptation** : proposition validée avant code ; plus de bleu par défaut hérité ; lisible en clair et en sombre ; import/export et parcours enregistrés inchangés.

#### FB-014 · Ergonomie · P1 · Refonte ergonomique globale

- **Demande** : navigation principale, fonctions courantes, commandes flottantes autour de la carte, volets rétractables, favoris / domicile / travail / historique, écrans secondaires cohérents, lisibilité en conduite, utilisation à une main, modes clair et sombre. S'inspirer de Tesla, Waze et Google Maps sans les copier.
- **Doublons** : écrans secondaires restants de l'UI 2.0 (éditeur OSM, horaires, étapes d'itinéraire) ; refonte de la préparation d'itinéraire et du panneau de navigation prévue dans Routing Engine 2.0 ; historique de recherche existant (upstream). Domicile et travail n'existent pas.
- **Critères d'acceptation** : document de propositions (parcours, maquettes clair et sombre, zones atteignables au pouce, tailles de cibles, mode conduite) validé par le Mainteneur avant toute refonte.
- **Tests de non-régression** : captures Robolectric `VoltScreenshots` (clair, sombre, paysage, tablette, police 130 %) avant / après ; `SettingsInteractionTest` ; essais TalkBack.

#### FB-001 · Ergonomie · P1 · Lisibilité des routes

- **Constat** : un testeur préfère Waze pour la lisibilité des routes.
- **Doublons** : direction visuelle Volt (cartes jour/nuit harmonisées, carte nocturne contrastée, libellés de routes plus lisibles la nuit et sur le tracé), compilée et peu vue sur téléphone.
- **À préciser** : jour ou nuit, en navigation ou en consultation, quel type de route ? Une capture du testeur aiderait.
- **Critères d'acceptation** : comparaison avant / après sur les mêmes points (autoroute, nationale, ville, rond-point) en jour et nuit ; validation par le testeur.

### Chantier 4 : Évitement personnalisé (Routing Engine 2.0, PR #13, gelé)

#### FB-003 · FB-015 · Fonctionnalité · P2 · Éviter une ville, une zone, une route

- **Demande** : éviter une ville entière (ex. Paris), une zone dessinée, une route ou un segment ; zones temporaires et permanentes ; alternatives si l'évitement rend le trajet impossible ; explication du surcoût en temps, distance et énergie ; fonctionne aussi pour les véhicules thermiques.
- **Existant** : options d'évitement upstream (péages, autoroutes, ferries, chemins non revêtus) ; profils et pondération de la PR #13 (`volt_weighting`), non fusionnés.
- **Rattachement** : exigence pour la reprise de la PR #13, pas de développement pendant le gel.
- **Critères d'acceptation (à la reprise)** : l'évitement agit comme une pénalité forte et non comme une interdiction absolue tant qu'un trajet est impossible sans lui, avec un message clair ; le surcoût affiché par rapport au trajet sans évitement ; énergie affichée seulement pour un profil électrique, temps et distance pour tous ; zones persistées et supprimables.
- **Tests de non-régression** : benchmark `volt_routing_bench` (Somme / Pas-de-Calais) sans évitement : résultats identiques à la référence ; trajets sans zone définie inchangés.

#### FB-004 · Positif · Plusieurs itinéraires proposés

- **À préserver** : les alternatives d'Organic Maps aujourd'hui, et les trois itinéraires de la PR #13 à la reprise. Test : un trajet Amiens → Arras propose toujours au moins une alternative quand le réseau le permet.

#### FB-018 · Fonctionnalité · P2 · Gabarit du véhicule

- **Demande** : profils de véhicule personnalisables (hauteur, largeur, longueur, poids, remorque, utilitaire, camping-car) pour adapter les itinéraires.
- **À étudier d'abord** : restrictions OpenStreetMap (`maxheight`, `maxwidth`, `maxlength`, `maxweight`, `maxaxleload`, `hgv`, `access`…) et ce que le moteur natif Organic Maps en lit réellement (classificateur, `.mwm`, modèle de véhicule voiture).
- **Règle** : ne jamais garantir qu'un itinéraire convient au gabarit quand les données manquent ; l'écran le dit (« restrictions de gabarit inconnues sur X km »).
- **Doublons** : profils de navigation de la PR #13 (`volt_weighting`) ; profils véhicule électrique (`VehicleProfile`) : un seul profil véhicule doit porter énergie et gabarit.
- **Critères d'acceptation** : étude chiffrée (couverture des étiquettes sur la Somme / le Pas-de-Calais, lecture par le moteur) avant tout code ; si développé, un pont à 3,5 m est évité par un camping-car de 3,6 m et pas par une voiture ; trajets sans gabarit renseigné identiques au moteur actuel.
- **Tests de non-régression** : benchmark `volt_routing_bench` sans gabarit identique à la référence.

#### FB-019 · Ergonomie · P1 · Étapes sans bouleverser l'itinéraire choisi

- **Constat** : ajouter une étape à un trajet déjà choisi recalcule un itinéraire complètement différent.
- **Demande** : préserver autant que possible l'itinéraire sélectionné ; garder préférences et zones à éviter ; respecter l'ordre des étapes ; optimisation globale seulement sur demande ; afficher les écarts (temps, distance, péage, consommation) avant un changement important ; même principe pour l'ajout automatique d'une borne de recharge, sous réserve de faisabilité énergétique ; étudier un mode « Conserver cet itinéraire » qui limite les recalculs non souhaités sans empêcher ceux qui sont nécessaires (fermeture, restriction, sortie d'itinéraire).
- **Doublons** : `DecideSwitch` (hystérésis) et `RouteOption` de la PR #13 ; insertion automatique des arrêts de recharge (phase 3) ; règles anti-détour du trafic (`GLOBAL_REVIEW_PR11.md` §4.3).
- **Critères d'acceptation** : étude de faisabilité dans l'Alpha 2 sans déstabiliser le moteur existant ; si développé, ajouter une étape proche du tracé garde le reste du tracé identique hors du détour ; un changement important n'est appliqué qu'après affichage des écarts ; une fermeture ou une sortie d'itinéraire recalcule toujours.
- **Tests de non-régression** : trajets sans étape identiques ; arrêt de recharge inséré automatiquement toujours atteignable ; ordre des étapes conservé.

### Chantier 5 : Informations routières (Traffic Engine, PR #11, gelé)

#### FB-002 · FB-016 · Fonctionnalité · P2 · Accidents, travaux, ralentissements, fermetures, dangers

- **Existant** : PR #11 (prototype non branché) lit les flux ouverts Bison Futé / DIR (événements, vitesses) et DiaLog. Couverture réelle limitée : réseau DIR non concédé, pas d'autoroutes concédées (A1, A16 sud, A26, A29), pas de vitesse plaçable en Somme / Pas-de-Calais.
- **Rattachement** : exigences pour la reprise de la PR #11, multi-fournisseurs avec données officielles d'abord. Système communautaire : étude de faisabilité seulement, plus tard ; jamais seule source.
- **Critères d'acceptation (à la reprise)** : chaque événement affiche sa source et son âge ; « pas de trafic » distinct de « pas de données » ; aucune fermeture appliquée au routage avant validation de l'appariement sur le graphe réel (verdict de la contre-expertise de la PR #11) ; navigation jamais dépendante d'un serveur.

#### FB-005 · FB-017 · Alertes radars conformes

- **Positif (FB-005)** : un testeur apprécie les alertes radars, travaux et ralentissements. À noter : radars et travaux/ralentissements n'ont pas la même origine (voir ci-dessous) ; vérifier ce que le testeur a réellement vu.
- **Existant** : alertes radars d'Organic Maps (réglage « Radars » des instructions vocales, `prefs_voice_instructions.xml`), issues des données OpenStreetMap. Upstream classe la France parmi les pays où les radars sont « partiellement interdits » (`libs/routing/speed_camera_prohibition.cpp`) et la Suisse, la Turquie et la Macédoine parmi les pays où ils sont retirés des cartes.
- **Fonctionnalité (FB-017)** : alertes conformes aux règles de chaque pays. Le cadre français (zones de danger plutôt que position exacte des radars, interdictions préfectorales ponctuelles) doit être vérifié sur les textes en vigueur avant toute évolution.
- **Critères d'acceptation** : comportement par pays documenté avec sa source juridique ; réglage par défaut conforme en France ; le réglage actuel ne change pas sans décision.
- **Tests de non-régression** : réglage radars conservé après mise à jour ; aucune alerte radar en Suisse.

### Chantier 6 : Trafic prédictif (futur chantier VoltNav Predictive Traffic, Alpha 3)

#### FB-020 · Fonctionnalité · P2 · Trafic à l'heure réelle de passage

- **Constat** : les prévisions de trafic des GPS actuels ne tiennent pas toujours assez compte des conditions de circulation à l'heure où le conducteur passera réellement sur chaque portion du trajet. Exemple : partir à 14 h et traverser Paris vers 17 h, au moment des sorties de bureaux.
- **Demande** : un chantier « VoltNav Predictive Traffic », complémentaire du Traffic Engine et du Routing Engine 2.0. Liste d'étude et contraintes : `ROADMAP.md`, section « Alpha 3 : VoltNav Predictive Traffic ».
- **Existant** : `TrafficOverlay.edgeTraffic(key, nowMs, freeFlowKmh, passageMs)` (PR #11) juge déjà la validité d'un événement à l'heure estimée de passage, mais seulement pour les événements annoncés (travaux, fermetures programmées) : aucune donnée historique de vitesse. Le moteur sépare déjà le coût de sélection (`Purpose::Weight`) et la durée affichée (`Purpose::ETA`) (`ROUTING_ENGINE_REVIEW.md`).
- **Doublons** : trafic branché sur le moteur (étape 3 du Routing Engine 2.0) ; règles anti-détour du trafic (`reviews/GLOBAL_REVIEW_PR11.md` §4.3) ; insertion des arrêts de recharge (phase 3).
- **Rattachement** : inscrit à la roadmap seulement. Pas d'étude de sources ni d'implémentation pendant la stabilisation de l'Alpha 2.
- **Critères d'acceptation (à l'ouverture du chantier)** : aucune donnée inventée (sans historique sur une portion, l'écran le dit et la vitesse du modèle s'applique) ; chaque prévision affiche sa source et une fiabilité ; jamais de détour abusif par de petites routes (mêmes règles que le trafic temps réel) ; un trajet sans historique disponible est identique au moteur actuel.
- **Tests de non-régression** : benchmark `volt_routing_bench` sans trafic prédictif identique à la référence ; trafic temps réel (PR #11) inchangé quand l'historique est absent.

### Chantier 7 : Retours d'essais de l'Alpha 2

Essais réels du Mainteneur le 16/12/2026 sur l'Alpha 2 corrigée (#39). Les causes, corrections proposées et la répartition entre stabilisation de l'Alpha 2 et Alpha 3 sont dans [`reviews/ALPHA2_FIELD_FEEDBACK.md`](reviews/ALPHA2_FIELD_FEEDBACK.md). Règles communes : bugs constatés d'abord ; reproduction sur émulateur avec simulation GPS quand c'est possible ; logique dans `libs/ev` ou le C++ commun (portabilité iOS) ; hors ligne et confidentialité préservés ; aucune estimation présentée comme une mesure ou un prix garanti.

#### FB-024 · Bug · P0 · Recherche lente, résultats seulement après validation

- **Constat** : la recherche est lente et ne semble démarrer qu'après « Rechercher » ou la validation du clavier.
- **Demande** : résultats pendant la saisie, suggestions, mise à jour progressive ; anti-rebond, annulation des anciennes requêtes, traitement asynchrone, classement pertinent, peu de rafraîchissements inutiles ; Places Engine et hors ligne conservés ; mesures avant et après.
- **Existant** : la recherche pendant la saisie existe déjà (`SearchFragment.onTextChanged`, anti-rebond de 200 ms, annulation de la requête précédente). Le symptôme vient donc d'ailleurs (affichage du volet pendant la saisie, ou latence) : à reproduire.
- **Critères d'acceptation** : premiers résultats visibles pendant la saisie en moins de 500 ms après la dernière frappe sur le S26 Ultra (seuil proposé) ; aucun résultat d'une ancienne saisie affiché après une plus récente ; banc de recherche sans recul.
- **Tests de non-régression** : FB-009 (résultats visibles après validation), « St Riquier », « my kebab house » avec les packs Places.

#### FB-027 · Bug · P0 · Recherche vocale

- **Constat** : la recherche de destination à la voix n'a pas fonctionné.
- **Demande** : cause précise (permission, reconnaissance Android, moteur, transmission du texte, erreurs, Android Auto) ; recherche vocale simple, adaptée à la conduite.
- **Critères d'acceptation** : sur le S26 Ultra, dire une destination remplit la recherche et lance les résultats ; message clair si aucun moteur de reconnaissance n'est disponible ; dans Android Auto, la recherche par la voix de la voiture fonctionne.
- **Tests de non-régression** : recherche au clavier inchangée.

#### FB-026 · Ergonomie · P1 · Annonces vocales superflues

- **Constat** : « Sortez du rond-point » alors que la sortie est évidente ou vient d'être annoncée ; répétitions et annonces tardives.
- **Demande** : audit des annonces réellement produites en navigation simulée ; moins de répétitions sans retirer les consignes de sécurité ; niveaux essentiel, normal, détaillé ; voix système et VoltNav Natural.
- **Critères d'acceptation** : sur un parcours simulé de référence, liste des annonces avant / après ; aucune consigne de changement de direction supprimée.

#### FB-025 · Bug · P1 · Zoom automatique saccadé

- **Constat** : le dézoom selon la vitesse est apprécié mais saccadé.
- **Demande** : interpolation, transitions progressives, stabilité quand la vitesse varie, adaptation à l'approche des manœuvres ; ni à-coups ni oscillations.
- **Critères d'acceptation** : sur une trace GPS simulée avec vitesse fluctuante (±10 km/h), le niveau de zoom ne change pas de sens plus d'une fois en 10 s ; zoom avant progressif avant une manœuvre.

#### FB-029 · Bug · P1 · Arrivée à destination

- **Constat et demande** : destination atteinte ou dépassée, arrivée confirmée : arrêter le guidage, les annonces et les recalculs, garder le drapeau sur la carte, revenir en exploration, pouvoir relancer. Gérer le stationnement à proximité, le côté opposé de la route, les routes parallèles et les étapes.
- **Critères d'acceptation** : sur traces simulées (arrêt à 50 m, destination dépassée, route parallèle), le guidage s'arrête une seule fois, sans recalcul en boucle, avec le drapeau conservé ; une étape intermédiaire n'arrête pas le guidage.

#### FB-021 · FB-022 · FB-023 · Fonctionnalités · P2 · Garage, premier lancement, coût du trajet

- **Demande** : profil véhicule par immatriculation (si une solution pertinente existe) ou par marque, modèle, année et motorisation ; architecture commune électrique, thermique, hybride ; import de l'autonomie WLTP, de la capacité de batterie, des consommations, du gabarit ; provenance distinguée (constructeur, estimée, personnalisée, mesure OBD2) ; catalogues ouverts et licences étudiés, aucun fournisseur payant sans validation. Configuration proposée au premier lancement, facultative, l'app restant utilisable sans véhicule. Coût estimé du trajet (électrique avec recharge domestique et publique, thermique, hybride, péages si disponibles), visible pour les trajets de plus d'une heure, tarifs personnalisables, jamais présenté comme un prix garanti.
- **Existant** : profils e-208 et Kona (OBD2), saisie du niveau de batterie, gabarit du véhicule (#38), estimation de batterie à l'arrivée.
- **Rattachement** : nouvelles fonctions, étude seulement pendant la stabilisation ; développement en Alpha 3 après décision.

#### FB-028 · Fonctionnalité · P2 · Sorties d'autoroute

- **Demande** : vue moderne des embranchements (numéro de sortie, destinations, direction, nombre de voies, voies recommandées), sur téléphone et Android Auto ; ne jamais inventer les voies.
- **Existant** : le moteur d'Organic Maps lit déjà `junction:ref`, `destination`, `destination:ref` et les voies (`turn:lanes`) d'OpenStreetMap, affichées en partie sur le téléphone.
- **Rattachement** : audit des données pendant la stabilisation ; interface en Alpha 3.

## Tests de non-régression communs à toute correction

À rejouer avant de proposer une PR issue de ce registre, pour préserver l'alpha :

- Contrôles rapides : `cd android && ./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck`.
- Parcours du protocole `ROAD_TEST_17DEC.md` touchés par la modification (démarrage, recherche, itinéraire avec arrêt de recharge, navigation, Android Auto si concerné).
- Captures `VoltScreenshots` avant / après pour tout changement d'interface.
- APK de validation seulement quand du code natif ou de build change, ou pour une PR prête à être relue (règles CI).

## Journal

| Date | Événement |
|---|---|
| 29/12/2026 | Deux pertes du niveau de batterie sans OBD2 (PR 396) et un plantage des réglages, déjà corrigé dans la 6.2. Voir `CAHIER_DES_CHARGES_6.2.md` §4 et §5. |
| 28/12/2026 | États du tableau relus dans le code de la candidate 6.2 : la preuve citée est un test ou une PR. Aucun retour n'est déclaré vérifié sur téléphone. |
| 16/12/2026 | Lot 4 : FB-021 à FB-029, retours d'essais réels de l'Alpha 2 (chantier 7) ; diagnostic dans `reviews/ALPHA2_FIELD_FEEDBACK.md`. |
| 16/12/2026 | Lot 3 : FB-020 (trafic à l'heure réelle de passage), futur chantier VoltNav Predictive Traffic inscrit à la roadmap (Alpha 3), rattaché au Routing Engine 2.0 et au Traffic Engine. |
| 16/12/2026 | Lot 2 : FB-018 (gabarit du véhicule) et FB-019 (étapes sans bouleverser l'itinéraire), rattachés au Routing Engine 2.0 ; registre tenu par le fil d'intégration Alpha 2. |
| 16/12/2026 | FB-010 / FB-011 : chantier VoltNav Places Engine ouvert (Alpha 2, étude d'abord). |
| 16/12/2026 | FB-010 : même établissement que « Le Royal Kébab » (même téléphone), nom OSM à corriger. |
| 16/12/2026 | FB-009 corrigé (PR #21, non vérifié sur téléphone) ; FB-010 : donnée OSM absente, nom probablement changé ; FB-011 : propositions (PR #21). |
| 16/12/2026 | FB-001, FB-012 à FB-014 : propositions UX 2.1 livrées (PR #20), en attente de validation. |
| 16/12/2026 | FB-006 à FB-008 : étude livrée (PR #19), bloquée par la licence des données Organic Maps. |
| 16/12/2026 | Création du registre : 17 retours (lot 1, trois sources). Causes : FB-009 identifiée dans le code (comportement upstream) ; FB-010 à diagnostiquer. |
