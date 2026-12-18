# Plan de l'Alpha 2

Décision du 16/12/2026 : plus de versions intermédiaires (1.1, 1.2, 2, 3). Une seule **Alpha 2** regroupe les chantiers déjà développés ou avancés, les retours utilisateurs (`USER_FEEDBACK.md`, FB-001 à FB-017) et les corrections issues des essais physiques. Ce plan s'appuie sur les audits existants : il ne les refait pas, il dit lesquels restent valables et ce qui doit être revérifié.

Rien de ce plan n'autorise une dépense, un déploiement externe ou une diffusion publique : chacun reste soumis à l'accord du Mainteneur.

## 1. Références et branches

| Élément | Valeur |
|---|---|
| **Alpha 1** (référence stable, retour arrière) | `main` à `ad48bc9f` (PR #15), APK `VoltNav-26121699-google-debug-ad48bc9f.apk` (fiche `releases/alpha-17dec.md`). Pré-release précédente : `v0.1.0-alpha.1` (`3dff4b98`) |
| Copie figée de l'Alpha 1 | branche `release/alpha-1` à `ad48bc9f` ; tag `alpha-1` à poser depuis le PC (les tags ne se créent pas depuis le cloud) |
| **Branche d'intégration** | `integration/alpha-2`, partie de `ad48bc9f` |
| Livraison finale | une PR `integration/alpha-2` → `main`, puis pré-release `v0.2.0-alpha.1` (tag et release depuis le PC) |

Règles :

- `main` ne bouge plus jusqu'à la livraison de l'Alpha 2, sauf correctif de sécurité urgent sur l'Alpha 1 (alors : PR dédiée vers `main`, puis `main` fusionné dans `integration/alpha-2`).
- Chaque chantier garde sa branche et sa PR, **rebasée de cible** vers `integration/alpha-2` (on change la base de la PR, pas l'historique). On fusionne `integration/alpha-2` dans la branche du chantier pour la mettre à jour ; jamais de rebase ni de force-push sur une branche partagée.
- Fusion dans `integration/alpha-2` en `--no-ff`, une PR à la fois, après le contrôle « Ready to merge » vert (§5).
- Retour arrière : l'APK Alpha 1 est conservé. Android refuse d'installer une version plus ancienne par-dessus une plus récente : pour revenir en arrière, `adb install -r -d` (APK debug) ou désinstaller puis réinstaller (perte des réglages et cartes). Les deux APK ont le même certificat.

## 2. Chantiers de l'Alpha 2

Priorités : **P0** à faire d'abord, bloque d'autres lots · **P1** contenu central de l'Alpha 2 · **P2** dans l'Alpha 2 si prêt, sinon reporté sans bloquer la livraison.
Natif = demande une compilation C++ (APK complet). Kotlin = contrôles rapides suffisent pendant le développement.

| Lot | Chantier | Existant réutilisé | Retours | Prio | Natif | Dépend de |
|---|---|---|---|---|---|---|
| A2-0 | Socle : branche d'intégration, CI optimisée, registre des retours | PR #17 (CI, verte), PR #18 (registre), ce plan | — | P0 | non | — |
| A2-1 | Corrections issues des essais physiques : OBD2, Android Auto, navigation | Protocoles `ROAD_TEST_17DEC.md`, `OBD2_FIRST_TEST.md`, `OBD2_TEST_PROTOCOL.md`, `ANDROID_AUTO.md` | FB-018 et suivants (à créer après les essais) | P0 | selon le défaut | essais du 17/12 |
| A2-2 | Bugs de recherche | Diagnostic du fil Recherche (`GLOBAL_REVIEW_SEARCH.md` à venir) ; cause de FB-009 déjà trouvée | FB-009, FB-010 | P0 | non | A2-0 |
| A2-3 | Radars conformes (correctif immédiat) | Étude `pr11-infos-routieres.md` §2-§4 (PR #11) | FB-017, FB-005 | P0 | (a) non, (b) oui | décision du Mainteneur |
| A2-4 | Identité VoltNav complète, mentions légales des cartes | PR #16 (CI verte), `GLOBAL_REVIEW_BRANDING.md`, `GLOBAL_REVIEW_MAPS.md` §2 | FB-013 (À propos) | P1 | non | A2-0, décision licence |
| A2-5 | Cartes hors ligne intelligentes | Étude PR #19 (`GLOBAL_REVIEW_MAPS.md`, lots M1 à M5) | FB-006, FB-007, FB-008 | P0 (M1-M3), P1 (M4-M5) | M1 non ; JNI ensuite | décision licence ; A2-7 pour FB-007 |
| A2-6 | Refonte UX/UI 2.1 : navigation principale, Mes lieux, guidage | Propositions PR #20 (`UI_2_1_PROPOSALS.md`, lots 2.1-A à E) | FB-001, FB-012, FB-013, FB-014 | P1 | non (E : styles) | choix A/B/C ; A2-2 avant le lot A ; A2-7 avant le lot D |
| A2-7 | Routing Engine 2.0 | PR #13 (`ROUTING_ENGINE_REVIEW.md` §9-§10, benchmark) | FB-004 (à préserver), FB-018 (gabarit, étude), FB-019 (étapes, étude) | P1 | **oui** | A2-0 |
| A2-8 | Évitement personnalisé (villes, routes, zones) | Étude PR #13 §11 (étapes E1 à E6) | FB-003, FB-015 | P1 (E1, E3, E5), P2 (E2, E4) | **oui** | A2-7 ; A2-6 pour E6 |
| A2-9 | Traffic Engine : informations routières | PR #11 (`GLOBAL_REVIEW_PR11.md`, sources, relais) | FB-002, FB-016 | P1 (affichage), P2 (influence sur l'itinéraire) | non (affichage) | A2-0 ; A2-7 pour l'influence |
| A2-10 | VoltNav Natural | PR #14 (`GLOBAL_REVIEW_NATURAL.md`), poids int8 prêts | — | P2 | non (ORT en AAR) | A2-0 |
| A2-11 | Modernisation et pertinence de la recherche (commerces introuvables, classement) | `GLOBAL_REVIEW_SEARCH.md` §2-§3 (PR #21) : P1 requêtes de référence, P2 « Lieu introuvable ? », P3 moteur, P4 en ligne (validation) | FB-010, FB-011 | P1 (P1, P2), P2 (P3, P4) | P3 oui | A2-2 |
| A2-14 | VoltNav Places Engine : packs régionaux de commerces et points d'intérêt (coordination) | fil « Construire VoltNav Places Engine » ; s'appuie sur A2-5 (régions) et A2-11 (recherche) | FB-010, FB-011 | P2 | à définir | A2-5, A2-11 |
| A2-12 | Optimisation CI (suite) | PR #17, `docs/volt/CI.md` | — | P0 (#17), P1 (suite) | non | — |
| A2-13 | Stabilisation et livraison | `ROAD_TEST_CHECKLIST.md`, `INTEGRATION_17DEC.md` | tous | P0 en fin | oui (APK final) | tous les lots retenus |

Le **trafic communautaire** n'est pas un lot de développement : il reste une étude de faisabilité (`pr11-infos-routieres.md` §3 P4). Rien n'est codé hormis, éventuellement, l'emplacement d'un fournisseur « communauté » de priorité inférieure aux sources officielles.

## 3. Dépendances, conflits et ordre d'intégration

### 3.1 Conflits mesurés (16/12/2026)

Fusion d'essai de chaque PR ouverte sur `ad48bc9f` :

| PR | Base | Retard sur `main` | Résultat |
|---|---|---|---|
| #16 branding, #17 CI, #18 registre, #19 cartes, #20 UX | `ad48bc9f` | 0 | fusion sans conflit |
| #11 trafic | `3dff4b98` | 119 commits | fusion sans conflit, **mais jamais compilée avec l'Alpha 1** |
| #13 routage | `3dff4b98` | 119 commits | conflit sur `docs/volt/ARCHITECTURE.md` seulement ; jamais compilée avec l'Alpha 1 |
| #14 Natural | `9036339e` (PR #6, déjà dans `main`) | 98 commits | fusion sans conflit ; jamais compilée avec l'Alpha 1 |

Conséquence : avant leur intégration, #11, #13 et #14 reçoivent `integration/alpha-2` par fusion dans leur branche, puis une CI complète (APK). Leurs audits restent valables sur leur contenu ; seule la compatibilité avec l'Alpha 1 est à revérifier, sans nouvel audit.

### 3.2 Points de contact entre chantiers

| Zone | Chantiers | Règle |
|---|---|---|
| `docs/volt/ROADMAP.md`, `ARCHITECTURE.md`, `DECISIONS.md` | tous | conflits de documentation, résolus à chaque intégration par le fil d'intégration |
| `RouteOption` (`fr.hexoria.volt.ev.routing`) | A2-7, A2-8, A2-9, A2-6 lot D, Android Auto | A2-7 le fusionne d'abord ; `TrafficInfo` (A2-9) et surcoût d'évitement (A2-8) s'y ajoutent ensuite |
| `libs/routing` (C++) | A2-7, A2-8, A2-3 (b) | une seule série de compilations natives par vague (§3.3) |
| Volet de recherche (`SearchFragment*`) | A2-2, A2-6 lot A, A2-11 | A2-2 d'abord ; le lot A part de la version corrigée |
| Écran de préparation d'itinéraire | A2-5 (FB-007), A2-6 lot D, A2-7 étape 6, A2-8 E6 | A2-7 fournit les données, A2-6 dessine l'écran une seule fois pour tous |
| Ressources Android (`android/app/src/main/res`, icônes) | A2-4, A2-6 | A2-4 fusionné tôt pour que l'UX parte de l'identité finale |
| Workflow CI | A2-0/A2-12 | seul le fil CI modifie `volt-android.yaml`, jamais pendant un build en cours |
| Paquet `libs/ev` | A2-7 (`ev/routing`), A2-9 (`ev/traffic`), A2-10 (voix), OBD2 | paquets distincts : pas de conflit attendu |

### 3.3 Vagues d'intégration

Les lots indépendants se développent en parallèle ; l'ordre ci-dessous est celui de leur **entrée** dans `integration/alpha-2`.

| Vague | Contenu | Pourquoi d'abord | Fin de vague |
|---|---|---|---|
| **0, socle** (dès validation du plan) | A2-0 : #17 (avec déclencheurs sur `integration/**`), #18, ce plan ; puis A2-4 (#16) | sans #17 adaptée, une PR vers `integration/alpha-2` n'a **aucune CI** (le workflow actuel ne se déclenche que vers `main`) | CI rapide verte sur la branche |
| **1, correctifs** (après les essais du 17/12) | A2-1 corrections des essais, A2-2 bugs de recherche, A2-3 (a) radars, A2-5 M1-M3 (planificateur Kotlin + écran « autour de vous », sans automatisation) | bugs P0 et risque juridique ; tout en Kotlin | **APK complet + essai téléphone** = première alpha 2 de test interne |
| **2, moteurs** | A2-7 (#13 mise à jour, profils derrière interrupteur, repli `fast`), A2-9 affichage des événements (#11), A2-10 (#14, interrupteur éteint), A2-6 lots A à C | gros chantiers prêts, indépendants entre eux | APK complet, benchmark de routage rejoué, essai téléphone |
| **3, fonctions croisées** | A2-8 E1, E3, E5 puis E6 ; A2-5 FB-007 (cartes le long de l'itinéraire) ; A2-6 lot D (guidage, préparation d'itinéraire) ; A2-9 influence sur l'itinéraire **si** les critères du §4 sont atteints ; A2-3 (b) zones de danger | dépendent de `RouteOption` et de l'écran de préparation | APK complet, essai routier |
| **4, livraison** | A2-13 : gel, corrections seulement, essais physiques complets, PR vers `main` | | critères du §5 |

Les lots P2 non prêts à la vague 3 (A2-8 E2/E4, A2-11 P3/P4, A2-10 si les mesures sur S26 déçoivent) sortent de l'Alpha 2 sans la bloquer.

### 3.4 Coordination recherche, cartes et interface (#21, #19, #20)

Arbitrage du fil d'intégration, 16/12/2026 :

| Fichiers ou écrans | Propriétaire | Les autres |
|---|---|---|
| `SearchFragment*`, `SearchToolbarController`, liste et état vide des résultats | **#21** (A2-2, puis A2-11) | #20 attend que #21 soit dans `integration/alpha-2`, puis fusionne la branche d'intégration avant de déplacer la recherche dans le volet (lot A) |
| Volet unique, menu Plus, raccourcis Domicile / Travail / Récents, « Mes lieux », points d'entrée de la carte | **#20** (A2-6) | #19 et #21 n'ajoutent aucun bouton à la carte ni au volet : ils exposent un écran ou une action, #20 place l'entrée |
| Écran « Cartes utiles autour de vous », planificateur, JNI des régions, réglage du téléchargement automatique | **#19** (A2-5) | #20 réserve l'entrée dans Plus et dans Réglages > Cartes ; #21 renvoie vers cet écran dans « Lieu introuvable ? » (cartes voisines absentes) |
| Dialogue des cartes manquantes (`RoutingMapsDownloadFragment`), écran de préparation d'itinéraire | #19 pour le dialogue (M4), #20 lot D pour l'écran (vague 3) | pas de modification croisée avant la vague 3 |
| `docs/volt/ARCHITECTURE.md`, `ROADMAP.md`, `DECISIONS.md` | chaque PR ajoute ses lignes | conflits résolus par le fil d'intégration |

Ordre d'entrée : #21 (FB-009), puis #20 lot A, puis #19 M5 + M1 (Kotlin pur), puis #19 M2 (seule compilation native de la vague) avec M3, puis #20 lots B et C. Le correctif FB-009 ne clôt pas le chantier recherche : FB-010 (cause établie : donnée absente d'OpenStreetMap) et la pertinence des résultats (FB-011 : jeu de requêtes de référence, « Lieu introuvable ? », puis réglages du moteur) restent dans l'Alpha 2.

## 4. Critères d'acceptation par chantier

Les critères détaillés des retours sont dans `USER_FEEDBACK.md` ; ceux des chantiers techniques dans leurs rapports. Ce tableau résume ce qui conditionne l'entrée dans `integration/alpha-2`.

| Lot | Critères d'entrée | Interrupteur / repli |
|---|---|---|
| A2-1 | chaque défaut des essais a un identifiant FB, une cause et un test ; aucun niveau de confiance OBD2 relevé sans les exports des essais (3 niveaux de SoC pour `VEHICLE_VALIDATED`) | « Utiliser l'OBD2 » ; saisie manuelle |
| A2-2 | FB-009 et FB-010 selon le registre ; liste de requêtes de référence (Amiens, Abbeville, adresse de Crécy-en-Ponthieu, borne IRVE, nom commercial, requête sans accent) rejouée ; recherche en mode avion | « Voir sur la carte » garde l'ancien comportement |
| A2-3 | en France aucune annonce au point exact ; en Allemagne et Suisse aucune alerte, même en mode « Toujours » ; tests JVM par pays ; limite de vitesse inchangée | mode radars existant |
| A2-4 | `GLOBAL_REVIEW_BRANDING.md` vert ; mention « Map data © OpenStreetMap and Organic Maps » sur la carte, dans À propos et le menu ; À propos retiré de la navigation principale ; plus de lien de support vers Organic Maps | — |
| A2-5 | aucun téléchargement de plusieurs cartes sans geste de l'utilisateur ; taille et espace libre affichés ; Wi-Fi seulement respecté ; téléchargement automatique upstream éteint par défaut ; tests JVM sur Somme, Pas-de-Calais, Nord, Seine-Maritime, Oise | réglage d'origine Organic Maps |
| A2-6 | option validée par le Mainteneur avant code ; captures `VoltScreenshots` avant/après (clair, sombre, paysage, tablette, police 130 %) ; `SettingsInteractionTest` ; cibles ≥ 48 dp ; commandes de conduite à portée du pouce | lot par lot, chaque lot réversible |
| A2-7 | profil `fast` identique à l'Alpha 1 (benchmark) ; seuils proposés, à valider : Intelligent ≤ +3 % de durée sur le benchmark Somme/Pas-de-Calais (mesuré +0,9 %), temps de calcul ≤ +15 % (mesuré +7 %) ; défauts connus (Économique Arras→Calais, 2e route sans péage) corrigés ou profils cachés | réglage de profil, `fast` par défaut tant que non validé sur route |
| A2-8 | fonctionne quel que soit le type d'énergie (thermique compris) ; trajet impossible → repli expliqué ; surcoût durée/distance (énergie si électrique) affiché ; départ ou arrivée dans la zone gérés | évitements désactivables un par un |
| A2-9 | événements seulement sur la route et devant ; source, heure et âge toujours affichés ; « trafic inconnu » ≠ « fluide » ; tests JVM des filtres | affichage désactivable |
| A2-9 (influence) | le trafic ne modifie un itinéraire que si : appariement HIGH validé sur graphe réel (NO GO actuel levé), donnée de moins de 15 min pour les vitesses (seuil proposé), couverture de l'itinéraire mesurée et affichée ; règles anti-détour de `GLOBAL_REVIEW_PR11.md` §4.3 | interrupteur expérimental **éteint par défaut** |
| A2-10 | poids d'ORT mesuré dans l'APK ; premier son et RTF mesurés sur le S26 Ultra ; repli voix système à chaque erreur | interrupteur éteint par défaut |
| A2-11 | rapport chiffré sur la liste de référence avant tout code ; hors ligne reste le défaut ; aucun service en ligne sans validation | — |

### 4.1 Contrainte de portabilité (iOS et CarPlay à terme), décidée le 16/12/2026

Aucun chantier iOS dans l'Alpha 2, mais chaque PR intégrée respecte ces règles (critère d'entrée commun) :

- Logique métier (calculs, décisions, formats, filtres) dans `android/libs/ev` en Kotlin pur sans dépendance Android, ou en C++ dans `libs/` ; l'app Android ne garde que l'interface, le Bluetooth, les services système et le branchement.
- Formats communs et documentés pour les cartes, les packs Places, le trafic, les profils véhicules et les modèles vocaux (aucun format lisible seulement par du code Android).
- Toute modification C++ reste compilable pour iOS : pas d'API Android ni de JNI hors des fichiers `*_android.cpp` ou `android/sdk`, conditions CMake respectées.
- Le fil d'intégration signale toute logique métier ajoutée dans du code Android sans raison ; l'étude de portabilité (fil dédié) établit la matrice et la piste d'une CI iOS.
- Aucune dépense ni inscription Apple Developer sans validation.

## 5. Règles CI

Elles complètent `docs/volt/CI.md` (PR #17) sans réduire aucune exigence.

- **Pendant le développement** : contrôles rapides (tests `libs/ev`, ktlint, detekt, tests Robolectric) ; pas d'APK pour un changement Kotlin/XML d'une PR brouillon ; rien du tout pour une PR de documentation.
- **APK natif** seulement quand des fichiers C++ ou de build changent, quand une PR passe en « prête », ou à la demande.
- **Avant chaque intégration importante** (fin de vague, ou toute PR qui touche `libs/` ou le build) : PR non brouillon, contrôle « Ready to merge » vert, APK compilé sur le commit exact fusionné.
- **Avant la livraison** : CI complète sur la tête de `integration/alpha-2`, APK final nommé d'après le commit, puis seulement la PR vers `main`.
- Regrouper les changements natifs d'une même vague pour éviter des compilations redondantes.

**Économie des ressources GitHub Actions (décision du 16/12/2026), pour tous les fils :**

- Une PR reste en **brouillon** pendant tout son développement ; elle passe « prête » une seule fois, quand elle est complète (c'est ce passage qui lance l'APK).
- **Regrouper** les commits cohérents en local et pousser une fois ; pas de poussée par petite retouche.
- **Pas de `workflow_dispatch` redondant** : jamais pour un commit qui a déjà un APK réussi ou en cours (le workflow le refuse sans `force`), et pas pour relancer un brouillon.
- Une seule relance d'un job en échec, et seulement après avoir lu le journal.
- Le fil d'intégration fusionne **par vagues cohérentes** : plusieurs PR vertes dans une seule poussée sur `integration/alpha-2`, une seule CI complète ; les commits de documentation attendent la poussée de code suivante.
- À l'étude (fil CI) : ne rien construire pour une poussée exclusivement documentaire sur `integration/**`.
- Aucune de ces règles ne réduit les exigences avant fusion : « Ready to merge » vert, APK sur le commit fusionné pour toute intégration importante et avant la livraison.

## 6. Décisions attendues du Mainteneur

La liste à jour des points à valider est dans `ROADMAP.md` (section Alpha 2, V1 à V9). Le tableau ci-dessous garde l'état du 16/12 au matin.

| Décision | Bloque | Recommandation |
|---|---|---|
| Licence et serveurs des cartes Organic Maps | A2-4 (texte des mentions), téléchargement automatique de A2-5, toute diffusion publique | mentions tout de suite ; demande d'autorisation envoyée par le Mainteneur (`GLOBAL_REVIEW_MAPS.md` §2) |
| Radars (a) dans l'Alpha 1 ou seulement dans l'Alpha 2 | A2-3 | correctif (a) dans la vague 1 ; la question de l'Alpha 1 reste ouverte |
| ~~Option UX A / B / C, recherche en haut ou en bas, nom « Mes lieux »~~ | A2-6 | **décidé le 16/12** (§6.1) |
| Publication des poids Natural (release `voltnav-natural-fr6-1` du dépôt) | A2-10 | depuis le PC, quand A2-10 entre en vague 2 |
| Fin du gel de #11, #13, #14 | vague 2 | levé par ce plan, sous réserve de validation |

### 6.1 Décisions prises le 16/12/2026

**UX 2.1 (A2-6) : option A validée.**

- Volet unique rétractable sur plusieurs niveaux ; la barre de navigation inférieure permanente disparaît.
- Recherche en bas, dans le volet.
- Accès rapide dans le volet : domicile, travail, favoris, destinations récentes.
- « Signets et parcours » devient « Mes lieux ».
- À propos seulement dans les réglages, plus aucun bouton principal (révise la décision UI 2.0 « bouton logo de la carte vers À propos »).
- Interface centrée sur la carte, moderne, avec une identité VoltNav propre.
- Quatre états clairement distincts : **exploration**, **recherche**, **préparation d'itinéraire**, **navigation active**. Critère d'acceptation ajouté : chaque état a sa disposition et ses commandes propres, et les captures `VoltScreenshots` couvrent les quatre en clair et en sombre.

**Cartes hors ligne (A2-5)**

- Rayon par défaut 25 km autour de la position, réglable à 50 ou 100 km.
- Taille affichée et confirmation avant tout téléchargement.
- Téléchargement automatique **désactivé par défaut**, et soumis à la résolution de la question des serveurs cartographiques Organic Maps.

**Cartes hors ligne, compléments du 16/12 (intégration de #19 validée)**

- Proposition des cartes environnantes dès le premier démarrage (une seule proposition, avec taille et confirmation).
- Détection et téléchargement des cartes manquantes le long d'un itinéraire (M4, vague 3), avec la même confirmation.
- Plafonds 10 régions et 1 Go : dépassables par une confirmation explicite supplémentaire (ex. long trajet de vacances) ; marge d'espace libre et préférences réseau (Wi-Fi seulement, confirmation en données mobiles) toujours appliquées, sans exception.
- Accès à la fonction placé par #20 (Plus, Réglages > Cartes, premier démarrage).
- Coordination future avec VoltNav Places Engine (A2-14) : les packs régionaux de commerces et points d'intérêt suivront le même découpage par région et les mêmes protections.
- Infrastructure et droits d'utilisation des cartes Organic Maps : à résoudre avant toute automatisation à grande échelle ou diffusion publique.

**Recherche (A2-2)**

- FB-009 est corrigé même s'il s'agit d'un comportement hérité d'Organic Maps : après validation au clavier, le volet reste ouvert et les résultats restent visibles.

## 7. Ce qui n'est pas refait

Ces audits restent valables ; seuls les points listés sont à revérifier.

| Document | À revérifier |
|---|---|
| `GLOBAL_REVIEW_REPORT.md`, `GLOBAL_INTEGRATION_REVIEW.md` | rien (Alpha 1) |
| `reviews/GLOBAL_REVIEW_PR6.md` à `PR9.md`, `GLOBAL_REVIEW_NOTIFICATIONS.md` | seulement si les essais révèlent un défaut |
| `ROUTING_ENGINE_REVIEW.md`, `GLOBAL_REVIEW_ROUTING.md` (PR #13) | compilation et benchmark après mise à jour sur l'Alpha 1 |
| `GLOBAL_REVIEW_PR11.md` et dossiers `pr11-*` | compilation après mise à jour ; NO GO de l'appariement maintenu |
| `GLOBAL_REVIEW_NATURAL.md` (PR #14) | compilation après mise à jour, mesures sur téléphone |
| `GLOBAL_REVIEW_BRANDING.md` (PR #16), `GLOBAL_REVIEW_MAPS.md` (PR #19), `UI_2_1_PROPOSALS.md` (PR #20) | rien |
