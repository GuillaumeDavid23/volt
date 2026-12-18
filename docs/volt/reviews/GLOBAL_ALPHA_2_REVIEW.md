# Revue globale de l'Alpha 2 (pour la contre-expertise)

Document de livraison de l'Alpha 2. Il réunit l'APK livré, le contenu intégré, les contrôles faits, le classement de chaque fonction et les limites connues. Il complète [`ALPHA2_GLOBAL_REPORT.md`](ALPHA2_GLOBAL_REPORT.md) (décisions de Guillaume, état par lot, radars de l'Alpha 1) et [`ALPHA2_REVIEW_INDEX.md`](ALPHA2_REVIEW_INDEX.md) (rapport, SHA audité et commit de fusion de chaque PR). Le plan et les critères sont dans [`../ALPHA2_PLAN.md`](../ALPHA2_PLAN.md), le protocole d'essais dans [`../ALPHA2_TEST_PROTOCOL.md`](../ALPHA2_TEST_PROTOCOL.md).

**Rien de l'Alpha 2 n'est validé physiquement.** « Vert » veut dire : tests JVM et Robolectric, ktlint, detekt et compilation de l'APK arm64 réussis en CI, plus les tests C++ lancés en local par chaque chantier. Aucune fonction n'est considérée comme validée tant qu'elle n'a pas été essayée sur le Samsung Galaxy S26 Ultra de Guillaume ou dans Android Auto.

## 1. Livraison

| Élément | Valeur |
|---|---|
| Version | `2026.12.16-128-Google`, versionCode `26121699` (même versionCode que l'Alpha 1, plafonné le même jour : installation par-dessus et retour arrière possibles sans désinstaller) |
| Commit | `integration/alpha-2` à `bc0ad2c6055ff8ca467250861cdd744b60e20a3a` |
| CI complète | run [49796113999](https://github.com/GuillaumeDavid23/volt/actions/runs/49796113999), tout vert : Plan, Tests and style, Debug APK (google, arm64), Ready to merge |
| APK | `VoltNav-26121699-google-debug-bc0ad2c6.apk`, 196,6 Mo (196 644 451 octets), artefact `VoltNav-google-debug-arm64-bc0ad2c6` |
| SHA-256 de l'APK | `3a1d5f84e894235448a4eb7c72cbf5d8802d73fe428c15766f8569069d7c9233` |
| Packs Places | `places-FR-80.sqlite.gz` (Somme, 15 145 lieux) et `places-FR-62.sqlite.gz` (Pas-de-Calais, 36 721 lieux), avec `SHA256SUMS.txt` ; non embarqués, importés depuis le téléphone ; usage privé, pas de diffusion publique |
| Modèle de voix VoltNav Natural | pré-release GitHub `voltnav-natural-fr6-1` (int8, environ 120 Mo, empreintes vérifiées), téléchargé depuis Réglages › Voix et annonces › Voix de navigation ; la voix Estelle est téléchargée chez Kyutai, pas redistribuée |
| Retour arrière | Alpha 1 : `main` = tag `alpha-1` = `ad48bc9f`, copie figée `release/alpha-1`, APK `VoltNav-26121699-google-debug-ad48bc9f.apk` |

## 2. Contenu intégré

Toutes les PR sont fusionnées dans `integration/alpha-2` par des fusions `--no-ff` (journal complet dans l'index).

| Lot | PR (tête) | Contenu |
|---|---|---|
| A2-0 socle | #17, #29, #35 (CI) ; #16 (identité) ; #18, #24, #25 (retours) ; #22 (plan) | CI avec garde « Ready to merge », caches sur `integration/**` et `release/**`, aucune compilation pour une poussée de documentation seule |
| A2-2 / A2-11 recherche | #21 (`b9c51f2f`), #28 (`aa10411f`), #37 (`4a335c9a`) | volet de résultats, banc de recherche, St/Ste → Saint/Sainte, fautes de frappe tolérées pour les communes |
| A2-3 radars | #27 (`03289b47`) | zones de danger en France, aucune alerte ailleurs, panneau et icônes de radars coupés, lecture des radars en C++ commun, Android Auto |
| A2-5 cartes | #19 (`30bb382f`), #26 (`79e46c0f`) | « Cartes autour de vous » (25, 50, 100 km), plafonds 10 régions / 1 Go avec deuxième confirmation, proposition au premier démarrage, téléchargement automatique éteint |
| A2-6 interface | #20 (`a279e53f`), #33 (`a001c5b8`), commit `23cae5b7` | volet unique, menu Plus, Domicile, Travail, Récents, Mes lieux ; entrées « Zones à éviter » |
| A2-7 / A2-8 routage | #13 (`ff832dc7`), #38 (`550c16c9`) | moteur d'itinéraires expérimental (éteint), profils Intelligent, Confort, Économique ; ajout d'étape qui garde le trajet ; zones à éviter ; gabarit du véhicule (rapport : `ROUTING_ENGINE_REVIEW.md` §15) |
| A2-9 trafic | #11 (`6c05bb48`) dans #27 | infos trafic Bison Futé en affichage seul, éteintes par défaut |
| A2-10 Natural | #14 (`325ec3b8`) | voix Pocket TTS hors ligne, interrupteur éteint, gestion du modèle dans les réglages |
| A2-14 Places Engine | #34 (`f1159acf`) | moteur C++ SQLite FTS5 fusionné dans la recherche native, écran « Commerces hors ligne » |
| Tests | #31 (`8486acdb`) | test OBD2 instable corrigé côté test, sans désactiver de test |
| Études (documentation) | #32 (portabilité iOS / CarPlay, preuve de concept KMP hors build), #36 (infrastructure cartographique indépendante) | aucun code dans l'APK |

## 3. Classement des fonctions

### Opérationnel par défaut (actif sans réglage, compilé et testé en CI, non essayé sur téléphone)

- Itinéraires alternatifs et optimisation facultative de l'ordre des étapes (fonctions d'origine, inchangées).
- Accueil 2.1 : barre « Où allez-vous ? », volet multi-niveaux, menu Plus, Domicile, Travail, Récents, Mes lieux avec couleurs par liste.
- Recherche : volet de résultats visible après validation (FB-009), St/Saint, Ste/Sainte, fautes de frappe dans les noms de communes (« St Riquier » est un test de non-régression).
- Cartes autour de vous : écran, rayons, plafonds, protections d'espace et de réseau, puce au premier démarrage.
- Radars conformes : zones de danger en France, aucune alerte à l'emplacement exact ni dans les pays non vérifiés ; panneau de vitesse et dépassement.
- Places Engine : actif dès qu'un pack est importé ; sans pack, la recherche est celle de l'Alpha 1.
- Acquis de l'Alpha 1 conservés : UI 2.0, OBD2 en lecture seule, Android Auto, notification de navigation, alertes de conduite (éteintes par défaut), IRVE avec disponibilité inconnue.

### Expérimental (éteint par défaut, avec retour au comportement de l'Alpha 1)

| Fonction | Interrupteur | Repli |
|---|---|---|
| Moteur d'itinéraires 2.0 et profils | Réglages › Navigation › « Moteur d'itinéraires expérimental » | calcul de l'Alpha 1 (profil fast) |
| Ajout d'étape qui garde le trajet (boîte « Garder / Retirer l'étape » si l'écart est important) | même interrupteur | ajout d'étape de l'Alpha 1 |
| Zones à éviter (cercle, rayon, durée, interdite ou à éviter) | Réglages › Navigation › Zones à éviter, menu Plus › Zones à éviter, fiche lieu › « Éviter ce secteur » (1 km) ; actives seulement avec le moteur expérimental | aucune zone appliquée |
| Gabarit du véhicule (hauteur, largeur, longueur, poids, remorque) | Réglages › Navigation › Gabarit du véhicule | aucun ; l'avertissement dit toujours « pas de données », car les cartes ne contiennent encore aucune restriction : la compatibilité n'est jamais garantie |
| Infos trafic (affichage seul) | Réglages › Notifications › Alertes de conduite › « Afficher les infos trafic » | aucun affichage ; l'itinéraire n'est jamais modifié par le trafic |
| VoltNav Natural | Réglages › Voix et annonces › Voix de navigation | voix système |
| Annonces vocales de zone de danger et de dépassement | Alertes de conduite › Aide à la conduite | bandeau et panneau seuls |

### Non testé

Tout ce qui précède, sur téléphone comme dans Android Auto. En particulier, jamais vu sur un écran réel : l'alerte de zone de danger dans Android Auto, l'import des packs Places depuis le sélecteur de fichiers Android, le téléchargement du modèle Natural sur le réseau mobile, le bandeau trafic en conditions réelles, le délai de la voix Natural sur le S26 Ultra.

### Reporté (après les essais de Guillaume)

- Interface : onglets Lieux / Parcours dans Mes lieux, lot D (guidage : quatre commandes, bouton bornes unique), lot E (lisibilité des routes).
- Cartes : couloir de 10 km autour de l'itinéraire (les cartes manquantes sur un itinéraire restent signalées par le dialogue d'origine).
- Trafic : influence sur l'itinéraire (lot A2-9 vague 3, critères §4 du plan non remplis), trafic dans Android Auto, voix trafic, couche carte, signalement communautaire (étude seulement), relais VPS (non déployé).
- Routage : section `vehicle_restrictions` des cartes et avertissement de gabarit par point (données à générer) ; zones en polygone, ville ou route (écran de carte nécessaire) ; zones au-delà de 300 km en mode leaps (à mesurer) ; « Conserver cet itinéraire » strict face au trafic ; aperçu comparatif avant ajout d'étape (refonte de l'écran de préparation).
- Fusion de capteurs et précision du positionnement : chantier dédié futur.
- iOS / CarPlay : étude seulement.

## 4. Contrôles de cohérence faits avant la livraison

- Chaque PR a eu sa CI verte avant fusion ; chaque vague poussée a eu une CI complète verte sur la tête d'`integration/alpha-2` (index, journal).
- Fusions sans conflit de code. Conflits de documentation (`ARCHITECTURE.md`, `README.md`, `DECISIONS.md`, `ALPHA2_REVIEW_INDEX.md`) résolus en gardant les deux côtés.
- Réglages : une seule entrée par fonction, regroupée dans les dix catégories de l'UI 2.0 (Navigation, Voix et annonces, Cartes hors ligne, Notifications, Connectivité et OBD2…). À propos seulement dans les réglages.
- Interactions vérifiées dans le code (pas sur téléphone) :
  - Voix : consignes, zones de danger et alertes passent par la même file d'annonces (`DriverAnnouncements`) ; Natural ou voix système, jamais les deux.
  - Recherche : Places est fusionné dans les résultats natifs en C++, sans second écran ni crochet dans `SearchFragment`.
  - Trafic : `TrafficRoutingGate` en affichage seul ; le routage ne lit pas le trafic.
  - Radars : mode radars d'Organic Maps forcé à « Jamais » et réglage masqué ; styles régénérés une seule fois (#27).
  - OBD2 : `Elm327.isAllowed` inchangé (lecture seule).
- Portabilité : nouvelles logiques dans `android/libs/ev` ou en C++ `libs/`, nouveaux fichiers C++ ajoutés aux projets Xcode.
- Conformité : aucune annonce de radar à l'emplacement exact ; aucune donnée OpenStreetMap dans les packs Places ; ONNX Runtime figé à 1.28.0 (sans télémétrie) ; aucun serveur déployé, aucune dépense.

## 5. Limites connues et points ouverts

- Cartes encore téléchargées depuis les serveurs d'Organic Maps, sous leur licence de données (V1, étude #36). Acceptable pour des essais privés, pas pour une diffusion publique.
- Couverture trafic : réseau DIR non concédé seulement ; pas d'autoroutes concédées ; données parfois anciennes de plus de 30 minutes.
- Places : 85 % de bonnes réponses en première place sur le banc de 67 scénarios ; lieux « à vérifier » quand SIRENE ne les confirme pas.
- Natural : +28,9 Mo d'APK ; droits sur la voix Estelle à faire confirmer par Kyutai (courriel en brouillon, non envoyé).
- Alpha 1 : radars non conformes ; contournement (« Radars de vitesse » = « Jamais ») et correctif #30 vers `release/alpha-1`, en brouillon jusqu'aux essais.
- `lintGoogleDebug` a des erreurs préexistantes (BLE, RestrictedApi), non lancé par la CI.

## 6. Après la livraison

Tous les chantiers sont en pause jusqu'aux essais de Guillaume. Les résultats des essais sont reportés dans `ROADMAP.md`, `USER_FEEDBACK.md` et les rapports de chaque PR, avec seulement ce qui a été vu.
