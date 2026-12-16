# Rapport global de l'Alpha 2 (pour la contre-expertise)

Rapport tenu par le fil d'intégration. Il réunit les décisions, les résultats des contrôles et les limites de chaque chantier. Les rapports détaillés et les versions auditées sont listés dans [`ALPHA2_REVIEW_INDEX.md`](ALPHA2_REVIEW_INDEX.md) ; le plan et les critères dans [`../ALPHA2_PLAN.md`](../ALPHA2_PLAN.md).

**Règle de lecture : rien de l'Alpha 2 n'est validé physiquement.** « Vert » veut dire : tests JVM/Robolectric, ktlint, detekt et compilation de l'APK arm64 réussis en CI. Aucune fonction n'est considérée comme validée tant qu'elle n'a pas été essayée sur le téléphone de Guillaume (Samsung Galaxy S26 Ultra) ou dans Android Auto.

## 1. Références

| Élément | Valeur |
|---|---|
| Alpha 1 (référence, retour arrière) | `main` = `ad48bc9f`, APK `VoltNav-26121699-google-debug-ad48bc9f.apk` ; branche figée `release/alpha-1` ; tag à poser (§5) |
| Branche d'intégration | `integration/alpha-2` |
| Livraison prévue | PR `integration/alpha-2` → `main`, puis `v0.2.0-alpha.1` |

## 2. Décisions de Guillaume (16/12/2026)

| Sujet | Décision |
|---|---|
| Versions | Une seule Alpha 2 au lieu de 1.1, 1.2, 2, 3 ; intégration progressive des PR validées |
| Interface (A2-6) | Option A : volet unique multi-niveaux, plus de barre inférieure permanente, recherche en bas, « Mes lieux », À propos dans les réglages ; exploration, recherche, préparation et navigation active distinctes |
| Cartes hors ligne (A2-5) | Rayon 25 km par défaut (50 ou 100 km) ; taille et confirmation ; téléchargement automatique éteint par défaut ; plafonds 10 régions / 1 Go dépassables par une confirmation explicite ; protections d'espace et préférences réseau toujours appliquées ; proposition au premier démarrage ; cartes manquantes le long d'un itinéraire |
| Infrastructure cartographique (V1) | À terme, infrastructure indépendante d'Organic Maps : étudier ressources, licences et coûts avant tout déploiement |
| Radars (A2-3, V2) | Garder les alertes conformes dans l'Alpha 2 ; vérifier l'Alpha 1 (§4) |
| VoltNav Natural (A2-10, V3) | Modèles téléchargeables séparément ; avant publication des ~120 Mo : licences de chaque modèle, droits de redistribution commerciale, attributions, empreintes SHA-256, sécurité et maintenance de la version d'ONNX Runtime |
| Places Engine (A2-14, V4) | Overture Maps en source principale si le banc confirme sa pertinence, autres sources en complément |
| Recherche (A2-2, A2-11) | Abréviations St/Saint, Ste/Sainte, accents, traits d'union, variantes orthographiques ; normalisation ou recherche de secours si modifier le moteur natif est trop risqué ; « St Riquier » devient un test de non-régression. Le correctif du volet ne suffit pas : la pertinence reste à traiter |
| Trafic (A2-9) | Moteur indépendant des fournisseurs, désactivable, sans Internet obligatoire ; aucun changement d'itinéraire sur données peu fiables ou périmées ; flux publics autorisés en priorité, sans démarche administrative inutile (V9) |
| Protection de `main` (V6) | Contrôles CI obligatoires avant fusion |
| Tag Alpha 1 (V7) | Tag sur le commit exact de l'APK livré, sans déplacer de tag existant |
| OpenStreetMap (V8) | Corriger le commerce de FB-010 seulement à partir d'informations vérifiées et de sources autorisées |
| Radars, Alpha 1 (16/12 12h23) | Correctif immédiat validé : PR #30 vers `release/alpha-1` et nouvel APK Alpha 1 |
| Natural, publication (16/12 12h23) | Release GitHub dédiée autorisée après vérification effective des licences, droits de redistribution et SHA-256 ; gestion des modèles (téléchargement, installation, mise à jour, suppression) depuis les réglages ; voix système par défaut |
| CI (16/12 12h23) | Corriger les vérifications en échec de #29 sans affaiblir la CI : le test instable `ObdRobustnessTest` est corrigé côté tests (fil OBD2) |
| Gabarit et étapes (FB-018, FB-019) | Étude de faisabilité d'abord ; implémentation après validation |
| Portabilité iOS / CarPlay (16/12) | Contrainte pour tous les chantiers : logique métier hors code Android, formats communs, C++ compatible iOS ; étude de portabilité seulement (`PORTABILITY_IOS.md`, PR #32, règles ajoutées à `CLAUDE.md`), pas de chantier iOS ni de dépense Apple |
| Hors Alpha 2 | Fusion de capteurs / précision du positionnement (chantier dédié futur) ; trafic communautaire (étude seulement) |
| Toujours | Aucune dépense, publication publique de modèles ni mise en production d'infrastructure sans validation finale |

## 3. État par chantier

| Lot | PR (tête intégrée) | Contrôles automatiques | Validé sur téléphone / AA | Limites connues |
|---|---|---|---|---|
| A2-0 / A2-12 CI | #17 (`f47d0466`) | vert ; contrôles rapides seuls pour les brouillons, APK pour natif / PR prête / poussée | — | le job APK échoue par moments sur la résolution du plugin Gradle `com.github.triplet.play` (cache non écrit hors `main`), passe à la relance ; correctif demandé au fil CI |
| A2-4 identité | #16 (`65edfab1`) | vert | non | liens et documents Organic Maps volontairement conservés (`GLOBAL_REVIEW_BRANDING.md`) ; adresse de support vide |
| A2-0 retours | #18, #24, #25 | documentation | — | FB-010 : cause = nom absent / périmé dans OSM |
| A2-9 trafic | #11 (`6c05bb48`) | vert | non (non branché dans l'app) | couverture : réseau DIR seulement, pas d'autoroutes concédées ; `TrafficRoutingGate` éteint par défaut ; appariement non validé sur graphe réel |
| A2-5 cartes | #19 (`30bb382f`) ; #26 en attente | vert | non | téléchargements depuis les serveurs Organic Maps (V1) ; M4 (itinéraire) à venir |
| A2-2 recherche | #21 (`b9c51f2f`) ; #28 en attente | vert | non | banc de 77 requêtes : 81 % en 1re place, 88 % dans les 5 premiers ; échecs : cartes anciennes, synonymes d'enseignes, abréviations (St Riquier) |
| A2-3 radars | #27 (en attente) | en cours | non | voir §4 |
| A2-10 Natural | #14 (en attente) | vert sur la PR | non | +28,9 Mo d'APK (ONNX Runtime 1.28, figé : 1.29+ ajoute une télémétrie) ; poids non publiés |
| A2-6 interface | #20 (en attente) | en cours | non | lots A à C ; D (guidage) en vague 3 |
| A2-7 / A2-8 routage, évitement | #13 (en attente) | — | non | défauts du profil Économique et de la 2e route sans péage ; évitement à l'état d'étude |
| A2-14 Places Engine | à venir | — | non | source Overture à évaluer (licences par source, bruit : doublons, lieux inexistants) |
| A2-1 essais physiques | — | — | essais OBD2 / AA / navigation de Guillaume sur l'Alpha 1 | retours à ajouter au registre (FB-018 et suivants) |

## 4. Radars dans l'Alpha 1

Oui, l'Alpha 1 contient encore des alertes non conformes. Organic Maps classe la France et l'Allemagne comme pays où les radars sont « partiellement interdits », mais cette information n'est utilisée nulle part sur Android : en mode « Auto » (par défaut), l'Alpha 1 annonce chaque radar fixe à son emplacement exact, y compris en France, où l'article R413-15 du Code de la route interdit d'indiquer l'emplacement précis (`pr11-infos-routieres.md` §2.3, vérifié dans le code).

- **Sans nouvel APK** : dans l'Alpha 1, dans l'écran des instructions vocales (Réglages > Navigation > Instructions vocales), régler « Radars de vitesse » sur « Jamais » sur chaque téléphone de test. C'est la mesure immédiate recommandée.
- **Correctif de l'Alpha 1** : validé le 16/12 ; PR #30 vers `release/alpha-1` (fil trafic), puis nouvel APK Alpha 1. Le tag `alpha-1` reste sur `ad48bc9f`, l'APK livré d'origine.
- **Alpha 2** : #27 remplace ce comportement par des zones de danger en France et aucune alerte dans les pays où c'est interdit.

## 5. Actes à faire depuis le PC de Guillaume

Les tags et les règles de protection ne peuvent pas être créés depuis le cloud. Commandes exactes : voir le message du fil d'intégration du 16/12 (reprises dans `docs/volt/CI.md` à la livraison).

## 6. Journal des intégrations

Voir le journal de [`ALPHA2_REVIEW_INDEX.md`](ALPHA2_REVIEW_INDEX.md) (commit de fusion, tête de chaque PR, run CI).
