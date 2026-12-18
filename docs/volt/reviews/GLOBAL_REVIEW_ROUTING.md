# Revue Routing Engine 2.0 : moteur d'itinéraires

**Branche** `claude/project-thread-v3b370` · **PR** https://github.com/GuillaumeDavid23/volt/pull/13 (brouillon) · **Version auditée** `fc26ab77` (code ; `6b3e4410` ajoute le rapport, ce fichier ne contient que de la documentation) · base `main` 3dff4b98 · ne pas fusionner sans accord de Guillaume.

Rapport complet : [`docs/volt/ROUTING_ENGINE_REVIEW.md`](../ROUTING_ENGINE_REVIEW.md) (audit du moteur C++, comparaison Valhalla / OSRM / GraphHopper / BRouter, architecture, profils, benchmark, licences, étapes). Résultats bruts : [`tools/volt/routing_bench/results-2026-12-16/`](../../../tools/volt/routing_bench/results-2026-12-16/).

### État par niveau de preuve

| Élément | Implémenté | Compilé | Testé auto | Benchmark | Téléphone | Android Auto | Véhicule |
|---|---|---|---|---|---|---|---|
| Profils Rapide / Intelligent / Économique / Confort (coût de sélection seulement) | oui | oui (Linux) | oui | oui | non | non | non |
| Choix des 3 itinéraires, recouvrement | oui | oui | oui | oui (hors app) | non | non | non |
| Hystérésis de recalcul | oui | oui | oui | non | non | non | non |
| Distance jusqu'aux étapes le long du trajet | oui (C++) | oui | oui | non | non (JNI à faire) | non | non |
| `RouteOption` (Kotlin) | oui | oui | oui | non | non | non | non |

Vérifié dans l'environnement cloud : `routing_tests` (426 tests, dont 16 nouveaux) vert sur cette branche et sur la référence upstream ; `./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck` vert (82 tests JVM, 6 nouveaux). Compilation Android native arm64-v8a : verte en CI sur `b0479d27` (job 153299051530, `liborganicmaps.so` lié, `assembleGoogleDebug` réussi). Aucune CI verte ne vaut validation sur route ; aucun essai téléphone.

### Résultats mesurés (21 trajets Somme / Pas-de-Calais / Lille, cartes OM 261110, sans trafic)

- Rapide = upstream à l'identique sur les 38 calculs (routes principales et alternatives).
- Intelligent : durée +0,9 %, distance −4 %, petites routes −38 %, énergie estimée (modèle e-208) −7,5 %, temps de calcul +7 %.
- Piéton et vélo : identiques.
- Défauts trouvés : Économique accepte +29 min pour 15 kWh (Arras → Calais sans péage) ; l'alternative upstream ne donne une deuxième route sans péage vraiment différente que dans 2 trajets sur 17.

### Décisions d'architecture

Garder et étendre le moteur Organic Maps ; séparer coût de sélection, ETA et énergie ; facteurs ≥ 1 pour l'admissibilité ; choix des routes et hystérésis en fonctions pures ; contrats avec le trafic (PR #11) et la télémétrie (PR #9) décrits au §5.5 du rapport.

### Prochaines étapes

Voir §9 du rapport : réglage des profils et écran de choix, vraie deuxième route sans péage (méthode de pénalité), trafic, recherche périodique d'une meilleure route, énergie apprise par véhicule, nouvel écran de préparation d'itinéraire.

### Clôture de phase (16/12, gel fonctionnel)

Rapport §10 : compilation ARM64 confirmée, aucune erreur à corriger ; moteur historique conservé à l'identique en profil Rapide (repli : réglage `fast`, ou `kDefaultProfile = Fast` en une ligne, ou ne pas fusionner) ; tableau opérationnel / modèle / non branché / en attente de fournisseurs (trafic absent du calcul) ; vérifications péage / sans péage / énergie / petites routes ; protocole de comparaison en 4 temps (benchmark hors ligne, téléphone à l'arrêt, route, restitution). Documentation seulement, aucun code modifié.

### Évitement personnalisé (étude, 16/12, rien développé)

Rapport §11. Aujourd'hui, le moteur sait seulement exclure des types de route (péage, autoroute, ferry, chemin). Il n'a aucun évitement géographique.

Proposition : un objet unique `AvoidArea` (ville via le contour hors ligne de la carte du monde, cercle ou polygone dessiné, route via `EdgeKey`). Il a deux modes, « interdit » ou « à éviter si possible », et une durée : ce trajet, une date de fin, ou permanente. Il est appliqué là où le moteur applique déjà ses exclusions. Il fonctionne aussi pour les thermiques.

Points délicats :
- les trajets > 300 km, dont les poids sont précalculés (risque principal, à mesurer) ;
- un départ ou une arrivée dans la zone ;
- les trajets devenus impossibles (repli expliqué, jamais un simple échec) ;
- le recalage des routes évitées après une mise à jour des cartes.

Découpage en 6 étapes (E1 moteur → E6 écrans), avec critères d'acceptation. Le premier est « sans évitement, routes identiques à aujourd'hui ».

### Préparation Alpha 2 (16/12)

Rapport §12. La PR #13 est re-ciblée vers `integration/alpha-2` et à jour par fusion (seul conflit : ARCHITECTURE.md).

Prérequis d'entrée remplis :
- profil Rapide par défaut, identique à l'Alpha 1 sur les 57 routes du benchmark rejoué ;
- interrupteur « Moteur d'itinéraires expérimental », éteint par défaut ;
- Économique corrigé : 90 s/kWh, pire écart +13 %.

Évitement E1 :
- zones en cercle ou en polygone, « interdit » ou « à éviter si possible », appliquées au coût de sélection seulement ;
- départ ou arrivée dans une zone gérés ;
- pas encore branché dans l'app ;
- benchmark : 0 km dans la zone interdite quand un contournement existe, routes identiques quand la zone n'est pas traversée.

Tests : `routing_tests` 430 tests verts ; contrôles Kotlin du module ev et de l'app verts. APK : voir la CI de la PR.

### Gabarit, étapes, « Conserver cet itinéraire » (étude, 16/12, rien codé)

Rapport §13 (FB-018, FB-019).

**Gabarit.** Les cartes Organic Maps ne contiennent aucune restriction de hauteur, largeur, longueur, poids ni de poids lourd. Seuls les accès voiture y sont. Le moteur ne peut donc rien garantir aujourd'hui. Proposition :
- un profil véhicule unique (`VehicleProfile`), avec des valeurs inconnues permises ;
- un paquet hors ligne de restrictions extrait d'OSM, sous ODbL ;
- d'abord un simple avertissement ;
- puis l'évitement via les zones E1, une fois l'appariement au graphe partagé avec le trafic.

**Étapes.** Aujourd'hui, une nouvelle étape est placée à vol d'oiseau, puis tout est recalculé. Proposition :
- placer l'étape le long de l'itinéraire et respecter l'ordre ;
- optimiser seulement sur demande ;
- montrer les écarts (`RouteOption`) avant un changement important, y compris pour les bornes ajoutées.

**« Conserver cet itinéraire ».** Un indicateur dans `DecideSwitch`. Seuls une fermeture confirmée, un gabarit dépassé ou une sortie d'itinéraire font recalculer.

### Alpha 2 livrée dans l'app (16/12, §15)

Derrière l'interrupteur expérimental (éteint = Alpha 1) :
- l'ajout d'étape garde le trajet ; une boîte montre les écarts et permet de retirer l'étape ;
- zones à éviter gérées dans Réglages > Navigation ;
- gabarit expérimental, qui répond toujours « pas de données », car aucune restriction n'existe dans les cartes.

Rien n'est essayé sur téléphone ni sur route. Les restrictions réelles, les polygones et la ville, le mode leaps et le « Conserver » face au trafic sont reportés.
